package pl.pasha.spurenleser;

import org.junit.Test;
import static org.junit.Assert.*;

public class TrackerRepliesTest {
    @Test public void nativeSetupAndAuthentication() {
        assertTrue(TrackerReplies.parse("SET OWNER +48123456789 PIN 123456", "Настройки сохранены. Параметров: 2.").success());
        assertFalse(TrackerReplies.parse("SET OWNER +48123456789 PIN 123456", "Настройки сохранены. Параметров: 1.").success());
        TrackerReplies.Result error = TrackerReplies.parse("SET APN internet", "APN: неверное значение. Ничего не изменено.");
        assertTrue(error.matched());
        assertFalse(error.success());
        assertTrue(TrackerReplies.parse("AUTH 123456", "OK AUTH 1800s; resend command").success());
        assertFalse(TrackerReplies.parse("AUTH 123456", "Настройки сохранены. Параметров: 1.").matched());
        assertTrue(TrackerReplies.parse("UPLOAD NOW", "OK UPLOAD_QUEUED").success());
        assertFalse(TrackerReplies.parse("UPLOAD NOW", "OK AUTH 1800s; resend command").matched());
    }

    @Test public void nativeNetworkCloudAndClaim() {
        TrackerReplies.Result network = TrackerReplies.parse("GET NETWORK",
                "OK apn=internet server=https://tracker.example user=- pass_set=0");
        assertTrue(network.success());
        assertEquals("tracker.example", network.host());
        assertEquals(443, network.port());
        assertEquals("TCP", network.transport());
        assertFalse(TrackerReplies.parse("GET NETWORK", "OK upload=1 status=200 registered=1 claimed=0").matched());
        assertFalse(TrackerReplies.parse("GET CLOUD", "OK upload=1 status=0 registered=0 claimed=0").success());
        assertTrue(TrackerReplies.parse("GET CLOUD", "OK upload=1 status=200 registered=1 claimed=0").success());
        String code = "claim_0123456789abcdef0123456789abcdef";
        TrackerReplies.Result claim = TrackerReplies.parse("GET CLAIM", "OK id=001122aabbcc claim=" + code);
        assertEquals("001122aabbcc", claim.deviceId());
        assertEquals(code, claim.claim());
        TrackerReplies.Result pending = TrackerReplies.parse("GET CLAIM",
                "ERR REGISTRATION_PENDING id=001122aabbcc; retry GET CLAIM after GET CLOUD registered=1");
        assertTrue(pending.matched());
        assertFalse(pending.success());
        assertEquals("", pending.claim());
        assertFalse(TrackerReplies.parse("GET CLAIM", "ERR ALREADY_CLAIMED id=001122aabbcc").success());
        assertFalse(TrackerReplies.parse("GET CLAIM", "OK id=001122aabbcc claim=invalid").matched());
    }

    @Test public void teltonikaParametersMustMatchRequestedIdsAndValues() {
        assertTrue(TrackerReplies.parse("  getver", "Ver:03.27.07 IMEI:123456789012345").success());
        assertEquals("123456789012345", TrackerReplies.parse("getver", "Ver:1 IMEI:123456789012345").imei());
        String reply = "Param ID:2004 Value:tracker.example\nParam ID:2005 Value:5027\nParam ID:2006 Value:0";
        TrackerReplies.Result result = TrackerReplies.parse("getparam 2004;2005;2006", reply);
        assertEquals(result, TrackerReplies.parse("getparam 2004;2005;2006",
                "Param ID:2004 Value:tracker.example;2005:5027;2006:0"));
        assertTrue(result.success());
        assertEquals("tracker.example", result.host());
        assertEquals(5027, result.port());
        assertEquals("TCP", result.transport());
        assertTrue(TrackerReplies.parse("getparam 2005", "Param ID:2005 Value:5027").success());
        assertEquals(5027, TrackerReplies.parse("getparam 2005", "Param ID:2005 Value:5027").port());
        assertEquals("tracker.example", TrackerReplies.parse("getparam 2004", "Param ID:2004 Value:tracker.example").host());
        assertEquals("TCP", TrackerReplies.parse("getparam 2006", "Param ID:2006 Value:0").transport());
        assertFalse(TrackerReplies.parse("getparam 2005", "Param ID:2004 Value:tracker.example").matched());
        assertTrue(TrackerReplies.parse("setparam 2004:tracker.example;2005:5027;2006:0",
                "New value 2004:tracker.example;2005:5027;2006:0").success());
        assertFalse(TrackerReplies.parse("setparam 2005:5027", "New value 2005:5026").matched());
        assertFalse(TrackerReplies.parse("setparam 2005:5027", "WARNING: Not supported Param ID or Value detected").success());
    }

    @Test public void gtAndRuptelaReplies() {
        assertEquals("868120103643505", TrackerReplies.parse("PARAM#", "IMEI:868120103643505;TIMER:20,20;").imei());
        TrackerReplies.Result gt = TrackerReplies.parse("GPRSSET#",
                "GPRS:ON; APN:internet,,; Server:1,tracker.example,5023,0;");
        assertEquals("tracker.example", gt.host());
        assertEquals(5023, gt.port());
        assertEquals("TCP", gt.transport());
        TrackerReplies.Result comma = TrackerReplies.parse("GPRSSET#",
                "GPRS,ON; APN,Internet; SERVER,1,tracker.example,5023,0;");
        assertEquals("tracker.example", comma.host());
        assertEquals(5023, comma.port());
        assertEquals("TCP", comma.transport());
        assertTrue(TrackerReplies.parse("SERVER,1,tracker.example,5023,0#", "OK").success());
        assertFalse(TrackerReplies.parse("PARAM#", "OK").matched());
        assertTrue(TrackerReplies.parse("APN,internet#", "OK").success());
        assertEquals("123456789012345", TrackerReplies.parse("imei", "IMEI: 123456789012345").imei());
        TrackerReplies.Result ru = TrackerReplies.parse("getapn",
                "APN: internet User: PSW: IP1: 203.0.113.10 Port1: 7001 IP2: 198.51.100.20 Port2: 21043 TCP/UDP: 1");
        assertEquals("203.0.113.10", ru.host());
        assertEquals(7001, ru.port());
        assertEquals("UDP", ru.transport());
        assertTrue(TrackerReplies.parse("setconnection *old*,*old*,*old*,TCP,203.0.113.10,7001,*old*,*old*",
                "set connection data ok").success());
        assertEquals("123456789012345", TrackerReplies.parse(" imei", "123456789012345").imei());
        assertFalse(TrackerReplies.parse("getapn", "IMEI: 123456789012345").matched());
    }
}
