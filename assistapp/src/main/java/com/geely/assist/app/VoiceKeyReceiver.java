package com.geely.assist.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Intercepts the Geely steering-wheel Voice button broadcast
 * (ecarx.intent.action.ECARX_KEY_RVOICEASSIST_EVENT) and starts offline Vosk listening.
 */
public class VoiceKeyReceiver extends BroadcastReceiver {
    private static final String TAG = "DriveAssistVoice";

    @Override public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        Log.i(TAG, "Steering-wheel voice button received: " + intent.getAction());
        Intent svc = new Intent(ctx, VoiceControlService.class);
        svc.setAction(VoiceControlService.ACTION_LISTEN);
        try {
            ctx.startForegroundService(svc);
        } catch (Throwable t) {
            try { ctx.startService(svc); } catch (Throwable ignored) { }
        }
    }
}
