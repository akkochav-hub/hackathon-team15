package il.mabat.demo;

import android.os.SystemClock;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Single, ordered writer for the controller's destructive button reads. */
final class CaneLink {
    private final WebView view;
    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor();
    private volatile int generation;
    private volatile boolean enabled;
    private ScheduledFuture<?> poll;
    private volatile int motor;
    private volatile long motorUntil;

    CaneLink(WebView view) { this.view = view; }

    @JavascriptInterface public synchronized void start() {
        if (enabled || io.isShutdown()) return;
        enabled = true;
        int id = ++generation;
        poll = io.scheduleWithFixedDelay(() -> {
            if (!enabled || generation != id) return;
            int command = SystemClock.elapsedRealtime() < motorUntil ? motor : 0;
            String payload = read(command);
            view.post(() -> {
                if (enabled && generation == id)
                    view.evaluateJavascript("caneReading(" + payload + ")", null);
            });
        }, 0, 200, TimeUnit.MILLISECONDS);
    }

    @JavascriptInterface public void front(int level) {
        if (!enabled || level < 0 || level > 3) return;
        motor = level << 6;
        motorUntil = SystemClock.elapsedRealtime() + 650;
    }

    @JavascriptInterface public synchronized void stop() {
        if (!enabled) return;
        enabled = false;
        generation++;
        motorUntil = 0;
        poll.cancel(false);
        io.execute(() -> read(0));
    }

    synchronized void close() { stop(); io.shutdown(); }

    private static String read(int value) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://192.168.4.2/cane?v=" + value).openConnection();
            conn.setConnectTimeout(350);
            conn.setReadTimeout(350);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            if (conn.getResponseCode() != 200) return "null";
            try (Scanner in = new Scanner(conn.getInputStream(), "UTF-8")) {
                JSONObject json = new JSONObject(in.useDelimiter("\\A").next());
                Object cm = json.get("front_cm");
                if (cm != JSONObject.NULL && (!(cm instanceof Integer) || (Integer)cm < 0)) return "null";
                String button = json.optString("button", "");
                if (!button.matches("short|long|sos")) button = "";
                return "[" + cm + "," + JSONObject.quote(button) + "]";
            }
        } catch (Exception ignored) { return "null"; }
        finally { if (conn != null) conn.disconnect(); }
    }
}
