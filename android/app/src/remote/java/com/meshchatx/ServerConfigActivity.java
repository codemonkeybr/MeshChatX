package com.meshchatx;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.webkit.URLUtil;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import java.net.HttpURLConnection;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public class ServerConfigActivity extends AppCompatActivity {
    private TextInputEditText urlInput;
    private TextView statusText;
    private ProgressBar testProgress;
    private MaterialButton testButton;
    private MaterialButton saveButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server_config);

        urlInput = findViewById(R.id.serverUrlInput);
        statusText = findViewById(R.id.statusText);
        testProgress = findViewById(R.id.testProgress);
        testButton = findViewById(R.id.testButton);
        saveButton = findViewById(R.id.saveButton);

        SharedPreferences prefs = getSharedPreferences("meshchatx", MODE_PRIVATE);
        String existing = prefs.getString(RemoteConnectionStrategy.PREF_SERVER_URL, null);
        if (existing != null) {
            urlInput.setText(existing);
        }

        testButton.setOnClickListener(v -> testConnection());
        saveButton.setOnClickListener(v -> saveAndLaunch());
    }

    private String normalizeUrl() {
        String url = urlInput.getText() != null ? urlInput.getText().toString().trim() : "";
        if (url.isEmpty()) {
            return null;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        if (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        if (!URLUtil.isValidUrl(url)) {
            return null;
        }
        return url;
    }

    private void testConnection() {
        String url = normalizeUrl();
        if (url == null) {
            statusText.setText(R.string.server_config_invalid_url);
            statusText.setTextColor(0xFFFF5252);
            statusText.setVisibility(View.VISIBLE);
            return;
        }

        testButton.setEnabled(false);
        saveButton.setEnabled(false);
        testProgress.setVisibility(View.VISIBLE);
        statusText.setText(R.string.server_config_testing);
        statusText.setTextColor(0xFFBBBBBB);
        statusText.setVisibility(View.VISIBLE);

        new Thread(() -> {
            boolean success = false;
            try {
                URL endpoint = new URL(url + "/api/v1/config/get");
                HttpURLConnection conn;
                if (endpoint.getProtocol().equals("https")) {
                    HttpsURLConnection httpsConn = (HttpsURLConnection) endpoint.openConnection();
                    SSLContext ctx = SSLContext.getInstance("TLS");
                    ctx.init(null, new TrustManager[]{new X509TrustManager() {
                        public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) {}
                        public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) {}
                        public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
                    }}, new java.security.SecureRandom());
                    httpsConn.setSSLSocketFactory(ctx.getSocketFactory());
                    httpsConn.setHostnameVerifier((h, s) -> true);
                    conn = httpsConn;
                } else {
                    conn = (HttpURLConnection) endpoint.openConnection();
                }
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestMethod("GET");
                int code = conn.getResponseCode();
                success = code >= 200 && code < 400;
                conn.disconnect();
            } catch (Exception ignored) {
            }
            boolean ok = success;
            runOnUiThread(() -> {
                testProgress.setVisibility(View.GONE);
                testButton.setEnabled(true);
                saveButton.setEnabled(true);
                if (ok) {
                    statusText.setText(R.string.server_config_success);
                    statusText.setTextColor(0xFF4CAF50);
                } else {
                    statusText.setText(R.string.server_config_failed);
                    statusText.setTextColor(0xFFFF5252);
                }
                statusText.setVisibility(View.VISIBLE);
            });
        }).start();
    }

    private void saveAndLaunch() {
        String url = normalizeUrl();
        if (url == null) {
            statusText.setText(R.string.server_config_invalid_url);
            statusText.setTextColor(0xFFFF5252);
            statusText.setVisibility(View.VISIBLE);
            return;
        }

        getSharedPreferences("meshchatx", MODE_PRIVATE)
            .edit()
            .putString(RemoteConnectionStrategy.PREF_SERVER_URL, url)
            .apply();

        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
    }
}
