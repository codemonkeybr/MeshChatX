package com.meshchatx;

import android.content.Context;
import androidx.appcompat.app.AppCompatActivity;

public interface ServerConnectionStrategy {
    String getServerUrl(Context context);
    void onBeforeWebViewLoad(AppCompatActivity activity);
    boolean requiresLocalBackend();
    void startBackend(MainActivity activity);
}
