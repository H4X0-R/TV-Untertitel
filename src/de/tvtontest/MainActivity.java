package de.tvtontest;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.View;
import android.widget.*;

public class MainActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView info;
    private Button start, overlay, listen;
    private String note = "";

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL); l.setBackgroundColor(0xFF101820);
        l.setPadding((int) (48 * d), (int) (27 * d), (int) (48 * d), (int) (27 * d));
        TextView t = new TextView(this);
        t.setText("TV-Ton-Test"); t.setTextSize(30); t.setTextColor(Color.WHITE); l.addView(t);
        info = new TextView(this); info.setTextSize(18); info.setTextColor(0xFFDDE6EE);
        info.setPadding(0, (int) (10 * d), 0, (int) (14 * d)); l.addView(info);
        overlay = button(l, "Einblendung erlauben", new View.OnClickListener() { public void onClick(View v) { askOverlay(); } });
        start = button(l, "Test starten", new View.OnClickListener() { public void onClick(View v) {
            if (CaptureService.running) stopService(new Intent(MainActivity.this, CaptureService.class)); else begin(); } });
        listen = button(l, "Letzte 10 Sekunden anhören", new View.OnClickListener() { public void onClick(View v) {
            if (CaptureService.paused) return;
            short[] a = CaptureService.ring.copy();
            if (a.length > 0) { CaptureService.paused = true; CaptureService.play(a); } } });
        ScrollView sv = new ScrollView(this); sv.setFillViewport(true); sv.addView(l); setContentView(sv);
        start.requestFocus();
    }

    private Button button(LinearLayout l, String s, View.OnClickListener c) {
        Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextSize(18); b.setOnClickListener(c);
        l.addView(b, new LinearLayout.LayoutParams((int) (360 * getResources().getDisplayMetrics().density), -2));
        return b;
    }

    private void askOverlay() {
        try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
        catch (Exception e) { note = "Dieser Fernseher hat dafür kein Menü. Bitte per ADB freigeben:\n"
            + "adb shell appops set de.tvtontest SYSTEM_ALERT_WINDOW allow"; }
    }

    private void begin() {
        note = "";
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1); return;
        }
        try {
            startActivityForResult(((MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE))
                .createScreenCaptureIntent(), 2);
        } catch (Exception e) { note = "Dieser Fernseher bietet keine Bildschirmaufnahme an: " + e.getClass().getSimpleName(); }
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) begin();
        else note = "Ohne Audio-Berechtigung geht der Test nicht.";
    }

    @Override protected void onActivityResult(int r, int code, Intent data) {
        if (r != 2) return;
        if (code != RESULT_OK || data == null) { note = "Die Aufnahme wurde nicht freigegeben."; return; }
        Intent i = new Intent(this, CaptureService.class).putExtra("code", code).putExtra("data", data);
        try { Context.class.getMethod("startForegroundService", Intent.class).invoke(this, i); }
        catch (Exception e) { note = "Start fehlgeschlagen: " + e; }
    }

    private final Runnable tick = new Runnable() { public void run() { refresh(); h.postDelayed(this, 300); } };
    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { h.removeCallbacks(tick); super.onPause(); }

    private void refresh() {
        String head = Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\n\n";
        boolean can = CaptureService.canOverlay(this);
        overlay.setVisibility(can ? View.GONE : View.VISIBLE);
        if (Build.VERSION.SDK_INT < 29) {
            start.setVisibility(View.GONE); overlay.setVisibility(View.GONE); listen.setVisibility(View.GONE);
            info.setText(head + "Internes Mitschneiden gibt es erst ab Android 10.\nAuf diesem Gerät geht es nur mit Zusatzhardware.");
            return;
        }
        boolean run = CaptureService.running;
        start.setText(run ? "Test beenden" : "Test starten");
        listen.setVisibility(CaptureService.measuredMs > 0 ? View.VISIBLE : View.GONE);
        String m;
        if (run) m = CaptureService.status() + (CaptureService.control == CaptureService.WAITING ? "" :
            "\n\nJetzt auf normales Fernsehen umschalten und etwa 30 Sekunden warten.");
        else if (CaptureService.measuredMs > 0) m = "Letzter Test\n" + "Ton erkannt: " + CaptureService.heardMs / 1000 + " von "
            + CaptureService.measuredMs / 1000 + " Sek.\nKontrollton: "
            + (CaptureService.control == CaptureService.OK ? "angekommen" : "NICHT angekommen");
        else m = "Der Test spielt kurz einen Piepton und misst danach, ob der Fernsehton intern ankommt.";
        if (!can) m += "\n\nOhne Einblendung siehst du das Ergebnis nur hier in der App.";
        if (CaptureService.error.length() > 0) m += "\n\n" + CaptureService.error;
        if (note.length() > 0) m += "\n\n" + note;
        info.setText(head + m);
    }
}
