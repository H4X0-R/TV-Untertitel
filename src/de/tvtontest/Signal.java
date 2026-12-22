package de.tvtontest;

/** Reine Signal-Mathematik, ohne Android, damit sie am PC testbar ist. */
final class Signal {
    static final int RATE = 48000;
    static final double TONE_HZ = 1000;
    /** Ab hier gilt ein Block als "Ton da" (Spitzenwert, 16 Bit). Echte Stille liefert exakt 0. */
    static final int THRESHOLD = 60;

    static int peak(short[] b, int n) {
        int p = 0;
        for (int i = 0; i < n; i++) p = Math.max(p, Math.abs((int) b[i]));
        return p;
    }

    static double db(int peak) { return peak == 0 ? -96 : 20 * Math.log10(peak / 32768.0); }

    /** Anteil der Blockenergie bei 1 kHz: Sinus = ca. 1, Sprache/Rauschen = nahe 0. */
    static double toneShare(short[] b, int n) {
        double re = 0, im = 0, e = 0;
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * TONE_HZ * i / RATE;
            re += b[i] * Math.cos(a); im += b[i] * Math.sin(a); e += (double) b[i] * b[i];
        }
        return e == 0 ? 0 : 2 * (re * re + im * im) / (n * e);
    }

    static short[] tone(double seconds) {
        short[] s = new short[(int) (RATE * seconds)];
        for (int i = 0; i < s.length; i++) {
            double fade = Math.min(1, Math.min(i, s.length - 1 - i) / 960.0);
            s[i] = (short) (9000 * fade * Math.sin(2 * Math.PI * TONE_HZ * i / RATE));
        }
        return s;
    }

    /** Ringpuffer mit den letzten Sekunden. */
    static final class Ring {
        private final short[] d; private int pos, len;
        Ring(int size) { d = new short[size]; }
        synchronized void add(short[] b, int n) {
            for (int i = 0; i < n; i++) { d[pos] = b[i]; pos = (pos + 1) % d.length; }
            len = Math.min(d.length, len + n);
        }
        synchronized short[] copy() {
            short[] o = new short[len];
            int s = (pos - len + d.length) % d.length;
            for (int i = 0; i < len; i++) o[i] = d[(s + i) % d.length];
            return o;
        }
        synchronized void clear() { pos = 0; len = 0; }
    }
}
