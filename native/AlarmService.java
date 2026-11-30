package __PKG__;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * خدمة تشغّل نغمة التنبيه بتكرار حتى تُوقَف (من التطبيق أو من زر الإشعار)
 * أو تنتهي مهلة 10 دقائق. تُشغَّل عند وصول إشعار التقليب.
 */
public class AlarmService extends Service {
    static final String CH = "hatch_ring_fg";
    static final String ACT_STOP = "__PKG__.STOP_RING";
    private static final long TIMEOUT_MS = 10 * 60 * 1000L;

    private MediaPlayer mp;
    private Ringtone rt;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            stopSelf();
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACT_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        showForeground();
        startRing();
        handler.removeCallbacks(timeout);
        handler.postDelayed(timeout, TIMEOUT_MS);
        return START_NOT_STICKY;
    }

    private void showForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(new NotificationChannel(CH, "\u0635\u0648\u062a \u0627\u0644\u062a\u0646\u0628\u064a\u0647", NotificationManager.IMPORTANCE_LOW));
        }
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open, piFlags);
        Intent stop = new Intent(this, AlarmService.class).setAction(ACT_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop, piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("\u0627\u0644\u0645\u0641\u0642\u0642\u0629")
                .setContentText("\u0627\u0644\u0635\u0648\u062a \u064a\u0639\u0645\u0644 \u062d\u062a\u0649 \u062a\u0636\u063a\u0637 \u00ab\u062a\u0645 \u0627\u0644\u062a\u0642\u0644\u064a\u0628\u00bb \u0641\u064a \u0627\u0644\u062a\u0637\u0628\u064a\u0642")
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "\u0625\u064a\u0642\u0627\u0641 \u0627\u0644\u0635\u0648\u062a", stopPi);
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(7001, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(7001, n);
        }
    }

    private void startRing() {
        stopRing();
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        SharedPreferences sp = getSharedPreferences("hatch", MODE_PRIVATE);
        String u = sp.getString("uri", "");
        boolean ok = false;

        if (u != null && !u.isEmpty()) {
            try {
                rt = RingtoneManager.getRingtone(this, Uri.parse(u));
                if (rt != null) {
                    rt.setAudioAttributes(aa);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) rt.setLooping(true);
                    rt.play();
                    ok = true;
                }
            } catch (Exception e) {
                rt = null;
            }
        }
        if (!ok) {
            try {
                int id = getResources().getIdentifier("ringtone", "raw", getPackageName());
                mp = new MediaPlayer();
                mp.setAudioAttributes(aa);
                mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
                AssetFileDescriptor afd = getResources().openRawResourceFd(id);
                mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                afd.close();
                mp.setLooping(true);
                mp.prepare();
                mp.start();
            } catch (Exception e) {
                try {
                    if (mp != null) mp.release();
                } catch (Exception ignored) { }
                mp = null;
                try {
                    rt = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
                    if (rt != null) {
                        rt.setAudioAttributes(aa);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) rt.setLooping(true);
                        rt.play();
                    }
                } catch (Exception ignored) { }
            }
        }
    }

    private void stopRing() {
        try {
            if (rt != null) rt.stop();
        } catch (Exception ignored) { }
        rt = null;
        try {
            if (mp != null) {
                mp.stop();
                mp.release();
            }
        } catch (Exception ignored) { }
        mp = null;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(timeout);
        stopRing();
        super.onDestroy();
    }
}
