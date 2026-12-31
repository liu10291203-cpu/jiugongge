package app.jiugong.ime;

import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;

final class AndroidFeedback {
    private final Context context;

    AndroidFeedback(Context context) {
        this.context = context;
    }

    void play(int effect) {
        try {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio == null || muted(audio)) return;
            audio.playSoundEffect(effect, -1.0f);
        } catch (RuntimeException unavailable) {
        }
    }

    private boolean muted(AudioManager audio) {
        try {
            int mode = audio.getRingerMode();
            if (mode == AudioManager.RINGER_MODE_SILENT || mode == AudioManager.RINGER_MODE_VIBRATE) return true;
        } catch (RuntimeException unknown) {
        }
        try {
            NotificationManager notifications = context.getSystemService(NotificationManager.class);
            return notifications != null && notifications.getCurrentInterruptionFilter()
                    == NotificationManager.INTERRUPTION_FILTER_NONE;
        } catch (RuntimeException unknown) {
            return false;
        }
    }
}
