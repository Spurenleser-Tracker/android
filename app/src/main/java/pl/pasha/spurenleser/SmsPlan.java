package pl.pasha.spurenleser;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

final class SmsPlan {
    enum Kind { OWNER, IDENTITY, READ, APN, SERVER, VERIFY, UPLOAD, CLOUD, CLAIM, RESTORE }

    record Step(Kind kind, String command) { }

    final List<Step> steps = new ArrayList<>();
    String oldHost = "";
    String oldTransport = "";
    int oldPort;
    String server = "";
    int port;
    String protocol = "";
    int index;

    static SmsPlan build(JSONArray config, String protocol, String server, int port, String owner,
                         String pin, String apn) {
        SmsPlan plan = new SmsPlan();
        plan.protocol = protocol;
        plan.server = server;
        plan.port = port;
        if (!owner.isEmpty() && (!owner.matches("\\+[1-9][0-9]{6,14}") || !pin.matches("[0-9]{6,8}"))) {
            throw new IllegalArgumentException();
        }
        if (!apn.isEmpty() && !apn.matches("[A-Za-z0-9._-]{1,63}")) throw new IllegalArgumentException();
        for (int i=0;i<config.length();i++) {
            JSONObject item = config.optJSONObject(i);
            Kind kind = Kind.valueOf(item.optString("kind"));
            if ((kind == Kind.OWNER && owner.isEmpty()) || (kind == Kind.APN && apn.isEmpty())) continue;
            String command = item.optString("command").replace("{owner}",owner).replace("{pin}",pin)
                    .replace("{server}",server).replace("{apn}",apn);
            plan.add(kind,command);
        }
        return plan;
    }

    void add(Kind kind, String command) {
        if (command.isEmpty() || command.length() > 160 || !command.matches("[ -~]+")) throw new IllegalArgumentException();
        steps.add(new Step(kind,command));
    }

    Step current() { return steps.get(index); }

    boolean accept(TrackerReplies.Result result, String body) {
        if (!result.success()) return false;
        Step step = current();
        if (step.kind() == Kind.READ) {
            if (protocol.isEmpty()) {
                oldHost = Protocol.fields(body.trim()).getOrDefault("server","");
            } else {
                if (!result.host().isEmpty()) oldHost = result.host();
                if (result.port() > 0) oldPort = result.port();
                if (!result.transport().isEmpty()) oldTransport = result.transport();
            }
        }
        return matchesTarget(result, body);
    }

    boolean matchesTarget(TrackerReplies.Result result, String body) {
        Step step = current();
        if (step.kind() != Kind.VERIFY) return true;
        if (protocol.isEmpty()) return server.equals(Protocol.fields(body.trim()).get("server"));
        return switch (step.command().trim()) {
            case "getparam 2004" -> server.equalsIgnoreCase(result.host());
            case "getparam 2005" -> port == result.port();
            case "getparam 2006" -> "TCP".equals(result.transport());
            default -> server.equalsIgnoreCase(result.host()) && port == result.port() && "TCP".equals(result.transport());
        };
    }

    String restore() {
        if (protocol.isEmpty()) {
            return oldHost.matches("https://[a-zA-Z0-9._:/-]{1,119}") && !oldHost.equals(server)
                    ? "SET SERVER " + oldHost : "";
        }
        if (!oldHost.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,62}") || oldPort <= 0 || oldPort > 65535
                || !("TCP".equals(oldTransport) || "UDP".equals(oldTransport))) return "";
        String mode = "TCP".equals(oldTransport) ? "0" : "1";
        boolean ip = oldHost.matches("[0-9]+(\\.[0-9]+){3}");
        return switch (protocol) {
            case "teltonika" -> "  setparam 2004:" + oldHost + ";2005:" + oldPort + ";2006:" + mode;
            case "gt06" -> "SERVER," + (ip ? "0" : "1") + "," + oldHost + "," + oldPort + "," + mode + "#";
            case "ruptela" -> ip ? " setconnection *old*,*old*,*old*," + oldTransport + "," + oldHost + "," + oldPort + ",*old*,*old*" : "";
            default -> "";
        };
    }

    JSONObject snapshot() throws org.json.JSONException {
        JSONArray commands = new JSONArray();
        for (Step step : steps) commands.put(new JSONArray().put(step.kind().name()).put(step.command()));
        return new JSONObject().put("steps",commands).put("index",index).put("protocol",protocol)
                .put("server",server).put("port",port).put("old_host",oldHost).put("old_port",oldPort).put("old_mode",oldTransport);
    }

    static SmsPlan read(JSONObject data) throws org.json.JSONException {
        SmsPlan plan = new SmsPlan();
        JSONArray commands = data.getJSONArray("steps");
        for (int i=0;i<commands.length();i++) {
            JSONArray pair = commands.getJSONArray(i);
            plan.add(Kind.valueOf(pair.getString(0)),pair.getString(1));
        }
        plan.index = data.getInt("index");
        plan.protocol = data.getString("protocol");
        plan.server = data.getString("server");
        plan.port = data.getInt("port");
        plan.oldHost = data.getString("old_host");
        plan.oldPort = data.getInt("old_port");
        plan.oldTransport = data.getString("old_mode");
        return plan;
    }
}
