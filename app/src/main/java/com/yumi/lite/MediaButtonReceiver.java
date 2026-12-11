package com.yumi.lite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** 车机方向盘/耳机媒体键。 */
public class MediaButtonReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) return;
        KeyEvent e = (KeyEvent) intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (e == null || e.getAction() != KeyEvent.ACTION_DOWN) return;
        String action = null;
        if (e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || e.getKeyCode() == KeyEvent.KEYCODE_HEADSETHOOK) {
            action = LitePlayerService.ACTION_TOGGLE;
        } else if (e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_NEXT) {
            action = LitePlayerService.ACTION_NEXT;
        } else if (e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            action = LitePlayerService.ACTION_PREV;
        } else if (e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY) {
            action = LitePlayerService.ACTION_TOGGLE;
        } else if (e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            action = LitePlayerService.ACTION_TOGGLE;
        }
        if (action != null) {
            Intent i = new Intent(context, LitePlayerService.class).setAction(action);
            context.startService(i);
            abortBroadcast();
        }
    }
}
