package pl.pasha.spurenleser;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.widget.CheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.InputStream;
import java.util.List;
import java.util.Scanner;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

public final class SmsSetupActivity extends SecureActivity implements WizardSms.Listener {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final BackendClient api = new BackendClient();
    private LinearLayout body;
    private TextView status;
    private String token;
    private JSONObject model;
    private JSONObject device;
    private JSONArray models;
    private String sim = "";
    private boolean busy;
    private boolean closed;

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void page(String title) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Design.surface(this));
        root.setOnApplyWindowInsetsListener((view,insets) -> {
            view.setPadding(dp(16)+insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    dp(16)+insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0,dp(16),0,dp(24));
        scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        setContentView(root);
        label(title,24);
        status = label("",16);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    private TextView label(String value,int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextAppearance(size >= 24
                ? com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall
                : com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        view.setTextColor(Design.onSurface(this));
        view.setPadding(0,dp(8),0,dp(8));
        body.addView(view);
        return view;
    }

    private void button(String value,Runnable action) {
        Button button = new MaterialButton(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        body.addView(button,new LinearLayout.LayoutParams(-1,-2));
        button.setOnClickListener(view -> action.run());
    }

    private EditText field(int hint,String value,int type) {
        return field(body,hint,value,type);
    }

    private EditText field(LinearLayout container,int hint,String value,int type) {
        TextInputLayout input = new TextInputLayout(this);
        input.setHint(hint);
        input.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        TextInputEditText edit = new TextInputEditText(input.getContext());
        edit.setSingleLine(true);
        edit.setInputType(type);
        edit.setSaveEnabled(false);
        edit.setText(value);
        input.addView(edit,new LinearLayout.LayoutParams(-1,-2));
        container.addView(input,new LinearLayout.LayoutParams(-1,-2));
        return edit;
    }

    private void loadModels() {
        busy = true;
        worker.execute(() -> {
            try {
                JSONArray result = api.request("GET","/v1/devices/external/models",token,null).getJSONArray("models");
                runOnUiThread(() -> {
                    if (closed) return;
                    busy = false;
                    models = result;
                    chooseModel();
                });
            } catch (Exception error) { report(error); }
        });
    }

    private void chooseModel() {
        page(getString(R.string.external_tracker));
        label(getString(R.string.choose_tracker_model),16);
        for (int i=0;i<models.length();i++) {
            JSONObject item = models.optJSONObject(i);
            if (item == null) continue;
            String title = item.optString("brand") + " " + item.optString("model");
            if (!item.optBoolean("available")) title += " · " + getString(R.string.model_unavailable);
            button(title,() -> {
                if (!item.optBoolean("available")) {
                    page(item.optString("model"));
                    status.setText(R.string.model_unavailable);
                    manual(item.optString("manual_url"));
                    button(getString(R.string.external_back),this::chooseModel);
                    return;
                }
                model = item;
                form();
            });
        }
        button(getString(R.string.external_back),this::finish);
    }

    private final Handler timer = new Handler(Looper.getMainLooper());
    private WizardSms sms;
    private SmsPlan plan;
    private KeyStore drafts;
    private String draftKey;
    private boolean nativeDevice;
    private String title = "";
    private String apn = "";
    private String login = "";
    private String password = "";
    private String imei = "";
    private int subscription = -1;
    private String simLabel = "";
    private EditText response;
    private boolean waiting;
    private long deadline;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        sms = new WizardSms(this,this);
        try {
            if (!DashboardActivity.hasSession(this)) { finish(); return; }
            JSONObject session = new JSONObject(new KeyStore(this,"spurenleser-account-v1","account_session").load(BackendClient.BASE_URL));
            token = session.getString("access_token");
            nativeDevice = getIntent().getBooleanExtra("native",false);
            title = getString(R.string.my_tracker);
            String existing = getIntent().getStringExtra("device");
            if (existing != null) device = new JSONObject(existing);
            drafts = new KeyStore(this,"spurenleser-sms-wizard-v1","sms_setup");
            draftKey = BackendClient.BASE_URL + ":" + session.getString("user_id") + ":"
                    + (nativeDevice ? "native" : device == null ? "external" : device.getString("id"));
            String saved = drafts.load(draftKey);
            if (saved != null) {
                JSONObject draft = new JSONObject(saved);
                if (draft.optLong("until") > System.currentTimeMillis()) {
                    if (state != null) { resumeDraft(draft); return; }
                    page(getString(R.string.add_tracker));
                    label(draft.optString("title") + " · " + draft.optString("sim"),16);
                    button(getString(R.string.wiz_resume),() -> resumeDraft(draft));
                    button(getString(R.string.wiz_start_over),this::start);
                    return;
                }
            }
            start();
        } catch (Exception error) { finish(); }
    }

    private void start() {
        drafts.remove(draftKey);
        if (nativeDevice || device != null) {
            form();
        } else {
            page(getString(R.string.external_tracker));
            status.setText(R.string.external_loading);
            loadModels();
        }
    }

    private void saveDraft() {
        try {
            JSONObject data = new JSONObject().put("until", System.currentTimeMillis() + 86400000L)
                    .put("sim",sim).put("title",title).put("apn",apn).put("login",login).put("password",password)
                    .put("model",model).put("device",device).put("plan",plan.snapshot())
                    .put("subscription",subscription).put("simLabel",simLabel)
                    .put("waiting",waiting).put("deadline",deadline);
            drafts.save(draftKey,data.toString());
        } catch (Exception error) { status.setText(R.string.wiz_save_failed); }
    }

    private void resumeDraft(JSONObject data) {
        try {
            plan = SmsPlan.read(data.getJSONObject("plan"));
            model = data.optJSONObject("model");
            device = data.optJSONObject("device");
            title = data.optString("title");
            apn = data.optString("apn");
            login = data.optString("login");
            password = data.optString("password");
            sim = data.optString("sim");
            subscription = data.optInt("subscription",-1);
            simLabel = data.optString("simLabel");
            if (device != null) linked();
            if (data.optBoolean("waiting")) {
                deadline = data.optLong("deadline");
                waitPage(true);
            } else preview();
        } catch (Exception error) { start(); }
    }

    private void form() {
        stopWaiting();
        JSONObject info = device == null ? model : device;
        String protocol = nativeDevice ? "" : info.optString("protocol");
        page(nativeDevice ? "Spurenleser · SMS" : info.optString("model"));
        if (!nativeDevice) tips(info.optString("setup_hint"));
        if (device != null) {
            title = device.optString("name");
            label(title + " · " + device.optString("tcp_host") + ":" + device.optInt("tcp_port"),16);
            if (device.optInt("tcp_port") == 0) { status.setText(R.string.model_unavailable); return; }
            if (device.optJSONArray("setup_steps") == null || device.optJSONArray("setup_steps").length() == 0) {
                label(getString(R.string.external_configurator),16);
                manual(device.optString("manual_url"));
                finishPage();
                return;
            }
        }
        EditText name = device == null ? field(R.string.tracker_name,title,InputType.TYPE_CLASS_TEXT) : null;
        EditText phone = field(R.string.external_sim_number,sim,InputType.TYPE_CLASS_PHONE);
        CheckBox first = new CheckBox(this);
        if (nativeDevice) {
            first.setText(R.string.wiz_new_owner);
            body.addView(first);
            label(getString(R.string.wiz_owner_help),15);
        }
        LinearLayout credentials = new LinearLayout(this);
        credentials.setOrientation(LinearLayout.VERTICAL);
        credentials.setVisibility(View.GONE);
        body.addView(credentials);
        EditText owner = field(credentials,R.string.owner_phone_for_sms_commands,"",InputType.TYPE_CLASS_PHONE);
        EditText pin = field(credentials,R.string.sms_access_pin_6_8_digits,"",InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        first.setOnCheckedChangeListener((box,on) -> credentials.setVisibility(on ? View.VISIBLE : View.GONE));
        boolean teltonika = protocol.equals("teltonika");
        boolean ruptela = protocol.equals("ruptela");
        if (teltonika || ruptela) label(getString(R.string.wiz_credentials),16);
        EditText user = teltonika ? field(R.string.wiz_login,login,InputType.TYPE_CLASS_TEXT) : null;
        EditText pass = teltonika || ruptela ? field(R.string.wiz_password,password,InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD) : null;
        if (!ruptela) label(getString(R.string.external_apn_optional),14);
        EditText network = ruptela ? null : field(R.string.external_apn_label,apn,InputType.TYPE_CLASS_TEXT);
        EditText serial = !nativeDevice && device == null ? field(R.string.external_imei,imei,InputType.TYPE_CLASS_NUMBER) : null;
        if (serial != null) label(getString(R.string.external_imei_instructions),15);
        label(getString(R.string.wiz_pin_note),14);
        button(getString(R.string.wiz_begin),() -> {
            sim = phone.getText().toString().replaceAll("[ ()-]","");
            if (name != null) title = name.getText().toString().trim();
            if (serial != null) imei = serial.getText().toString().trim();
            if (title.isEmpty() || title.getBytes(StandardCharsets.UTF_8).length > 100 || (!imei.isEmpty() && !imei.matches("[0-9]{15}"))) {
                status.setText(R.string.invalid_external_device);
                return;
            }
            if (!sim.matches("\\+?[0-9]{5,15}") && !(sim.isEmpty() && !nativeDevice && !imei.isEmpty())) {
                status.setText(R.string.external_enter_sim);
                return;
            }
            apn = network == null ? "" : network.getText().toString().trim();
            login = user == null ? "" : user.getText().toString();
            password = pass == null ? "" : pass.getText().toString();
            if (!apn.matches("[A-Za-z0-9._-]{0,63}")) { status.setText(R.string.external_invalid_apn); return; }
            if (!login.matches("[!-~]{0,32}") || !password.matches("[!-~]{0,32}")) {
                status.setText(R.string.these_characters_cannot_be_sent_in_an_sms_command);
                return;
            }
            if (nativeDevice) {
                String sender = first.isChecked() ? owner.getText().toString().replaceAll("[ ()-]","") : "";
                if (first.isChecked() && sender.isEmpty()) { status.setText(R.string.wiz_invalid_owner); return; }
                try (InputStream input = getAssets().open("spurenleser-sms.json");
                     Scanner scanner = new Scanner(input,"UTF-8")) {
                    JSONArray config = new JSONObject(scanner.useDelimiter("\\A").next()).getJSONArray("steps");
                    plan = SmsPlan.build(config,"",BackendClient.BASE_URL,0,sender,pin.getText().toString(),apn);
                } catch (Exception error) { status.setText(R.string.wiz_invalid_owner); return; }
                preview();
            } else if (device != null) {
                configure();
            } else if (!imei.isEmpty() || model.optString("query_sms").isEmpty()) {
                confirmIdentity();
            } else {
                plan = new SmsPlan();
                plan.protocol = protocol;
                plan.add(SmsPlan.Kind.IDENTITY,model.optString("query_sms"));
                preview();
            }
        });
        if (!nativeDevice) manual(info.optString("manual_url"));
        button(getString(R.string.external_back),this::finish);
    }

    private void confirmIdentity() {
        stopWaiting();
        page(getString(R.string.wiz_identity));
        label(model.optString("model") + " · " + title,17);
        EditText identifier = field(R.string.external_imei,imei,InputType.TYPE_CLASS_NUMBER);
        button(getString(R.string.wiz_link),() -> {
            imei = identifier.getText().toString().trim();
            if (!imei.matches("[0-9]{15}")) { status.setText(R.string.invalid_external_device); return; }
            link("", "");
        });
        button(getString(R.string.wiz_edit),this::form);
    }

    private void link(String id,String claim) {
        if (busy) return;
        busy = true;
        status.setText(R.string.external_loading);
        worker.execute(() -> {
            try {
                JSONObject input = new JSONObject().put("name",title);
                if (nativeDevice) input.put("device_id",id).put("claim_code",claim);
                else input.put("model",model.getString("model")).put("imei",imei);
                JSONObject saved = api.request("POST",nativeDevice ? "/v1/devices/claim" : "/v1/devices/external",token,input);
                runOnUiThread(() -> {
                    if (closed) return;
                    busy = false;
                    device = saved;
                    linked();
                    if (nativeDevice) advance();
                    else if (sim.isEmpty()) form();
                    else configure();
                });
            } catch (Exception error) { report(error); }
        });
    }

    private void linked() {
        setResult(RESULT_OK,new Intent().putExtra("device_id",device.optString("id")));
    }

    private void configure() {
        JSONArray commands = device.optJSONArray("setup_steps");
        if (commands == null || commands.length() == 0) { form(); return; }
        try {
            plan = SmsPlan.build(commands,device.optString("protocol"),device.optString("tcp_host"),
                    device.optInt("tcp_port"),"","",apn);
        } catch (IllegalArgumentException error) { status.setText(R.string.external_request_failed); return; }
        preview();
    }

    private String outgoing() {
        String command = plan.current().command();
        if (command.startsWith("  ")) return login + " " + password + command.substring(1);
        if (command.startsWith(" ")) return password + command;
        return command;
    }

    private int heading() {
        return switch (plan.current().kind()) {
            case IDENTITY -> R.string.wiz_identity;
            case OWNER -> R.string.wiz_owner;
            case READ -> R.string.external_read;
            case SERVER -> R.string.external_apply;
            case APN -> R.string.external_apn_label;
            case VERIFY -> nativeDevice ? R.string.wiz_network : R.string.external_verify;
            case UPLOAD -> R.string.wiz_upload;
            case CLOUD -> R.string.wiz_cloud;
            case CLAIM -> R.string.wiz_claim;
            case RESTORE -> R.string.wiz_restore;
        };
    }

    private void preview() {
        stopWaiting();
        page(getString(R.string.wiz_step) + " " + (plan.index+1) + " / " + plan.steps.size());
        label(getString(heading()),18);
        label(title + " · " + sim,16);
        if (!plan.server.isEmpty()) label(plan.server + (plan.port == 0 ? "" : ":" + plan.port),15);
        label(outgoing(),17).setTextIsSelectable(true);
        if (WizardSms.supported(this)) {
            label(getString(R.string.wiz_permission),14);
            button(getString(R.string.wiz_send),this::send);
            button((simLabel.isEmpty() ? getString(R.string.wiz_default_sim) : simLabel) + " · "
                    + getString(R.string.wiz_change_sim),this::chooseSim);
        }
        button(getString(R.string.external_open_sms),this::compose);
        button(getString(R.string.wiz_manual),() -> waitPage(false));
        if (plan.current().kind() == SmsPlan.Kind.IDENTITY) button(getString(R.string.wiz_skip),this::confirmIdentity);
        if (plan.index == 0 && plan.current().kind() != SmsPlan.Kind.RESTORE) button(getString(R.string.wiz_edit),this::form);
        if (device != null) button(getString(R.string.open_map),this::complete);
        restoreOption();
        saveDraft();
    }

    private void restoreOption() {
        String backup = plan.restore();
        if (backup.isEmpty() || plan.current().kind() == SmsPlan.Kind.RESTORE) return;
        label(getString(R.string.wiz_backup) + " · " + plan.oldHost + (plan.oldPort == 0 ? "" : ":" + plan.oldPort),15);
        button(getString(R.string.wiz_restore),() -> {
            if (busy) return;
            SmsPlan restore = new SmsPlan();
            restore.add(SmsPlan.Kind.RESTORE,backup);
            plan = restore;
            preview();
        });
    }

    private void chooseSim() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE},12);
            return;
        }
        try {
            SubscriptionManager manager = getSystemService(SubscriptionManager.class);
            List<SubscriptionInfo> sims = manager == null ? null : manager.getActiveSubscriptionInfoList();
            if (sims == null || sims.isEmpty()) { status.setText(R.string.wiz_sim_unavailable); return; }
            String[] labels = new String[sims.size()+1];
            labels[0] = getString(R.string.wiz_default_sim);
            for (int i=0;i<sims.size();i++) {
                SubscriptionInfo info = sims.get(i);
                labels[i+1] = "SIM " + (info.getSimSlotIndex()+1) + " · " + info.getDisplayName();
            }
            showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(R.string.wiz_change_sim)
                    .setItems(labels,(dialog,index) -> {
                        subscription = index == 0 ? -1 : sims.get(index-1).getSubscriptionId();
                        simLabel = labels[index];
                        preview();
                    }));
        } catch (SecurityException error) { status.setText(R.string.wiz_sim_unavailable); }
    }

    private void send() {
        if (busy || waiting) return;
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.SEND_SMS,Manifest.permission.RECEIVE_SMS},11);
            return;
        }
        waitPage(false);
        sms.send(sim,outgoing(),subscription);
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (closed || plan == null || waiting) return;
        if (code == 12) {
            if (results.length == 1 && results[0] == PackageManager.PERMISSION_GRANTED) chooseSim();
            else status.setText(R.string.wiz_sim_unavailable);
        } else if (code == 11) {
            if (results.length == 2 && results[0] == PackageManager.PERMISSION_GRANTED
                    && results[1] == PackageManager.PERMISSION_GRANTED) send();
            else status.setText(R.string.wiz_denied);
        }
    }

    private void compose() {
        Intent intent = new Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",sim,null));
        intent.putExtra("sms_body",outgoing());
        waitPage(false);
        try { startActivity(intent); }
        catch (ActivityNotFoundException error) { status.setText(R.string.external_no_sms_app); }
    }

    private void waitPage(boolean resumed) {
        waiting = true;
        if (!resumed) deadline = System.currentTimeMillis() + 180000;
        page(getString(R.string.wiz_reply));
        status.setText(R.string.wiz_waiting);
        label(sim + " · " + getString(heading()),16);
        response = field(R.string.wiz_reply,"",InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        response.setSingleLine(false);
        response.setMinLines(3);
        response.setMaxLines(9);
        button(getString(plan.current().kind() == SmsPlan.Kind.CLAIM ? R.string.wiz_link : R.string.wiz_next),this::accept);
        button(getString(R.string.external_retry),() -> { if (!busy) preview(); });
        if (plan.current().kind() == SmsPlan.Kind.IDENTITY) button(getString(R.string.wiz_skip),this::confirmIdentity);
        restoreOption();
        listen();
        saveDraft();
    }

    private void listen() {
        long left = deadline - System.currentTimeMillis();
        if (left <= 0) { status.setText(R.string.wiz_timeout); return; }
        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED) {
            try { sms.listen(sim); }
            catch (SecurityException | IllegalArgumentException error) { status.setText(R.string.wiz_denied); }
        }
        timer.removeCallbacksAndMessages(null);
        timer.postDelayed(() -> {
            sms.close();
            if (!busy && response.length() == 0) status.setText(R.string.wiz_timeout);
        },left);
    }

    @Override public void sent(boolean success) {
        if (waiting && response.length() == 0) status.setText(success ? R.string.wiz_sent : R.string.wiz_failed);
    }

    @Override public void received(String body) {
        if (!waiting || busy) return;
        TrackerReplies.Result parsed = TrackerReplies.parse(plan.current().command(),body);
        if (!parsed.matched()) {
            status.setText(R.string.wiz_mismatch);
            listen();
            return;
        }
        if (response.length() != 0) return;
        response.setText(body);
        timer.removeCallbacksAndMessages(null);
        if (!parsed.success()) status.setText(rejection(body));
        else status.setText(plan.matchesTarget(parsed,body) ? R.string.wiz_verified : R.string.wiz_server_mismatch);
    }

    private int rejection(String body) {
        return body.contains("registered=0") || body.contains("REGISTRATION_PENDING")
                ? R.string.wiz_waiting_cloud : R.string.wiz_rejected;
    }

    private void accept() {
        if (busy || !waiting) return;
        String body = response.getText().toString();
        TrackerReplies.Result result = TrackerReplies.parse(plan.current().command(),body);
        if (!result.matched()) { status.setText(R.string.wiz_mismatch); return; }
        if (!result.success()) { status.setText(rejection(body)); return; }
        if (!plan.accept(result,body)) { status.setText(R.string.wiz_server_mismatch); return; }
        switch (plan.current().kind()) {
            case IDENTITY -> { imei = result.imei(); confirmIdentity(); }
            case CLAIM -> link(result.deviceId(),result.claim());
            case RESTORE -> {
                stopWaiting();
                drafts.remove(draftKey);
                page(getString(R.string.wiz_restored));
                button(getString(R.string.back_to_map),this::finish);
            }
            default -> advance();
        }
    }

    private void stopWaiting() {
        waiting = false;
        timer.removeCallbacksAndMessages(null);
        sms.close();
        response = null;
    }

    private void advance() {
        stopWaiting();
        if (plan.current().kind() == SmsPlan.Kind.OWNER) {
            plan.steps.set(plan.index,new SmsPlan.Step(SmsPlan.Kind.OWNER,"SET OWNER [redacted]"));
        }
        if (plan.index+1 < plan.steps.size()) {
            plan.index++;
            preview();
        } else {
            page(getString(R.string.wiz_registered));
            restoreOption();
            finishPage();
        }
    }

    private void complete() {
        drafts.remove(draftKey);
        finish();
    }

    private void finishPage() {
        drafts.remove(draftKey);
        label(getString(R.string.external_first_data),16);
        TextView verification = label("",16);
        button(getString(R.string.external_check),() -> checkPosition(verification));
        button(getString(R.string.open_map),this::complete);
        checkPosition(verification);
    }

    private void checkPosition(TextView verification) {
        if (busy) return;
        busy = true;
        verification.setText(R.string.external_loading);
        String id = device.optString("id");
        worker.execute(() -> {
            String result;
            try {
                JSONObject fix = api.request("GET","/v1/devices/" + id + "/position",token,null);
                result = getString(R.string.external_received) + " " + fix.optString("received_at");
            } catch (Exception error) {
                result = getString(error instanceof BackendClient.Failure f && "position_not_found".equals(f.code)
                        ? R.string.external_waiting : R.string.external_request_failed);
            }
            String text = result;
            runOnUiThread(() -> {
                if (closed) return;
                busy = false;
                verification.setText(text);
            });
        });
    }

    private void tips(String hint) {
        int message = switch (hint) {
            case "wake_window" -> R.string.external_tat_awake;
            case "2g" -> R.string.external_fmb_2g;
            case "authorized_utc" -> R.string.external_authorized_utc;
            case "device_center" -> R.string.external_eco_center;
            default -> 0;
        };
        if (message != 0) label(getString(message),16);
    }

    private void manual(String address) {
        if (!address.startsWith("https://")) return;
        button(getString(R.string.external_manual),() -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address))); }
            catch (ActivityNotFoundException error) { status.setText(R.string.external_no_browser); }
        });
    }

    private void report(Exception error) {
        runOnUiThread(() -> {
            if (closed) return;
            busy = false;
            int message = R.string.external_request_failed;
            if (error instanceof BackendClient.Failure failure) {
                message = switch (failure.code) {
                    case "invalid_external_device" -> R.string.invalid_external_device;
                    case "claim_unavailable" -> R.string.device_is_not_provisioned_for_this_service_or_belongs;
                    case "protocol_unavailable", "external_unavailable" -> R.string.model_unavailable;
                    default -> R.string.external_request_failed;
                };
            }
            status.setText(message);
            if (models == null && !nativeDevice && model == null && device == null) button(getString(R.string.external_retry),this::loadModels);
        });
    }

    @Override protected void onDestroy() {
        closed = true;
        stopWaiting();
        worker.shutdownNow();
        super.onDestroy();
    }
}
