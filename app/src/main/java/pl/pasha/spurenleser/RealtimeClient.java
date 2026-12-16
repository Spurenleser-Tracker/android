package pl.pasha.spurenleser;

import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import org.json.JSONObject;

final class RealtimeClient {
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable changed, expired;
    private final String url, token;
    private WebSocket socket;
    private boolean stopped;
    private long delay = 1000;
    private final Runnable reconnect = this::connect;
    private final Runnable timeout = () -> {
        if (socket != null) {
            WebSocket current = socket;
            current.cancel();
            disconnected(current, 0);
        }
    };

    RealtimeClient(String baseUrl, String token, Runnable changed, Runnable expired) {
        this.url = baseUrl + "/v1/live";
        this.token = token;
        this.changed = changed;
        this.expired = expired;
        connect();
    }

    private void connect() {
        if (stopped) return;
        socket = HTTP.newWebSocket(new Request.Builder().url(url).build(), new WebSocketListener() {
            @Override public void onOpen(WebSocket ws, Response response) {
                handler.post(() -> {
                    if (stopped || socket != ws) { ws.cancel(); return; }
                    ws.send("{\"type\":\"authenticate\",\"token\":" + JSONObject.quote(token) + "}");
                });
            }
            @Override public void onMessage(WebSocket ws, String text) {
                handler.post(() -> {
                    if (stopped || socket != ws) return;
                    try {
                        String type = new JSONObject(text).optString("type");
                        handler.removeCallbacks(timeout);
                        handler.postDelayed(timeout, 45000);
                        if (type.equals("ready")) { delay = 1000; changed.run(); }
                        else if (type.equals("changed")) changed.run();
                    } catch (org.json.JSONException exception) { ws.cancel(); disconnected(ws, 0); }
                });
            }
            @Override public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(code, reason);
                handler.post(() -> disconnected(ws, code));
            }
            @Override public void onFailure(WebSocket ws, Throwable error, Response response) {
                handler.post(() -> disconnected(ws, 0));
            }
        });
        handler.postDelayed(timeout, 10000);
    }

    private void disconnected(WebSocket ws, int code) {
        if (stopped || socket != ws) return;
        socket = null;
        handler.removeCallbacks(timeout);
        if (code == 4401) { stop(); expired.run(); return; }
        handler.postDelayed(reconnect, delay + (long) (Math.random() * 500));
        delay = Math.min(delay * 2, 30000);
    }

    void stop() {
        stopped = true;
        handler.removeCallbacksAndMessages(null);
        if (socket != null) { socket.cancel(); socket = null; }
    }
}
