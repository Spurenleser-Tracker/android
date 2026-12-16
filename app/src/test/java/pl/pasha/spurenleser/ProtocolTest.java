package pl.pasha.spurenleser;

import org.junit.Test;
import static org.junit.Assert.*;
import java.security.GeneralSecurityException;

public class ProtocolTest {
    @Test public void normalizesPolishPhoneWithoutSuffixMatching() {
        assertEquals("+48123456789", Protocol.phone("123 456 789"));
        assertEquals("+491234567890", Protocol.phone("+49 (123) 456-7890"));
    }
    @Test(expected = IllegalArgumentException.class) public void rejectsAlphanumericSender() { Protocol.phone("Virgin"); }
    @Test public void authenticatedResponseIsBoundToNonceDirectionAndCounter() throws Exception {
        byte[] key = Protocol.unhex("00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff");
        String nonce = "11223344556677889900aabbccddeeff00";
        String reply = "SEC 1 " + Protocol.mac(key, "R", nonce, 1, "OK rev=2") + " OK rev=2";
        assertEquals("OK rev=2", Protocol.verify(key, nonce, 1, reply));
        try { Protocol.verify(key, nonce, 2, reply); fail(); } catch (GeneralSecurityException expected) { }
        try { Protocol.verify(key, "00000000000000000000000000000000", 1, reply); fail(); } catch (GeneralSecurityException expected) { }
        try { Protocol.verify(key, nonce, 1, reply.replace("rev=2", "rev=3")); fail(); } catch (GeneralSecurityException expected) { }
        assertFalse(Protocol.mac(key, "C", nonce, 1, "OK rev=2").equals(Protocol.mac(key, "R", nonce, 1, "OK rev=2")));
    }
    @Test public void operatorProfilesRejectSmsSeparatorsAndAllowEmptyCredentials() {
        assertTrue(ProviderCatalog.valid(new ProviderCatalog.Profile("test","PL","Test","internet","","","https://example.com","")));
        assertFalse(ProviderCatalog.valid(new ProviderCatalog.Profile("test","PL","Test","internet SET ROAMING ON","","","","")));
        assertFalse(ProviderCatalog.valid(new ProviderCatalog.Profile("test","PL","Test","internet","user\nSET","","","")));
        assertEquals("", ProviderCatalog.MANUAL.apn());
    }
    @Test public void settingsSmsIncludesOnlyChangesAndKeepsExplicitClears() {
        java.util.Map<String,String> saved=java.util.Map.of("RECORD_INTERVAL","10","SEND_INTERVAL","60","PHONE2","+48123456789");
        assertEquals("SET SEND_INTERVAL 120",Protocol.changedSettings("SET RECORD_INTERVAL 10 SEND_INTERVAL 120",saved));
        assertEquals("",Protocol.changedSettings("SET RECORD_INTERVAL 10 SEND_INTERVAL 60",saved));
        assertEquals("SET PHONE2 -",Protocol.changedSettings("SET PHONE2 -",saved));
        assertEquals("SET PIN 123456",Protocol.changedSettings("SET PIN 123456",saved));
    }
    @Test public void settingsSmsMustFitSingleGsmMessage() {
        Protocol.requireSingleSms("A".repeat(160));
        Protocol.requireSingleSms("^".repeat(80));
        for(String invalid:new String[]{"A".repeat(161),"^".repeat(81),"SET APN тест","SET APN a`b"}) {
            try {Protocol.requireSingleSms(invalid);fail();} catch(IllegalArgumentException expected) { }
        }
    }
}
