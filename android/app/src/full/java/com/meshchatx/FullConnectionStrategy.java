package com.meshchatx;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AppCompatActivity;

import com.chaquo.python.Python;

public class FullConnectionStrategy implements ServerConnectionStrategy {
    private static final String LOCAL_SERVER_URL = "https://127.0.0.1:8000";
    private static final int SERVER_PORT = 8000;
    private static final int MAX_START_ATTEMPTS = 4;
    private static final long RETRY_DELAY_MS = 2000L;

    private int startAttempts = 0;

    @Override
    public String getServerUrl(Context context) {
        return LOCAL_SERVER_URL;
    }

    @Override
    public void onBeforeWebViewLoad(AppCompatActivity activity) {
    }

    @Override
    public boolean requiresLocalBackend() {
        return true;
    }

    @Override
    public void startBackend(MainActivity activity) {
        new Thread(() -> {
            try {
                Python py = Python.getInstance();
                String appFilesDir = activity.getFilesDir().getAbsolutePath();
                py.getModule("meshchat_wrapper").callAttr("start_server", SERVER_PORT, appFilesDir);
            } catch (Exception e) {
                java.io.StringWriter sw = new java.io.StringWriter();
                java.io.PrintWriter pw = new java.io.PrintWriter(sw);
                e.printStackTrace(pw);
                pw.flush();
                final String stack = sw.toString();
                activity.runOnUiThread(() -> {
                    startAttempts += 1;
                    if (startAttempts < MAX_START_ATTEMPTS) {
                        activity.showLoading(
                            "MeshChatX backend error, retrying ("
                                + startAttempts + "/" + MAX_START_ATTEMPTS + ")..."
                        );
                        new Handler(Looper.getMainLooper())
                            .postDelayed(() -> startBackend(activity), RETRY_DELAY_MS);
                    } else {
                        activity.onBackendFailed("MeshChatX backend failed:\n" + stack);
                    }
                });
            }
        }).start();
    }
}
