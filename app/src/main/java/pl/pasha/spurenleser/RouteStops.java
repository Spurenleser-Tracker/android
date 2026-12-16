package pl.pasha.spurenleser;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Stops in a history page: the server marks the latest point of a stop with the id of its first point. */
final class RouteStops {
    static final Duration MIN = Duration.ofMinutes(3);

    record Stop(double latitude, double longitude, String from, String to, int index) {
        Duration duration() { return from.isEmpty() ? null : Duration.between(Instant.parse(from), Instant.parse(to)); }
    }

    private RouteStops() { }

    static List<Stop> find(JSONArray events) {
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < events.length(); i++) index.put(events.optJSONObject(i).optString("event_id"), i);
        List<Stop> result = new ArrayList<>();
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.optJSONObject(i), stop = event.optJSONObject("stop");
            if (stop == null) continue;
            JSONObject next = events.optJSONObject(i + 1);
            JSONObject nextStop = next == null ? null : next.optJSONObject("stop");
            if (nextStop != null && nextStop.optString("first").equals(stop.optString("first"))) continue;
            Integer start = index.get(stop.optString("first"));
            String from = start == null ? "" : events.optJSONObject(start).optString("recorded_at");
            Stop item = new Stop(stop.optDouble("latitude"), stop.optDouble("longitude"), from, event.optString("recorded_at"), i);
            if (item.duration() != null && item.duration().compareTo(MIN) < 0) continue;
            result.add(item);
        }
        return result;
    }

    static String duration(Duration value, String hours, String minutes) {
        long total = Math.round(value.getSeconds() / 60.0);
        return total >= 60 ? total / 60 + " " + hours + " " + total % 60 + " " + minutes : total + " " + minutes;
    }
}
