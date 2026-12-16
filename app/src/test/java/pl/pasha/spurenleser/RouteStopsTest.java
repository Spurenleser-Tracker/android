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
    public void resolvesGroupedVisitsAcrossPages() throws Exception {
        JSONArray visits = new JSONArray();
        for (String id : List.of("a", "b")) {
            visits.put(new JSONObject().put("event_id", id).put("from", JSONObject.NULL).put("to", "2026-12-10T12:00:00Z"));
        }
        JSONArray parking = new JSONArray().put(new JSONObject().put("latitude", 52).put("longitude", 21)
                .put("visits", visits).put("visit_count", 2).put("total_ms", JSONObject.NULL));
        RouteStops.Spot spot = RouteStops.resolve(parking, java.util.Map.of("a", 9, "b", 150), null).get(0);
        assertEquals(9, spot.first().index());
        assertEquals(150, spot.visits().get(1).index());
        assertEquals("", spot.first().from());
        assertEquals(0, RouteStops.resolve(parking, java.util.Map.of(), null).size());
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
