package com.kamui.control;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** Custom views of the remote screen. */
final class Widgets {
    private Widgets() {}

    interface Press { void press(String key); }

    /** The round arrow pad with OK in the middle. Arrows repeat while held. */
    static final class DPad extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private Ui.Icon[] arrows = {new Ui.Icon("up", Ui.TEXT), new Ui.Icon("right", Ui.TEXT), new Ui.Icon("down", Ui.TEXT), new Ui.Icon("left", Ui.TEXT)};
        private int ring = Ui.KEY, ringDown = Ui.KEY_DOWN, center = 0xFF2E2E33, fg = Ui.TEXT, gap = Ui.BG;
        private final String[] keys = {"up", "right", "down", "left"};
        private final boolean[] has = new boolean[4];
        private final boolean hasOk;
        private final Press press;
        private String down;
        private final Runnable repeat = new Runnable() {
            @Override public void run() {
                if (down != null && !"ok".equals(down)) { press.press(down); postDelayed(this, 140); }
            }
        };

        DPad(Context c, boolean up, boolean right, boolean downKey, boolean left, boolean ok, Press press) {
            super(c);
            has[0] = up; has[1] = right; has[2] = downKey; has[3] = left;
            hasOk = ok;
            this.press = press;
            setContentDescription("Setas e OK");
        }

        /** Colors for the brand-like remotes. */
        DPad colors(int ring, int ringDown, int center, int fg, int gap) {
            this.ring = ring; this.ringDown = ringDown; this.center = center; this.fg = fg; this.gap = gap;
            arrows = new Ui.Icon[]{new Ui.Icon("up", fg), new Ui.Icon("right", fg), new Ui.Icon("down", fg), new Ui.Icon("left", fg)};
            invalidate();
            return this;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f, R = Math.min(w, h) / 2f - 2, ri = R * 0.38f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(ring);
            c.drawCircle(cx, cy, R, p);
            if (down != null && !"ok".equals(down)) {
                int i = idx(down);
                p.setColor(ringDown);
                r.set(cx - R, cy - R, cx + R, cy + R);
                c.drawArc(r, -135 + 90 * i, 90, true, p);
                p.setColor(ring);
                c.drawCircle(cx, cy, ri + Ui.px(6), p);
            }
            p.setColor(gap);
            p.setStrokeWidth(Ui.px(3));
            c.drawCircle(cx, cy, ri + Ui.px(6), p);
            p.setColor("ok".equals(down) ? ringDown : (hasOk ? center : ring));
            c.drawCircle(cx, cy, ri, p);
            if (hasOk) {
                p.setColor(fg);
                p.setTextSize(Math.min(Ui.px(17), ri * 0.55f));
                p.setTextAlign(Paint.Align.CENTER);
                p.setFakeBoldText(true);
                c.drawText("OK", cx, cy + p.getTextSize() * 0.35f, p);
            }
            int s = (int) Math.min(Ui.px(26), (R - ri) * 0.55f);
            float d = (R + ri + Ui.px(6)) / 2f;
            float[][] pos = {{cx, cy - d}, {cx + d, cy}, {cx, cy + d}, {cx - d, cy}};
            for (int i = 0; i < 4; i++) {
                arrows[i].setAlpha(has[i] ? 255 : 60);
                arrows[i].setBounds((int) (pos[i][0] - s / 2f), (int) (pos[i][1] - s / 2f), (int) (pos[i][0] + s / 2f), (int) (pos[i][1] + s / 2f));
                arrows[i].draw(c);
            }
        }

        private int idx(String k) { for (int i = 0; i < 4; i++) if (keys[i].equals(k)) return i; return -1; }

        private String zone(float x, float y) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(getWidth(), getHeight()) / 2f;
            float dx = x - cx, dy = y - cy;
            double dist = Math.sqrt(dx * dx + dy * dy);
            if (dist > R) return null;
            if (dist < R * 0.38f + Ui.px(4)) return hasOk ? "ok" : null;
            String k = Math.abs(dx) > Math.abs(dy) ? (dx > 0 ? "right" : "left") : (dy > 0 ? "down" : "up");
            return has[idx(k)] ? k : null;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down = zone(e.getX(), e.getY());
                    if (down == null) return false;
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    press.press(down);
                    if (!"ok".equals(down)) postDelayed(repeat, 450);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(repeat);
                    down = null;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }
    }

    /** The A–Z strip on the right of the brand list. */
    static final class AzIndex extends View {
        interface Pick { void pick(String letter); }
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String[] letters;
        private final Pick pick;
        private int active = -1;

        AzIndex(Context c, String[] letters, Pick pick) {
            super(c);
            this.letters = letters;
            this.pick = pick;
            p.setTextAlign(Paint.Align.CENTER);
            p.setFakeBoldText(true);
        }

        @Override protected void onDraw(Canvas c) {
            if (letters.length == 0) return;
            float step = getHeight() / (float) letters.length;
            p.setTextSize(Math.min(Ui.px(12), step * 0.8f));
            for (int i = 0; i < letters.length; i++) {
                p.setColor(i == active ? Ui.ACC : Ui.MUTED);
                c.drawText(letters[i], getWidth() / 2f, step * i + step / 2f + p.getTextSize() / 3f, p);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (letters.length == 0) return false;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { active = -1; invalidate(); return true; }
            int i = (int) (e.getY() / (getHeight() / (float) letters.length));
            i = Math.max(0, Math.min(letters.length - 1, i));
            if (i != active) {
                active = i;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                pick.pick(letters[i]);
                invalidate();
            }
            return true;
        }
    }

    /** The old KAMUI logo: red disc, three black blades, green eye. Spins. */
    static final class Mark extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path v = new Path();
        private final float speed;
        private float angle;

        /** @param speed degrees per frame (0 = still). */
        Mark(Context c, float speed) {
            super(c);
            this.speed = speed;
            v.moveTo(50, 44); v.cubicTo(56, 30, 68, 22, 84, 22); v.cubicTo(72, 30, 64, 42, 60, 56); v.close();
            v.moveTo(55.2f, 53); v.cubicTo(64.3f, 65.2f, 65.2f, 79.6f, 57.2f, 93.4f); v.cubicTo(56.3f, 79.1f, 49.9f, 66.1f, 39.8f, 55.7f); v.close();
            v.moveTo(44.8f, 53); v.cubicTo(29.7f, 54.8f, 16.8f, 48.4f, 8.8f, 34.6f); v.cubicTo(21.7f, 41, 36.1f, 41.9f, 50.2f, 38.3f); v.close();
            setContentDescription("KAMUI");
        }

        @Override protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight()) / 100f;
            cv.save();
            cv.translate((getWidth() - 100 * s) / 2f, (getHeight() - 100 * s) / 2f);
            cv.scale(s, s);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.ACC);
            cv.drawCircle(50, 50, 47, p);
            cv.save();
            cv.rotate(angle, 50, 50);
            p.setColor(0xFF050505);
            cv.drawPath(v, p);
            cv.restore();
            p.setColor(Ui.OK);
            cv.drawCircle(50, 50, 5, p);
            cv.restore();
            if (speed != 0 && isShown()) {
                angle = (angle + speed) % 360;
                postInvalidateDelayed(33);
            }
        }
    }

    /** KAMUI Control logo: red seal, white frame, black blades turning around the green eye. */
    static final class Seal extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path v = new Path();
        private final RectF r = new RectF();
        private final float speed;
        private float angle;

        /** @param speed degrees per frame (0 = still). */
        Seal(Context c, float speed) {
            super(c);
            this.speed = speed;
            v.moveTo(50, 44); v.cubicTo(56, 30, 68, 22, 84, 22); v.cubicTo(72, 30, 64, 42, 60, 56); v.close();
            v.moveTo(55.2f, 53); v.cubicTo(64.3f, 65.2f, 65.2f, 79.6f, 57.2f, 93.4f); v.cubicTo(56.3f, 79.1f, 49.9f, 66.1f, 39.8f, 55.7f); v.close();
            v.moveTo(44.8f, 53); v.cubicTo(29.7f, 54.8f, 16.8f, 48.4f, 8.8f, 34.6f); v.cubicTo(21.7f, 41, 36.1f, 41.9f, 50.2f, 38.3f); v.close();
            setContentDescription("KAMUI");
        }

        @Override protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight()) / 100f;
            cv.save();
            cv.translate((getWidth() - 100 * s) / 2f, (getHeight() - 100 * s) / 2f);
            cv.scale(s, s);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.ACC);
            r.set(0, 0, 100, 100);
            cv.drawRoundRect(r, 23, 23, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(0xFFFFFFFF);
            r.set(14, 9, 86, 91);
            cv.drawRoundRect(r, 10, 10, p);
            p.setStyle(Paint.Style.FILL);
            cv.save();
            cv.translate(50, 50);
            cv.rotate(15 + angle);
            cv.scale(0.72f, 0.72f);
            cv.translate(-50, -50);
            p.setColor(0xFF0A0A0B);
            cv.drawPath(v, p);
            cv.restore();
            p.setColor(Ui.OK);
            cv.drawCircle(50, 50, 6.5f, p);
            cv.restore();
            if (speed != 0 && isShown()) {
                angle = (angle + speed) % 360;
                postInvalidateDelayed(33);
            }
        }
    }
}
