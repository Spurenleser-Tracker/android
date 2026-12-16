package pl.pasha.spurenleser;

import java.time.Instant;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class PositionTrailTest {
    private JSONObject point(int sequence, double latitude) throws Exception {
        return new JSONObject().put("boot", "boot").put("seq", sequence)
                .put("recorded_at", Instant.ofEpochSecond(sequence).toString())
                .put("data", new JSONObject().put("latitude", latitude).put("longitude", 20));
    }

    @Test public void keepsOnlyTheLastMovementAndRejectsStalePositions() throws Exception {
        PositionTrail trail = new PositionTrail();
        trail.update(point(1, 1));
        assertNull(trail.from());
        trail.update(point(2, 2));
        assertEquals(1, trail.from().getDouble("latitude"), 0);
        JSONObject latest = trail.update(point(3, 3));
        assertEquals(2, trail.from().getDouble("latitude"), 0);
        assertSame(latest, trail.update(point(3, 3)));
        assertSame(latest, trail.update(point(1, 1)));
        trail.update(point(4, 3));
        assertEquals(2, trail.from().getDouble("latitude"), 0);
    }
}
