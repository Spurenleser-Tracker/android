package pl.pasha.spurenleser;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class TimingProfilesTest {
    @Test
    public void readsTheSnapshotAndMatchesProfiles() throws Exception {
        long[] values = TimingProfiles.fromSnapshot("rev=5 ext_record=30 ext_moving_record=10 ext_send=600 bat_record=300 "
                + "bat_send_every=4 low_record=900 low_send_every=4 low_battery=50 apn=x");
        assertArrayEquals(new long[] {30, 10, 600, 300, 4, 900, 4, 50}, values);
        assertNull(TimingProfiles.fromSnapshot("ext_record=30"));
        JSONObject work = TimingProfiles.timing(new String[] {"30", "10", "600", "300", "4", "900", "4", "50"});
        assertTrue(TimingProfiles.same(values, work));
        assertFalse(TimingProfiles.same(values, work.put("low_battery", 40)));
        assertTrue(TimingProfiles.valid(0, "5"));
        assertFalse(TimingProfiles.valid(0, "4"));
        assertFalse(TimingProfiles.valid(7, "100"));
        assertFalse(TimingProfiles.valid(2, "1e3"));
    }
}
