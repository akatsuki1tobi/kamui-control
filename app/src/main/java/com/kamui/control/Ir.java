package com.kamui.control;

import android.content.Context;
import android.hardware.ConsumerIrManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;

import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The infrared blaster: turns a button of the code base (parsed protocol or raw timings, as in Flipper-IRDB)
 * into the on/off pattern Android's ConsumerIrManager sends, in microseconds, starting with "on".
 */
final class Ir {
    private Ir() {}

    interface Done { void done(String error); }

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean rc5Toggle, rc6Toggle;

    static ConsumerIrManager mgr(Context c) {
        try { return (ConsumerIrManager) c.getSystemService(Context.CONSUMER_IR_SERVICE); } catch (Exception e) { return null; }
    }

    static boolean has(Context c) {
        ConsumerIrManager m = mgr(c);
        try { return m != null && m.hasIrEmitter(); } catch (Exception e) { return false; }
    }

    /** "30–60 kHz" or "" when unknown. */
    static String range(Context c) {
        ConsumerIrManager m = mgr(c);
        if (m == null) return "";
        try {
            ConsumerIrManager.CarrierFrequencyRange[] r = m.getCarrierFrequencies();
            if (r == null || r.length == 0) return "";
            int lo = Integer.MAX_VALUE, hi = 0;
            for (ConsumerIrManager.CarrierFrequencyRange x : r) { lo = Math.min(lo, x.getMinFrequency()); hi = Math.max(hi, x.getMaxFrequency()); }
            return (lo / 1000) + "–" + (hi / 1000) + " kHz";
        } catch (Exception e) { return ""; }
    }

    /** Sends one button. Drops the press if the blaster is still busy (hold-to-repeat would pile up otherwise). */
    static boolean send(Context c, JSONArray sig, Done done) {
        return sendFrame(c, null, sig, done);
    }

    /** Same as {@link #send} for a pattern that is already built (air conditioners). */
    static boolean send(Context c, Frame frame, Done done) {
        return sendFrame(c, frame, null, done);
    }

    private static boolean sendFrame(Context c, Frame frame, JSONArray sig, Done done) {
        if (!busy.compareAndSet(false, true)) return false;
        final Context app = c.getApplicationContext();
        ONE.execute(() -> {
            String err;
            try {
                err = sendNow(app, frame != null ? frame : build(sig));
            } catch (UnsupportedOperationException e) {
                err = "Tipo de sinal ainda não suportado: " + e.getMessage();
            } catch (Exception e) {
                err = "Não deu para enviar: " + e.getMessage();
            } finally {
                busy.set(false);
            }
            final String fe = err;
            if (done != null) MAIN.post(() -> done.done(fe));
        });
        return true;
    }

    private static final Object LOCK = new Object();

    /** Transmits right away on the calling thread (sequences, timer). Returns an error message or null. */
    static String sendNow(Context c, Frame f) {
        synchronized (LOCK) {
            try {
                ConsumerIrManager m = mgr(c);
                if (m == null || !m.hasIrEmitter()) return "Este celular não tem infravermelho.";
                m.transmit(f.freq, f.pattern);
                return null;
            } catch (Exception e) {
                return "Não deu para enviar: " + e.getMessage();
            }
        }
    }

    // ------------------------------------------------------------------ building the pattern

    static final class Frame {
        final int freq; final int[] pattern;
        Frame(int freq, int[] pattern) { this.freq = freq; this.pattern = pattern; }
    }

    /** Marks and spaces that merge when two of the same kind follow; a leading space is dropped. */
    static final class P {
        int[] a = new int[128];
        int n;
        boolean lastMark;
        long total;

        void mark(int us) { add(true, us); }
        void space(int us) { add(false, us); }

        private void add(boolean m, int us) {
            if (us <= 0) return;
            if (n == 0 && !m) return;
            total += us;
            if (n > 0 && lastMark == m) { a[n - 1] += us; return; }
            if (n == a.length) a = Arrays.copyOf(a, n * 2);
            a[n++] = us;
            lastMark = m;
        }

        /** Pads with a space until the frame that started at {@code start} lasts {@code period}. */
        void padTo(long start, int period, int min) { space((int) Math.max(min, period - (total - start))); }

        int[] done() {
            int k = n;
            if (k > 0 && !lastMark) k--;
            return Arrays.copyOf(a, k);
        }
    }

    static Frame build(JSONArray sig) throws Exception {
        String kind = sig.getString(0);
        if ("R".equals(kind)) {
            int freq = sig.getInt(1);
            JSONArray d = sig.getJSONArray(2);
            P p = new P();
            for (int i = 0; i < d.length(); i++) { if (i % 2 == 0) p.mark(d.getInt(i)); else p.space(d.getInt(i)); }
            return new Frame(freq <= 0 ? 38000 : freq, p.done());
        }
        String proto = sig.getString(1);
        long a = sig.getLong(2), c = sig.getLong(3);
        P p = new P();
        int freq = 38000;
        switch (proto) {
            case "NEC": {
                long data = (a & 0xFF) | ((~a & 0xFF) << 8) | ((c & 0xFF) << 16) | ((~c & 0xFF) << 24);
                nec(p, data, 32);
                break;
            }
            case "NECext": {
                long data = (a & 0xFFFF) | ((c & 0xFFFF) << 16);
                nec(p, data, 32);
                break;
            }
            case "NEC42": {
                long data = (a & 0x1FFF) | ((~a & 0x1FFF) << 13) | ((c & 0xFF) << 26) | ((~c & 0xFFL) << 34);
                nec(p, data, 42);
                break;
            }
            case "NEC42ext": {
                long data = (a & 0x3FFFFFF) | ((c & 0xFFFFL) << 26);
                nec(p, data, 42);
                break;
            }
            case "Samsung32": {
                long data = (a & 0xFF) | ((a & 0xFF) << 8) | ((c & 0xFF) << 16) | ((~c & 0xFF) << 24);
                for (int i = 0; i < 2; i++) {
                    long s = p.total;
                    pulseDistance(p, 4500, 4500, 560, 1690, 560, data, 32);
                    if (i == 0) p.padTo(s, 108000, 20000);
                }
                break;
            }
            case "RC5":
            case "RC5X": {
                freq = 36000;
                rc5Toggle = !rc5Toggle;
                int field = "RC5X".equals(proto) ? (((c >> 6) & 1) == 1 ? 0 : 1) : 1;
                long bits = (1L << 13) | ((long) field << 12) | ((rc5Toggle ? 1L : 0) << 11) | ((a & 0x1F) << 6) | (c & 0x3F);
                for (int i = 0; i < 2; i++) {
                    long s = p.total;
                    for (int b = 13; b >= 0; b--) {
                        if (((bits >> b) & 1) == 1) { p.space(889); p.mark(889); } else { p.mark(889); p.space(889); }
                    }
                    if (i == 0) p.padTo(s, 113778, 20000);
                }
                break;
            }
            case "RC6": {
                freq = 36000;
                rc6Toggle = !rc6Toggle;
                for (int i = 0; i < 2; i++) {
                    long s = p.total;
                    p.mark(2666); p.space(889);
                    p.mark(444); p.space(444);                       // start bit "1"
                    for (int k = 0; k < 3; k++) { p.space(444); p.mark(444); } // mode 000
                    if (rc6Toggle) { p.mark(889); p.space(889); } else { p.space(889); p.mark(889); }
                    long data = ((a & 0xFF) << 8) | (c & 0xFF);
                    for (int b = 15; b >= 0; b--) {
                        if (((data >> b) & 1) == 1) { p.mark(444); p.space(444); } else { p.space(444); p.mark(444); }
                    }
                    if (i == 0) p.padTo(s, 106667, 20000);
                }
                break;
            }
            case "SIRC":
            case "SIRC15":
            case "SIRC20": {
                freq = 40000;
                int abits = "SIRC".equals(proto) ? 5 : "SIRC15".equals(proto) ? 8 : 13;
                long data = (c & 0x7F) | ((a & ((1L << abits) - 1)) << 7);
                int nb = 7 + abits;
                for (int i = 0; i < 3; i++) {
                    long s = p.total;
                    p.mark(2400); p.space(600);
                    for (int b = 0; b < nb; b++) { p.mark(((data >> b) & 1) == 1 ? 1200 : 600); p.space(600); }
                    if (i < 2) p.padTo(s, 45000, 10000);
                }
                break;
            }
            case "Kaseikyo": {
                freq = 37000;
                int id = (int) ((a >> 24) & 3);
                int vendor = (int) ((a >> 8) & 0xFFFF);
                int g1 = (int) ((a >> 4) & 0xF), g2 = (int) (a & 0xF);
                int[] d = new int[6];
                d[0] = vendor & 0xFF;
                d[1] = (vendor >> 8) & 0xFF;
                int vp = d[0] ^ d[1];
                vp = (vp & 0xF) ^ (vp >> 4);
                d[2] = (vp & 0xF) | (g1 << 4);
                d[3] = (g2 & 0xF) | ((int) (c & 0xF) << 4);
                d[4] = (id << 6) | (int) ((c >> 4) & 0x3F);
                d[5] = d[2] ^ d[3] ^ d[4];
                long data = 0;
                for (int i = 0; i < 6; i++) data |= ((long) (d[i] & 0xFF)) << (8 * i);
                for (int i = 0; i < 2; i++) {
                    long s = p.total;
                    pulseDistance(p, 3456, 1728, 432, 1296, 432, data, 48);
                    if (i == 0) p.padTo(s, 130000, 20000);
                }
                break;
            }
            case "RCA": {
                freq = 56000;
                // Least significant bit first, as Flipper's codes are written (checked against the recorded RCA remotes of the base).
                long data = (a & 0xF) | ((c & 0xFF) << 4) | ((~a & 0xF) << 12) | ((~c & 0xFF) << 16);
                for (int i = 0; i < 2; i++) {
                    long s = p.total;
                    p.mark(4000); p.space(4000);
                    for (int b = 0; b < 24; b++) { p.mark(500); p.space(((data >> b) & 1) == 1 ? 2000 : 1000); }
                    p.mark(500);
                    if (i == 0) p.padTo(s, 64000, 8000);
                }
                break;
            }
            case "Pioneer": {
                freq = 40000;
                long data = (a & 0xFF) | ((~a & 0xFF) << 8) | ((c & 0xFF) << 16) | ((~c & 0xFF) << 24);
                for (int i = 0; i < 2; i++) {
                    long s = p.total;
                    pulseDistance(p, 8500, 4250, 500, 1500, 500, data, 32);
                    if (i == 0) p.padTo(s, 108000, 20000);
                }
                break;
            }
            default:
                throw new UnsupportedOperationException(proto);
        }
        return new Frame(freq, p.done());
    }

    /** NEC: one full frame and one "still held" repeat, like a quick press on the original remote. */
    private static void nec(P p, long data, int bits) {
        long s = p.total;
        pulseDistance(p, 9000, 4500, 560, 1690, 560, data, bits);
        p.padTo(s, 108000, 20000);
        p.mark(9000); p.space(2250); p.mark(560);
    }

    /** Header, then each bit (least significant first) as a short mark and a long (1) or short (0) space, then a stop mark. */
    private static void pulseDistance(P p, int hm, int hs, int bm, int one, int zero, long data, int bits) {
        p.mark(hm); p.space(hs);
        for (int b = 0; b < bits; b++) { p.mark(bm); p.space(((data >> b) & 1) == 1 ? one : zero); }
        p.mark(bm);
    }
}
