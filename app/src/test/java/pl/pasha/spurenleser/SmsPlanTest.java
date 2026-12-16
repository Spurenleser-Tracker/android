package pl.pasha.spurenleser;

import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class SmsPlanTest {
    private SmsPlan nativePlan(String owner, String pin, String apn) throws Exception {
        String json = new String(Files.readAllBytes(Path.of("src/main/assets/spurenleser-sms.json")), java.nio.charset.StandardCharsets.UTF_8);
        return SmsPlan.build(new JSONObject(json).getJSONArray("steps"), "", "https://new.example", 0, owner, pin, apn);
    }

    private boolean reply(SmsPlan plan, String body) {
        return plan.accept(TrackerReplies.parse(plan.current().command(), body), body);
    }

    @Test public void optionalStepsAndCredentials() throws Exception {
        SmsPlan plan = nativePlan("+48123456789", "123456", "internet");
        assertEquals("SET OWNER +48123456789 PIN 123456", plan.current().command());
        assertEquals("SET APN internet", plan.steps.get(2).command());
        assertThrows(IllegalArgumentException.class, () -> nativePlan("+48123456789", "1234", ""));
        assertThrows(IllegalArgumentException.class, () -> nativePlan("", "", "apn\nSET SERVER x"));
    }

    @Test public void resumeAndCheckDestination() throws Exception {
        SmsPlan plan = nativePlan("", "", "");
        String reply = "OK apn=internet server=https://old.example user=- pass_set=0";
        assertTrue(reply(plan, reply));
        plan.index++;
        plan = SmsPlan.read(new JSONObject(plan.snapshot().toString()));
        assertEquals("SET SERVER https://new.example", plan.current().command());
        assertEquals("SET SERVER https://old.example", plan.restore());
        plan.index++;
        assertFalse(reply(plan, reply));
        assertTrue(reply(plan, reply.replace("old.example", "new.example")));
    }

    @Test public void verifyTcpAndPreserveOldTransport() throws Exception {
        JSONArray steps = new JSONArray();
        for (String kind : new String[]{"READ", "VERIFY"}) {
            steps.put(new JSONObject().put("kind",kind).put("command","  getparam 2004;2005;2006"));
        }
        SmsPlan plan = SmsPlan.build(steps, "teltonika", "tracker.example", 5027, "", "", "");
        String body = "Param ID:2004 Value:tracker.example;2005:5027;2006:1";
        assertTrue(reply(plan, body));
        plan.index++;
        assertEquals("  setparam 2004:tracker.example;2005:5027;2006:1", plan.restore());
        assertFalse(reply(plan, body));
        assertTrue(reply(plan, body.replace("2006:1", "2006:0")));
    }
}
