package pl.pasha.spurenleser;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public final class Protocol {
    private Protocol() { }
    public static Map<String, String> fields(String line) {
        Map<String, String> result = new HashMap<>();
        for (String token : line.split(" ")) {
            int at = token.indexOf('=');
            if (at > 0) result.put(token.substring(0, at), token.substring(at + 1));
        }
        return result;
    }
    public static byte[] unhex(String value) {
        if (value.length() % 2 != 0 || !value.matches("[0-9a-fA-F]+")) throw new IllegalArgumentException("Invalid device response");
        byte[] bytes = new byte[value.length() / 2];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return bytes;
    }
    public static String hex(byte[] value) {
        StringBuilder text = new StringBuilder();
        for (byte b : value) text.append(String.format(Locale.ROOT, "%02x", b & 255));
        return text.toString();
    }
    public static byte[] derive(char[] pin, String salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(pin, unhex(salt), 10000, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }
    public static String mac(byte[] key, String direction, String nonce, long sequence, String body) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return hex(mac.doFinal((direction + "\n" + nonce + "\n" + sequence + "\n" + body).getBytes(StandardCharsets.US_ASCII)));
    }
    public static String request(byte[] key, String nonce, long sequence, String command) throws GeneralSecurityException {
        return "SEC " + sequence + " " + mac(key, "C", nonce, sequence, command) + " " + command;
    }
    public static String verify(byte[] key, String nonce, long sequence, String response) throws GeneralSecurityException {
        String[] parts = response.split(" ", 4);
        if (parts.length != 4 || !parts[0].equals("SEC") || !parts[1].equals(Long.toString(sequence)))
            throw new GeneralSecurityException("Response not authenticated: " + (response.startsWith("ERR ") ? response : "invalid format"));
        if (!MessageDigest.isEqual(unhex(parts[2]), unhex(mac(key, "R", nonce, sequence, parts[3]))))
            throw new GeneralSecurityException("Response signature does not match");
        return parts[3];
    }
    public static String changedSettings(String command, Map<String,String> saved) {
        String[] parts=command.split(" ");
        if(parts.length<3 || parts.length%2==0 || !parts[0].equals("SET")) throw new IllegalArgumentException("Invalid settings command");
        StringBuilder result=new StringBuilder("SET");
        for(int i=1;i<parts.length;i+=2) if(!parts[i+1].equals(saved.get(parts[i]))) result.append(' ').append(parts[i]).append(' ').append(parts[i+1]);
        return result.length()==3?"":result.toString();
    }
    public static void requireSingleSms(String command) {
        int units=0;
        for(char c:command.toCharArray()) {
            if(c<32 || c>126 || c=='`') throw new IllegalArgumentException("These characters cannot be sent in an SMS command");
            units+="^{}\\[~]|".indexOf(c)>=0?2:1;
        }
        if(units>160) throw new IllegalArgumentException("The changes do not fit in one SMS. Save fewer settings at a time.");
    }
    public static String phone(String value) {
        String number = value.replaceAll("[ ()-]", "");
        if (number.matches("[0-9]{9}")) number = "+48" + number;
        if (!number.matches("\\+[1-9][0-9]{6,14}")) throw new IllegalArgumentException("Enter a number with a country code, for example +48…");
        return number;
    }
}
