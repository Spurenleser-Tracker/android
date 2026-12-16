package pl.pasha.spurenleser;

import java.time.Instant;
import org.json.JSONObject;

final class PositionTrail {
    private JSONObject latest;
    private JSONObject from;

    JSONObject update(JSONObject event) {
        if (latest != null) {
            int order = Instant.parse(event.optString("recorded_at")).compareTo(Instant.parse(latest.optString("recorded_at")));
            int boot = event.optString("boot").compareTo(latest.optString("boot"));
            if (order < 0 || (order == 0 && (boot < 0 || (boot == 0 && event.optLong("seq") <= latest.optLong("seq"))))) return latest;
            JSONObject before = latest.optJSONObject("data"), after = event.optJSONObject("data");
            if (before != null && after != null && (before.optDouble("latitude") != after.optDouble("latitude")
                    || before.optDouble("longitude") != after.optDouble("longitude"))) from = before;
        }
        latest = event;
        return latest;
    }

    JSONObject from() { return from; }
}
