package com.kamui.control;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** "Limpo escuro": black background, dark grey round buttons, flat line icons, KAMUI red accents. */
final class Ui {
    private Ui() {}

    static final int BG = 0xFF0A0A0B, CARD = 0xFF161618, KEY = 0xFF232327, KEY_DOWN = 0xFF34343A, LINE = 0xFF2C2C31,
        TEXT = 0xFFF2F2F2, MUTED = 0xFF8E8E93, ACC = 0xFFE5383B, ACC_DARK = 0xFF3A1416, OK = 0xFF3DDC84;

    static float density = 3f;

    static int px(float dp) { return Math.round(dp * density); }

    static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radiusDp));
        return g;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static GradientDrawable stroke(int fill, int line, float radiusDp) {
        GradientDrawable g = round(fill, radiusDp);
        g.setStroke(px(1), line);
        return g;
    }

    /** Background with a touch ripple. */
    static Drawable press(Drawable base) {
        if (Build.VERSION.SDK_INT >= 21) return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), base, null);
        return base;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, float l, float t, float r, float b) {
        p.setMargins(px(l), px(t), px(r), px(b));
        return p;
    }

    static LinearLayout col(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static void tap(View v) { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }

    /** A round key with an icon (or a short text when the icon name is unknown). */
    static FrameLayout key(Context c, String icon, String label, int sizeDp, int color) {
        return key(c, icon, label, sizeDp, sizeDp, color, TEXT, -1);
    }

    /** Key of any size and colors. radiusDp < 0 = round (oval). */
    static FrameLayout key(Context c, String icon, String label, int wDp, int hDp, int color, int fg, float radiusDp) {
        FrameLayout f = new FrameLayout(c);
        GradientDrawable bg = radiusDp < 0 ? oval(color) : round(color, radiusDp);
        boolean darkFg = Color.red(fg) + Color.green(fg) + Color.blue(fg) < 384;
        f.setBackground(Build.VERSION.SDK_INT >= 21 ? new RippleDrawable(ColorStateList.valueOf(darkFg ? 0x26000000 : 0x33FFFFFF), bg, null) : bg);
        f.setClickable(true);
        f.setContentDescription(label);
        int m = Math.min(wDp, hDp);
        if (Icon.has(icon)) {
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(new Icon(icon, fg));
            int padV = px(m * 0.27f), padH = px(m * 0.27f + (wDp - m) / 2f), padT = px(m * 0.27f + (hDp - m) / 2f);
            iv.setPadding(padH, padT, padH, padT);
            f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            float sz = label.length() > 4 ? 11 : 14;
            if (m < 46) sz -= 1.5f;
            TextView t = text(c, label, sz, fg, true);
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(2);
            f.addView(t, new FrameLayout.LayoutParams(-1, -1));
        }
        f.setLayoutParams(new LinearLayout.LayoutParams(px(wDp), px(hDp)));
        return f;
    }

    /** Rounded rectangle key with text (and optional icon on the left). */
    static TextView pill(Context c, String label, int bg) {
        TextView t = text(c, label, 13, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(press(round(bg, 22)));
        t.setPadding(px(14), px(10), px(14), px(10));
        t.setMaxLines(2);
        t.setClickable(true);
        return t;
    }

    static View gap(Context c, float dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(dp), px(dp)));
        return v;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, px(0.6f))));
        return v;
    }

    /** Calls the action now and again every 120 ms while the finger stays down (volume, channel, arrows). */
    static void hold(View v, Runnable action) {
        final Runnable[] loop = new Runnable[1];
        loop[0] = () -> { action.run(); v.postDelayed(loop[0], 140); };
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.setPressed(true);
                    tap(view);
                    action.run();
                    view.postDelayed(loop[0], 450);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.setPressed(false);
                    view.removeCallbacks(loop[0]);
                    return true;
                default:
                    return true;
            }
        });
    }

    // ------------------------------------------------------------------ flat line icons

    static final class Icon extends Drawable {
        private static final String NAMES = " power vol_up vol_dn mute home back menu input up down left right ok play pause play_pause stop next prev ff rew"
            + " plus minus search more settings timer star trash edit add check close cool heat dry fan auto swing bolt info guide"
            + " tv ac box sat projector speaker receiver dvd cd vcr light camera heater purifier vacuum console car switch pc remote"
            + " ch_up ch_dn exit list keypad ir chevron mic wifi clock photo backup search_ir ";
        static boolean has(String n) { return n != null && !n.isEmpty() && NAMES.contains(" " + n + " "); }

        final String name;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();
        final RectF r = new RectF();

        Icon(String name, int color) {
            this.name = name;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            float s = Math.min(w, h);
            c.save();
            c.translate(getBounds().left + (w - s) / 2f, getBounds().top + (h - s) / 2f);
            c.scale(s / 24f, s / 24f);
            p.setStrokeWidth(1.9f);
            p.setStyle(Paint.Style.STROKE);
            drawIcon(c);
            c.restore();
        }

        private void line(Canvas c, float x1, float y1, float x2, float y2) { c.drawLine(x1, y1, x2, y2, p); }

        private void poly(Canvas c, boolean fill, float... xy) {
            path.reset();
            path.moveTo(xy[0], xy[1]);
            for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
            if (fill) { path.close(); p.setStyle(Paint.Style.FILL); }
            c.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
        }

        private void rect(Canvas c, float l, float t, float rr, float b, float rad) { r.set(l, t, rr, b); c.drawRoundRect(r, rad, rad, p); }

        private void circle(Canvas c, float x, float y, float rad, boolean fill) {
            if (fill) p.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, rad, p);
            p.setStyle(Paint.Style.STROKE);
        }

        private void arc(Canvas c, float x, float y, float rad, float start, float sweep) { r.set(x - rad, y - rad, x + rad, y + rad); c.drawArc(r, start, sweep, false, p); }

        private void speakerShape(Canvas c) { poly(c, false, 3, 9, 7, 9, 12, 5, 12, 19, 7, 15, 3, 15, 3, 9); }

        private void drawIcon(Canvas c) {
            switch (name) {
                case "power": arc(c, 12, 13, 7.5f, -60, 300); line(c, 12, 3, 12, 12); break;
                case "plus": case "vol_up": case "ch_up": case "add": line(c, 12, 5, 12, 19); line(c, 5, 12, 19, 12); break;
                case "minus": case "vol_dn": case "ch_dn": line(c, 5, 12, 19, 12); break;
                case "mute": speakerShape(c); line(c, 16, 9, 21, 15); line(c, 21, 9, 16, 15); break;
                case "home": poly(c, false, 4, 11, 12, 4, 20, 11); poly(c, false, 6, 9.5f, 6, 20, 18, 20, 18, 9.5f); break;
                case "back": poly(c, false, 9, 6, 4, 11, 9, 16); path.reset(); path.moveTo(4, 11); path.lineTo(15, 11); path.quadTo(20, 11, 20, 15.5f); path.quadTo(20, 20, 15, 20); path.lineTo(11, 20); c.drawPath(path, p); break;
                case "exit": case "close": line(c, 6, 6, 18, 18); line(c, 18, 6, 6, 18); break;
                case "menu": case "list": line(c, 4, 7, 20, 7); line(c, 4, 12, 20, 12); line(c, 4, 17, 20, 17); break;
                case "input": rect(c, 3, 5, 21, 17, 2); poly(c, false, 9, 20, 15, 20); poly(c, false, 10, 8, 14, 11, 10, 14); break;
                case "up": case "chevron": poly(c, false, 6, 15, 12, 9, 18, 15); break;
                case "down": poly(c, false, 6, 9, 12, 15, 18, 9); break;
                case "left": poly(c, false, 15, 6, 9, 12, 15, 18); break;
                case "right": poly(c, false, 9, 6, 15, 12, 9, 18); break;
                case "ok": case "check": poly(c, false, 5, 12.5f, 10, 17, 19, 7); break;
                case "play": poly(c, true, 8, 5, 19, 12, 8, 19); break;
                case "pause": p.setStrokeWidth(3); line(c, 9, 6, 9, 18); line(c, 15, 6, 15, 18); break;
                case "play_pause": poly(c, true, 4, 6, 11, 12, 4, 18); p.setStrokeWidth(2.4f); line(c, 15, 7, 15, 17); line(c, 19.5f, 7, 19.5f, 17); break;
                case "stop": p.setStyle(Paint.Style.FILL); rect(c, 6, 6, 18, 18, 2); break;
                case "next": poly(c, true, 5, 6, 14, 12, 5, 18); p.setStrokeWidth(2.4f); line(c, 18, 6, 18, 18); break;
                case "prev": poly(c, true, 19, 6, 10, 12, 19, 18); p.setStrokeWidth(2.4f); line(c, 6, 6, 6, 18); break;
                case "ff": poly(c, true, 3, 6, 12, 12, 3, 18); poly(c, true, 12, 6, 21, 12, 12, 18); break;
                case "rew": poly(c, true, 21, 6, 12, 12, 21, 18); poly(c, true, 12, 6, 3, 12, 12, 18); break;
                case "search": circle(c, 10.5f, 10.5f, 6, false); line(c, 15, 15, 20, 20); break;
                case "more": circle(c, 12, 5.5f, 1.3f, true); circle(c, 12, 12, 1.3f, true); circle(c, 12, 18.5f, 1.3f, true); break;
                case "settings": circle(c, 12, 12, 3.2f, false); for (int i = 0; i < 8; i++) { double a = Math.PI * i / 4; line(c, 12 + (float) Math.cos(a) * 6.5f, 12 + (float) Math.sin(a) * 6.5f, 12 + (float) Math.cos(a) * 9, 12 + (float) Math.sin(a) * 9); } circle(c, 12, 12, 6.5f, false); break;
                case "timer": circle(c, 12, 13, 8, false); line(c, 12, 13, 12, 8.5f); line(c, 12, 13, 15, 15); line(c, 9.5f, 2.5f, 14.5f, 2.5f); break;
                case "star": poly(c, false, 12, 3, 14.6f, 9, 21, 9.3f, 16, 13.4f, 17.7f, 20, 12, 16.4f, 6.3f, 20, 8, 13.4f, 3, 9.3f, 9.4f, 9, 12, 3); break;
                case "trash": line(c, 4, 7, 20, 7); poly(c, false, 6, 7, 7, 20, 17, 20, 18, 7); poly(c, false, 9, 7, 9.5f, 4, 14.5f, 4, 15, 7); break;
                case "edit": poly(c, false, 4, 20, 4.8f, 16, 16, 4.8f, 19.2f, 8, 8, 19.2f, 4, 20); break;
                case "cool": for (int i = 0; i < 3; i++) { double a = Math.PI * i / 3; line(c, 12 - (float) Math.cos(a) * 9, 12 - (float) Math.sin(a) * 9, 12 + (float) Math.cos(a) * 9, 12 + (float) Math.sin(a) * 9); } break;
                case "heat": circle(c, 12, 12, 4, false); for (int i = 0; i < 8; i++) { double a = Math.PI * i / 4; line(c, 12 + (float) Math.cos(a) * 6.5f, 12 + (float) Math.sin(a) * 6.5f, 12 + (float) Math.cos(a) * 9.5f, 12 + (float) Math.sin(a) * 9.5f); } break;
                case "dry": path.reset(); path.moveTo(12, 3); path.cubicTo(12, 3, 5, 11, 5, 15); path.cubicTo(5, 19, 8.5f, 21, 12, 21); path.cubicTo(15.5f, 21, 19, 19, 19, 15); path.cubicTo(19, 11, 12, 3, 12, 3); c.drawPath(path, p); break;
                case "fan": circle(c, 12, 12, 1.8f, true); for (int i = 0; i < 3; i++) { c.save(); c.rotate(120 * i, 12, 12); path.reset(); path.moveTo(12, 10); path.cubicTo(9, 3, 15, 2, 15, 6); path.cubicTo(15, 8, 13.5f, 9.5f, 12, 10); c.drawPath(path, p); c.restore(); } break;
                case "auto": poly(c, false, 6, 19, 12, 5, 18, 19); line(c, 8.5f, 14, 15.5f, 14); break;
                case "swing": for (int i = 0; i < 3; i++) { float y = 7 + i * 5; path.reset(); path.moveTo(3, y); path.quadTo(7.5f, y - 3, 12, y); path.quadTo(16.5f, y + 3, 21, y); c.drawPath(path, p); } break;
                case "bolt": poly(c, false, 13, 2, 5, 13.5f, 11, 13.5f, 10, 22, 19, 9.5f, 13, 9.5f, 13, 2); break;
                case "info": circle(c, 12, 12, 9, false); line(c, 12, 11, 12, 17); circle(c, 12, 7.5f, 1.1f, true); break;
                case "guide": rect(c, 3, 5, 21, 19, 2); line(c, 3, 10, 21, 10); line(c, 9, 10, 9, 19); break;
                case "keypad": for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) circle(c, 6 + j * 6, 5 + i * 6, 1.6f, true); circle(c, 12, 21, 1.6f, true); break;
                case "ir": circle(c, 6, 12, 2, true); arc(c, 6, 12, 6, -45, 90); arc(c, 6, 12, 10, -45, 90); arc(c, 6, 12, 14, -40, 80); break;
                // ----- device types
                case "tv": rect(c, 2.5f, 4.5f, 21.5f, 17, 2); line(c, 8, 20.5f, 16, 20.5f); line(c, 12, 17, 12, 20.5f); break;
                case "ac": rect(c, 2.5f, 5, 21.5f, 12.5f, 2.5f); line(c, 6, 10, 18, 10); line(c, 8, 15.5f, 7, 19.5f); line(c, 12, 15.5f, 12, 20); line(c, 16, 15.5f, 17, 19.5f); break;
                case "box": rect(c, 3, 8, 21, 16, 2.5f); circle(c, 7, 12, 1, true); line(c, 13, 12, 18, 12); break;
                case "sat": arc(c, 10, 14, 8, 180, 90); arc(c, 10, 14, 8, 180, -90); line(c, 2, 14, 10, 22); line(c, 10, 14, 15, 9); circle(c, 16, 8, 1.6f, false); line(c, 9, 20, 9, 22); line(c, 6, 22, 13, 22); break;
                case "projector": rect(c, 2.5f, 8, 21.5f, 17, 2.5f); circle(c, 15.5f, 12.5f, 2.8f, false); line(c, 6, 11, 9, 11); line(c, 5, 19.5f, 5, 17); line(c, 19, 19.5f, 19, 17); break;
                case "speaker": rect(c, 6, 2.5f, 18, 21.5f, 2.5f); circle(c, 12, 15, 3.5f, false); circle(c, 12, 7, 1.5f, false); break;
                case "receiver": rect(c, 2.5f, 7, 21.5f, 17, 2); circle(c, 16.5f, 12, 2.8f, false); line(c, 5.5f, 10.5f, 10.5f, 10.5f); line(c, 5.5f, 13.5f, 9, 13.5f); break;
                case "dvd": case "cd": circle(c, 12, 12, 9, false); circle(c, 12, 12, 2.5f, false); if ("dvd".equals(name)) arc(c, 12, 12, 6, 200, 60); break;
                case "vcr": rect(c, 2.5f, 6, 21.5f, 18, 2); circle(c, 8, 12, 2.5f, false); circle(c, 16, 12, 2.5f, false); line(c, 8, 14.5f, 16, 14.5f); break;
                case "light": path.reset(); path.moveTo(9, 17); path.cubicTo(9, 13.5f, 5.5f, 12.5f, 5.5f, 9); path.cubicTo(5.5f, 5.5f, 8.5f, 2.8f, 12, 2.8f); path.cubicTo(15.5f, 2.8f, 18.5f, 5.5f, 18.5f, 9); path.cubicTo(18.5f, 12.5f, 15, 13.5f, 15, 17); path.close(); c.drawPath(path, p); line(c, 9.5f, 20, 14.5f, 20); line(c, 10.5f, 22.3f, 13.5f, 22.3f); break;
                case "camera": rect(c, 2.5f, 7, 21.5f, 19, 2.5f); circle(c, 12, 13, 3.8f, false); poly(c, false, 8, 7, 9.5f, 4, 14.5f, 4, 16, 7); break;
                case "heater": path.reset(); path.moveTo(12, 2.5f); path.cubicTo(17, 7, 19, 11, 19, 14.5f); path.cubicTo(19, 18.5f, 16, 21.5f, 12, 21.5f); path.cubicTo(8, 21.5f, 5, 18.5f, 5, 14.5f); path.cubicTo(5, 11.5f, 7, 9.5f, 8.5f, 8); path.cubicTo(9, 10.5f, 10, 11.5f, 11, 12); path.cubicTo(11, 8, 11.5f, 5, 12, 2.5f); c.drawPath(path, p); break;
                case "purifier": rect(c, 5.5f, 2.5f, 18.5f, 21.5f, 3); for (int i = 0; i < 4; i++) line(c, 8.5f, 6.5f + i * 3, 15.5f, 6.5f + i * 3); break;
                case "vacuum": circle(c, 12, 12, 9, false); circle(c, 12, 12, 2, false); line(c, 6, 7, 18, 7); break;
                case "console": rect(c, 2.5f, 7, 21.5f, 18, 5); line(c, 6, 12.5f, 10, 12.5f); line(c, 8, 10.5f, 8, 14.5f); circle(c, 15.5f, 11, 1.1f, true); circle(c, 17.5f, 14, 1.1f, true); break;
                case "car": poly(c, false, 3, 16, 3, 12, 6, 6.5f, 18, 6.5f, 21, 12, 21, 16, 3, 16); circle(c, 7, 17, 2, false); circle(c, 17, 17, 2, false); line(c, 4, 12, 20, 12); break;
                case "switch": poly(c, false, 4, 8, 18, 8); poly(c, false, 15, 5, 18, 8, 15, 11); poly(c, false, 20, 16, 6, 16); poly(c, false, 9, 13, 6, 16, 9, 19); break;
                case "pc": rect(c, 3, 4, 21, 15, 2); line(c, 9, 20, 15, 20); line(c, 12, 15, 12, 20); break;
                case "mic": rect(c, 9, 2.5f, 15, 14, 3); path.reset(); path.moveTo(5.5f, 11); path.cubicTo(5.5f, 15.5f, 8.5f, 18, 12, 18); path.cubicTo(15.5f, 18, 18.5f, 15.5f, 18.5f, 11); c.drawPath(path, p); line(c, 12, 18, 12, 21.5f); line(c, 8.5f, 21.5f, 15.5f, 21.5f); break;
                case "wifi": circle(c, 12, 19, 1.4f, true); for (int i = 0; i < 3; i++) { float rr = 4.5f + i * 4.2f; c.drawArc(new android.graphics.RectF(12 - rr, 19 - rr, 12 + rr, 19 + rr), 225, 90, false, p); } break;
                case "clock": circle(c, 12, 12, 9, false); line(c, 12, 12, 12, 7); line(c, 12, 12, 15.5f, 14); break;
                case "photo": rect(c, 3, 4.5f, 21, 19.5f, 2.5f); circle(c, 9, 9.5f, 1.8f, false); poly(c, false, 3.5f, 17, 9, 12.5f, 13, 16, 16, 13.5f, 20.5f, 17.5f); break;
                case "backup": poly(c, false, 7, 18, 4.5f, 18, 3, 15.5f, 3.5f, 12.5f, 6, 10.5f, 7.5f, 6.5f, 12, 4.5f, 16, 6, 17.5f, 9.5f, 20.5f, 11, 21, 15, 19, 18, 17, 18); line(c, 12, 11, 12, 20); poly(c, false, 9, 14, 12, 11, 15, 14); break;
                case "search_ir": circle(c, 10.5f, 10.5f, 6, false); line(c, 15, 15, 20, 20); line(c, 10.5f, 7.5f, 10.5f, 13.5f); line(c, 7.5f, 10.5f, 13.5f, 10.5f); break;
                case "remote": rect(c, 7.5f, 2.5f, 16.5f, 21.5f, 3); circle(c, 12, 7, 1.8f, false); line(c, 10, 12, 14, 12); line(c, 10, 15, 14, 15); line(c, 10, 18, 14, 18); break;
                default: break;
            }
        }

        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Icon tinted with a color, for ImageViews. */
    static ImageView icon(Context c, String name, int color, float sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageDrawable(new Icon(name, color));
        iv.setLayoutParams(new LinearLayout.LayoutParams(px(sizeDp), px(sizeDp)));
        return iv;
    }

    static int alpha(int color, float a) { return Color.argb(Math.round(255 * a), Color.red(color), Color.green(color), Color.blue(color)); }
}
