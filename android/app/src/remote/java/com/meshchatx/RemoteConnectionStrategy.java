package com.meshchatx;

import android.content.Context;
import android.content.Intent;
import androidx.appcompat.app.AppCompatActivity;

public class RemoteConnectionStrategy implements ServerConnectionStrategy {
    public static final String PREF_SERVER_URL = "remote_server_url";

    @Override
    public String getServerUrl(Context context) {
        return context.getSharedPreferences("meshchatx", Context.MODE_PRIVATE)
            .getString(PREF_SERVER_URL, null);
    }

    @Override
    public void onBeforeWebViewLoad(AppCompatActivity activity) {
        if (getServerUrl(activity) == null) {
            activity.startActivity(new Intent(activity, ServerConfigActivity.class));
            activity.finish();
        }
    }

    @Override
    public boolean requiresLocalBackend() {
        return false;
    }

    @Override
    public void startBackend(MainActivity activity) {
    }
}
