package pl.pasha.spurenleser;

import android.Manifest;
import android.annotation.SuppressLint;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textfield.TextInputEditText;
import android.bluetooth.BluetoothDevice;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class MainActivity extends SecureActivity implements BleClient.Listener {
    private final BackendClient remoteApi=new BackendClient();
    private final String remoteOrigin=BackendClient.BASE_URL;
    private final ExecutorService remoteWorker=Executors.newSingleThreadExecutor();
    private String remoteDevice="",remoteSession="",remoteLast="",remotePending="",remoteReceived="",remoteFailure="";
    private boolean remoteBusy,remoteWaiting,remoteWriting,remoteApply;
    private String remoteDeferred;
    private volatile boolean remoteClosed;
    private Runnable remoteDrafts;
    private final Runnable remotePoll=new Runnable(){@Override public void run(){if(resumed && remoteAvailable() && (remoteWaiting || remoteApply || !remotePending.isEmpty()))remoteSync(null);if(resumed)timer.postDelayed(this,5000);}};
    private boolean remoteAvailable(){return !remoteDevice.isEmpty() && !remoteSession.isEmpty() && (ble==null || !ble.ready());}
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private record Job(String command, Consumer<String> callback) { }
    private BleClient ble;
    private LinearLayout content, devices, mapPage, settingsPage, connectionPage;
    private final List<LinearLayout> sections=new ArrayList<>();
    private final List<Button> sectionHeaders=new ArrayList<>();
    private final List<Button> navigation=new ArrayList<>();
    private ScrollView pageScroll;
    private Button connectShortcut;
    private TextView connection, feedback, location, catalogNote, confirmed, pinState, keyHelp, apnPasswordState;
    private Button unlock, disconnectButton, refreshLocationButton, readSettingsButton;
    private MaterialSwitch renewKey;
    private final List<View> settingControls = new ArrayList<>();
    private final EditText[] trustedPhones = new EditText[4];
    private boolean settingsLoaded, hasSnapshot;
    private final Map<String,String> savedSettings = new HashMap<>();
    private String configReply, networkReply, phonesReply, profileAddress = "";
    private SharedPreferences cache;
    private String savedOwner = "";
    private EditText owner, pin, accessKey, apn, apnUser, apnPass, server;
    private Spinner provider;
    private MaterialSwitch bluetooth, roaming;
    private WebView map;
    private KeyStore keyStore;
    private byte[] key;
    private String nonce, salt;
    private boolean setup, busy, refreshing, resumed, authenticated;
    private long sequence;
    private ProviderCatalog.Profile selected = ProviderCatalog.MANUAL;
    private double lastLat = Double.NaN, lastLon = Double.NaN;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (resumed && ble != null && ble.ready() && (setup || authenticated) && !busy && jobs.isEmpty()) send("LOC", MainActivity.this::showLocation);
            if (resumed) timer.postDelayed(this, 10000);
        }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!DashboardActivity.hasSession(this)) { finish(); return; }
        keyStore = new KeyStore(this);
        cache = getSharedPreferences("settings_cache", MODE_PRIVATE);
        String requested=getIntent().getStringExtra("device_id");
        if(requested!=null && requested.matches("[0-9a-f]{12}"))try {
            JSONObject session=new JSONObject(new KeyStore(this,"spurenleser-account-v1","account_session").load(remoteOrigin));
            remoteDevice=requested;remoteSession=session.getString("access_token");
            String scope=remoteOrigin+":"+session.getString("user_id")+":"+remoteDevice;
            cache=getSharedPreferences("remote_settings_"+Protocol.hex(java.security.MessageDigest.getInstance("SHA-256").digest(scope.getBytes(java.nio.charset.StandardCharsets.UTF_8))),MODE_PRIVATE);
            remoteFailure=cache.getString("failure","");remotePending=cache.getString("pending","");remoteReceived=cache.getString("received","");remoteLast=cache.getString("snapshot_id","");
        }catch(Exception error){finish();return;}

        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Design.surface(this));setContentView(root);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
        });
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(16),dp(8),dp(16),dp(8));root.addView(content);
        button(getString(R.string.back_to_tracker_map), this::finish);
        title(getString(R.string.tracker_settings));
        connection=label(getString(R.string.not_connected));
        feedback=label("");feedback.setVisibility(View.GONE);
        pageScroll=new ScrollView(this);root.addView(pageScroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout pages=new LinearLayout(this);pages.setOrientation(LinearLayout.VERTICAL);pageScroll.addView(pages);
        mapPage=page(pages);settingsPage=page(pages);connectionPage=page(pages);
        LinearLayout tabs=new LinearLayout(this);root.addView(tabs);
        String[] names={getString(R.string.map),getString(R.string.settings),getString(R.string.connection)};
        for(int i=0;i<names.length;i++) {
            final int index=i;Button tab=new MaterialButton(this);tab.setText(names[i]);tab.setTextSize(13);tab.setAllCaps(false);tab.setPadding(dp(8),0,dp(8),0);tab.setMinimumWidth(0);
            tabs.addView(tab,new LinearLayout.LayoutParams(0,dp(56),1));navigation.add(tab);tab.setOnClickListener(v->showPage(index));
        }
        content=connectionPage;
        title(getString(R.string.connect_to_tracker));
        label(getString(R.string.for_bluetooth_connection_keep_the_tracker_nearby_and_powered));
        button(getString(R.string.find_via_bluetooth), this::scan);
        devices=new LinearLayout(this);devices.setOrientation(LinearLayout.VERTICAL);content.addView(devices);
        disconnectButton=button(getString(R.string.disconnect),()->ble.disconnect());
        content=mapPage;
        title(getString(R.string.where_is_my_tracker));
        location = label(getString(R.string.location_is_unknown_connect_the_tracker_to_get_coordinates));
        connectShortcut=button(getString(R.string.connect_tracker),()->showPage(2));
        refreshLocationButton = button(getString(R.string.refresh_location), () -> send("LOC", this::showLocation));
        map = new WebView(this); content.addView(map, new LinearLayout.LayoutParams(-1, dp(330)));
        configureMap();map.setVisibility(View.GONE);
        label(getString(R.string.map_openstreetmap_loading_the_map_requires_internet_coordinates_are));
        content=settingsPage;
        title(getString(R.string.settings));
        confirmed = label(getString(R.string.connect_the_tracker_to_load_its_settings));confirmed.setMinLines(2);confirmed.setMaxLines(2);
        readSettingsButton = button(getString(R.string.refresh_from_tracker), this::refresh);
        section(getString(R.string.access), getString(R.string.owner_pin_and_trusted_numbers));
        owner = field(getString(R.string.owner_phone_number), InputType.TYPE_CLASS_PHONE);
        pin = field(getString(R.string.new_pin_6_8_digits), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinState = label(getString(R.string.pin_status_has_not_been_read_yet));
        label(getString(R.string.trusted_numbers_can_read_status_an_empty_field_removes));
        for (int i=0;i<trustedPhones.length;i++) trustedPhones[i]=field(getString(R.string.trusted_number) + (i+1), InputType.TYPE_CLASS_PHONE);
        renewKey=toggle(getString(R.string.renew_app_key_when_saving));
        settingsButton(getString(R.string.save), this::saveAccess);
        content=connectionPage;
        accessKey = field(getString(R.string.access_key_from_sms), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        unlock = button(getString(R.string.confirm_access), () -> { String secret = accessKey.getText().toString().trim(); accessKey.setText(""); handshake(secret); });
        keyHelp = label(getString(R.string.this_tracker_requires_an_access_key_send_get_blekey));
        section(getString(R.string.network_and_internet), getString(R.string.bluetooth_sim_and_roaming));
        bluetooth = toggle(getString(R.string.bluetooth_enabled));
        roaming = toggle(getString(R.string.mobile_data_roaming));
        label(getString(R.string.sim_operator));
        provider = new Spinner(this); content.addView(provider);
        catalogNote = label(getString(R.string.choose_an_operator_to_fill_in_internet_settings_automatically));
        LinearLayout connectionSection=content;
        LinearLayout advanced=new LinearLayout(this);advanced.setOrientation(LinearLayout.VERTICAL);
        button(getString(R.string.show_manual_settings),()->advanced.setVisibility(advanced.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        content.addView(advanced);advanced.setVisibility(View.GONE);content=advanced;
        apn = field(getString(R.string.access_point_apn), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        apnUser = field(getString(R.string.username), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        apnPass = field(getString(R.string.new_internet_password), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apnPasswordState = label(getString(R.string.apn_password_status_has_not_been_read_yet));
        ProviderCatalog.bind(this,provider,catalogNote,profile->{
            selected=profile;
            if(!profile.id().isEmpty()) {apn.setText(profile.apn());apnUser.setText(profile.username());apnPass.setText(profile.password());}
        });
        button(getString(R.string.operator_settings_source), () -> { if (!selected.source().isEmpty()) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(selected.source()))); });
        server = field(getString(R.string.tracker_server_address), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        label(getString(R.string.https_address_used_by_the_board_to_upload_data));
        content=connectionSection;
        settingsButton(getString(R.string.save), this::saveConnection);
        settingControls.addAll(Arrays.asList(owner, pin, bluetooth, roaming, provider, apn, apnUser, apnPass, server));
        settingControls.addAll(Arrays.asList(trustedPhones));
        ble = new BleClient(this,this);
        restoreSnapshot();
        updateAccessUi();showPage(1);
        if(remoteAvailable())remoteSync("GET SETTINGS");
    }
    private LinearLayout page(LinearLayout parent) {
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(16),dp(8),dp(16),dp(24));parent.addView(page);return page;
    }
    private void showPage(int index) {
        mapPage.setVisibility(index==0?View.VISIBLE:View.GONE);settingsPage.setVisibility(index==1?View.VISIBLE:View.GONE);connectionPage.setVisibility(index==2?View.VISIBLE:View.GONE);
        for(int i=0;i<navigation.size();i++) {navigation.get(i).setSelected(i==index);navigation.get(i).setTextColor(Design.color(this,i==index?com.google.android.material.R.attr.colorOnSecondaryContainer:com.google.android.material.R.attr.colorOnSurfaceVariant));navigation.get(i).setBackgroundTintList(android.content.res.ColorStateList.valueOf(Design.color(this,i==index?com.google.android.material.R.attr.colorSecondaryContainer:com.google.android.material.R.attr.colorSurface)));}
        pageScroll.scrollTo(0,0);
    }
    private void section(String name,String description) {
        content=settingsPage;
        int index=sections.size();
        Button header=button(name+"  ▾",()->{
            boolean open=sections.get(index).getVisibility()!=View.VISIBLE;
            for(int i=0;i<sections.size();i++) {sections.get(i).setVisibility(open && i==index?View.VISIBLE:View.GONE);sectionHeaders.get(i).setText(sectionHeaders.get(i).getTag()+ (open && i==index?"  ▴":"  ▾"));}
        });
        header.setTag(name);header.setTextColor(Design.onSurface(this));header.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Design.color(this,com.google.android.material.R.attr.colorSurfaceContainerHigh)));sectionHeaders.add(header);
        LinearLayout section=new LinearLayout(this);section.setOrientation(LinearLayout.VERTICAL);section.setPadding(dp(16),dp(16),dp(16),dp(24));section.setBackgroundColor(Design.color(this,com.google.android.material.R.attr.colorSurfaceContainerLow));
        settingsPage.addView(section);sections.add(section);section.setVisibility(View.GONE);content=section;label(description);
    }
    private int dp(int value) { return (int)(value*getResources().getDisplayMetrics().density); }
    private void title(String value) { TextView view=label(value);view.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);view.setTextColor(Design.onSurface(this));view.setPadding(0,dp(8),0,dp(12)); }
    private TextView label(String value) { TextView view=new TextView(this);view.setText(value);view.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);view.setTextColor(Design.onSurface(this));view.setPadding(0,dp(8),0,dp(8));content.addView(view);return view; }
    private EditText field(String hint,int type) {
        TextInputLayout input=new TextInputLayout(this);input.setHint(hint);input.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        TextInputEditText view=new TextInputEditText(input.getContext());view.setId(View.generateViewId());view.setTag(input);view.setInputType(type);view.setSingleLine(true);view.setSaveEnabled(false);
        input.addView(view,new LinearLayout.LayoutParams(-1,-2));LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);layout.setMargins(0,dp(8),0,dp(8));content.addView(input,layout);return view;
    }
    private Button button(String text,Runnable action) { Button view=new MaterialButton(this);view.setText(text);view.setAllCaps(false);view.setMinHeight(dp(48));view.setOnClickListener(v->action.run());LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);layout.setMargins(0,dp(4),0,dp(4));content.addView(view,layout);return view; }
    private Button settingsButton(String text,Runnable action) {
        Button view=button(text,()->{if((!remoteAvailable() || (!remoteWriting && remoteDeferred==null)) && (settingsLoaded || (!ble.ready() && hasSnapshot))) action.run();else state(getString(R.string.read_device_settings_first));});
        settingControls.add(view);return view;
    }
    private void updateAccessUi() {
        boolean connected=ble!=null && ble.ready() && nonce!=null;
        disconnectButton.setVisibility(ble.ready()?View.VISIBLE:View.GONE);
        connectShortcut.setVisibility(connected && (setup || authenticated)?View.GONE:View.VISIBLE);
        connection.setText(!ble.ready()?(remoteAvailable()?getString(R.string.via_server)+remoteDevice:getString(R.string.not_connected)):authenticated?getString(R.string.tracker_connected):setup?getString(R.string.tracker_connected_initial_setup_required):getString(R.string.confirming_access));
        boolean canRequest=connected && (setup || authenticated);
        refreshLocationButton.setEnabled(canRequest);
        readSettingsButton.setEnabled(canRequest || (remoteAvailable() && !remoteBusy && !remoteWaiting));
        boolean allowed=(connected && (setup || authenticated) && settingsLoaded) || (!ble.ready() && hasSnapshot);
        for(View view:settingControls) view.setEnabled(allowed && (!remoteAvailable() || (!remoteWriting && remoteDeferred==null)));
        renewKey.setEnabled(connected && authenticated && settingsLoaded);
        if(!connected)renewKey.setChecked(false);
        boolean needsKey=connected && !setup && !authenticated;
        accessKey.setVisibility(needsKey?View.VISIBLE:View.GONE);
        ((View)accessKey.getTag()).setVisibility(needsKey?View.VISIBLE:View.GONE);
        unlock.setVisibility(needsKey?View.VISIBLE:View.GONE);
        keyHelp.setVisibility(needsKey?View.VISIBLE:View.GONE);
    }
    private void save(String command) {
        String changes=Protocol.changedSettings(command,savedSettings);
        if(changes.isEmpty()) {state(getString(R.string.no_settings_changed));return;}
        if(!ble.ready()) {if(remoteAvailable()){remoteDrafts=preserveOtherSections(changes);remoteSync(changes);}else offerSms(changes);return;}
        Runnable keepDrafts=preserveOtherSections(changes);
        send(changes,response->{if(response.startsWith("OK")) {if(changes.contains(" APN_PASS "))apnPass.setText("");if(changes.contains(" PIN "))pin.setText("");refresh(keepDrafts);}});
    }
    private void saveAccess() {
        try {
            String number=Protocol.phone(owner.getText().toString()),code=pin.getText().toString();
            StringBuilder command=new StringBuilder("SET OWNER ").append(number);
            if(!code.isEmpty() || setup) {requirePin(code);command.append(" PIN ").append(code);}
            for(int i=0;i<trustedPhones.length;i++) {
                String value=trustedPhones[i].getText().toString().trim();
                command.append(" PHONE").append(i+2).append(' ').append(value.isEmpty()?"-":Protocol.phone(value));
            }
            Runnable submit=()->{
                if(setup || renewKey.isChecked()) {
                    if(!ble.ready()) {state(getString(R.string.connect_via_bluetooth_to_renew_the_key));return;}
                    byte[] random=new byte[32];new java.security.SecureRandom().nextBytes(random);
                    String secret=Protocol.hex(random);Arrays.fill(random,(byte)0);
                    if(setup) {try {keyStore.save(ble.deviceAddress(),secret);} catch(Exception e) {state(getString(R.string.could_not_save_the_key)+UiText.error(MainActivity.this, e));return;}}
                    String changes=Protocol.changedSettings(command.toString(),savedSettings)+" BLE_KEY "+secret;
                    if(changes.startsWith(" BLE_KEY")) changes="SET"+changes;
                    send(changes,reply->{if(reply.startsWith("OK")){pin.setText("");renewKey.setChecked(false);handshake(secret);}});
                } else save(command.toString());
            };
            if((!savedOwner.isEmpty() && !number.equals(savedOwner)) || renewKey.isChecked()) {
                showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.change_access))
                    .setMessage(getString(R.string.changing_the_owner_removes_owner_rights_from_the_previous))
                    .setPositiveButton(getString(R.string.save),(dialog,which)->submit.run()).setNegativeButton(getString(R.string.cancel),null));
            } else submit.run();
        } catch(Exception e) {state(UiText.error(MainActivity.this, e));}
    }
    private void saveConnection() {
        try {
            StringBuilder command=new StringBuilder("SET BT ").append(bluetooth.isChecked()?"ON":"OFF")
                .append(" ROAMING ").append(roaming.isChecked()?"ON":"OFF");
            String a=apn.getText().toString().trim(),url=server.getText().toString().trim();
            if(!a.equals(emptyDash(savedSettings.get("APN")))) command.append(" APN ").append(token(a,63));
            command.append(" APN_USER ").append(tokenOrDash(apnUser.getText().toString(),31));
            String password=apnPass.getText().toString();
            if(!password.isEmpty() || provider.getSelectedItemPosition()!=0) command.append(" APN_PASS ").append(tokenOrDash(password,31));
            if(!url.equals(emptyDash(savedSettings.get("SERVER")))) {
                String value=token(url,127);if(!value.startsWith("https://"))throw new IllegalArgumentException(getString(R.string.an_https_address_is_required));
                command.append(" SERVER ").append(value);
            }
            if(!bluetooth.isChecked() && "ON".equals(savedSettings.get("BT"))) {
                showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.save_and_turn_off_bluetooth))
                    .setMessage(getString(R.string.the_connection_will_close_turn_bluetooth_back_on_through))
                    .setPositiveButton(getString(R.string.save),(dialog,which)->save(command.toString())).setNegativeButton(getString(R.string.cancel),null));
            } else save(command.toString());
        } catch(Exception e) {state(UiText.error(MainActivity.this, e));}
    }
    private MaterialSwitch toggle(String text) { MaterialSwitch view=new MaterialSwitch(this);view.setText(text);view.setMinHeight(dp(56));view.setPadding(0,dp(12),0,dp(12));content.addView(view);return view; }
    private String token(String text,int max) {
        String value=text.trim();if(value.isEmpty() || value.length()>max || !value.matches("[!-~]+")) throw new IllegalArgumentException(getString(R.string.check_the_field_ascii_characters_without_spaces_up_to)+max+getString(R.string.characters));return value;
    }
    private String tokenOrDash(String text,int max) { return text.trim().isEmpty()?"-":token(text,max); }
    private void requirePin(String code) { if(!code.matches("[0-9]{6,8}")) throw new IllegalArgumentException(getString(R.string.pin_must_contain_6_8_digits)); }
    private void scan() {
        String[] permissions=Build.VERSION.SDK_INT>=31?new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        for(String permission:permissions) if(checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED) {requestPermissions(permissions,10);return;}
        devices.removeAllViews();ble.scan();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {super.onRequestPermissionsResult(code,permissions,grants);if(code==10) {for(int grant:grants) if(grant!=PackageManager.PERMISSION_GRANTED){state(getString(R.string.bluetooth_requires_nearby_devices_permission_older_android_versions_require));return;}scan();}}
    @Override public void state(String value) {
        if(value==null || value.equals(getString(R.string.settings_read))) {feedback.setVisibility(View.GONE);return;}
        if(value.startsWith("ERR ")) value=getString(R.string.the_tracker_did_not_complete_the_request_check_the);
        if(value.startsWith(getString(R.string.ble_disconnected_detail))) value=getString(R.string.connection_to_tracker_lost);
        feedback.setText(value);feedback.setVisibility(View.VISIBLE);
    }
    @Override public void found(BluetoothDevice device,String name) {
        Button button=new MaterialButton(this);button.setText(name);button.setAllCaps(false);devices.addView(button);button.setOnClickListener(v->ble.connect(device));
    }
    @Override public void connected() {lastLat=Double.NaN;lastLon=Double.NaN;map.loadUrl("about:blank");map.setVisibility(View.GONE);location.setText(getString(R.string.getting_tracker_location));connection.setText(getString(R.string.connected_via_bluetooth));settingsLoaded=false;hasSnapshot=false;savedSettings.clear();profileAddress=ble.deviceAddress();owner.setText("");for(EditText field:trustedPhones) field.setText("");confirmed.setText(getString(R.string.loading_settings));handshake(keyStore.load(ble.deviceAddress()));}
    @Override public void disconnected() {clearKey();nonce=null;salt=null;setup=false;authenticated=false;jobs.clear();busy=false;settingsLoaded=false;updateAccessUi();confirmed.setText(remoteAvailable()?getString(R.string.saved_settings_waiting_for_a_board_update) : getString(R.string.not_connected_showing_last_settings_changes_can_be_sent));if(remoteAvailable())remoteSync("GET SETTINGS"); if (!Double.isNaN(lastLat)) location.append(getString(R.string.connection_lost_the_map_shows_the_last_received_position));}
    private void clearKey() {if(key!=null) Arrays.fill(key,(byte)0);key=null;authenticated=false;}
    private void handshake(String code) {
        if(busy) {state(getString(R.string.wait_for_the_command_to_finish));return;}
        clearKey();jobs.clear();settingsLoaded=false;updateAccessUi();
        ble.request("CHALLENGE",response->{
            try {
                if(!response.startsWith("HELLO ")) throw new IllegalStateException(response);
                Map<String,String> values=Protocol.fields(response);nonce=values.get("nonce");salt=values.get("salt");setup="1".equals(values.get("setup"));sequence=0;updateAccessUi();
                if(nonce==null || salt==null || nonce.length()!=32 || salt.length()!=32) throw new IllegalStateException(getString(R.string.invalid_handshake));
                if(setup) {if(!remoteDevice.isEmpty()){state(getString(R.string.this_tracker_has_not_been_provisioned_use_add_tracker));ble.disconnect();return;}state(getString(R.string.initial_setup_is_open_set_an_owner_and_pin));refresh();}
                else if(code!=null) {
                    if (!code.matches("[0-9a-fA-F]{64}")) throw new IllegalArgumentException(getString(R.string.paste_the_entire_key_from_the_tracker_reply_64));
                    key=Protocol.unhex(code);
                    send("STATUS",reply->{if(reply.startsWith("OK")){authenticated=true;try { keyStore.save(ble.deviceAddress(),code); } catch(Exception e) { state(getString(R.string.access_confirmed_but_the_key_was_not_saved)+UiText.error(MainActivity.this, e)); } if(!remoteDevice.isEmpty())send("IDENTIFY",identity->{if(remoteDevice.equals(Protocol.fields(identity).get("id")))refresh();else{state(getString(R.string.this_is_a_different_tracker_choose_the_device_shown));ble.disconnect();}});else refresh();}});
                } else state(getString(R.string.enter_the_access_key_from_sms));
            } catch(Exception e) {clearKey();updateAccessUi();state(UiText.error(MainActivity.this, e));}
        });
    }
    private void send(String command,Consumer<String> callback) {jobs.add(new Job(command,callback));next();}
    private void next() {
        if(busy || jobs.isEmpty()) return;
        Job job=jobs.removeFirst();
        if(!ble.ready() || nonce==null || (!setup && key==null)) {jobs.clear();state(getString(R.string.open_connection_and_connect_the_tracker));return;}
        busy=true;
        try {
            boolean secured=!setup;long seq=secured?++sequence:0;
            byte[] requestKey=key==null?null:key.clone();String requestNonce=nonce;
            String wire=secured?Protocol.request(requestKey,requestNonce,seq,job.command()):job.command();
            ble.request(wire,raw->{
                busy=false;
                try {
                    String response=secured?Protocol.verify(requestKey,requestNonce,seq,raw):raw;
                    if(!response.startsWith("OK")) {jobs.clear();state(response);job.callback().accept(response);return;}
                    if(response.startsWith("OK SAVED")) state(getString(R.string.device_saved_the_change));
                    job.callback().accept(response);next();
                } catch(Exception e) {jobs.clear();clearKey();settingsLoaded=false;updateAccessUi();state(UiText.error(MainActivity.this, e));}
                finally {if(requestKey!=null) Arrays.fill(requestKey,(byte)0);}
            });
        } catch(Exception e) {busy=false;jobs.clear();state(UiText.error(MainActivity.this, e));}
    }
    private Runnable preserveOtherSections(String command) {
        List<Runnable> restore=new ArrayList<>();
        if(!command.matches(".* (OWNER|PIN|PHONE[2-5]) .*")) {
            for(EditText field:trustedPhones) {String text=field.getText().toString();restore.add(()->field.setText(text));}
            String number=owner.getText().toString(),code=pin.getText().toString();
            restore.add(()->{owner.setText(number);pin.setText(code);});
        }
        if(!command.matches(".* (BT|ROAMING|APN|APN_USER|APN_PASS|SERVER) .*")) {
            for(EditText field:new EditText[]{apn,apnUser,apnPass,server}) {String text=field.getText().toString();restore.add(()->field.setText(text));}
            boolean bt=bluetooth.isChecked(),roam=roaming.isChecked();
            restore.add(()->{bluetooth.setChecked(bt);roaming.setChecked(roam);});
        }
        return ()->{for(Runnable action:restore)action.run();};
    }
    private void refresh() {refresh(null);}
    private void refresh(Runnable keepDrafts) {
        if(remoteAvailable()){remoteDrafts=keepDrafts;remoteSync("GET SETTINGS");return;}
        if(!ble.ready() || nonce==null || (!setup && !authenticated)) {state(getString(R.string.open_connection_and_connect_the_tracker));return;}
        settingsLoaded=false;configReply=null;networkReply=null;phonesReply=null;updateAccessUi();confirmed.setText(getString(R.string.reading_settings_from_device));
        send("GET CONFIG",response->{
            if(!response.startsWith("OK")) return;
            configReply=response;applyConfig(response);
        });
        send("GET NETWORK",response->{if(response.startsWith("OK")){networkReply=response;networkFields(response);}});
        send("GET PHONES",response->{
            if(!response.startsWith("OK")) return;
            phonesReply=response;applyPhones(response);
            rememberSnapshot();
            if(keepDrafts!=null)keepDrafts.run();
            settingsLoaded=true;updateAccessUi();
            confirmed.setText(getString(R.string.settings_received_from_tracker));
            state(getString(R.string.settings_read));
        });
    }
    private void networkFields(String response) {
        if(!response.startsWith("OK")) return;
        Map<String,String> values=Protocol.fields(response);
        apn.setText(emptyDash(values.get("apn")));server.setText(emptyDash(values.get("server")));apnUser.setText(emptyDash(values.get("user")));
        provider.setSelection(0);apnPass.setText("");
        apnPasswordState.setText("1".equals(values.get("pass_set"))?getString(R.string.password_saved_leave_blank_to_keep_it):getString(R.string.no_password_set));
    }
    private static String emptyDash(String value) {return value==null || value.equals("-")?"":value;}
    private void applyConfig(String response) {
        Map<String,String> fields=Protocol.fields(response);refreshing=true;
        try {
            bluetooth.setChecked("1".equals(fields.get("bt")));roaming.setChecked("1".equals(fields.get("roaming")));
            pinState.setText("1".equals(fields.get("pin_set"))?getString(R.string.pin_is_set_enter_a_new_one_to_change):getString(R.string.set_a_pin_during_initial_setup_otherwise_leave_blank));
            confirmed.setTag(fields.get("rev"));
        } finally {refreshing=false;}
    }
    private void applyPhones(String response) {
        Map<String,String> values=Protocol.fields(response);
        savedOwner=emptyDash(values.get("owner"));owner.setText(savedOwner);
        for(int i=0;i<trustedPhones.length;i++) trustedPhones[i].setText(emptyDash(values.get("p"+(i+2))));
    }
    private void rememberSnapshot() {
        if(configReply==null || networkReply==null || phonesReply==null) return;
        savedSettings.clear();
        Map<String,String> c=Protocol.fields(configReply),n=Protocol.fields(networkReply),p=Protocol.fields(phonesReply);
        savedSettings.put("OWNER",p.get("owner"));
        savedSettings.put("BT","1".equals(c.get("bt"))?"ON":"OFF");savedSettings.put("ROAMING","1".equals(c.get("roaming"))?"ON":"OFF");
        savedSettings.put("APN",n.get("apn"));savedSettings.put("APN_USER",n.get("user"));savedSettings.put("SERVER",n.get("server"));
        if(!"1".equals(n.get("pass_set"))) savedSettings.put("APN_PASS","-");
        for(int i=2;i<=5;i++) savedSettings.put("PHONE"+i,emptyDash(p.get("p"+i)).isEmpty()?"-":p.get("p"+i));
        hasSnapshot=!savedOwner.isEmpty();
        cache.edit().putString("config",configReply).putString("network",networkReply).putString("phones",phonesReply).putString("device",profileAddress).apply();
    }
    private void restoreSnapshot() {
        configReply=cache.getString("config",null);networkReply=cache.getString("network",null);phonesReply=cache.getString("phones",null);
        profileAddress=cache.getString("device","");
        if(configReply==null || networkReply==null || phonesReply==null) return;
        try {
            applyConfig(configReply);networkFields(networkReply);applyPhones(phonesReply);rememberSnapshot();
            confirmed.setText(remoteAvailable()?getString(R.string.saved_settings_waiting_for_a_board_update) : getString(R.string.not_connected_showing_last_settings_changes_can_be_sent));
        } catch(RuntimeException e) {hasSnapshot=false;savedSettings.clear();}
    }
    private Runnable preserveEdits() {
        List<Runnable> keep=new ArrayList<>();if(!hasSnapshot)return ()->{};
        String[] names={"OWNER","APN","APN_USER","SERVER","PHONE2","PHONE3","PHONE4","PHONE5"};
        EditText[] fields={owner,apn,apnUser,server,trustedPhones[0],trustedPhones[1],trustedPhones[2],trustedPhones[3]};
        for(int i=0;i<fields.length;i++){EditText field=fields[i];String value=field.getText().toString();if(!value.equals(emptyDash(savedSettings.get(names[i]))))keep.add(()->field.setText(value));}
        for(EditText field:new EditText[]{pin,apnPass}){String value=field.getText().toString();if(!value.isEmpty())keep.add(()->field.setText(value));}
        boolean bt=bluetooth.isChecked(),roam=roaming.isChecked();
        if(bt!="ON".equals(savedSettings.get("BT")))keep.add(()->bluetooth.setChecked(bt));
        if(roam!="ON".equals(savedSettings.get("ROAMING")))keep.add(()->roaming.setChecked(roam));
        return ()->{for(Runnable action:keep)action.run();};
    }
    private void drainRemote() {
        if(remoteDeferred!=null && !remoteBusy){String command=remoteDeferred;remoteDeferred=null;remoteSync(command);}
    }
    private static boolean settingsCommand(JSONObject command) {
        String text=command.optString("text");return text.equals("GET SETTINGS") || text.startsWith("SET ");
    }
    private void remoteSync(String command) {
        if(!remoteAvailable() || remoteClosed)return;
        if(remoteBusy){if(command!=null && remoteDeferred==null){remoteDeferred=command;updateAccessUi();}return;}
        if(command!=null && command.length()>=256){state(getString(R.string.too_many_changes_at_once_save_settings_in_smaller));return;}
        remoteBusy=true;if(command!=null && command.startsWith("SET "))remoteWriting=true;if(command!=null){remoteApply=true;remoteFailure="";cache.edit().remove("failure").apply();}updateAccessUi();
        if(command!=null)confirmed.setText(hasSnapshot?getString(R.string.showing_saved_values_waiting_for_board_response):getString(R.string.requesting_settings_through_server));
        remoteWorker.execute(()->{
            try {
                JSONObject page=remoteApi.request("GET","/v1/devices/"+remoteDevice+"/commands",remoteSession,null);
                JSONArray commands=page.getJSONArray("commands");boolean queued=false,writing=false;
                for(int i=0;i<commands.length();i++){JSONObject item=commands.getJSONObject(i);if(settingsCommand(item) && item.optString("state").equals("queued")){queued=true;if(item.optString("text").startsWith("SET "))writing=true;}}
                String pending="";
                if(command!=null && (command.equals("GET SETTINGS")?!queued:!writing)){
                    JSONObject added=remoteApi.request("POST","/v1/devices/"+remoteDevice+"/commands",remoteSession,new JSONObject().put("text",command));pending=added.getString("id");
                    page=remoteApi.request("GET","/v1/devices/"+remoteDevice+"/commands",remoteSession,null);
                }
                JSONObject result=page;String submitted=pending;
                runOnUiThread(()->{if(remoteClosed)return;remoteBusy=false;if(!remoteAvailable())return;
                    if(!submitted.isEmpty()){remotePending=submitted;cache.edit().putString("pending",submitted).apply();}
                    showRemote(result);drainRemote();});
            } catch(Exception error){runOnUiThread(()->{if(remoteClosed)return;remoteBusy=false;remoteWriting=false;updateAccessUi();
                state(error instanceof BackendClient.Failure f && f.status==401?getString(R.string.session_expired_return_to_the_map_and_sign_in):error instanceof BackendClient.Failure f && f.code.equals("unsupported_command")?getString(R.string.check_the_setting_values_the_server_rejected_the_command):getString(R.string.no_server_confirmation_settings_are_not_marked_as_saved));drainRemote();});}
        });
    }
    private void showRemote(JSONObject page) {
        JSONArray commands=page.optJSONArray("commands");remoteWaiting=false;remoteWriting=false;boolean savedWrite=false;String failure="";
        if(commands!=null)for(int i=0;i<commands.length();i++){
            JSONObject item=commands.optJSONObject(i);if(!settingsCommand(item))continue;
            String state=item.optString("state");
            if(state.equals("queued")){remoteWaiting=true;if(item.optString("text").startsWith("SET "))remoteWriting=true;if(remotePending.isEmpty()){remotePending=item.optString("id");remoteApply=true;cache.edit().putString("pending",remotePending).apply();}}
            if(item.optString("id").equals(remotePending) && !state.equals("queued")){
                if(state.equals("failed"))failure=item.optString("result");
                if(state.equals("completed") && item.optString("text").startsWith("SET "))savedWrite=true;
                remotePending="";cache.edit().remove("pending").apply();
            }
        }
        JSONObject snapshot=page.optJSONObject("settings");
        if(!remoteWriting && snapshot!=null && !snapshot.optString("command_id").equals(remoteLast) && (remoteApply || !hasSnapshot)) {
            try {
                String reply=snapshot.getString("result");Map<String,String> values=Protocol.fields(reply);
                if(!"1".equals(values.get("settings")) || !values.containsKey("owner") || !values.containsKey("server"))throw new IllegalArgumentException();
                Runnable keep=savedWrite?remoteDrafts:preserveEdits();
                configReply=reply;networkReply=reply;phonesReply=reply;applyConfig(reply);networkFields(reply);applyPhones(reply);rememberSnapshot();
                remoteLast=snapshot.getString("command_id");remoteReceived=snapshot.getString("received_at");settingsLoaded=true;
                cache.edit().putString("snapshot_id",remoteLast).putString("received",remoteReceived).apply();
                if(savedWrite)pin.setText("");if(keep!=null)keep.run();if(savedWrite)remoteDrafts=null;
            }catch(Exception error){state(getString(R.string.board_response_is_incomplete_refresh_settings));}
        }
        if(!remoteWaiting)remoteApply=false;
        String date=remoteReceived;
        try{date=java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm:ss").withZone(java.time.ZoneId.systemDefault()).format(Instant.parse(remoteReceived));}catch(Exception ignored){}
        confirmed.setText(remoteWaiting?(remoteWriting?getString(R.string.changes_awaiting_board_confirmation):hasSnapshot?getString(R.string.refreshing_from_board_you_can_edit_saved_values):getString(R.string.waiting_for_the_first_settings_upload_from_the_board)):hasSnapshot?getString(R.string.confirmed_by_board)+date:getString(R.string.settings_not_received_yet_tap_refresh_from_tracker));
        if(!failure.isEmpty()){remoteFailure=failure;cache.edit().putString("failure",failure).apply();}
        if(!remoteFailure.isEmpty())state(remoteFailure.contains("EXECUTION_INTERRUPTED")?getString(R.string.power_was_interrupted_during_the_command_result_unknown_read):getString(R.string.board_rejected_the_change)+remoteFailure);
        else if(!remoteWaiting && hasSnapshot)state(null);
        updateAccessUi();
    }
    private void offerSms(String command) {
        try {Protocol.requireSingleSms(command);} catch(IllegalArgumentException e) {state(UiText.error(MainActivity.this, e));return;}
        TextInputLayout phoneInput=new TextInputLayout(this);phoneInput.setHint(getString(R.string.tracker_sim_number_48));phoneInput.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);phoneInput.setPadding(dp(24),dp(8),dp(24),0);
        EditText number=new TextInputEditText(phoneInput.getContext());number.setSingleLine(true);number.setInputType(InputType.TYPE_CLASS_PHONE);phoneInput.addView(number);
        String sim = getIntent().getStringExtra("sim_phone");
        number.setText(remoteDevice.isEmpty() ? cache.getString("sms_"+profileAddress,"") : sim);
        number.setSaveEnabled(false);
        AlertDialog dialog=new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.send_changes_by_sms))
            .setMessage(getString(R.string.no_connection_to_tracker_you_can_send_changes_by))
            .setView(phoneInput).setPositiveButton(getString(R.string.prepare_sms),null).setNegativeButton(getString(R.string.cancel),null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            try {
                String target=Protocol.phone(number.getText().toString());
                Intent intent=new Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:"+target));intent.putExtra("sms_body",command);
                startActivity(intent);cache.edit().putString("sms_"+profileAddress,target).apply();dialog.dismiss();
                confirmed.setText(getString(R.string.sms_prepared_changes_not_confirmed_check_the_tracker_reply));
                state(getString(R.string.confirm_sending_in_your_sms_app));
            } catch(ActivityNotFoundException e) {number.setError(getString(R.string.no_sms_app_on_this_device));}
              catch(IllegalArgumentException e) {number.setError(UiText.error(MainActivity.this, e));}
        }));
        showProtectedDialog(dialog);
    }
    @SuppressLint("SetJavaScriptEnabled")
    private void configureMap() {
        map.getSettings().setUserAgentString(map.getSettings().getUserAgentString()+" SpurenleserAndroid/0.4.0 (pl.pasha.spurenleser)");
        map.getSettings().setJavaScriptEnabled(true);map.getSettings().setAllowFileAccess(false);map.getSettings().setAllowContentAccess(false);map.getSettings().setGeolocationEnabled(false);
        map.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptThirdPartyCookies(map,false);
        map.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){Uri uri=request.getUrl();return !("https".equals(uri.getScheme()) && "www.openstreetmap.org".equals(uri.getHost()));}
        });
    }
    private void showLocation(String response) {
        if(!response.startsWith("OK")) {location.setText(response.equals("ERR NO_FIX")?getString(R.string.tracker_has_not_acquired_gps_coordinates_yet):response);return;}
        try {
            Map<String,String> values=Protocol.fields(response);double lat=Double.parseDouble(values.get("lat")),lon=Double.parseDouble(values.get("lon"));
            long age=Long.parseLong(values.get("age"));if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw new IllegalArgumentException();
            location.setText(String.format(Locale.getDefault(),"%s\n%.6f, %.6f",age>60?getString(R.string.last_point_received)+(age/60)+getString(R.string.min_ago):getString(R.string.location_updated)+age+getString(R.string.sec_ago),lat,lon));
            map.setVisibility(View.VISIBLE);
            if(Double.isNaN(lastLat)||Math.abs(lastLat-lat)>0.00005||Math.abs(lastLon-lon)>0.00005){
                lastLat=lat;lastLon=lon;
                String url=String.format(Locale.ROOT,"https://www.openstreetmap.org/export/embed.html?bbox=%.6f%%2C%.6f%%2C%.6f%%2C%.6f&layer=mapnik&marker=%.6f%%2C%.6f",Math.max(-180,lon-.005),Math.max(-85,lat-.003),Math.min(180,lon+.005),Math.min(85,lat+.003),lat,lon);
                map.loadUrl(url);
            }
        }catch(Exception e){location.setText(getString(R.string.invalid_coordinates_response));}
    }
    @Override protected void onResume(){super.onResume();if(!DashboardActivity.hasSession(this)){finish();return;}resumed=true;timer.postDelayed(poll,10000);timer.postDelayed(remotePoll,5000);if(map!=null)map.onResume();}
    @Override protected void onPause(){resumed=false;timer.removeCallbacks(poll);timer.removeCallbacks(remotePoll);if(map!=null)map.onPause();super.onPause();}
    @Override protected void onDestroy(){remoteClosed=true;remoteWorker.shutdownNow();timer.removeCallbacks(remotePoll);if(ble!=null)ble.close();if(map!=null)map.destroy();clearKey();super.onDestroy();}
}
