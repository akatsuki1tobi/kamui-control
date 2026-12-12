package com.kamui.control;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

import java.util.Locale;

/**
 * "Visual do controle original": body shape, colors and button layout similar to the remotes sold with
 * the most common brands in Brazil. Drawn from scratch (no photos, no logos).
 *
 * Row tokens: a key name ("power", "fan|speed" = first one that exists), "_" = empty slot, "KP" = 123 key that
 * opens a hidden number pad, "NUM:a,b,c" = 1–9 pad with a,b,c on the last row, "DPAD", "VOLCH:a,b" = volume |
 * keys a,b | channel, "COLORS", "MEDIA", "APPS", and for air conditioners "LCD", "ACPOWER", "TEMP".
 * A row starting with "?" only shows the keys that exist (no grey placeholders).
 */
final class Look {
    final String name;
    final int body, key, fg, label, center, power;
    final int width, keySize, pad;
    final float rTop, rBottom;
    final boolean light;
    final String[] rows;

    private Look(String name, int body, int key, int fg, int label, int center, int power, int width, int keySize, int pad,
                 float rTop, float rBottom, boolean light, String... rows) {
        this.name = name; this.body = body; this.key = key; this.fg = fg; this.label = label; this.center = center; this.power = power;
        this.width = width; this.keySize = keySize; this.pad = pad; this.rTop = rTop; this.rBottom = rBottom; this.light = light; this.rows = rows;
    }

    private Look tint(String name, int body, int key) {
        return new Look(name, body, key, fg, label, center, power, width, keySize, pad, rTop, rBottom, light, rows);
    }

    private Look size(int width, float rTop, float rBottom) {
        return new Look(name, body, key, fg, label, center, power, width, keySize, pad, rTop, rBottom, light, rows);
    }

    /** Remote body: soft top-to-bottom shade, thin edge, rounded ends. */
    GradientDrawable shape() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{shade(body, light ? 0.04f : 0.07f), body, shade(body, light ? -0.05f : -0.03f)});
        float t = Ui.px(rTop), b = Ui.px(rBottom);
        g.setCornerRadii(new float[]{t, t, t, t, b, b, b, b});
        g.setStroke(Ui.px(1), light ? 0x30000000 : 0x26FFFFFF);
        return g;
    }

    int keyDown() { return shade(key, light ? -0.1f : 0.1f); }

    static int shade(int c, float f) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        if (f >= 0) { r += (int) ((255 - r) * f); g += (int) ((255 - g) * f); b += (int) ((255 - b) * f); }
        else { r = (int) (r * (1 + f)); g = (int) (g * (1 + f)); b = (int) (b * (1 + f)); }
        return Color.argb(Color.alpha(c), r, g, b);
    }

    // ------------------------------------------------------------------ the templates

    private static final int RED = 0xFFD7263D;

    /** Slim smart remote, rounded ends, few keys, big ring. */
    private static final Look SAMSUNG_SMART = new Look("Samsung (smart)", 0xFF2C2D31, 0xFF18191B, 0xFFEDEDED, 0xFF9A9AA0, 0xFF18191B, RED,
        206, 44, 18, 100, 100, false,
        "power _ KP", "DPAD", "back home play_pause", "VOLCH:mute", "APPS", "?MEDIA");

    private static final Look SAMSUNG_CLASSIC = new Look("Samsung", 0xFF1B1B1E, 0xFF2D2D31, 0xFFEDEDED, 0xFF8E8E93, 0xFF3A3A3F, RED,
        238, 46, 16, 34, 40, false,
        "power _ input", "NUM:subtitle,0,last", "VOLCH:mute", "menu home guide", "DPAD", "back info exit", "COLORS", "MEDIA", "APPS");

    /** Pointer-style remote: rounded "head", scroll wheel in the middle. */
    private static final Look LG_MAGIC = new Look("LG (smart)", 0xFF1D1D20, 0xFF2E2E33, 0xFFEDEDED, 0xFF9A9AA0, 0xFF454549, RED,
        226, 46, 18, 110, 46, false,
        "power _ input", "KP", "VOLCH:mute,home", "DPAD", "back guide settings", "APPS", "COLORS", "?MEDIA");

    private static final Look LG_CLASSIC = new Look("LG", 0xFF19191C, 0xFF2D2D31, 0xFFEDEDED, 0xFF8E8E93, 0xFF3A3A3F, RED,
        236, 46, 16, 30, 46, false,
        "power _ input", "NUM:guide,0,last", "VOLCH:mute,home", "settings menu info", "DPAD", "back _ exit", "COLORS", "MEDIA", "APPS");

    private static final Look PHILIPS = new Look("Philips", 0xFF26272B, 0xFF37383D, 0xFFEDEDED, 0xFF9A9AA0, 0xFF44454A, RED,
        232, 46, 16, 40, 40, false,
        "power _ input", "?MEDIA", "home guide menu", "DPAD", "back info exit", "COLORS", "VOLCH:mute", "NUM:subtitle,0,last", "APPS");

    private static final Look SONY = new Look("Sony", 0xFF141416, 0xFF2A2A2E, 0xFFEDEDED, 0xFF8E8E93, 0xFF3A3A3F, 0xFF2FA84F,
        236, 46, 16, 24, 24, false,
        "input _ power", "NUM:subtitle,0,last", "COLORS", "guide home menu", "DPAD", "back info exit", "VOLCH:mute", "MEDIA", "APPS");

    /** Classic numbered TV remote (Philco, TCL, AOC, Semp, Toshiba, Multilaser, Britânia and the rest). */
    private static final Look CLASSIC = new Look("Clássico", 0xFF18181B, 0xFF2C2C30, 0xFFEDEDED, 0xFF8E8E93, 0xFF3A3A3F, RED,
        236, 46, 16, 28, 28, false,
        "power _ mute", "NUM:last,0,info", "input home menu", "DPAD", "back guide exit", "VOLCH:", "COLORS", "MEDIA", "APPS");

    /** Smart TV remote without numbers (TCL, Philco, AOC… Android/Google TV style). */
    private static final Look SMART = new Look("Smart", 0xFF1E1E21, 0xFF2F2F34, 0xFFEDEDED, 0xFF9A9AA0, 0xFF2F2F34, RED,
        214, 46, 18, 56, 56, false,
        "power _ input", "DPAD", "back home menu", "VOLCH:mute", "APPS", "?MEDIA", "?COLORS");

    private static final Look BOX = new Look("TV box", 0xFF202023, 0xFF313136, 0xFFEDEDED, 0xFF9A9AA0, 0xFF313136, RED,
        196, 44, 16, 60, 60, false,
        "power _ ?mute", "DPAD", "back home menu", "?VOLCH:", "?MEDIA", "?APPS");

    private static final Look RECEIVER = new Look("Receptor", 0xFF1A1A1D, 0xFF2D2D31, 0xFFEDEDED, 0xFF8E8E93, 0xFF3A3A3F, RED,
        236, 46, 16, 30, 30, false,
        "power _ mute", "NUM:last,0,info", "menu guide exit", "DPAD", "back _ ?list", "VOLCH:", "COLORS", "MEDIA");

    private static final Look DVD = new Look("DVD", 0xFF1A1A1D, 0xFF2D2D31, 0xFFEDEDED, 0xFF8E8E93, 0xFF3A3A3F, RED,
        226, 44, 16, 26, 26, false,
        "power _ eject", "MEDIA", "menu ?subtitle info", "DPAD", "back _ ?setup", "?VOLCH:mute", "NUM:_,0,_");

    private static final Look PROJECTOR = new Look("Projetor", 0xFFE9E9E6, 0xFFD3D3CF, 0xFF26262A, 0xFF6E6E72, 0xFFC2C2BE, RED,
        214, 44, 18, 30, 30, true,
        "power _ input", "DPAD", "menu back home", "?VOLCH:mute", "?MEDIA");

    private static final Look SPEAKER = new Look("Som", 0xFF1C1C1F, 0xFF2E2E33, 0xFFEDEDED, 0xFF9A9AA0, 0xFF2E2E33, RED,
        200, 46, 18, 40, 40, false,
        "power _ input", "VOLCH:mute", "?MEDIA", "?DPAD", "?menu back settings");

    /** White split air-conditioner remote with a green LCD (recorded models). */
    static final Look AC = new Look("Ar (split)", 0xFFEDEDEA, 0xFFD6D6D2, 0xFF2A2A2D, 0xFF707074, 0xFFD6D6D2, RED,
        232, 52, 16, 30, 46, true,
        "LCD", "ACPOWER", "TEMP", "mode fan|speed swing", "?timer sleep turbo", "?cool heat dry", "?auto eco light");

    /**
     * Picks the look for a device. {@code digits} = the model has number keys (classic remote);
     * no numbers usually means a smart remote.
     */
    static Look of(String kind, String brand, boolean digits) {
        String b = brand == null ? "" : brand.toLowerCase(Locale.ROOT);
        if (kind == null) return null;
        switch (kind) {
            case "tv": break;
            case "ac": return AC;
            case "box": return BOX;
            case "sat": return RECEIVER;
            case "dvd": case "vcr": return DVD;
            case "projector": return PROJECTOR;
            case "speaker": case "receiver": case "cd": case "car": return SPEAKER;
            default: return null;
        }
        if (b.contains("samsung")) return digits ? SAMSUNG_CLASSIC : SAMSUNG_SMART;
        if (b.equals("lg") || b.startsWith("lg ") || b.contains("goldstar")) return digits ? LG_CLASSIC : LG_MAGIC;
        if (b.contains("philips")) return digits ? PHILIPS : PHILIPS.size(214, 56, 56);
        if (b.contains("sony")) return digits ? SONY : SMART.tint("Sony (smart)", 0xFF141416, 0xFF2A2A2E);
        Look base = digits ? CLASSIC : SMART;
        if (b.contains("philco")) return base.tint("Philco", 0xFF151517, 0xFF2B2B2F);
        if (b.contains("tcl")) return base.tint("TCL", 0xFF1C1C1F, 0xFF2E2E33).size(digits ? 226 : 206, 60, 60);
        if (b.contains("aoc")) return base.tint("AOC", 0xFF1F1F22, 0xFF333338);
        if (b.contains("semp") || b.contains("toshiba")) return base.tint("Semp/Toshiba", 0xFF1A1A1D, 0xFF2E2E32);
        if (b.contains("multilaser")) return base.tint("Multilaser", 0xFF19191B, 0xFF2C2C30);
        if (b.contains("britania") || b.contains("britânia")) return base.tint("Britânia", 0xFF1D1D20, 0xFF303035);
        return base;
    }
}
