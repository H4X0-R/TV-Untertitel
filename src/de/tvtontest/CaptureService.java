package de.tvtontest;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.view.*;
import android.widget.*;

/** Schneidet den internen Ton mit und zeigt den Pegel als Overlay ueber allem an. */
public class CaptureService extends Service {
    static final String TAG = "TVTonTest";
    static final int WAITING = 0, OK = 1, FAILED = 2;

    static volatile boolean running, paused;
    static volatile String error = "";
    static volatile int control = WAITING;
    static volatile int level, maxLevel;
    static volatile long heardMs, measuredMs;
    static final Signal.Ring ring = new Signal.Ring(Signal.RATE * 10);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean stop;
    private MediaProjection projection;
    private WindowManager wm;
    private LinearLayout box;
    private TextView text;
    private ProgressBar bar;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        if (running || in == null) { if (!running) stopSelf(); return START_NOT_STICKY; }
        running = true; paused = false; error = ""; control = WAITING;
        level = maxLevel = 0; heardMs = measuredMs = 0; ring.clear();
        try {
            startForeground(1, notification());
            MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            projection = m.getMediaProjection(in.getIntExtra("code", 0), (Intent) in.getParcelableExtra("data"));
            if (projection == null) throw new IllegalStateException("Keine Aufnahme-Freigabe erhalten");
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() {
                    if (!stop) { error = "Android hat die Aufnahme beendet. Bitte Test neu starten."; stopSelf(); }
                }
            }, ui);
            final AudioRecord rec = recorder(projection);
            showOverlay();
            new Thread(new Runnable() { public void run() { loop(rec); } }, "capture").start();
            ui.post(tick);
        } catch (Throwable t) { fail(t); }
        return START_NOT_STICKY;
    }

    private void fail(Throwable t) {
        Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        Log.e(TAG, "Fehler", c);
        error = c.getClass().getSimpleName() + ": " + c.getMessage();
        stopSelf();
    }

    /** Android-10-API per Reflection, weil gegen Plattform 23 kompiliert wird. */
    private AudioRecord recorder(MediaProjection p) throws Exception {
        Class<?> b = Class.forName("android.media.AudioPlaybackCaptureConfiguration$Builder");
        Object cfg = b.getConstructor(MediaProjection.class).newInstance(p);
        int[] usages = {AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN};
        for (int u : usages) b.getMethod("addMatchingUsage", int.class).invoke(cfg, u);
        Object config = b.getMethod("build").invoke(cfg);
        int min = AudioRecord.getMinBufferSize(Signal.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord.Builder r = new AudioRecord.Builder()
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(Signal.RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(Math.max(min * 2, Signal.RATE));
        AudioRecord.Builder.class.getMethod("setAudioPlaybackCaptureConfig",
            Class.forName("android.media.AudioPlaybackCaptureConfiguration")).invoke(r, config);
        AudioRecord rec = r.build();
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("Aufnahme nicht initialisiert");
        return rec;
    }

    private void loop(AudioRecord rec) {
        try {
            rec.startRecording();
            if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IllegalStateException("Aufnahme startet nicht");
            short[] b = new short[4800]; // 100 ms
            long begin = SystemClock.elapsedRealtime(), end = begin + 4500;
            boolean played = false; int toneBlocks = 0; long lastLog = 0;
            while (!stop) {
                int n = 0;
                while (n < b.length && !stop) {
                    int k = rec.read(b, n, b.length - n);
                    if (k < 0) throw new IllegalStateException("Lesefehler " + k);
                    n += k;
                }
                if (stop) break;
                long now = SystemClock.elapsedRealtime();
                if (now < end) {                       // Phase 1: Kontrollton
                    if (!played && now - begin > 700) { played = true; play(Signal.tone(2)); }
                    int p = Signal.peak(b, n);
                    level = p;
                    if (p > 200 && Signal.toneShare(b, n) > 0.8) toneBlocks++;
                    if (toneBlocks >= 5) control = OK;
                    continue;
                }
                if (control == WAITING) control = FAILED;
                if (paused) continue;                  // eigene Wiedergabe nicht mitmessen
                int p = Signal.peak(b, n);
                level = p; maxLevel = Math.max(maxLevel, p); measuredMs += 100;
                if (p >= Signal.THRESHOLD) heardMs += 100;
                ring.add(b, n);
                if (now - lastLog > 1000) { lastLog = now; Log.i(TAG, String.format(java.util.Locale.ROOT,
                    "pegel=%.1f dB max=%.1f dB ton=%d ms von %d ms kontrolle=%d",
                    Signal.db(p), Signal.db(maxLevel), heardMs, measuredMs, control)); }
            }
        } catch (Throwable t) { if (!stop) fail(t); }
        finally { try { rec.release(); } catch (Throwable ignored) { } }
    }

    static void play(final short[] s) {
        if (s.length == 0) return;
        new Thread(new Runnable() { public void run() {
            AudioTrack t = null;
            try {
                t = new AudioTrack(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                    new AudioFormat.Builder().setSampleRate(Signal.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    Math.max(19200, AudioTrack.getMinBufferSize(Signal.RATE, AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT)), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
                t.play(); t.write(s, 0, s.length); t.stop(); Thread.sleep(600);
            } catch (Throwable e) { Log.e(TAG, "Wiedergabe", e); }
            finally { if (t != null) t.release(); paused = false; }
        } }, "play").start();
    }

    static String status() {
        if (control == WAITING) return "Kontrollton läuft …";
        String k = control == OK ? "Kontrollton: angekommen" : "Kontrollton: NICHT angekommen";
        String s = level >= Signal.THRESHOLD ? "TON KOMMT AN" : "STILLE";
        return s + String.format(java.util.Locale.GERMANY, "  (%.0f dB)", Signal.db(level))
            + "\nTon erkannt: " + heardMs / 1000 + " von " + measuredMs / 1000 + " Sek.\n" + k;
    }

    private final Runnable tick = new Runnable() { public void run() {
        if (stop) return;
        if (text != null) {
            text.setText(status());
            text.setTextColor(control == WAITING ? Color.WHITE
                : level >= Signal.THRESHOLD ? 0xFF7CFC9A : 0xFFFFC04D);
            bar.setProgress((int) Math.max(0, Signal.db(level) + 60));
        }
        ui.postDelayed(this, 150);
    } };

    static boolean canOverlay(Context c) { return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c); }

    private void showOverlay() {
        if (!canOverlay(this)) return;
        float d = getResources().getDisplayMetrics().density;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (14 * d); l.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable(); g.setColor(0xD9000000); g.setCornerRadius(10 * d);
        l.setBackground(g);
        text = new TextView(this); text.setTextSize(20); text.setTextColor(Color.WHITE);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); bar.setMax(60);
        l.addView(text); l.addView(bar, new LinearLayout.LayoutParams((int) (320 * d), (int) (18 * d)));
        int type = Build.VERSION.SDK_INT >= 26 ? 2038 /* TYPE_APPLICATION_OVERLAY */ : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-2, -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END; lp.x = (int) (40 * d); lp.y = (int) (30 * d);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        try { wm.addView(l, lp); box = l; }
        catch (Throwable t) { Log.e(TAG, "Overlay", t); text = null; bar = null; }
    }

    private Notification notification() throws Exception {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            Class<?> ch = Class.forName("android.app.NotificationChannel");
            Object c = ch.getConstructor(String.class, CharSequence.class, int.class).newInstance("t", "Ton-Test", 2);
            NotificationManager.class.getMethod("createNotificationChannel", ch)
                .invoke(getSystemService(NOTIFICATION_SERVICE), c);
            b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, "t");
        } else b = new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("TV-Ton-Test läuft")
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE)).build();
    }

    @Override public void onDestroy() {
        stop = true; running = false; ui.removeCallbacksAndMessages(null);
        if (box != null) try { wm.removeView(box); } catch (Throwable ignored) { }
        if (projection != null) try { projection.stop(); } catch (Throwable ignored) { }
        super.onDestroy();
    }
}
