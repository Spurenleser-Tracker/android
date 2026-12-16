package pl.pasha.spurenleser;

import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TrackerReplies {
    public record Result(boolean matched, boolean success, String imei, String deviceId, String claim,
                         String host, int port, String transport) { }

    private static final Result NONE = result(false, false);
    private static final Result FAILED = result(true, false);
    private static final Result OK = result(true, true);
    private static final Pattern IMEI = Pattern.compile("(?i)\\bIMEI\\s*[:=]\\s*([0-9]{15})(?![0-9])");
    private static final Pattern CLAIM = Pattern.compile("(?i)^OK\\s+id=([0-9a-f]{12})\\s+claim=(claim_[0-9a-f]{32})$");
    private static final Pattern PARAM = Pattern.compile("(?i)Param\\s+ID\\s*:\\s*([0-9]+)\\s+Value\\s*:\\s*([^;\\r\\n]*)");
    private static final Pattern NEW_PARAM = Pattern.compile("(?i)([0-9]+):([^;\\r\\n]*)");
    private static final Pattern GT_SERVER = Pattern.compile("(?i)\\bServer\\s*[:,]\\s*[01]\\s*,\\s*([^,;\\s]+)\\s*,\\s*([0-9]{1,5})\\s*,\\s*([01])(?:[;\\s]|$)");
    private static final Pattern RU_SERVER = Pattern.compile("(?i)\\bIP1\\s*:\\s*([^\\s;,]+).*?\\bPort1\\s*:\\s*([0-9]{1,5})\\b.*?\\bTCP/UDP\\s*:\\s*([01])\\b", Pattern.DOTALL);

    private TrackerReplies() { }

    public static Result parse(String command, String reply) {
        if (command == null || reply == null || command.length() > 512 || reply.length() > 8192) return NONE;
        String cmd = command.trim().replaceAll("\\s+", " ");
        String upper = cmd.toUpperCase(Locale.ROOT);
        String text = reply.trim();
        if (text.isEmpty()) return NONE;

        boolean set = upper.startsWith("SET ");
        boolean auth = upper.startsWith("AUTH ");
        boolean cloud = upper.equals("GET CLOUD");
        boolean claim = upper.equals("GET CLAIM");
        boolean network = upper.equals("GET NETWORK");
        boolean upload = upper.equals("UPLOAD NOW");
        if (set || auth || cloud || claim || network || upload) {
            if (text.startsWith("ERR ") || text.equals("AUTH required: AUTH <PIN>")) return FAILED;
            if (set) {
                if (text.endsWith(". Ничего не изменено.")) return FAILED;
                Matcher saved = Pattern.compile("^Настройки сохранены\\. Параметров: ([0-9]+)\\.$").matcher(text);
                if (saved.matches()) {
                    int expected = (cmd.split(" ").length - 1) / 2;
                    return result(true, saved.group(1).equals(Integer.toString(expected)));
                }
                return text.matches("OK SAVED rev=[0-9]+") ? OK : NONE;
            }
            if (auth) return text.equals("OK AUTH 1800s; resend command") ? OK : NONE;
            if (upload) return text.equals("OK UPLOAD_QUEUED") ? OK : NONE;
            if (claim) {
                Matcher match = CLAIM.matcher(text);
                return match.matches() ? new Result(true, true, "", match.group(1), match.group(2), "", 0, "") : NONE;
            }
            if (cloud && text.matches("OK upload=1 status=-?[0-9]+ registered=[01] claimed=[01]")) {
                return result(true, text.contains("registered=1"));
            }
            if (network && text.matches("(?s)OK apn=\\S+ server=\\S+ user=\\S+ pass_set=[01]")) {
                String server = field(text, "server");
                try {
                    URI uri = URI.create(server);
                    if (uri.getHost() != null) {
                        return endpoint(uri.getHost(), uri.getPort() < 0 ? 443 : uri.getPort(), "TCP");
                    }
                } catch (IllegalArgumentException ignored) { }
                return OK;
            }
            return NONE;
        }

        if (upper.equals("GETVER") || upper.equals("PARAM#") || upper.equals("IMEI")) {
            Matcher id = IMEI.matcher(text);
            String imei = id.find() ? id.group(1) : "";
            if (upper.equals("IMEI") && text.matches("[0-9]{15}")) imei = text;
            if (upper.equals("GETVER") && text.matches("(?is).*\\bVer\\s*:.*")
                    || upper.equals("PARAM#") && !imei.isEmpty()
                    || upper.equals("IMEI") && !imei.isEmpty()) {
                return new Result(true, true, imei, "", "", "", 0, "");
            }
            return NONE;
        }
        if (upper.equals("GPRSSET#")) {
            Matcher server = GT_SERVER.matcher(text);
            if (text.toUpperCase(Locale.ROOT).matches("(?s).*\\bGPRS\\s*[:,].*") && server.find()) {
                return endpoint(server.group(1), port(server.group(2)), mode(server.group(3)));
            }
            return NONE;
        }
        if (upper.equals("GETAPN")) {
            Matcher server = RU_SERVER.matcher(text);
            if (text.toUpperCase(Locale.ROOT).contains("APN:") && server.find()) {
                return endpoint(server.group(1), port(server.group(2)), mode(server.group(3)));
            }
            return NONE;
        }
        if (upper.startsWith("GETPARAM ") || upper.startsWith("SETPARAM ")) {
            boolean writing = upper.startsWith("SETPARAM ");
            if (text.startsWith("WARNING:") || text.startsWith("Error while configuring parameters")) return FAILED;
            Map<String, String> values = new HashMap<>();
            Matcher params = PARAM.matcher(text);
            while (params.find()) values.put(params.group(1), params.group(2).trim());
            if (!writing && !values.isEmpty()) {
                Matcher tail = Pattern.compile(";\\s*([0-9]+)\\s*:\\s*([^;\\r\\n]*)").matcher(text);
                while (tail.find()) values.put(tail.group(1), tail.group(2).trim());
            }
            if (writing && text.regionMatches(true, 0, "New value ", 0, 10)) {
                Matcher changed = NEW_PARAM.matcher(text.substring(10));
                while (changed.find()) values.put(changed.group(1), changed.group(2).trim());
            }
            String[] requested = cmd.substring(cmd.indexOf(' ') + 1).split(";");
            for (String item : requested) {
                String[] pair = item.split(":", 2);
                if (!values.containsKey(pair[0]) || writing && (pair.length != 2 || !pair[1].equals(values.get(pair[0])))) return NONE;
            }
            if (!writing && (values.containsKey("2004") || values.containsKey("2005") || values.containsKey("2006"))) {
                String transport = "0".equals(values.get("2006")) ? "TCP" : "1".equals(values.get("2006")) ? "UDP" : "";
                return new Result(true, true, "", "", "", values.getOrDefault("2004", ""),
                        port(values.getOrDefault("2005", "")), transport);
            }
            return OK;
        }
        if (upper.startsWith("SERVER,") && upper.endsWith("#") || upper.startsWith("APN,") && upper.endsWith("#")) {
            if (text.equalsIgnoreCase("OK") || text.equalsIgnoreCase("success")) return OK;
            if (text.equalsIgnoreCase("ERROR") || text.equalsIgnoreCase("FAIL")) return FAILED;
        }
        if (upper.startsWith("SETCONNECTION ")) {
            if (text.equalsIgnoreCase("set connection data ok")) return OK;
            if (text.equalsIgnoreCase("set connection data incorrect")) return FAILED;
        }
        return NONE;
    }

    private static String field(String text, String key) {
        Matcher match = Pattern.compile("(?:^|\\s)" + key + "=([^\\s]+)").matcher(text);
        return match.find() ? match.group(1) : "";
    }

    private static int port(String value) {
        try {
            int port = Integer.parseInt(value);
            return port > 0 && port <= 65535 ? port : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String mode(String value) {
        return "0".equals(value) ? "TCP" : "1".equals(value) ? "UDP" : "";
    }

    private static Result endpoint(String host, int port, String transport) {
        if (host.isEmpty() || port == 0) return FAILED;
        return new Result(true, true, "", "", "", host, port, transport);
    }

    private static Result result(boolean matched, boolean success) {
        return new Result(matched, success, "", "", "", "", 0, "");
    }
}
