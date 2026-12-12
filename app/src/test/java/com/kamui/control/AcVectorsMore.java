/*
 * Expected values taken from real captures and unit tests of IRremoteESP8266 (LGPL-2.1,
 * https://github.com/crankyoldgit/IRremoteESP8266). This file: LGPL-2.1, see LICENSES/LGPL-2.1.txt.
 */
package com.kamui.control;

import java.util.List;

final class AcVectorsMore {
    static int fails;
    static void eq(String n, String got, String exp) { boolean ok = got.equals(exp); if (!ok) fails++; System.out.println((ok ? "OK   " : "FAIL ") + n + "\n     got " + got + (ok ? "" : "\n     exp " + exp)); }
    static Ac.State st(boolean on, int mode, int temp, int fan, boolean swing, String ch) { return AcVectors.st(on, mode, temp, fan, swing, ch); }
    static String all(int[] p, boolean msb) { List<String> s = AcVectors.segs(p); StringBuilder o = new StringBuilder(); for (String x : s) { if (o.length() > 0) o.append(" | "); o.append(msb ? AcVectors.bytesMsb(x) : AcVectors.bytesLsb(x)); } return o.toString(); }
    static String hex(int... r) { StringBuilder o = new StringBuilder(); for (int v : r) o.append(String.format("%02X ", v & 0xFF)); return o.toString().trim(); }
    static int sum(int[] r, int from, int n) { int s = 0; for (int i = from; i < from + n; i++) s += r[i]; return s & 0xFF; }

    static int run() {
        fails = 0;
        Ac.State s;
        // ---- Fujitsu ARRAH2E (library tests)
        s = st(true, Ac.COOL, 24, Ac.FAN_HIGH, true, "power"); s.swingH = true;
        eq("fujitsu default on", all(new Ac.Fujitsu().encode(s), false), "14 63 00 10 10 FE 09 30 81 01 31 00 00 00 20 FD");
        s = st(true, Ac.FAN, 20, Ac.FAN_MED, false, "temp"); s.swingH = true;
        eq("fujitsu fan20 med swingH", all(new Ac.Fujitsu().encode(s), false), "14 63 00 10 10 FE 09 30 40 03 22 00 00 00 20 4B");
        s = st(true, Ac.COOL, 18, Ac.FAN_AUTO, true, "temp"); s.quiet = true;
        eq("fujitsu cool18 quiet swingV", all(new Ac.Fujitsu().encode(s), false), "14 63 00 10 10 FE 09 30 20 01 14 00 00 00 20 7B");
        eq("fujitsu off", all(new Ac.Fujitsu().encode(st(false, Ac.COOL, 24, 0, false, "power")), false), "14 63 00 10 10 02 FD");
        eq("fujitsu step vane", all(new Ac.Fujitsu().encode(st(true, Ac.COOL, 24, 0, false, "vstep")), false), "14 63 00 10 10 6C 93");

        // ---- Mitsubishi 144
        eq("mitsubishi off cool26 fan1 swing", all(new Ac.Mitsubishi().encode(st(false, Ac.COOL, 26, Ac.FAN_LOW, true, "power")), false),
            "23 CB 26 01 00 00 18 0A 36 79 00 00 00 00 00 00 00 E6 | 23 CB 26 01 00 00 18 0A 36 79 00 00 00 00 00 00 00 E6");

        // ---- Toshiba
        eq("toshiba cool17 high", all(new Ac.Toshiba().encode(st(true, Ac.COOL, 17, Ac.FAN_HIGH, false, "temp")), true),
            "F2 0D 03 FC 01 00 C1 00 C0 | F2 0D 03 FC 01 00 C1 00 C0");
        s = st(true, Ac.AUTO, 22, Ac.FAN_AUTO, false, "turbo"); s.turbo = true;
        eq("toshiba auto22 turbo (long)", all(new Ac.Toshiba().encode(s), true), "F2 0D 04 FB 09 50 00 00 01 58 | F2 0D 04 FB 09 50 00 00 01 58");
        eq("toshiba swing step", all(new Ac.Toshiba().encode(st(true, Ac.COOL, 24, 0, false, "vstep")), true), "F2 0D 01 FE 21 00 21 | F2 0D 01 FE 21 00 21");

        // ---- Haier YR-W02
        s = st(true, Ac.HEAT, 30, Ac.FAN_HIGH, false, "health"); s.vpos = 1;
        eq("haier heat30 high top health-btn", all(new Ac.Haier().encode(s), true), "A6 E1 00 00 40 20 00 80 00 00 00 00 07 6E");

        // ---- Electra (library ConstructKnownState, clean + light-toggle can't both be "changed": check clean)
        s = st(true, Ac.COOL, 24, Ac.FAN_LOW, false, "clean");
        eq("electra cool24 low clean", all(new Ac.Electra().encode(s), false), "C3 87 E0 00 60 00 20 00 00 24 00 08 D6");
        s = st(true, Ac.COOL, 24, Ac.FAN_LOW, false, "light");
        eq("electra light toggle byte", all(new Ac.Electra().encode(s), false).substring(33, 35), "15");

        // ---- Hitachi: checksum against real capture, and a built state
        int[] hc = {0x80, 0x08, 0x0C, 0x02, 0xFD, 0x80, 0x7F, 0x88, 0x48, 0x80, 0x20, 0x04, 0x00, 0x80, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x80, 0x00, 0x00, 0xAC};
        eq("hitachi checksum real", hex(Ac.Hitachi.checksum(hc)), "AC");
        String h = all(new Ac.Hitachi().encode(st(true, Ac.COOL, 16, Ac.FAN_AUTO, false, "temp")), true);
        eq("hitachi cool16 auto (fields)", h.substring(27, 47), "90 20 04 00 80 60 60");

        // ---- Panasonic: checksum formula on real captures, then a built JKE state
        int[] pa = {0x02, 0x20, 0xE0, 0x04, 0x00, 0x00, 0x00, 0x06, 0x02, 0x20, 0xE0, 0x04, 0x00, 0x30, 0x32, 0x80, 0xAF, 0x00, 0x00, 0x06, 0x60, 0x00, 0x00, 0x80, 0x00, 0x06, 0x83};
        eq("panasonic checksum real", hex((sum(pa, 0, 26) + 0xF4) & 0xFF), "83");
        int[] pb = {0x02, 0x20, 0xE0, 0x04, 0x00, 0x00, 0x00, 0x06, 0x02, 0x20, 0xE0, 0x04, 0x00, 0x4E, 0x2E, 0x80, 0xAF, 0x00, 0x00, 0x0E, 0xE0, 0x11, 0x00, 0x01, 0x00, 0x06, 0xB7};
        eq("panasonic checksum real 2", hex((sum(pb, 0, 26) + 0xF4) & 0xFF), "B7");
        String p = all(new Ac.Panasonic().encode(st(true, Ac.COOL, 25, Ac.FAN_AUTO, true, "temp")), false);
        eq("panasonic cool25 auto swing", p, "02 20 E0 04 00 00 00 06 | 02 20 E0 04 00 31 32 80 AF 00 00 0E E0 00 00 81 00 00 " + hex((0x02+0x20+0xE0+0x04+0x06+0x02+0x20+0xE0+0x04+0x31+0x32+0x80+0xAF+0x0E+0xE0+0x81 + 0xF4) & 0xFF));

        // ---- Daikin: checksums vs real, then the library long state with our fields
        int[] dk = {0x11, 0xDA, 0x27, 0x00, 0xC5, 0x00, 0x00, 0xD7, 0x11, 0xDA, 0x27, 0x00, 0x42, 0x00, 0x00, 0x54, 0x11, 0xDA, 0x27, 0x00, 0x00, 0x48, 0x2A, 0x00, 0xB0, 0x00, 0x00, 0x06, 0x60, 0x00, 0x00, 0xC0, 0x00, 0x02, 0x5C};
        eq("daikin checksums real", hex(sum(dk, 0, 7), sum(dk, 8, 7), sum(dk, 16, 18)), "D7 54 5C");
        s = st(false, Ac.HEAT, 21, Ac.FAN_AUTO, false, "xfan"); s.xfan = true;
        String d = all(new Ac.Daikin().encode(s), false);
        // library expectedState with fan 0xB (quiet fan) replaced by our auto 0xA -> byte24 A0, checksum 5C-10 = 4C
        eq("daikin off heat21 mold", d, "11 DA 27 00 C5 00 00 D7 | 11 DA 27 00 42 00 00 54 | 11 DA 27 00 00 48 2A 00 A0 00 00 06 60 00 00 C0 00 02 4C");
        return fails;
    }
}
