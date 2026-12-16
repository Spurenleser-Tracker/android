package pl.pasha.spurenleser;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/** Timing profile fields, with the same ranges as the firmware and the backend. */
final class TimingProfiles {
    static final String[] FIELDS = {"ext_record", "ext_moving_record", "ext_send", "bat_record",
        "bat_send_every", "low_record", "low_send_every", "low_battery"};
    static final int[][] LIMITS = {{5, 3600}, {2, 600}, {30, 86400}, {60, 86400}, {1, 96}, {60, 86400}, {1, 96}, {1, 99}};
    private static final Pattern VALUE = Pattern.compile("([a-z0-9_]+)=(\\S+)");

    private TimingProfiles() { }

    /** Timing values from a settings snapshot, or null when the snapshot lacks any of them. */
    static long[] fromSnapshot(String snapshot) {
        java.util.Map<String, String> values = new java.util.HashMap<>();
        Matcher matcher = VALUE.matcher(snapshot);
        while (matcher.find()) values.put(matcher.group(1), matcher.group(2));
        long[] result = new long[FIELDS.length];
        for (int i = 0; i < FIELDS.length; i++) {
            String value = values.get(FIELDS[i]);
            if (value == null || !value.matches("\\d{1,9}")) return null;
            result[i] = Long.parseLong(value);
        }
        return result;
    }

    static boolean same(long[] values, JSONObject timing) {
        if (values == null || timing == null) return false;
        for (int i = 0; i < FIELDS.length; i++) if (timing.optLong(FIELDS[i], -1) != values[i]) return false;
        return true;
    }

    static boolean valid(int index, String text) {
        if (!text.matches("\\d{1,9}")) return false;
        long value = Long.parseLong(text);
        return value >= LIMITS[index][0] && value <= LIMITS[index][1];
    }

    static JSONObject timing(String[] values) throws JSONException {
        JSONObject timing = new JSONObject();
        for (int i = 0; i < FIELDS.length; i++) timing.put(FIELDS[i], Long.parseLong(values[i]));
        return timing;
    }
}
