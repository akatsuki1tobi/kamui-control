/*
 * Air-conditioner encoders, ported to Java from IRremoteESP8266
 * (https://github.com/crankyoldgit/IRremoteESP8266), Copyright its authors
 * (David Conran and contributors; see the headers of each src/ir_*.cpp there).
 * Changed for KAMUI Control in December 2026: rewritten in Java, one common state for every brand.
 *
 * This file is licensed under the GNU Lesser General Public License, version 2.1.
 * See LICENSES/LGPL-2.1.txt. The rest of KAMUI Control is MIT (see LICENSE).
 */
package com.kamui.control;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Air conditioners whose remote sends the whole setting at once (temperature, mode, fan, swing).
 * Encoders ported from the IRremoteESP8266 library (LGPL-2.1, github.com/crankyoldgit/IRremoteESP8266).
 */
final class Ac {
    private Ac() {}

    static final int AUTO = 0, COOL = 1, DRY = 2, FAN = 3, HEAT = 4;
    static final int FAN_AUTO = 0, FAN_LOW = 1, FAN_MED = 2, FAN_HIGH = 3;
    static final String[] MODES = {"AUTO", "FRIO", "DESUMIDIFICAR", "VENTILAR", "QUENTE"};
    static final String[] FANS = {"AUTO", "BAIXA", "MÉDIA", "ALTA"};

    /** Advanced functions: id and the label on the screen. */
    static final String[][] FEATURES = {
        {"turbo", "TURBO"}, {"eco", "ECONÔMICO"}, {"quiet", "SILENCIOSO"}, {"windfree", "SEM VENTO"}, {"sleep", "SLEEP (NOITE)"},
        {"light", "LUZ DO VISOR"}, {"health", "ÍONS / SAÚDE"}, {"xfan", "SECAR POR DENTRO"}, {"clean", "AUTOLIMPEZA"},
        {"swingh", "ALETA DOS LADOS"}, {"vstep", "MOVER ALETA"}};
    /** Fixed vertical vane positions (1 = top … 5 = bottom). */
    static final String[] VPOS = {"", "ALTO", "MEIO-ALTO", "MEIO", "MEIO-BAIXO", "BAIXO"};

    static String featureLabel(String id) { for (String[] f : FEATURES) if (f[0].equals(id)) return f[1]; return id; }

    /** One-shot actions: no on/off state. */
    static boolean isAction(String id) { return id.equals("clean") || id.equals("vstep"); }

    static final class State {
        boolean power = true, swing;
        int mode = COOL, temp = 24, fan = FAN_AUTO;
        boolean turbo, eco, quiet, windfree, sleep, light = true, health, xfan, swingH;
        int vpos;   // 0 = not fixed, 1..5 top..bottom
        /** What was changed last: some remotes (Whirlpool) say it in the message; one-shot commands use it too. */
        String changed = "power";
        boolean powerChanged = true;

        boolean get(String f) {
            switch (f) {
                case "turbo": return turbo; case "eco": return eco; case "quiet": return quiet; case "windfree": return windfree;
                case "sleep": return sleep; case "light": return light; case "health": return health; case "xfan": return xfan;
                case "swingh": return swingH; default: return false;
            }
        }

        /** Flips a function. Turbo, econômico, silencioso and sem vento exclude each other (like the real remotes). */
        void toggle(String f) {
            boolean v = !get(f);
            if (v && (f.equals("turbo") || f.equals("eco") || f.equals("quiet") || f.equals("windfree"))) { turbo = eco = quiet = windfree = false; }
            switch (f) {
                case "turbo": turbo = v; break; case "eco": eco = v; break; case "quiet": quiet = v; break; case "windfree": windfree = v; break;
                case "sleep": sleep = v; break; case "light": light = v; break; case "health": health = v; break; case "xfan": xfan = v; break;
                case "swingh": swingH = v; break; default: break;
            }
            changed = f;
        }

        String save() {
            return (power ? 1 : 0) + "," + mode + "," + temp + "," + fan + "," + (swing ? 1 : 0) + "," + b(turbo) + "," + b(eco) + "," + b(quiet)
                + "," + b(windfree) + "," + b(sleep) + "," + b(light) + "," + b(health) + "," + b(xfan) + "," + b(swingH) + "," + vpos;
        }
        private static int b(boolean v) { return v ? 1 : 0; }
        static State load(String s) {
            State st = new State();
            try {
                String[] p = s.split(",");
                st.power = p[0].equals("1"); st.mode = Integer.parseInt(p[1]); st.temp = Integer.parseInt(p[2]);
                st.fan = Integer.parseInt(p[3]); st.swing = p[4].equals("1");
                if (p.length >= 15) {
                    st.turbo = p[5].equals("1"); st.eco = p[6].equals("1"); st.quiet = p[7].equals("1"); st.windfree = p[8].equals("1");
                    st.sleep = p[9].equals("1"); st.light = p[10].equals("1"); st.health = p[11].equals("1"); st.xfan = p[12].equals("1");
                    st.swingH = p[13].equals("1"); st.vpos = Integer.parseInt(p[14]);
                }
            } catch (Exception ignored) { }
            return st;
        }
    }

    abstract static class Proto {
        final String id, name;
        final int min, max;
        Proto(String id, String name, int min, int max) { this.id = id; this.name = name; this.min = min; this.max = max; }
        int freq() { return 38000; }
        abstract int[] encode(State s);
        /** Advanced functions this kind of remote has (ids from FEATURES, plus "vpos"). */
        String[] feats() { return new String[0]; }
    }

    // ------------------------------------------------------------------ helpers

    /** Pulse-distance bytes, each byte least or most significant bit first. */
    private static void bytes(Ir.P p, int[] data, int from, int n, int bm, int one, int zero, boolean msb) {
        for (int i = from; i < from + n; i++) bits(p, data[i] & 0xFF, 8, bm, one, zero, msb);
    }

    private static void bits(Ir.P p, long v, int nbits, int bm, int one, int zero, boolean msb) {
        for (int b = 0; b < nbits; b++) {
            int bit = msb ? (int) ((v >> (nbits - 1 - b)) & 1) : (int) ((v >> b) & 1);
            p.mark(bm); p.space(bit == 1 ? one : zero);
        }
    }

    private static int rev8(int b) { return Integer.reverse(b & 0xFF) >>> 24; }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ------------------------------------------------------------------ Coolix (Midea, Springer, Carrier, Komeco…)

    static final class Coolix extends Proto {
        Coolix() { super("coolix", "Coolix (Midea/Springer)", 17, 30); }
        @Override String[] feats() { return new String[]{"turbo", "sleep", "light", "clean", "vstep"}; }
        private static final int[] TEMP = {0b0000, 0b0001, 0b0011, 0b0010, 0b0110, 0b0111, 0b0101, 0b0100, 0b1100, 0b1101, 0b1001, 0b1000, 0b1010, 0b1011};

        @Override int[] encode(State s) {
            long raw;
            if (!s.power) raw = 0xB27BE0L;
            else if ("swing".equals(s.changed)) raw = 0xB26BE0L; // swing toggle (kCoolixSwing)
            else if ("turbo".equals(s.changed)) raw = 0xB5F5A2L;  // kCoolixTurbo (toggle)
            else if ("light".equals(s.changed)) raw = 0xB5F5A5L;  // kCoolixLed (toggle)
            else if ("clean".equals(s.changed)) raw = 0xB5F5AAL;  // kCoolixClean
            else if ("sleep".equals(s.changed)) raw = 0xB2E003L;  // kCoolixSleep (toggle)
            else if ("vstep".equals(s.changed)) raw = 0xB20FE0L;  // kCoolixSwingV: one vane step
            else {
                int mode, temp = TEMP[clamp(s.temp, 17, 30) - 17], fan;
                switch (s.mode) {
                    case COOL: mode = 0b00; break;
                    case DRY: mode = 0b01; break;
                    case HEAT: mode = 0b11; break;
                    case FAN: mode = 0b01; temp = 0b1110; break;
                    default: mode = 0b10;
                }
                boolean autoOnly = s.mode == AUTO || s.mode == DRY;
                switch (s.fan) {
                    case FAN_LOW: fan = autoOnly ? 0b000 : 0b100; break;
                    case FAN_MED: fan = autoOnly ? 0b000 : 0b010; break;
                    case FAN_HIGH: fan = autoOnly ? 0b000 : 0b001; break;
                    default: fan = autoOnly ? 0b000 : 0b101;
                }
                raw = (0xB2L << 16) | ((long) ((fan << 5) | 0x1F) << 8) | ((temp << 4) | (mode << 2));
            }
            Ir.P p = new Ir.P();
            for (int r = 0; r < 2; r++) {
                p.mark(4692); p.space(4416);
                for (int i = 2; i >= 0; i--) {
                    int seg = (int) ((raw >> (8 * i)) & 0xFF);
                    bits(p, seg, 8, 552, 1656, 552, true);
                    bits(p, seg ^ 0xFF, 8, 552, 1656, 552, true);
                }
                p.mark(552); p.space(5244);
            }
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Midea 48-bit

    static final class Midea extends Proto {
        Midea() { super("midea", "Midea", 17, 30); }
        @Override String[] feats() { return new String[]{"turbo", "eco", "quiet", "sleep", "light", "clean"}; }

        @Override int[] encode(State s) {
            int[] b = new int[6];
            int mode;
            switch (s.mode) { case COOL: mode = 0; break; case DRY: mode = 1; break; case HEAT: mode = 3; break; case FAN: mode = 4; break; default: mode = 2; }
            int fan = s.fan; // 0 auto, 1 low, 2 med, 3 high: same numbers
            b[5] = 0xA1;
            b[4] = (s.power ? 0x80 : 0) | (s.sleep ? 0x40 : 0) | (fan << 3) | mode;
            b[3] = 0x40 | (clamp(s.temp, 17, 30) - 17);  // Celsius (bit 6 is always set by real remotes)
            b[2] = 0xFF;
            b[1] = 0xFF;
            int sum = 0;
            for (int i = 1; i <= 5; i++) sum += rev8(b[i]);
            b[0] = rev8((256 - (sum & 0xFF)) & 0xFF);
            long data = 0;
            for (int i = 0; i < 6; i++) data |= ((long) b[i]) << (8 * i);
            if ("swing".equals(s.changed)) data = 0xA201FFFFFF7CL;
            else if ("eco".equals(s.changed)) data = 0xA202FFFFFF7EL;     // kMideaACToggleEcono
            else if ("light".equals(s.changed)) data = 0xA208FFFFFF75L;   // kMideaACToggleLight
            else if ("turbo".equals(s.changed)) data = 0xA209FFFFFF74L;   // kMideaACToggleTurbo
            else if ("clean".equals(s.changed)) data = 0xA20DFFFFFF70L;   // kMideaACToggleSelfClean
            else if ("quiet".equals(s.changed)) data = s.quiet ? 0xA212FFFFFF6EL : 0xA213FFFFFF6FL;
            Ir.P p = new Ir.P();
            for (int k = 0; k < 2; k++) {
                p.mark(4480); p.space(4480);
                for (int i = 5; i >= 0; i--) bits(p, (data >> (8 * i)) & 0xFF, 8, 560, 1680, 560, true);
                p.mark(560); p.space(5600);
                data = ~data;
            }
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Gree (also Elgin, Agratto, Komeco, Kelvinator clones)

    static final class Gree extends Proto {
        Gree() { super("gree", "Gree", 16, 30); }
        @Override String[] feats() { return new String[]{"turbo", "eco", "sleep", "light", "xfan", "swingh", "vpos"}; }

        @Override int[] encode(State s) {
            int[] b = new int[8];
            int mode;
            switch (s.mode) { case COOL: mode = 1; break; case DRY: mode = 2; break; case FAN: mode = 3; break; case HEAT: mode = 4; break; default: mode = 0; }
            int fan = s.mode == DRY ? 1 : s.fan;
            int temp = s.mode == AUTO ? 25 : clamp(s.temp, 16, 30);
            b[0] = mode | ((s.power ? 1 : 0) << 3) | (fan << 4) | ((s.swing ? 1 : 0) << 6) | ((s.sleep ? 1 : 0) << 7);
            b[1] = temp - 16;
            b[2] = (s.turbo ? 0x10 : 0) | (s.light ? 0x20 : 0) | (s.power ? 0x40 : 0) | (s.xfan ? 0x80 : 0); // model YAW1F bit when on
            b[3] = 0x50;
            b[4] = (s.swing ? 0x01 : (s.vpos > 0 ? s.vpos + 1 : 0x00)) | (s.swingH ? 0x10 : 0); // swing auto / fixed position / last
            b[5] = 0x20;
            b[6] = 0;
            int sum = 10;
            for (int i = 0; i < 4; i++) sum += b[i] & 0xF;
            for (int i = 4; i < 7; i++) sum += (b[i] >> 4) & 0xF;
            b[7] = ((sum & 0xF) << 4) | (s.eco ? 0x04 : 0);
            Ir.P p = new Ir.P();
            p.mark(9000); p.space(4500);
            bytes(p, b, 0, 4, 620, 1600, 540, false);
            bits(p, 0b010, 3, 620, 1600, 540, false);
            p.mark(620); p.space(19980);
            bytes(p, b, 4, 4, 620, 1600, 540, false);
            p.mark(620);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ LG (two header variants)

    static final class Lg extends Proto {
        private final boolean v2;
        Lg(boolean v2) { super(v2 ? "lg2" : "lg", v2 ? "LG (tipo 2)" : "LG", 16, 30); this.v2 = v2; }
        @Override String[] feats() { return new String[]{"light", "swingh", "vpos"}; }
        private static final long[] VANE = {0, 0x881309DL, 0x881308CL, 0x881306AL, 0x8813059L, 0x8813048L};

        @Override int[] encode(State s) {
            long raw;
            if (!s.power) raw = 0x88C0051L;
            else if ("swing".equals(s.changed)) raw = 0x8810001L;
            else if ("light".equals(s.changed)) raw = 0x88C00A6L;                              // kLgAcLightToggle
            else if ("swingh".equals(s.changed)) raw = s.swingH ? 0x881316BL : 0x881317CL;     // kLgAcSwingHAuto / Off
            else if ("vpos".equals(s.changed) && s.vpos > 0) raw = VANE[clamp(s.vpos, 1, 5)];
            else {
                int mode;
                switch (s.mode) { case COOL: mode = 0; break; case DRY: mode = 1; break; case FAN: mode = 2; break; case HEAT: mode = 4; break; default: mode = 3; }
                int fan;
                switch (s.fan) { case FAN_LOW: fan = 1; break; case FAN_MED: fan = 2; break; case FAN_HIGH: fan = 4; break; default: fan = 5; }
                int temp = clamp(s.temp, 16, 30) - 15;
                raw = (0x88L << 20) | ((long) mode << 12) | ((long) temp << 8) | ((long) fan << 4);
                int sum = 0;
                long x = raw >> 4;
                for (int i = 0; i < 4; i++) { sum += (int) (x & 0xF); x >>= 4; }
                raw |= sum & 0xF;
            }
            Ir.P p = new Ir.P();
            if (v2) { p.mark(3200); p.space(9900); bits(p, raw, 28, 480, 1600, 550, true); p.mark(480); }
            else { p.mark(8500); p.space(4250); bits(p, raw, 28, 550, 1600, 550, true); p.mark(550); }
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Samsung

    static final class Samsung extends Proto {
        Samsung() { super("samsung", "Samsung", 16, 30); }
        @Override String[] feats() { return new String[]{"turbo", "eco", "quiet", "windfree", "light", "health", "clean", "swingh"}; }

        private static int section(int[] r, int o) {
            int sum = Integer.bitCount(r[o] & 0xFF) + Integer.bitCount(r[o + 1] & 0x0F) + Integer.bitCount((r[o + 2] >> 4) & 0x0F);
            for (int i = 3; i < 7; i++) sum += Integer.bitCount(r[o + i] & 0xFF);
            return (sum ^ 0xFF) & 0xFF;
        }

        private static void sums(int[] r) {
            for (int o = 0; o + 7 <= r.length; o += 7) {
                int s = section(r, o);
                r[o + 1] = (r[o + 1] & 0x0F) | ((s & 0x0F) << 4);
                r[o + 2] = (r[o + 2] & 0xF0) | ((s >> 4) & 0x0F);
            }
        }

        @Override int[] encode(State s) {
            int[] r;
            if (!s.power) {
                r = new int[]{0x02, 0xB2, 0x0F, 0x00, 0x00, 0x00, 0xC0, 0x01, 0xD2, 0x0F, 0x00, 0x00, 0x00, 0x00, 0x01, 0x02, 0xFF, 0x71, 0x80, 0x11, 0xC0};
            } else {
                int[] st = {0x02, 0x92, 0x0F, 0x00, 0x00, 0x00, 0xF0, 0x01, 0x02, 0xAE, 0x71, 0x00, 0x15, 0xF0};
                int mode;
                switch (s.mode) { case COOL: mode = 1; break; case DRY: mode = 2; break; case FAN: mode = 3; break; case HEAT: mode = 4; break; default: mode = 0; }
                int fan;
                if (s.turbo) fan = 7;                                            // Powerful = fan Turbo
                else if (s.quiet || s.eco || s.windfree) fan = 0;                // these force fan Auto
                else if (mode == 0) fan = 6;
                else switch (s.fan) { case FAN_LOW: fan = 2; break; case FAN_MED: fan = 4; break; case FAN_HIGH: fan = 5; break; default: fan = 0; }
                st[6] = (st[6] & 0xCF) | (0b11 << 4);                          // Power1
                st[13] = (st[13] & 0xCF) | (0b11 << 4);                        // Power2
                int sw = s.swing && s.swingH ? 0b100 : s.swing ? 0b010 : s.swingH ? 0b011 : 0b111;
                st[9] = (st[9] & 0x8F) | (sw << 4);                            // Swing V / H / both / off
                int special = s.turbo ? 0b011 : s.windfree ? 0b101 : s.eco ? 0b111 : 0;
                boolean clean = "clean".equals(s.changed);
                st[10] = 0x61 | (special << 1) | (s.light ? 0x10 : 0) | (clean ? 0x80 : 0);
                st[5] = s.quiet ? 0x20 : 0x00;
                st[11] = ((clamp(s.temp, 16, 30) - 16) << 4) | (s.health ? 0x01 : 0) | (clean ? 0x02 : 0);
                st[12] = (st[12] & 0x81) | (fan << 1) | (mode << 4);
                if (s.powerChanged) {
                    r = new int[21];
                    System.arraycopy(st, 0, r, 0, 7);
                    int[] mid = {0x01, 0xD2, 0x0F, 0x00, 0x00, 0x00, 0x00};
                    System.arraycopy(mid, 0, r, 7, 7);
                    System.arraycopy(st, 7, r, 14, 7);
                } else r = st;
            }
            sums(r);
            Ir.P p = new Ir.P();
            p.mark(690); p.space(17844);
            for (int o = 0; o < r.length; o += 7) {
                p.mark(3086); p.space(8864);
                bytes(p, r, o, 7, 586, 1432, 436, false);
                p.mark(586); p.space(2886);
            }
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Whirlpool (Consul, Brastemp)

    static final class Whirlpool extends Proto {
        Whirlpool() { super("whirlpool", "Whirlpool (Consul/Brastemp)", 18, 32); }
        @Override String[] feats() { return new String[]{"turbo", "sleep", "light"}; }

        @Override int[] encode(State s) {
            int[] r = new int[21];
            r[0] = 0x83; r[1] = 0x06;
            int mode;
            switch (s.mode) { case HEAT: mode = 0; break; case COOL: mode = 2; break; case DRY: mode = 3; break; case FAN: mode = 4; break; default: mode = 1; }
            int fan;
            switch (s.fan) { case FAN_HIGH: fan = 1; break; case FAN_MED: fan = 2; break; case FAN_LOW: fan = 3; break; default: fan = 0; }
            if (s.sleep) fan = 3;                       // sleep sets fan low
            if (s.turbo) {                              // "Super": fan high, coldest (or hottest in heat)
                fan = 1;
                if (mode != 0) mode = 2;
            }
            int temp = mode == 1 ? 23 : clamp(s.temp, 18, 32);
            if (s.turbo) temp = mode == 0 ? 32 : 18;
            int cmd;
            switch (s.changed) {
                case "power": cmd = 0x01; break;
                case "mode": cmd = 0x06; break;
                case "fan": cmd = 0x11; break;
                case "swing": cmd = 0x07; break;
                case "light": cmd = 0x00; break;
                case "sleep": cmd = 0x03; break;
                case "turbo": cmd = 0x04; break;
                default: cmd = 0x02;
            }
            boolean toggle = "power".equals(s.changed);
            r[2] = fan | ((toggle ? 1 : 0) << 2) | ((s.sleep ? 1 : 0) << 3) | ((s.swing ? 1 : 0) << 7);
            if (s.turbo) r[5] = 0x90;                   // Super1 + Super2
            r[6] = 0x80 | (s.light ? 0 : 0x20);         // LightOff bit
            r[3] = mode | ((temp - 18) << 4);
            r[8] = (s.swing ? 1 : 0) << 6;
            r[15] = cmd;
            int x = 0;
            for (int i = 2; i < 12; i++) x ^= r[i];
            r[13] = x;
            x = 0;
            for (int i = 14; i < 20; i++) x ^= r[i];
            r[20] = x;
            Ir.P p = new Ir.P();
            p.mark(8950); p.space(4484);
            bytes(p, r, 0, 6, 597, 1649, 533, false);
            p.mark(597); p.space(7920);
            bytes(p, r, 6, 8, 597, 1649, 533, false);
            p.mark(597); p.space(7920);
            bytes(p, r, 14, 7, 597, 1649, 533, false);
            p.mark(597);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ TCL 112-bit (TCL, Philco and other Chinese brands)

    static final class Tcl extends Proto {
        private final boolean tclBit;
        Tcl(boolean tclBit) { super(tclBit ? "tcl" : "tcl2", tclBit ? "TCL" : "TCL (tipo 2)", 16, 31); this.tclBit = tclBit; }
        @Override String[] feats() { return new String[]{"turbo", "eco", "quiet", "light", "health", "swingh", "vpos"}; }

        private static void frame(Ir.P p, int[] r) {
            p.mark(3000); p.space(1650);
            bytes(p, r, 0, 14, 500, 1050, 325, false);
            p.mark(500);
        }

        @Override int[] encode(State s) {
            int[] r = {0x23, 0xCB, 0x26, 0x01, 0x00, 0x24, 0x03, 0x07, 0x40, 0x00, 0x00, 0x00, 0x00, 0x03};
            int mode;
            switch (s.mode) { case HEAT: mode = 1; break; case DRY: mode = 2; break; case COOL: mode = 3; break; case FAN: mode = 7; break; default: mode = 8; }
            int fan;
            switch (s.fan) { case FAN_LOW: fan = 0b010; break; case FAN_MED: fan = 0b011; break; case FAN_HIGH: fan = 0b101; break; default: fan = 0; }
            if (mode == 7 && fan == 0) fan = 0b101;
            if (s.turbo) fan = 0b101;                                   // turbo = fan high + swing on
            int vane = s.swing || s.turbo ? 0b111 : clamp(s.vpos, 0, 5);
            r[5] = (r[5] & ~0xC4) | (s.power ? 0x04 : 0) | (s.light ? 0 : 0x40) | (s.eco ? 0x80 : 0);
            r[6] = mode | (s.health ? 0x10 : 0) | (s.turbo ? 0x20 : 0);
            r[7] = (r[7] & 0xF0) | (31 - clamp(s.temp, 16, 31));
            r[8] = (r[8] & 0xC0) | fan | (vane << 3);
            if (s.swingH) r[12] |= 0x08;
            if (tclBit) r[12] |= 0x80;
            int sum = 0;
            for (int i = 0; i < 13; i++) sum += r[i];
            r[13] = sum & 0xFF;
            Ir.P p = new Ir.P();
            if ("quiet".equals(s.changed)) {                            // quiet goes in a separate "special" message first
                int[] q = {0x23, 0xCB, 0x26, 0x02, 0x00, 0x40 | (s.quiet ? 0x20 : 0), 0, 0, 0, 0, 0, 0, 0, 0};
                int qs = 0x0F;
                for (int i = 0; i < 13; i++) qs += q[i];
                q[13] = qs & 0xFF;
                frame(p, q);
                p.space(100000);
            }
            frame(p, r);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Daikin (ARC433, 35 bytes)

    static final class Daikin extends Proto {
        Daikin() { super("daikin", "Daikin", 10, 32); }
        @Override String[] feats() { return new String[]{"turbo", "eco", "quiet", "xfan", "swingh"}; }

        private static void section(Ir.P p, int[] r, int from, int n) {
            p.mark(3650); p.space(1623);
            bytes(p, r, from, n, 428, 1280, 428, false);
            p.mark(428); p.space(428 + 29000);
        }

        @Override int[] encode(State s) {
            int[] r = new int[35];
            int[] init = {0x11, 0xDA, 0x27, 0x00, 0xC5, 0x00, 0x00, 0x00, 0x11, 0xDA, 0x27, 0x00, 0x42, 0x00, 0x00, 0x00,
                0x11, 0xDA, 0x27, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x06, 0x60, 0x00, 0x00, 0xC0, 0x00, 0x00, 0x00};
            System.arraycopy(init, 0, r, 0, 35);
            int mode;
            switch (s.mode) { case COOL: mode = 3; break; case DRY: mode = 2; break; case HEAT: mode = 4; break; case FAN: mode = 6; break; default: mode = 0; }
            int fan;
            switch (s.fan) { case FAN_LOW: fan = 3; break; case FAN_MED: fan = 5; break; case FAN_HIGH: fan = 7; break; default: fan = 0xA; }
            r[21] = (s.power ? 1 : 0) | 0x08 | (mode << 4);
            r[22] = clamp(s.temp, 10, 32) * 2;
            r[24] = (s.swing ? 0x0F : 0) | (fan << 4);
            r[25] = s.swingH ? 0x0F : 0;
            r[29] = (s.turbo ? 0x01 : 0) | (s.quiet ? 0x20 : 0);
            r[32] = s.eco ? 0x04 : 0;
            r[33] = s.xfan ? 0x02 : 0;   // mould proof (dries the inside)
            r[7] = sum(r, 0, 7); r[15] = sum(r, 8, 7); r[34] = sum(r, 16, 18);
            Ir.P p = new Ir.P();
            bits(p, 0, 5, 428, 1280, 428, false);   // 5-bit zero preamble, no header
            p.mark(428); p.space(428 + 29000);
            section(p, r, 0, 8);
            section(p, r, 8, 8);
            p.mark(3650); p.space(1623);
            bytes(p, r, 16, 19, 428, 1280, 428, false);
            p.mark(428);
            return p.done();
        }
    }

    private static int sum(int[] r, int from, int n) { int s = 0; for (int i = from; i < from + n; i++) s += r[i]; return s & 0xFF; }

    // ------------------------------------------------------------------ Fujitsu (ARRAH2E)

    static final class Fujitsu extends Proto {
        Fujitsu() { super("fujitsu", "Fujitsu", 16, 30); }
        @Override String[] feats() { return new String[]{"quiet", "clean", "swingh", "vstep"}; }

        @Override int[] encode(State s) {
            int[] r;
            if (!s.power || "vstep".equals(s.changed)) {
                int cmd = !s.power ? 0x02 : 0x6C;   // turn off / step vane
                r = new int[]{0x14, 0x63, 0x00, 0x10, 0x10, cmd, (~cmd) & 0xFF};
            } else {
                r = new int[16];
                r[0] = 0x14; r[1] = 0x63; r[3] = 0x10; r[4] = 0x10; r[5] = 0xFE; r[6] = 0x09; r[7] = 0x30;
                int mode;
                switch (s.mode) { case COOL: mode = 1; break; case DRY: mode = 2; break; case FAN: mode = 3; break; case HEAT: mode = 4; break; default: mode = 0; }
                int fan;
                switch (s.fan) { case FAN_HIGH: fan = 1; break; case FAN_MED: fan = 2; break; case FAN_LOW: fan = 3; break; default: fan = 0; }
                if (s.quiet) fan = 4;
                int swing = (s.swing ? 1 : 0) | (s.swingH ? 2 : 0);
                boolean turnOn = "power".equals(s.changed);
                r[8] = (turnOn ? 1 : 0) | ((clamp(s.temp, 16, 30) - 16) << 4);
                r[9] = mode | ("clean".equals(s.changed) ? 0x08 : 0);
                r[10] = fan | (swing << 4);
                r[14] = 0x20;
                int c = 0;
                for (int i = 7; i < 15; i++) c += r[i];
                r[15] = (0 - c) & 0xFF;
            }
            Ir.P p = new Ir.P();
            p.mark(3324); p.space(1574);
            bytes(p, r, 0, r.length, 448, 1182, 390, false);
            p.mark(448);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Hitachi (28 bytes)

    static final class Hitachi extends Proto {
        Hitachi() { super("hitachi", "Hitachi", 16, 32); }
        @Override String[] feats() { return new String[]{"swingh"}; }

        static int checksum(int[] r) {
            int s = 62;
            for (int i = 0; i < r.length - 1; i++) s -= rev8(r[i]);
            return rev8(s & 0xFF);
        }

        @Override int[] encode(State s) {
            int[] r = new int[28];
            int[] head = {0x80, 0x08, 0x0C, 0x02, 0xFD, 0x80, 0x7F, 0x88, 0x48, 0x10};
            System.arraycopy(head, 0, r, 0, 10);
            int mode;
            switch (s.mode) { case HEAT: mode = 3; break; case COOL: mode = 4; break; case DRY: mode = 5; break; case FAN: mode = 0xC; break; default: mode = 2; }
            int temp = mode == 0xC ? 64 : clamp(s.temp, 16, 32);
            int fan;
            switch (s.fan) { case FAN_LOW: fan = 2; break; case FAN_MED: fan = 3; break; case FAN_HIGH: fan = 5; break; default: fan = 1; }
            if (mode == 5) fan = Math.max(2, Math.min(3, fan));   // dry: 2 low speeds only
            if (mode == 0xC) fan = Math.max(2, fan);               // fan mode: no auto
            r[9] = temp == 16 ? 0x90 : 0x10;
            r[10] = rev8(mode);
            r[11] = rev8(temp << 1);
            r[13] = rev8(fan);
            r[14] = 0x60 | (s.swing ? 0x80 : 0);
            r[15] = 0x60 | (s.swingH ? 0x80 : 0);
            r[17] = s.power ? 1 : 0;
            r[24] = 0x80;
            r[27] = checksum(r);
            Ir.P p = new Ir.P();
            p.mark(3300); p.space(1700);
            bytes(p, r, 0, 28, 400, 1250, 500, true);
            p.mark(400);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Panasonic (27 bytes, JKE remote)

    static final class Panasonic extends Proto {
        Panasonic() { super("panasonic", "Panasonic", 16, 30); }
        @Override String[] feats() { return new String[]{"turbo", "quiet", "vpos"}; }

        @Override int[] encode(State s) {
            int[] r = {0x02, 0x20, 0xE0, 0x04, 0x00, 0x00, 0x00, 0x06, 0x02, 0x20, 0xE0, 0x04, 0x00, 0x00, 0x00, 0x80, 0x00, 0x00,
                0x00, 0x0E, 0xE0, 0x00, 0x00, 0x81, 0x00, 0x00, 0x00};
            int mode;
            switch (s.mode) { case COOL: mode = 3; break; case DRY: mode = 2; break; case HEAT: mode = 4; break; case FAN: mode = 6; break; default: mode = 0; }
            int fan;
            switch (s.fan) { case FAN_LOW: fan = 1; break; case FAN_MED: fan = 2; break; case FAN_HIGH: fan = 4; break; default: fan = 7; }
            int temp = mode == 6 ? 27 : clamp(s.temp, 16, 30);
            int vane = s.swing ? 0xF : (s.vpos > 0 ? clamp(s.vpos, 1, 5) : 0xF);
            r[13] = (mode << 4) | (s.power ? 1 : 0);
            r[14] = temp << 1;
            r[16] = ((fan + 3) << 4) | vane;
            r[21] = (s.quiet ? 0x01 : 0) | (s.turbo ? 0x20 : 0);
            r[26] = (sum(r, 0, 26) + 0xF4) & 0xFF;
            Ir.P p = new Ir.P();
            p.mark(3456); p.space(1728);
            bytes(p, r, 0, 8, 432, 1296, 432, false);
            p.mark(432); p.space(10000);
            p.mark(3456); p.space(1728);
            bytes(p, r, 8, 19, 432, 1296, 432, false);
            p.mark(432);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Mitsubishi Electric (144 bits)

    static final class Mitsubishi extends Proto {
        Mitsubishi() { super("mitsubishi", "Mitsubishi", 16, 31); }
        @Override String[] feats() { return new String[]{"quiet", "eco", "swingh", "vpos"}; }

        @Override int[] encode(State s) {
            int[] r = new int[18];
            r[0] = 0x23; r[1] = 0xCB; r[2] = 0x26; r[3] = 0x01;
            int mode, m8;
            switch (s.mode) {
                case COOL: mode = 3; m8 = 0x36; break;
                case DRY: mode = 2; m8 = 0x32; break;
                case HEAT: mode = 1; m8 = 0x30; break;
                case FAN: mode = 7; m8 = 0x37; break;
                default: mode = 4; m8 = 0x30;
            }
            int fan;
            switch (s.fan) { case FAN_LOW: fan = 1; break; case FAN_MED: fan = 2; break; case FAN_HIGH: fan = 4; break; default: fan = 0; }
            if (s.quiet) fan = 5;   // silent
            int vane = s.swing ? 7 : clamp(s.vpos, 0, 5);
            r[5] = s.power ? 0x20 : 0;
            r[6] = mode << 3;
            r[7] = clamp(s.temp, 16, 31) - 16;
            r[8] = (m8 & 0x0F) | ((s.swingH ? 8 : 3) << 4);
            r[9] = fan | (vane << 3) | 0x40 | (fan == 0 ? 0x80 : 0);
            r[14] = s.eco ? 0x20 : 0;
            r[17] = sum(r, 0, 17);
            Ir.P p = new Ir.P();
            for (int k = 0; k < 2; k++) {
                p.mark(3400); p.space(1750);
                bytes(p, r, 0, 18, 450, 1300, 420, false);
                p.mark(440);
                if (k == 0) p.space(15500);
            }
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Toshiba (and Carrier clones)

    static final class Toshiba extends Proto {
        Toshiba() { super("toshiba", "Toshiba", 17, 30); }
        @Override String[] feats() { return new String[]{"turbo", "eco", "vstep"}; }

        private static int[] msg(int len, int b4, int b5, int b6, int b7, int extra) {
            int[] r = new int[len];
            r[0] = 0xF2; r[1] = 0x0D; r[2] = len - 6; r[3] = (~r[2]) & 0xFF;
            r[4] = b4 | (len == 7 ? 0x20 : 0) | (len == 10 ? 0x08 : 0);
            r[5] = b5;
            if (len > 7) { r[6] = b6; r[7] = b7; }
            if (len == 10) r[8] = extra;
            int x = 0;
            for (int i = 0; i < len - 1; i++) x ^= r[i];
            r[len - 1] = x;
            return r;
        }

        private static void frame(Ir.P p, int[] r) {
            for (int k = 0; k < 2; k++) {
                p.mark(4400); p.space(4300);
                bytes(p, r, 0, r.length, 580, 1600, 490, true);
                p.mark(580); p.space(7400);
            }
        }

        @Override int[] encode(State s) {
            Ir.P p = new Ir.P();
            if ("vstep".equals(s.changed) && s.power) {
                frame(p, msg(7, 0x01, 0x00, 0, 0, 0));
                return p.done();
            }
            int mode;
            switch (s.mode) { case COOL: mode = 1; break; case DRY: mode = 2; break; case HEAT: mode = 3; break; case FAN: mode = 4; break; default: mode = 0; }
            if (!s.power) mode = 7;
            int fan;
            switch (s.fan) { case FAN_LOW: fan = 2; break; case FAN_MED: fan = 4; break; case FAN_HIGH: fan = 6; break; default: fan = 0; }
            boolean lng = s.power && (s.turbo || s.eco);
            int b5 = (clamp(s.temp, 17, 30) - 17) << 4;
            frame(p, msg(lng ? 10 : 9, 0x01, b5, mode | (fan << 5), 0, s.turbo ? 0x01 : 0x03));
            if ("swing".equals(s.changed) && s.power) frame(p, msg(7, 0x01, s.swing ? 0x01 : 0x02, 0, 0, 0));
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Haier (YR-W02 remote)

    static final class Haier extends Proto {
        Haier() { super("haier", "Haier", 16, 30); }
        @Override String[] feats() { return new String[]{"turbo", "quiet", "sleep", "health", "swingh", "vpos"}; }
        private static final int[] VANE = {0, 0x1, 0x2, 0x2, 0xA, 0xA};

        @Override int[] encode(State s) {
            int[] r = new int[14];
            int mode;
            switch (s.mode) { case COOL: mode = 1; break; case DRY: mode = 2; break; case HEAT: mode = 4; break; case FAN: mode = 6; break; default: mode = 0; }
            int fan;
            switch (s.fan) { case FAN_HIGH: fan = 1; break; case FAN_MED: fan = 2; break; case FAN_LOW: fan = 3; break; default: fan = 5; }
            boolean tq = mode == 1 || mode == 4;   // turbo & quiet only in cool/heat
            int vane = s.swing ? 0xC : VANE[clamp(s.vpos, 0, 5)];
            if (mode == 4 && vane == 0x2) vane = 0x3;   // heat: no middle, bottom instead
            int button;
            switch (s.changed == null ? "" : s.changed) {
                case "temp": button = 0x00; break;
                case "swing": case "vpos": button = 0x02; break;
                case "swingh": button = 0x03; break;
                case "fan": button = 0x04; break;
                case "mode": button = 0x06; break;
                case "health": button = 0x07; break;
                case "turbo": case "quiet": button = 0x08; break;
                case "sleep": button = 0x0B; break;
                default: button = 0x05;
            }
            r[0] = 0xA6;
            r[1] = vane | ((clamp(s.temp, 16, 30) - 16) << 4);
            r[2] = (s.swingH ? 7 : 0) << 5;
            r[3] = s.health ? 0x02 : 0;
            r[4] = s.power ? 0x40 : 0;
            r[5] = fan << 5;
            r[6] = (tq && s.turbo ? 0x40 : 0) | (tq && s.quiet ? 0x80 : 0);
            r[7] = mode << 5;
            r[8] = s.sleep ? 0x80 : 0;
            r[12] = button;
            r[13] = sum(r, 0, 13);
            Ir.P p = new Ir.P();
            p.mark(3000); p.space(3000);
            p.mark(3000); p.space(4300);
            bytes(p, r, 0, 14, 520, 1650, 650, true);
            p.mark(520);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ Electra (AUX, Electrolux and other OEM splits)

    static final class Electra extends Proto {
        Electra() { super("electra", "Electra (AUX/Electrolux)", 16, 32); }
        @Override String[] feats() { return new String[]{"turbo", "quiet", "light", "clean", "swingh"}; }

        @Override int[] encode(State s) {
            int[] r = new int[13];
            int mode;
            switch (s.mode) { case COOL: mode = 1; break; case DRY: mode = 2; break; case HEAT: mode = 4; break; case FAN: mode = 6; break; default: mode = 0; }
            int fan;
            switch (s.fan) { case FAN_LOW: fan = 3; break; case FAN_MED: fan = 2; break; case FAN_HIGH: fan = 1; break; default: fan = 5; }
            r[0] = 0xC3;
            r[1] = (s.swing ? 0 : 7) | ((clamp(s.temp, 16, 32) - 8) << 3);
            r[2] = (s.swingH ? 0 : 7) << 5;
            r[4] = fan << 5;
            r[5] = (s.turbo ? 0x40 : 0) | (s.quiet ? 0x80 : 0);
            r[6] = mode << 5;
            r[9] = (s.power ? 0x20 : 0) | ("clean".equals(s.changed) ? 0x04 : 0);
            r[11] = "light".equals(s.changed) ? 0x15 : 0x08;
            r[12] = sum(r, 0, 12);
            Ir.P p = new Ir.P();
            p.mark(9166); p.space(4470);
            bytes(p, r, 0, 13, 646, 1647, 547, false);
            p.mark(646);
            return p.done();
        }
    }

    // ------------------------------------------------------------------ registry

    static final List<Proto> ALL = new ArrayList<>(Arrays.asList(
        new Coolix(), new Midea(), new Gree(), new Lg(false), new Lg(true), new Samsung(), new Whirlpool(), new Tcl(true), new Tcl(false),
        new Daikin(), new Fujitsu(), new Hitachi(), new Panasonic(), new Mitsubishi(), new Toshiba(), new Haier(), new Electra()));

    static Proto byId(String id) {
        for (Proto p : ALL) if (p.id.equals(id)) return p;
        return null;
    }

    /** Which encoders to try first for each brand (Brazilian market). Unknown brands try all. */
    static List<Proto> forBrand(String brand) {
        String b = Db.fold(brand);
        String[] ids;
        if (b.contains("daikin")) ids = new String[]{"daikin"};
        else if (b.contains("fujitsu") || b.contains("general")) ids = new String[]{"fujitsu"};
        else if (b.contains("hitachi")) ids = new String[]{"hitachi", "midea", "coolix"};
        else if (b.contains("panasonic") || b.contains("national")) ids = new String[]{"panasonic"};
        else if (b.contains("mitsubishi")) ids = new String[]{"mitsubishi"};
        else if (b.contains("haier")) ids = new String[]{"haier", "gree", "midea"};
        else if (b.contains("toshiba")) ids = new String[]{"toshiba", "coolix", "midea"};
        else if (b.contains("electra") || b.contains("aux")) ids = new String[]{"electra", "midea", "coolix"};
        else if (b.contains("electrolux")) ids = new String[]{"midea", "electra", "coolix", "gree", "tcl", "tcl2"};
        else if (b.contains("springer") || b.contains("carrier") || b.contains("midea") || b.contains("comfee") || b.contains("komeco")) ids = new String[]{"coolix", "midea", "toshiba"};
        else if (b.contains("gree") || b.contains("elgin") || b.contains("agratto") || b.contains("kelvinator") || b.contains("trane")) ids = new String[]{"gree", "coolix", "midea"};
        else if (b.equals("lg") || b.startsWith("lg ")) ids = new String[]{"lg", "lg2"};
        else if (b.contains("samsung")) ids = new String[]{"samsung"};
        else if (b.contains("consul") || b.contains("brastemp") || b.contains("whirlpool")) ids = new String[]{"whirlpool", "midea", "coolix"};
        else if (b.contains("tcl") || b.contains("philco") || b.contains("britania") || b.contains("hq") || b.contains("aiwa")) ids = new String[]{"tcl", "tcl2", "midea", "coolix", "gree"};
        else if (b.contains("hisense")) ids = new String[]{"midea", "coolix", "gree", "tcl", "tcl2"};
        else ids = new String[]{"coolix", "midea", "gree", "tcl", "tcl2", "lg", "lg2", "samsung", "whirlpool", "electra", "haier", "daikin", "fujitsu"};
        List<Proto> l = new ArrayList<>();
        for (String id : ids) l.add(byId(id));
        for (Proto p : ALL) if (!l.contains(p)) l.add(p);
        return l;
    }

    static final String[] BR_BRANDS = {"Springer", "Midea", "Carrier", "Gree", "Elgin", "LG", "Samsung", "Consul", "Brastemp",
        "Electrolux", "Philco", "TCL", "Agratto", "Komeco", "Britânia", "Daikin", "Fujitsu", "Hitachi", "Hisense", "Trane", "Comfee", "Toshiba",
        "Panasonic", "Mitsubishi", "Haier", "Electra", "AUX", "General"};
}
