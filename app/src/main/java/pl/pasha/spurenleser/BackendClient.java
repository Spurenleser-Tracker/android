package pl.pasha.spurenleser;

import org.json.JSONObject;
import java.io.InputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class BackendClient {
    static final String DEFAULT_URL = "https://tracker.pmat.pp.ua";
    static String BASE_URL=DEFAULT_URL;
    private final String baseURL=BASE_URL;
    static String normalizeServer(String value) {
        String url=value.trim().replaceAll("/+$", "");
        try {
            java.net.URI parsed=new java.net.URI(url);
            if(!"https".equalsIgnoreCase(parsed.getScheme()) || parsed.getHost()==null || parsed.getUserInfo()!=null || parsed.getQuery()!=null || parsed.getFragment()!=null || !StandardCharsets.US_ASCII.newEncoder().canEncode(url) || url.length()>127)throw new IllegalArgumentException();
            return "https"+url.substring(url.indexOf(':'));
        }catch(Exception e){throw new IllegalArgumentException("Use an HTTPS server address without credentials, query parameters or #, up to 127 characters.");}
    }
    static final class Failure extends IOException {
        final int status;
        final String code;
        Failure(int status, String code) { super(code); this.status = status; this.code = code; }
    }
    JSONObject request(String method, String path, String token, JSONObject body) throws Exception {
        int maxBytes = path.contains("/history?") && path.endsWith("&parking=1") ? 8 * 1024 * 1024 : 256 * 1024;
        HttpURLConnection connection = (HttpURLConnection) new URL(baseURL + path).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("Accept", "application/json");
            if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (java.io.OutputStream stream = connection.getOutputStream()) { stream.write(bytes); }
            }
            int status = connection.getResponseCode();
            InputStream response = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String text = "";
            if (response != null) {
                try (InputStream stream = response; java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
                    byte[] chunk = new byte[4096]; int count;
                    while ((count = stream.read(chunk)) != -1) {
                        if (buffer.size() + count > maxBytes) throw new IOException("Response too large");
                        buffer.write(chunk, 0, count);
                    }
                    text = buffer.toString(StandardCharsets.UTF_8.name());
                }
            }
            JSONObject result;
            try { result = text.isEmpty() ? new JSONObject() : new JSONObject(text); }
            catch (org.json.JSONException error) {
                if (status >= 400) throw new Failure(status, "server_error");
                throw error;
            }
            if (status < 200 || status >= 300) throw new Failure(status, result.optString("error", "server_error"));
            return result;
        } finally { connection.disconnect(); }
    }
}
