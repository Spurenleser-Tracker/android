package pl.pasha.spurenleser;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;

public class SmsWizardTest {
    private static final String URL = "https://example.invalid";
    private static final String REPLY = "OK apn=internet server=https://old.example user=- pass_set=0";

    private void collect(View view, List<TextView> result) {
        if (view instanceof TextView text) result.add(text);
        if (view instanceof ViewGroup group) {
            for (int i=0;i<group.getChildCount();i++) collect(group.getChildAt(i),result);
        }
    }

    private List<TextView> views(Activity activity) {
        List<TextView> result = new ArrayList<>();
        collect(activity.findViewById(android.R.id.content),result);
        return result;
    }

    private TextView find(Activity activity, String text) {
        for (TextView view : views(activity)) if (text.contentEquals(view.getText())) return view;
        throw new AssertionError(text);
    }

    private EditText field(Activity activity, int index) {
        for (TextView view : views(activity)) if (view instanceof EditText edit && index-- == 0) return edit;
        throw new AssertionError("Missing input");
    }

    @Test public void setupAndResume() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String previous = BackendClient.BASE_URL;
        BackendClient.BASE_URL = URL;
        KeyStore sessions = new KeyStore(context,"spurenleser-account-v1","account_session");
        KeyStore drafts = new KeyStore(context,"spurenleser-sms-wizard-v1","sms_setup");
        String saved = sessions.load(URL);
        drafts.remove(URL + ":fixture:native");
        sessions.save(URL,new JSONObject().put("access_token","usr_fixture").put("user_id","fixture")
                .put("expires_at","2099-01-01T00:00:00Z").toString());
        try {
            try (ActivityScenario<AddDeviceActivity> entry = ActivityScenario.launch(AddDeviceActivity.class)) {
                entry.onActivity(a -> {
                    find(a,a.getString(R.string.find_via_bluetooth));
                    find(a,a.getString(R.string.wiz_via_sms));
                    find(a,a.getString(R.string.choose_tracker_model));
                });
            }
            Intent intent = new Intent(context,SmsSetupActivity.class).putExtra("native",true);
            try (ActivityScenario<SmsSetupActivity> scenario = ActivityScenario.launch(intent)) {
                scenario.onActivity(a -> {
                    field(a,1).setText("+15551234567");
                    find(a,a.getString(R.string.wiz_begin)).performClick();
                    find(a,"GET NETWORK");
                    find(a,a.getString(R.string.wiz_manual)).performClick();
                });
                scenario.recreate();
                if ("true".equals(InstrumentationRegistry.getArguments().getString("synthetic"))) {
                    AtomicReference<String> received = new AtomicReference<>("");
                    for (int i=0;i<100 && received.get().isEmpty();i++) {
                        Thread.sleep(200);
                        scenario.onActivity(a -> received.set(field(a,0).getText().toString()));
                    }
                    assertEquals(REPLY,received.get());
                } else {
                    scenario.onActivity(a -> field(a,0).setText(REPLY));
                }
                scenario.onActivity(a -> {
                    find(a,a.getString(R.string.wiz_next)).performClick();
                    find(a,"SET SERVER " + URL);
                });
            }
            if (!"true".equals(InstrumentationRegistry.getArguments().getString("synthetic"))) {
                externalSetup(context);
            }
        } finally {
            drafts.remove(URL + ":fixture:unit");
            BackendClient.BASE_URL = previous;
            drafts.remove(URL + ":fixture:native");
            if (saved == null) sessions.remove(URL);
            else sessions.save(URL,saved);
        }
    }

    private void externalSetup(Context context) throws Exception {
        org.json.JSONArray steps = new org.json.JSONArray();
        for (String kind : new String[]{"READ", "SERVER", "VERIFY"}) {
            steps.put(new JSONObject().put("kind",kind).put("command",
                    kind.equals("SERVER") ? "SERVER,1,gps.example,22001,0#" : "GPRSSET#"));
        }
        JSONObject device = new JSONObject().put("id","unit").put("model","GT06N").put("name","Test")
                .put("protocol","gt06").put("tcp_host","gps.example").put("tcp_port",22001).put("setup_steps",steps);
        Intent intent = new Intent(context,SmsSetupActivity.class).putExtra("device",device.toString());
        try (ActivityScenario<SmsSetupActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(a -> {
                field(a,0).setText("+15551234567");
                find(a,a.getString(R.string.wiz_begin)).performClick();
                find(a,"GPRSSET#");
                String old = "GPRS,ON;SERVER,1,old.example,22001,0;";
                enterReply(a,old);
                find(a,"SERVER,1,gps.example,22001,0#");
                enterReply(a,"OK");
                find(a,"GPRSSET#");
                enterReply(a,old);
                find(a,a.getString(R.string.wiz_server_mismatch));
            });
        }
    }

    private void enterReply(Activity activity,String reply) {
        find(activity,activity.getString(R.string.wiz_manual)).performClick();
        field(activity,0).setText(reply);
        find(activity,activity.getString(R.string.wiz_next)).performClick();
    }
}
