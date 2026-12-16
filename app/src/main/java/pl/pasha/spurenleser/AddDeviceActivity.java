package pl.pasha.spurenleser;

import android.Manifest;
import android.annotation.SuppressLint;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textfield.TextInputEditText;
import android.bluetooth.BluetoothDevice;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

@SuppressLint("MissingPermission")
public final class AddDeviceActivity extends SecureActivity implements BleClient.Listener {
    private BleClient ble;
    private KeyStore keys,drafts;
    private String userID="";
    private boolean formVisible,completed;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final BackendClient api=new BackendClient();
    private LinearLayout body, found;
    private TextView status;
    private EditText name,owner,pin,sim,apn,user,pass;
    private MaterialSwitch roaming;
    private Button submit;
    private String session="",id="",nonce="";
    private byte[] key;
    private long sequence;
    private boolean setup,busy,closed;
    private final Handler registrationHandler=new Handler(Looper.getMainLooper());
    private Map<String,String> identity,config,network;
    private String titleValue,simValue;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            if(!DashboardActivity.hasSession(this)) {finish();return;}
            String saved=new KeyStore(this,"spurenleser-account-v1","account_session").load(BackendClient.BASE_URL);
            session=new JSONObject(saved).getString("access_token");
            userID=new JSONObject(saved).getString("user_id");
        } catch(Exception error) {finish();return;}
        keys=new KeyStore(this);drafts=new KeyStore(this,"spurenleser-onboarding-drafts-v1","onboarding_drafts");searchPage();
    }
    private int dp(int n) {return Math.round(n*getResources().getDisplayMetrics().density);}
    private void page(String title) {
        formVisible=false;
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Design.surface(this));root.setPadding(dp(16),0,dp(16),0);
        root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(16)+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),dp(16)+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        ScrollView scroll=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(0,dp(16),0,dp(24));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));setContentView(root);
        label(title,24);status=label("",16);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private TextView label(String text,int size) {TextView v=new TextView(this);v.setText(text);v.setTextAppearance(size>=24?com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall:com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);v.setTextColor(Design.onSurface(this));v.setPadding(0,dp(8),0,dp(8));body.addView(v);return v;}
    private Button button(String text,Runnable action) {Button b=new MaterialButton(this);b.setText(text);b.setAllCaps(false);b.setMinHeight(dp(48));LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);layout.setMargins(0,dp(4),0,dp(4));body.addView(b,layout);b.setOnClickListener(v->action.run());return b;}
    private EditText field(String label,String value,int type) {
        TextInputLayout input=new TextInputLayout(this);input.setHint(label);input.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        TextInputEditText v=new TextInputEditText(input.getContext());v.setId(View.generateViewId());v.setInputType(type);v.setSingleLine(true);v.setSaveEnabled(false);v.setText(value);
        input.addView(v,new LinearLayout.LayoutParams(-1,-2));LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);layout.setMargins(0,dp(8),0,dp(8));body.addView(input,layout);return v;
    }
    private void searchPage() {
        page(getString(R.string.add_tracker));
        label("Spurenleser",20);
        label(getString(R.string.wiz_ble_hint),15);
        button(getString(R.string.find_via_bluetooth),this::scan);
        found=new LinearLayout(this);
        found.setOrientation(LinearLayout.VERTICAL);
        body.addView(found);
        label(getString(R.string.wiz_native_hint),15);
        button(getString(R.string.wiz_via_sms),() -> smsSetup(true));
        label(getString(R.string.external_tracker),20);
        button(getString(R.string.choose_tracker_model),() -> smsSetup(false));
        button(getString(R.string.back_to_map),this::finish);
    }
    private void smsSetup(boolean nativeDevice) {
        if (busy) return;
        if (ble != null) ble.stopScan();
        startActivityForResult(new Intent(this,SmsSetupActivity.class).putExtra("native",nativeDevice),43);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==43 && result==RESULT_OK && data!=null) {
            setResult(RESULT_OK,data);
            finish();
        }
    }
    private void scan() {
        String permission=Build.VERSION.SDK_INT>=31?Manifest.permission.BLUETOOTH_SCAN:Manifest.permission.ACCESS_FINE_LOCATION;
        if(checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED || (Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(Build.VERSION.SDK_INT>=31?new String[]{permission,Manifest.permission.BLUETOOTH_CONNECT}:new String[]{permission},1);return;
        }
        if (ble == null) ble = new BleClient(this,this);
        found.removeAllViews();ble.scan();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {super.onRequestPermissionsResult(code,permissions,grants);if(code==1 && grants.length>0 && Arrays.stream(grants).allMatch(g->g==PackageManager.PERMISSION_GRANTED))scan();else state(getString(R.string.allow_bluetooth_access_in_android_settings_to_search));}
    @Override public void state(String value) {if(!closed)status.setText(value);}
    @Override public void found(BluetoothDevice device,String title) {
        Button item=new MaterialButton(this);item.setText(title+" · "+device.getAddress().substring(12));item.setAllCaps(false);found.addView(item);
        item.setOnClickListener(v->{if(busy)return;busy=true;ble.connect(device);});
    }
    @Override public void connected() {busy=false;handshake(this::readDevice);}
    @Override public void disconnected() {busy=false;nonce="";if(submit!=null)submit.setEnabled(false);if(!closed)state(getString(R.string.connection_lost_return_to_search_and_reconnect_saved_settings));}
    private void enableForm(View view,boolean enabled) {view.setEnabled(enabled);if(view instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++)enableForm(group.getChildAt(i),enabled);}
    private void fail(String text) {busy=false;enableForm(body,true);state(text);if(submit!=null)submit.setEnabled(ble.ready()&&!nonce.isEmpty());}
    private void handshake(Runnable done) {
        ble.request("CHALLENGE",reply->{
            if(closed)return;
            Map<String,String> values=Protocol.fields(reply);nonce=values.getOrDefault("nonce","");sequence=0;setup="1".equals(values.get("setup"));
            if(!reply.startsWith("HELLO ") || !nonce.matches("[0-9a-f]{32}")) {fail(getString(R.string.device_did_not_respond_connect_again));return;}
            if(setup) {key=null;done.run();return;}
            String secret=keys.load(ble.deviceAddress());
            if(secret==null) {
                page(getString(R.string.confirm_access_detail));label(getString(R.string.tracker_is_already_configured_paste_the_ble_key_from),16);
                EditText access=field(getString(R.string.access_key),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
                button(getString(R.string.continue_setup),()->{try {String value=access.getText().toString().trim();if(!value.matches("[0-9a-fA-F]{64}"))throw new IllegalArgumentException();key=Protocol.unhex(value);send("GET CONFIG",r->{try{keys.save(ble.deviceAddress(),value);done.run();}catch(Exception e){fail(getString(R.string.could_not_save_the_access_key));}});}catch(Exception e){fail(getString(R.string.a_64_character_hexadecimal_key_is_required));}});
                button(getString(R.string.back_to_search),()->{ble.disconnect();searchPage();});return;
            }
            try{key=Protocol.unhex(secret);done.run();}catch(Exception e){fail(getString(R.string.could_not_read_the_access_key));}
        });
    }
    private void send(String command,Consumer<String> done) {
        if(closed)return;
        try {
            boolean secured=!setup;long seq=secured?++sequence:0;String challenge=nonce;byte[] signingKey=key;
            String wire=secured?Protocol.request(signingKey,challenge,seq,command):command;
            ble.request(wire,raw->{
                if(closed)return;
                try {
                    String reply=secured?Protocol.verify(signingKey,challenge,seq,raw):raw;
                    if(!reply.startsWith("OK")) {fail(getString(R.string.tracker_did_not_confirm_the_action_reconnect_and_repeat));return;}
                    done.accept(reply);
                }catch(Exception e){fail(getString(R.string.could_not_authenticate_the_tracker_response_connect_again));}
            });
        }catch(Exception e){fail(getString(R.string.no_authenticated_tracker_access_connect_again));}
    }
    private void readDevice() {
        state(getString(R.string.reading_device_and_saved_settings));
        send("IDENTIFY",r->{identity=Protocol.fields(r);id=identity.getOrDefault("id","");
            if(!id.matches("[0-9a-f]{12}") || !"1".equals(identity.get("cloud"))) {fail(getString(R.string.tracker_has_not_been_provisioned_for_spurenleser_yet_firmware));return;}
            send("GET CONFIG",c->{config=Protocol.fields(c);send("GET NETWORK",n->{network=Protocol.fields(n);form();});});
        });
    }
    private String text(Map<String,String> values,String key) {String s=values.getOrDefault(key,"");return s.equals("-")?"":s;}
    private void form() {
        page(getString(R.string.tracker_setup));label(getString(R.string.device)+id+(setup?getString(R.string.new_device):getString(R.string.already_configured)),16);
        name=field(getString(R.string.tracker_name),getString(R.string.my_tracker),InputType.TYPE_CLASS_TEXT);
        sim=field(getString(R.string.tracker_sim_number_optional),text(identity,"sim_phone"),InputType.TYPE_CLASS_PHONE);
        label(sim.getText().length()==0?getString(R.string.sim_did_not_report_a_number_enter_it_manually):getString(R.string.number_read_from_sim_check_it_before_saving),14);
        if(setup) {owner=field(getString(R.string.owner_phone_for_sms_commands),"",InputType.TYPE_CLASS_PHONE);pin=field(getString(R.string.sms_access_pin_6_8_digits),"",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);}
        else label(getString(R.string.owner_phone_and_pin_will_remain_unchanged),14);
        label(getString(R.string.sim_operator),16);Spinner provider=new Spinner(this);body.addView(provider);
        apn=field("APN",text(network,"apn"),InputType.TYPE_CLASS_TEXT);
        user=field(getString(R.string.apn_username_optional),text(network,"user"),InputType.TYPE_CLASS_TEXT);
        pass=field(getString(R.string.apn_password_leave_blank_to_keep_current),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        TextView catalogNote=label("",14);
        ProviderCatalog.bind(this,provider,catalogNote,profile->{if(!profile.id().isEmpty()){apn.setText(profile.apn());user.setText(profile.username());pass.setText(profile.password().isEmpty()?"-":profile.password());}});
        roaming=new MaterialSwitch(this);roaming.setText(getString(R.string.mobile_data_roaming));roaming.setMinHeight(dp(56));roaming.setChecked(setup || "1".equals(config.get("roaming")));body.addView(roaming);
        label(getString(R.string.at_50_battery_or_above_gps_every_30_sec),14);
        label(getString(R.string.the_app_server_address_will_be_sent_to_the)+BackendClient.BASE_URL+getString(R.string.coordinates_will_appear_after_the_device_connects_to_the),14);
        submit=button(getString(R.string.save_and_add),this::save);
        button(getString(R.string.back_to_search),()->{if(!busy){rememberDraft();ble.disconnect();searchPage();}});
        formVisible=true;restoreDraft();
    }
    private String atom(EditText field,int max,boolean emptyAllowed) {
        String s=field.getText().toString().trim();if(s.isEmpty()&&emptyAllowed)return "-";
        if(s.isEmpty()||s.length()>max||!s.matches("[!-~]+"))throw new IllegalArgumentException(getString(R.string.check_apn_ascii_characters_without_spaces_only));return s;
    }
    private void save() {
        if(busy)return;
        try {
            titleValue=name.getText().toString().trim();if(titleValue.isEmpty()||titleValue.getBytes(StandardCharsets.UTF_8).length>100)throw new IllegalArgumentException(getString(R.string.enter_a_name_up_to_100_bytes_detail));
            simValue=sim.getText().toString().trim();if(!simValue.isEmpty())simValue=Protocol.phone(simValue);
            List<String> commands=new ArrayList<>();
            String apnValue=atom(apn,63,false),userValue=atom(user,31,true),passValue=atom(pass,31,true);
            if(setup) {
                String number=Protocol.phone(owner.getText().toString()),code=pin.getText().toString();
                if(!code.matches("[0-9]{6,8}"))throw new IllegalArgumentException(getString(R.string.pin_must_contain_6_8_digits_detail));
                byte[] generated=new byte[32];new SecureRandom().nextBytes(generated);String secret=Protocol.hex(generated);
                keys.save(ble.deviceAddress(),secret);
                commands.add("SET OWNER "+number+" PIN "+code+" BLE_KEY "+secret);
            }
            commands.add("SET APN "+apnValue+" APN_USER "+userValue+(pass.getText().toString().trim().isEmpty()?"":" APN_PASS "+passValue));
            commands.add("SET SERVER "+BackendClient.BASE_URL+" ROAMING "+(roaming.isChecked()?"ON":"OFF"));
            busy=true;enableForm(body,false);state(getString(R.string.checking_whether_linking_is_available));
            if("1".equals(identity.get("auto")))saveNext(commands,0);
            else network("/v1/devices/challenge",new JSONObject().put("device_id",id),challenge->saveNext(commands,0));
        }catch(Exception e){fail(UiText.error(AddDeviceActivity.this, e)==null?getString(R.string.check_the_setup_fields):UiText.error(AddDeviceActivity.this, e));}
    }
    private void saveNext(List<String> commands,int index) {
        if(index==commands.size()) {
            send("GET CONFIG",c->{Map<String,String> read=Protocol.fields(c);
                if(!"1".equals(read.get("owner_set")) || !(roaming.isChecked()?"1":"0").equals(read.get("roaming"))) {fail(getString(R.string.settings_do_not_match_the_read_back_values_repeat));return;}
                send("GET NETWORK",n->{Map<String,String> readNetwork=Protocol.fields(n);if(!BackendClient.BASE_URL.equals(readNetwork.get("server")) || !apn.getText().toString().trim().equals(readNetwork.get("apn"))) {fail(getString(R.string.tracker_did_not_save_network_settings));return;}
                    if("1".equals(identity.get("auto")))send("UPLOAD NOW",reply->waitForRegistration(SystemClock.elapsedRealtime()+300000));
                    else claim();
                });});return;
        }
        state(getString(R.string.saving_settings_on_tracker));boolean first=setup;
        send(commands.get(index),reply->{if(first)handshake(()->saveNext(commands,index+1));else saveNext(commands,index+1);});
    }
    private void waitForRegistration(long deadline) {
        if(closed)return;
        state(getString(R.string.waiting_for_board_registration));
        send("GET CLOUD",reply->{
            Map<String,String> cloud=Protocol.fields(reply);
            if("1".equals(cloud.get("registered"))){claim();return;}
            if("409".equals(cloud.get("status"))){fail(getString(R.string.board_registration_conflict));return;}
            if(SystemClock.elapsedRealtime()>=deadline){fail(getString(R.string.board_registration_timeout));return;}
            registrationHandler.postDelayed(()->{if(!closed && ble.ready())waitForRegistration(deadline);},5000);
        });
    }
    private void claim() {
        state(getString(R.string.settings_saved_confirming_account_link));
        try{network("/v1/devices/challenge",new JSONObject().put("device_id",id),c->{
            String challenge=c.optString("challenge");if(!challenge.matches("[0-9a-f]{64}")){fail(getString(R.string.invalid_server_response));return;}
            send("CLAIM "+challenge,proof->{try{network("/v1/devices/claim-bluetooth",new JSONObject().put("device_id",id).put("challenge",challenge).put("proof",Protocol.fields(proof).get("proof")).put("name",titleValue).put("sim_phone",simValue),device->{if("1".equals(identity.get("auto")))send("UPLOAD NOW",reply->success(device));else success(device);});}catch(Exception e){fail(getString(R.string.could_not_prepare_account_linking));}});
        });}catch(Exception e){fail(getString(R.string.could_not_prepare_account_linking));}
    }
    private void success(JSONObject device) {
        completed=true;drafts.remove(BackendClient.BASE_URL+":"+userID+":"+id);
        busy=false;String number=device.optString("sim_phone",simValue);
        getSharedPreferences("settings_cache",MODE_PRIVATE).edit().putString("sms_"+ble.deviceAddress(),number).apply();
        page(getString(R.string.tracker_added));state(getString(R.string.settings_saved_on_the_device_tracker_linked_to_your));
        label(getString(R.string.tracker_will_upload_queued_data_when_a_mobile_network),16);
        if(!number.isEmpty())label(getString(R.string.tracker_sim_number)+number,16);
        send("STATUS",reply->{Map<String,String> v=Protocol.fields(reply);label("SIM: "+("1".equals(v.get("sim"))?getString(R.string.ready):getString(R.string.checking))+getString(R.string.network)+("1".equals(v.get("net"))?getString(R.string.registered):getString(R.string.checking))+" · GPS: "+("1".equals(v.get("fix"))?getString(R.string.coordinates_acquired):getString(R.string.waiting_for_satellites)),16);});
        button(getString(R.string.open_map),()->{setResult(RESULT_OK,new Intent().putExtra("device_id",id));finish();});
    }
    private void network(String path,JSONObject input,Consumer<JSONObject> done) {
        worker.execute(()->{try{JSONObject result=api.request("POST",path,session,input);runOnUiThread(()->{if(!closed)done.accept(result);});}
        catch(Exception e){runOnUiThread(()->{if(closed)return;String message=getString(R.string.no_server_response_check_your_internet_connection_and_retry);
            if(e instanceof BackendClient.Failure f){if(f.status==401)message=getString(R.string.session_expired_return_to_the_map_and_sign_in_detail);else if(f.code.equals("claim_unavailable"))message=getString(R.string.device_is_not_provisioned_for_this_service_or_belongs);else if(f.code.equals("challenge_expired"))message=getString(R.string.confirmation_time_expired_try_adding_again);else if(f.code.equals("invalid_device_proof"))message=getString(R.string.server_did_not_authenticate_the_tracker);}
            fail(message);});}});
    }
    private void rememberDraft() {
        if(!formVisible || completed || drafts==null || id.isEmpty())return;
        try {
            JSONObject draft=new JSONObject().put("name",name.getText()).put("sim",sim.getText()).put("apn",apn.getText()).put("user",user.getText()).put("pass",pass.getText()).put("roaming",roaming.isChecked());
            if(setup && owner!=null && pin!=null)draft.put("owner",owner.getText()).put("pin",pin.getText());
            drafts.save(BackendClient.BASE_URL+":"+userID+":"+id,draft.toString());
        }catch(Exception e){state(getString(R.string.could_not_save_the_draft_keep_the_form_open));}
    }
    private void restoreDraft() {
        try {
            String saved=drafts.load(BackendClient.BASE_URL+":"+userID+":"+id);if(saved==null)return;JSONObject d=new JSONObject(saved);
            name.setText(d.optString("name"));sim.setText(d.optString("sim"));apn.setText(d.optString("apn"));user.setText(d.optString("user"));pass.setText(d.optString("pass"));roaming.setChecked(d.optBoolean("roaming"));
            if(setup){owner.setText(d.optString("owner"));pin.setText(d.optString("pin"));}
            state(getString(R.string.your_draft_was_restored_check_settings_before_saving));
        }catch(Exception e){state(getString(R.string.draft_unavailable_showing_device_settings));}
    }
    @Override protected void onPause() {rememberDraft();super.onPause();}
    @Override protected void onDestroy() {closed=true;registrationHandler.removeCallbacksAndMessages(null);if(ble!=null)ble.close();if(key!=null)Arrays.fill(key,(byte)0);worker.shutdownNow();super.onDestroy();}
}
