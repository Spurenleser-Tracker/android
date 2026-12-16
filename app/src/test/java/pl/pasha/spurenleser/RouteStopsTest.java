package pl.pasha.spurenleser;

import static org.junit.Assert.assertEquals;

import java.time.Duration;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class RouteStopsTest {
    private static JSONObject point(String id, String at, String first) throws Exception {
        JSONObject event = new JSONObject().put("event_id", id).put("recorded_at", at);
        if (first != null) event.put("stop", new JSONObject().put("first", first).put("latitude", 52.31).put("longitude", 21.09));
        return event;
    }

    @Test
    public void pairsTheLatestPointOfAStopWithItsFirstAndSkipsShortStops() throws Exception {
        JSONArray events = new JSONArray().put(point("a", "2026-12-10T10:00:00Z", null))
                .put(point("b", "2026-12-10T11:26:00Z", "a")).put(point("c", "2026-12-10T11:30:00Z", null))
                .put(point("d", "2026-12-10T11:32:00Z", "c")).put(point("e", "2026-12-10T12:00:00Z", "outside"));
        List<RouteStops.Stop> stops = RouteStops.find(events);
        assertEquals(List.of(new RouteStops.Stop(52.31, 21.09, "2026-12-10T10:00:00Z", "2026-12-10T11:26:00Z", 1),
                new RouteStops.Stop(52.31, 21.09, "", "2026-12-10T12:00:00Z", 4)), stops);
        assertEquals("1 h 26 min", RouteStops.duration(Duration.ofMinutes(86), "h", "min"));
        assertEquals("4 min", RouteStops.duration(Duration.ofMinutes(4), "h", "min"));
    }
}
