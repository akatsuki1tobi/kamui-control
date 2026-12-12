package com.kamui.control;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.kamui.control.Ui.ACC;
import static com.kamui.control.Ui.BG;
import static com.kamui.control.Ui.CARD;
import static com.kamui.control.Ui.KEY;
import static com.kamui.control.Ui.LINE;
import static com.kamui.control.Ui.MUTED;
import static com.kamui.control.Ui.TEXT;
import static com.kamui.control.Ui.px;

/**
 * KAMUI Control, Mi-Control style: Meus controles → Adicionar → tipo de aparelho → marca (A–Z) →
 * teste um controle por vez → o controle. Also: air conditioners built by the app, sequences, home-screen icons, sleep timer.
 */
public class MainActivity extends Activity {

    private FrameLayout root;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Runnable> stack = new ArrayDeque<>();
    private Runnable current;
    private boolean dbReady;
    private String dbError;
    private final List<Runnable> waiting = new ArrayList<>();
    private View irDot;

    static final String[] POPULAR = {"Samsung", "LG", "Philco", "TCL", "Philips", "Sony", "AOC", "Semp", "Panasonic",
        "Multilaser", "Britânia", "Springer", "Midea", "Gree", "Elgin", "Electrolux", "Consul", "Brastemp", "Carrier",
        "Agratto", "Komeco", "Fujitsu", "Daikin", "Hitachi", "Epson", "BenQ", "Xiaomi", "JBL", "Mondial", "Arno",
        "Hisense", "Toshiba", "Sharp", "Pioneer", "Yamaha", "Sky", "Claro", "Roku", "Apple", "Amazon", "Ventisol", "Positivo"};

    // ------------------------------------------------------------------ lifecycle & navigation

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.density = getResources().getDisplayMetrics().density;
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);
        final long started = System.currentTimeMillis();
        final boolean quick = getIntent() != null && (getIntent().hasExtra("remote") || getIntent().hasExtra("macro"));
        current = this::home;
        loading();
        new Thread(() -> {
            try { Rotina.scheduleAll(getApplicationContext(), false); } catch (Throwable ignored) { }
            try { Db.load(this); } catch (Throwable e) { dbError = String.valueOf(e); }
            long wait = quick ? 0 : Math.max(0, 1600 - (System.currentTimeMillis() - started));   // let the logo spin a little
            h.postDelayed(() -> {
                dbReady = true;
                List<Runnable> l = new ArrayList<>(waiting);
                waiting.clear();
                anim = 2;
                if (l.isEmpty() && current != null) current.run();
                for (Runnable r : l) r.run();
            }, wait);
        }).start();
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handle(i);
    }

    private void handle(Intent i) {
        if (i == null) return;
        String rid = i.getStringExtra("remote"), mid = i.getStringExtra("macro");
        i.removeExtra("remote");
        i.removeExtra("macro");
        if (rid != null) whenDb(() -> {
            Store.Remote r = Store.remote(this, rid);
            if (r == null) { toast("Esse controle foi excluído."); goHome(); return; }
            openSaved(r);
        });
        if (mid != null) {
            Store.Macro m = Store.macro(this, mid);
            if (m == null) toast("Esse atalho foi excluído.");
            else whenDb(() -> runMacro(m));
        }
    }

    private void whenDb(Runnable r) {
        if (dbReady) r.run();
        else { waiting.add(r); loading(); }
    }

    /** Page change animation for the next page(): 1 = forward (from the right), -1 = back (from the left), 2 = fade, 0 = none. */
    private int anim;

    private void go(Runnable screen) {
        if (current != null) stack.push(current);
        current = screen;
        anim = 1;
        screen.run();
        anim = 0;
    }

    /** Re-draws the current screen (after a change). */
    /** Same page drawn again after a change: the new one fades in over the old one (no flicker). */
    private void redraw() {
        if (current == null) return;
        if (anim == 0) anim = 3;
        current.run();
        anim = 0;
    }

    private void goHome() {
        stack.clear();
        current = this::home;
        anim = -1;
        current.run();
        anim = 0;
    }

    @Override public void onBackPressed() {
        if (stack.isEmpty()) { super.onBackPressed(); return; }
        current = stack.pop();
        anim = -1;
        current.run();
        anim = 0;
    }

    // ------------------------------------------------------------------ page scaffolding

    /** Puts the new page on screen; slides / fades it in when {@link #anim} asks for it. Redraws of the same page stay instant. */
    private void swapIn(View page) {
        View old = root.getChildCount() > 0 ? root.getChildAt(root.getChildCount() - 1) : null;
        int a = anim;
        anim = 0;
        if (page.getBackground() == null) page.setBackgroundColor(BG);   // opaque, so the old page never shows through
        if (a == 0 || old == null) {
            root.removeAllViews();
            root.addView(page, new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        while (root.getChildCount() > 1) root.removeViewAt(0);   // a page still leaving from a fast double tap
        old.animate().cancel();
        if (a != 3) old.setEnabled(false);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        float w = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        android.view.animation.DecelerateInterpolator ease = new android.view.animation.DecelerateInterpolator(1.8f);
        if (a == 3) {
            page.setAlpha(0f);
            page.animate().alpha(1f).setDuration(150).withEndAction(() -> { if (old.getParent() == root) root.removeView(old); }).start();
            return;
        }
        if (a == 2) {
            page.setAlpha(0f);
            page.setScaleX(0.97f); page.setScaleY(0.97f);
            page.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(ease).start();
            old.animate().alpha(0f).setDuration(200).withEndAction(() -> root.removeView(old)).start();
            return;
        }
        page.setTranslationX(a * w * 0.28f);
        page.setAlpha(0f);
        page.animate().translationX(0f).alpha(1f).setDuration(230).setInterpolator(ease).start();
        old.animate().translationX(-a * w * 0.12f).alpha(0f).setDuration(190).setInterpolator(ease)
            .withEndAction(() -> root.removeView(old)).start();
    }

    private LinearLayout page(CharSequence title, String subtitle, boolean back, View... right) {
        irDot = null;
        shown = null;
        hideKeyboard();
        Crash.where = title + (subtitle == null || subtitle.isEmpty() ? "" : " · " + subtitle);
        LinearLayout outer = Ui.col(this);
        swapIn(outer);
        LinearLayout head = Ui.row(this);
        head.setPadding(px(back ? 4 : 18), px(8), px(10), px(4));
        if (back) {
            FrameLayout k = Ui.key(this, "back", "Voltar", 44, 0x00000000);
            k.setOnClickListener(v -> onBackPressed());
            head.addView(k);
            head.addView(Ui.gap(this, 4));
        }
        LinearLayout tc = Ui.col(this);
        TextView t = Ui.text(this, "", 21, TEXT, true);
        t.setText(title);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        tc.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = Ui.text(this, subtitle, 12.5f, MUTED, false);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            tc.addView(s);
        }
        head.addView(tc, Ui.lp(0, -2, 1));
        for (View r : right) { head.addView(r); head.addView(Ui.gap(this, 4)); }
        outer.addView(head, Ui.lp(-1, px(64)));
        return outer;
    }

    private LinearLayout scroll(LinearLayout outer) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = Ui.col(this);
        body.setPadding(px(16), px(6), px(16), px(28));
        sv.addView(body, new FrameLayout.LayoutParams(-1, -2));
        outer.addView(sv, Ui.lp(-1, 0, 1));
        return body;
    }

    private FrameLayout iconKey(String icon, String label, View.OnClickListener l) {
        FrameLayout k = Ui.key(this, icon, label, 44, 0x00000000);
        k.setOnClickListener(l);
        return k;
    }

    private TextView section(LinearLayout body, String s) {
        TextView t = Ui.text(this, s.toUpperCase(Locale.ROOT), 12, MUTED, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(px(4), px(18), 0, px(8));
        body.addView(t, Ui.lp(-1, -2));
        return t;
    }

    private TextView note(LinearLayout body, String s) {
        TextView t = Ui.text(this, s, 13, MUTED, false);
        t.setLineSpacing(0, 1.15f);
        body.addView(t, Ui.margins(Ui.lp(-1, -2), 4, 6, 4, 6));
        return t;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private AlertDialog.Builder dialog() { return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert); }

    interface Text { void got(String s); }

    private void ask(String title, String initial, String okLabel, Text done) {
        EditText e = field(initial, "");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(px(20), px(8), px(20), 0);
        f.addView(e);
        AlertDialog d = dialog().setTitle(title).setView(f)
            .setPositiveButton(okLabel, (x, y) -> { String s = e.getText().toString().trim(); if (!s.isEmpty()) done.got(s); })
            .setNegativeButton("Cancelar", null).create();
        d.show();
        e.requestFocus();
        e.setSelection(e.getText().length());
        h.postDelayed(() -> { InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE); if (im != null) im.showSoftInput(e, 0); }, 150);
    }

    private EditText field(String text, String hint) {
        EditText e = new EditText(this);
        e.setText(text);
        e.setHint(hint);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTextSize(16);
        e.setSingleLine(true);
        e.setBackground(Ui.stroke(CARD, LINE, 14));
        e.setPadding(px(16), px(12), px(16), px(12));
        return e;
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f == null) return;
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    /** Opening screen: the KAMUI logo spinning while the code base loads. */
    private void loading() {
        irDot = null;
        root.removeAllViews();
        LinearLayout c = Ui.col(this);
        c.setGravity(Gravity.CENTER);
        Widgets.Seal mark = new Widgets.Seal(this, 4f);
        c.addView(mark, Ui.lp(px(150), px(150)));
        SpannableString name = new SpannableString("KAMUI");
        TextView t = Ui.text(this, "", 34, ACC, true);
        t.setText(name);
        t.setLetterSpacing(0.12f);
        t.getPaint().setTextSkewX(-0.12f);
        t.setPadding(0, px(26), 0, 0);
        c.addView(t);
        TextView sub = Ui.text(this, "C O N T R O L", 14, TEXT, true);
        sub.setLetterSpacing(0.25f);
        sub.setPadding(0, px(2), 0, px(30));
        c.addView(sub);
        c.addView(Ui.text(this, "Abrindo a base de controles…", 12.5f, MUTED, false));
        for (int i = 1; i < c.getChildCount(); i++) ((TextView) c.getChildAt(i)).setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(c, new FrameLayout.LayoutParams(-1, -1));
    }

    private static String catShort(String cat) {
        if (cat == null) return "";
        if (cat.startsWith("Ar-")) return "Ar";
        int i = cat.indexOf(" / ");
        return i > 0 ? cat.substring(0, i) : cat;
    }

    private String hhmm(long t) { return new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(t)); }

    private static String thousands(int n) { return String.format(Locale.ROOT, "%,d", n).replace(',', '.'); }

    // ------------------------------------------------------------------ home: "Meus controles"

    private void home() {
        if (dbError != null) {
            LinearLayout body = scroll(page("KAMUI Control", null, false));
            note(body, "Não consegui abrir a base de controles: " + dbError);
            return;
        }
        SpannableString title = new SpannableString("KAMUI Control");
        title.setSpan(new ForegroundColorSpan(ACC), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        String range = Ir.range(this);
        LinearLayout outer = page(title, Ir.has(this) ? "Infravermelho pronto" + (range.isEmpty() ? "" : " · " + range) : "Sem infravermelho neste celular", false,
            iconKey("mic", "Comando de voz", v -> whenDb(this::startVoice)),
            iconKey("search", "Buscar modelo", v -> whenDb(() -> go(this::search))),
            iconKey("settings", "Ajustes", v -> whenDb(() -> go(this::ajustes))));
        LinearLayout head = (LinearLayout) outer.getChildAt(0);
        head.setPadding(px(12), head.getPaddingTop(), head.getPaddingRight(), head.getPaddingBottom());
        head.addView(new Widgets.Seal(this, 0.8f), 0, Ui.margins(Ui.lp(px(34), px(34)), 0, 0, 10, 0));
        LinearLayout body = scroll(outer);

        if (!Ir.has(this)) {
            TextView w = Ui.text(this, "Este celular não tem infravermelho. Dá para ver e montar os controles, mas os sinais só saem num celular com infravermelho (como o Redmi Note 11).", 13.5f, TEXT, false);
            w.setBackground(Ui.round(Ui.ACC_DARK, 14));
            w.setPadding(px(14), px(12), px(14), px(12));
            body.addView(w, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 6));
        }

        if (Crash.has(this)) {
            LinearLayout cr = Ui.col(this);
            cr.setBackground(Ui.round(Ui.ACC_DARK, 14));
            cr.setPadding(px(14), px(12), px(14), px(12));
            cr.addView(Ui.text(this, "O app travou ou fechou sozinho", 15, TEXT, true));
            cr.addView(Ui.text(this, "Eu anotei o que aconteceu. Toque em MANDAR e envie para você mesmo (WhatsApp, e-mail…), depois cole na conversa com o Claude.", 13, TEXT, false));
            LinearLayout bt = Ui.row(this);
            TextView send = Ui.pill(this, "MANDAR", ACC);
            send.setOnClickListener(v -> Crash.share(this));
            TextView del = Ui.pill(this, "APAGAR", KEY);
            del.setOnClickListener(v -> { Crash.clear(this); redraw(); });
            bt.addView(send, Ui.margins(Ui.lp(0, -2, 1), 0, 0, 6, 0));
            bt.addView(del, Ui.margins(Ui.lp(0, -2, 1), 6, 0, 0, 0));
            cr.addView(bt, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 0));
            body.addView(cr, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 6));
        }

        List<Store.Remote> rs = Store.remotes(this);
        long now = System.currentTimeMillis();
        for (Store.Remote r : rs) {
            long at = Store.timer(this, r.id);
            if (at <= now) continue;
            LinearLayout t = Ui.row(this);
            t.setBackground(Ui.round(CARD, 14));
            t.setPadding(px(14), px(10), px(8), px(10));
            t.addView(Ui.icon(this, "timer", ACC, 22));
            TextView tx = Ui.text(this, "  " + r.name + " desliga às " + hhmm(at), 14, TEXT, false);
            t.addView(tx, Ui.lp(0, -2, 1));
            TextView cancel = Ui.pill(this, "CANCELAR", KEY);
            cancel.setTextSize(12);
            cancel.setOnClickListener(v -> { Store.cancelTimer(this, r.id); toast("Timer cancelado."); redraw(); });
            t.addView(cancel);
            body.addView(t, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 4));
        }

        section(body, "Meus controles");
        if (rs.isEmpty()) {
            LinearLayout e = Ui.col(this);
            e.setGravity(Gravity.CENTER_HORIZONTAL);
            e.setBackground(Ui.round(CARD, 18));
            e.setPadding(px(20), px(26), px(20), px(26));
            e.addView(Ui.icon(this, "remote", MUTED, 54));
            TextView t1 = Ui.text(this, "Nenhum controle ainda", 16, TEXT, true);
            t1.setPadding(0, px(10), 0, px(4));
            e.addView(t1);
            TextView t2 = Ui.text(this, "Toque em Adicionar controle, escolha o aparelho e a marca, e teste até o aparelho responder.", 13, MUTED, false);
            t2.setGravity(Gravity.CENTER);
            e.addView(t2);
            body.addView(e, Ui.lp(-1, -2));
        } else {
            List<View> cards = new ArrayList<>();
            for (Store.Remote r : rs) cards.add(remoteCard(r));
            grid(body, cards, 2, 10);
        }

        TextView add = Ui.pill(this, "+  Adicionar controle", ACC);
        add.setTextSize(16);
        add.setPadding(px(16), px(15), px(16), px(15));
        add.setOnClickListener(v -> whenDb(() -> go(this::categories)));
        body.addView(add, Ui.margins(Ui.lp(-1, -2), 0, 14, 0, 0));

        section(body, "Atalhos");
        List<Store.Macro> ms = Store.macros(this);
        if (ms.isEmpty()) note(body, "Junte vários botões num toque só. Ex.: ligar a TV, ligar o som e pôr no canal. Dá para criar um ícone na tela inicial do celular.");
        for (Store.Macro m : ms) body.addView(macroRow(m), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        TextView nm = Ui.pill(this, "+  Nova sequência", KEY);
        nm.setOnClickListener(v -> whenDb(() -> { Store.Macro m = new Store.Macro(); m.name = "Minha sequência"; go(() -> macroEdit(m)); }));
        body.addView(nm, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));

        section(body, "Rotinas (por horário)");
        List<Rotina.R> rots = Rotina.all(this);
        if (rots.isEmpty()) note(body, "O celular aperta os botões sozinho na hora marcada. Ex.: 22:00 todo dia — ligar o ar do quarto no frio 23°.");
        for (Rotina.R ro : rots) body.addView(rotinaRow(ro), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        TextView nr = Ui.pill(this, "+  Nova rotina", KEY);
        nr.setOnClickListener(v -> whenDb(() -> go(() -> rotinaEdit(null))));
        body.addView(nr, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        TextView aj = Ui.pill(this, "Ajustes: widget, notificação, voz, TV pelo Wi-Fi, backup", CARD);
        aj.setTextSize(12.5f);
        aj.setOnClickListener(v -> whenDb(() -> go(this::ajustes)));
        body.addView(aj, Ui.margins(Ui.lp(-1, -2), 0, 18, 0, 0));

        if (dbReady && dbError == null) {
            TextView f = Ui.text(this, thousands(Db.totalModels) + " controles e " + thousands(Db.totalButtons) + " botões na base", 12, MUTED, false);
            f.setGravity(Gravity.CENTER);
            f.setPadding(0, px(22), 0, 0);
            body.addView(f, Ui.lp(-1, -2));
        }
    }

    private void grid(LinearLayout body, List<View> items, int cols, float gapDp) {
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = Ui.row(this);
                row.setGravity(Gravity.TOP);
                body.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, gapDp));
            }
            LinearLayout.LayoutParams p = Ui.lp(0, -2, 1);
            if (i % cols != cols - 1) p.rightMargin = px(gapDp);
            row.addView(items.get(i), p);
        }
        if (row != null) for (int k = items.size() % cols; k != 0 && k < cols; k++) {
            LinearLayout.LayoutParams p = Ui.lp(0, 1, 1);
            if (k != cols - 1) p.rightMargin = px(gapDp);
            row.addView(new View(this), p);
        }
    }

    private View remoteCard(Store.Remote r) {
        LinearLayout c = Ui.col(this);
        c.setBackground(Ui.press(Ui.round(CARD, 18)));
        c.setPadding(px(14), px(14), px(14), px(14));
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(Ui.oval(KEY));
        Bitmap ph = Custom.photo(this, r, 160);
        if (ph != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(ph);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ic.setClipToOutline(true);
            ic.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else ic.addView(Ui.icon(this, r.wifi != null && !r.wifi.isEmpty() ? "wifi" : r.kind, r.ac != null ? ACC : TEXT, 24), new FrameLayout.LayoutParams(px(24), px(24), Gravity.CENTER));
        c.addView(ic, Ui.lp(px(44), px(44)));
        TextView n = Ui.text(this, r.name, 15, TEXT, true);
        n.setMaxLines(2);
        n.setPadding(0, px(10), 0, px(2));
        c.addView(n);
        String sub = r.brand + " · " + catShort(r.cat);
        long at = Store.timer(this, r.id);
        if (at > System.currentTimeMillis()) sub += " · desliga " + hhmm(at);
        TextView s = Ui.text(this, sub, 12, MUTED, false);
        s.setMaxLines(2);
        c.addView(s);
        c.setOnClickListener(v -> whenDb(() -> go(() -> remoteScreen(r))));
        c.setOnLongClickListener(v -> { whenDb(() -> remoteMenu(r)); return true; });
        return c;
    }

    // ------------------------------------------------------------------ add: device type

    private void categories() {
        LinearLayout body = scroll(page("Adicionar controle", "Escolha o tipo de aparelho", true));
        body.addView(settingRow("wifi", "TV pelo Wi-Fi", "Samsung, LG ou Roku: sem apontar, de qualquer cômodo", v -> go(this::wifiAdd)), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 12));
        List<View> tiles = new ArrayList<>();
        for (Db.Cat c : Db.cats) {
            LinearLayout t = Ui.col(this);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setBackground(Ui.press(Ui.round(CARD, 18)));
            t.setPadding(px(6), px(16), px(6), px(14));
            FrameLayout ic = new FrameLayout(this);
            ic.setBackground(Ui.oval(KEY));
            ic.addView(Ui.icon(this, c.kind, "ac".equals(c.kind) ? ACC : TEXT, 28), new FrameLayout.LayoutParams(px(28), px(28), Gravity.CENTER));
            t.addView(ic, Ui.lp(px(54), px(54)));
            TextView n = Ui.text(this, c.name, 13, TEXT, true);
            n.setGravity(Gravity.CENTER);
            n.setMaxLines(2);
            n.setPadding(0, px(8), 0, px(2));
            t.addView(n);
            t.addView(Ui.text(this, thousands(c.models) + " controles", 11, MUTED, false));
            t.setOnClickListener(v -> go(() -> brands(c)));
            tiles.add(t);
        }
        grid(body, tiles, 3, 10);
    }

    // ------------------------------------------------------------------ brand list with A–Z

    static final class BrandItem {
        String name; Db.Brand brand; boolean acOnly, any;
        int count() { return brand == null ? 0 : brand.models.size(); }
    }

    private static String bkey(String s) { return Db.fold(s).replace(" ", ""); }

    private List<BrandItem> brandItems(Db.Cat cat) {
        List<BrandItem> l = new ArrayList<>();
        Set<String> have = new HashSet<>();
        for (Db.Brand b : cat.brands) {
            BrandItem it = new BrandItem(); it.name = b.name; it.brand = b; l.add(it); have.add(bkey(b.name));
        }
        if ("ac".equals(cat.kind)) for (String n : Ac.BR_BRANDS) {
            if (have.contains(bkey(n))) continue;
            BrandItem it = new BrandItem(); it.name = n; it.acOnly = true; l.add(it);
        }
        Collections.sort(l, (a, b) -> Db.fold(a.name).compareTo(Db.fold(b.name)));
        return l;
    }

    private static String letter(String name) {
        String f = Db.fold(name).trim();
        if (f.isEmpty()) return "#";
        char ch = Character.toUpperCase(f.charAt(0));
        return ch >= 'A' && ch <= 'Z' ? String.valueOf(ch) : "#";
    }

    private void brands(Db.Cat cat) {
        LinearLayout outer = page(cat.name, "Escolha a marca", true);
        final List<BrandItem> all = brandItems(cat);
        EditText q = field("", "Buscar marca");
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        outer.addView(q, Ui.margins(Ui.lp(-1, -2), 16, 4, 16, 8));
        FrameLayout box = new FrameLayout(this);
        outer.addView(box, Ui.lp(-1, 0, 1));
        final BrandItem any = new BrandItem();
        any.name = "Não sei a marca"; any.any = true;
        final List<Object> items = new ArrayList<>();   // String = letter heading, "\u0001…" = note, BrandItem = row
        final Map<String, Integer> heads = new LinkedHashMap<>();
        final ListView lv = lazyList(items, i -> {
            Object o = items.get(i);
            if (o == any) {
                LinearLayout w = Ui.col(this);
                w.setPadding(0, px(6), 0, px(6));
                w.addView(settingRow("search_ir", "Não sei a marca — descobrir sozinho", "Testa os controles de todas as marcas, um por vez, até o aparelho reagir", v -> pair(cat, any, null)), Ui.lp(-1, -2));
                return w;
            }
            if (o instanceof BrandItem) return brandRow(cat, (BrandItem) o);
            String s = (String) o;
            if (s.startsWith("\u0001")) { LinearLayout w = Ui.col(this); note(w, s.substring(1)); return w; }
            return brandHead(s);
        });
        lv.setPadding(px(16), 0, px(30), px(24));
        box.addView(lv, new FrameLayout.LayoutParams(-1, -1));
        Runnable fill = () -> {
            items.clear();
            heads.clear();
            String f = Db.fold(q.getText().toString()).trim();
            if (f.isEmpty()) {
                items.add(any);
                List<BrandItem> pop = new ArrayList<>();
                for (String p : POPULAR) for (BrandItem it : all) if (bkey(it.name).equals(bkey(p))) pop.add(it);
                if (!pop.isEmpty()) {
                    heads.put("★", items.size());
                    items.add("Mais usadas no Brasil");
                    items.addAll(pop);
                }
            }
            String last = null;
            int shown = 0;
            for (BrandItem it : all) {
                if (!f.isEmpty() && !Db.fold(it.name).contains(f)) continue;
                String l = letter(it.name);
                if (!l.equals(last)) { heads.put(l, items.size()); items.add(l); last = l; }
                items.add(it);
                shown++;
            }
            if (shown == 0) items.add("\u0001Nenhuma marca com esse nome. Tente outro jeito de escrever, ou use a busca de modelo na tela inicial.");
            ((BaseAdapter) lv.getAdapter()).notifyDataSetChanged();
            lv.setSelection(0);
        };
        fill.run();
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { h.removeCallbacks(fill); h.postDelayed(fill, 200); }
        });
        final List<String> letters = new ArrayList<>();
        letters.add("★");
        for (char ch = 'A'; ch <= 'Z'; ch++) letters.add(String.valueOf(ch));
        letters.add("#");
        Widgets.AzIndex az = new Widgets.AzIndex(this, letters.toArray(new String[0]), l -> {
            Integer p = null;
            for (int k = letters.indexOf(l); k < letters.size() && p == null; k++) p = heads.get(letters.get(k));
            if (p != null) lv.setSelection(p);
        });
        box.addView(az, new FrameLayout.LayoutParams(px(26), -1, Gravity.END));
    }

    interface RowMaker { View make(int i); }

    /** A list that only builds the rows that are on screen (long lists used to freeze the phone). */
    private ListView lazyList(final List<?> items, final RowMaker mk) {
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0));
        lv.setCacheColorHint(0);
        lv.setClipToPadding(false);
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, android.view.ViewGroup parent) { return mk.make(i); }
        });
        return lv;
    }

    private View brandHead(String s) {
        TextView t = Ui.text(this, s, 13, ACC, true);
        t.setPadding(px(4), px(16), 0, px(6));
        return t;
    }

    private View brandRow(Db.Cat cat, BrandItem it) {
        LinearLayout wrap = Ui.col(this);
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.press(Ui.round(0x00000000, 10)));
        r.setPadding(px(6), px(13), px(4), px(13));
        r.addView(Ui.text(this, it.name, 16, TEXT, false), Ui.lp(0, -2, 1));
        String c = it.acOnly ? "controle completo" : it.count() + (it.count() == 1 ? " controle" : " controles");
        if (!it.acOnly && "ac".equals(cat.kind)) c += " + completo";
        r.addView(Ui.text(this, c, 12, MUTED, false));
        r.addView(Ui.icon(this, "right", MUTED, 18));
        r.setOnClickListener(v -> pair(cat, it, null));
        wrap.addView(r, Ui.lp(-1, -2));
        wrap.addView(Ui.divider(this));
        return wrap;
    }

    // ------------------------------------------------------------------ pairing: one remote at a time

    static final class Cand {
        String label, detail;
        Db.Model model;
        Ac.Proto ac;
        Db.Btn test, second;
        String secondKey;
        List<Db.Btn> bs;          // the model's own recorded buttons
        int uses;                 // how many remotes of the brand send this same test signal
        String brandName;
        boolean fallback;         // does not have the chosen key, tested with LIGA
    }

    static final class PairState {
        List<Cand> raw;           // every remote of the brand (one per model), most common first
        List<Cand> list;          // what gets tested: one per different signal
        int i, stage;             // 0: press the test key · 1: did it respond? · 2: second key · 3: did that respond?
        boolean auto;
        int autoSent = -1;
        Object autoToken;
        String replaceId;         // "Trocar modelo" of a saved remote
        Db.Cat cat;
        BrandItem brand;
        Runnable screen;
        Boolean on;               // the device was on when the test started (null = not asked yet)
        String key;               // button used in the test (null = still choosing)
        int speed = 2;            // automatic test: 1 fast · 2 normal · 3 slow
    }

    private static int srcRank(Db.Model m) {
        String s = m.info.optString("s");
        if (s.startsWith("Flipper-IRDB (")) return 1;
        if (s.startsWith("LIRC")) return 2;
        return 0;
    }

    private static final String[] SECOND = {"vol_up", "ch_up", "temp_up", "mode", "up", "ok", "menu", "play", "mute", "speed", "swing", "fan", "vol_dn"};

    /** Buttons offered for the test when the device is on: key, name, why. The quick ones first. */
    private static final String[][] TEST_KEYS = {
        {"vol_up", "VOL +", "O volume muda na hora na tela — o teste mais rápido"},
        {"vol_dn", "VOL −", "Igual ao VOL +, baixando o som"},
        {"mute", "MUDO", "O som corta na hora"},
        {"ch_up", "CANAL +", "Troca de canal (TV, receptor)"},
        {"menu", "MENU", "Abre o menu na tela"},
        {"up", "SETA ▲", "Mexe no menu ou na tela"},
        {"play", "PLAY", "Toca ou pausa (DVD, som)"},
        {"speed", "VELOCIDADE", "Ventilador: muda a velocidade"},
        {"swing", "OSCILAR", "Ventilador: começa a girar"},
        {"temp_up", "TEMP +", "Ar-condicionado: apita e muda a temperatura"},
        {"power", "DESLIGAR", "Desliga o aparelho (para ligar de novo pode demorar)"},
    };

    private static final int[] SPEED_MS = {0, 1500, 3000, 8000};

    /** Every remote of the brand, with its buttons, sorted by how common its LIGA code is in the brand. */
    private List<Cand> candidates(Db.Cat cat, BrandItem it) throws Exception {
        if (it.any) return anyCandidates(cat);
        List<Cand> l = new ArrayList<>();
        if ("ac".equals(cat.kind)) for (Ac.Proto p : Ac.forBrand(it.name)) {
            Cand c = new Cand();
            c.ac = p;
            c.label = "Controle completo · " + p.name;
            c.detail = "O app monta o sinal inteiro (temperatura, modo, ventilação)";
            l.add(c);
        }
        if (it.brand != null) l.addAll(sortByUse(modelCands(it.brand, it.brand.models)));
        return l;
    }

    private List<Cand> modelCands(Db.Brand br, List<Db.Model> ms) throws Exception {
        List<Cand> l = new ArrayList<>();
        for (Db.Model m : ms) {
            List<Db.Btn> bs = Db.own(m);
            if (bs.isEmpty()) continue;
            Cand c = new Cand();
            c.model = m;
            c.bs = bs;
            c.brandName = br.name;
            c.label = m.label;
            l.add(c);
        }
        return l;
    }

    /** Most common LIGA code of the brand first (that is the remote most of its devices use). */
    private static List<Cand> sortByUse(List<Cand> l) {
        Map<String, Integer> n = new HashMap<>();
        for (Cand c : l) { Db.Btn p = Db.find(c.bs, "power"); if (p != null) inc(n, p.sigKey()); }
        for (Cand c : l) { Db.Btn p = Db.find(c.bs, "power"); c.uses = p == null ? 0 : n.get(p.sigKey()); }
        Collections.sort(l, (a, b) -> a.uses != b.uses ? b.uses - a.uses
            : service(a.model) != service(b.model) ? (service(a.model) ? 1 : -1)
            : srcRank(a.model) != srcRank(b.model) ? srcRank(a.model) - srcRank(b.model) : b.model.buttons - a.model.buttons);
        return l;
    }

    /** "Não sei a marca": the most used brands first, up to 12 remotes per brand (3 different signals are tested). */
    private List<Cand> anyCandidates(Db.Cat cat) throws Exception {
        List<Cand> l = new ArrayList<>();
        if ("ac".equals(cat.kind)) for (Ac.Proto p : Ac.ALL) {
            Cand c = new Cand();
            c.ac = p;
            c.label = "Ar completo · " + p.name;
            c.detail = "Tipo de sinal usado por várias marcas";
            l.add(c);
        }
        List<Db.Brand> bl = new ArrayList<>(cat.brands);
        Collections.sort(bl, (a, b) -> {
            int pa = popIndex(a.name), pb = popIndex(b.name);
            if (pa != pb) return pa - pb;
            return b.models.size() - a.models.size();
        });
        for (Db.Brand br : bl) {
            List<Cand> one = sortByUse(modelCands(br, br.models));
            for (int k = 0; k < one.size() && k < 12; k++) {
                Cand c = one.get(k);
                c.label = br.name + " — " + c.model.label;
                l.add(c);
            }
            if (l.size() > 2500) break;
        }
        return l;
    }

    /** Technician remotes (factory menus): never offered first. */
    private static boolean service(Db.Model m) {
        String s = Db.fold(m.label);
        return s.contains("service") || s.contains("servico") || s.contains("factory") || s.contains("fabrica");
    }

    private static int popIndex(String brand) {
        for (int i = 0; i < POPULAR.length; i++) if (bkey(POPULAR[i]).equals(bkey(brand))) return i;
        return 999;
    }

    /** The test list for the chosen key: one remote per different signal, the most common first. */
    private List<Cand> arrange(PairState st) {
        String key = st.key;
        List<Cand> out = new ArrayList<>(), rest = new ArrayList<>();
        Map<String, Integer> uses = new HashMap<>();
        for (Cand r : st.raw) {
            if (r.ac != null) continue;
            Db.Btn t = Db.find(r.bs, key);
            if (t != null) inc(uses, r.brandName + "|" + t.sigKey());
        }
        Set<String> seen = new HashSet<>();
        Map<String, Integer> perBrand = new HashMap<>();
        for (Cand r : st.raw) {
            if (r.ac != null) {
                Cand c = new Cand();
                c.ac = r.ac; c.label = r.label; c.detail = r.detail;
                c.secondKey = "temp_up".equals(key) ? "TEMP −" : "TEMP +";
                out.add(c);
                continue;
            }
            Db.Btn t = Db.find(r.bs, key);
            boolean fb = false;
            if (t == null && !"power".equals(key)) { t = Db.find(r.bs, "power"); fb = true; }
            if (t == null) continue;
            if (!seen.add(t.sigKey())) continue;
            if (st.brand.any) {
                int n = get0(perBrand, r.brandName);
                if (n >= 3) continue;
                perBrand.put(r.brandName, n + 1);
            }
            Cand c = new Cand();
            c.model = r.model; c.bs = r.bs; c.brandName = r.brandName; c.label = r.label;
            c.test = t; c.fallback = fb;
            c.uses = fb ? 0 : Math.max(1, get0(uses, r.brandName + "|" + t.sigKey()));
            String sz = tvSizes(r.model);
            c.detail = buttonsText(r.model) + " · teste com " + lbl(t.key, t)
                + (c.uses > 1 ? "\nCódigo usado por " + c.uses + " controles da base" : "")
                + (fb ? "\nEste não tem " + keyName(key) + ": testa com LIGA" : "")
                + (sz.isEmpty() ? "" : "\n" + sz);
            String[] order = "vol_up".equals(key) ? new String[]{"vol_dn", "mute"} : "vol_dn".equals(key) ? new String[]{"vol_up", "mute"} : new String[0];
            for (String[] ks : new String[][]{order, SECOND}) for (String k : ks) {
                if (c.second != null || k.equals(t.key)) continue;
                Db.Btn s = Db.find(r.bs, k);
                if (s != null && !s.sigKey().equals(t.sigKey())) { c.second = s; c.secondKey = lbl(s.key, s); }
            }
            if (c.second == null) for (Db.Btn s : r.bs) if (!s.sigKey().equals(t.sigKey())) { c.second = s; c.secondKey = lbl(s.key, s); break; }
            (fb ? rest : out).add(c);
            if (out.size() + rest.size() >= 450) break;
        }
        if (!st.brand.any) {
            List<Cand> models = new ArrayList<>();
            for (Cand c : out) if (c.ac == null) models.add(c);
            out.removeAll(models);
            Collections.sort(models, (a, b) -> b.uses - a.uses);
            out.addAll(models);
        }
        out.addAll(rest);
        return out;
    }

    private static String keyName(String key) {
        for (String[] k : TEST_KEYS) if (k[0].equals(key)) return k[1];
        return "power".equals(key) ? "LIGA" : key.toUpperCase(Locale.ROOT);
    }

    private static final java.util.regex.Pattern[] TV_CODE = {
        java.util.regex.Pattern.compile("\\b((?:UN|UE|QN|LN|LE|PN|PS|PL|UA|LH|HG)-?(\\d{2})[A-Z][A-Z0-9]{3,})"),
        java.util.regex.Pattern.compile("\\b((\\d{2})(?:LB|LF|LH|LJ|LK|LM|LN|LS|LW|LV|LX|LA|LD|LE|LG|UB|UF|UH|UJ|UK|UM|UN|UP|UQ|UR|UT|SK|SJ|SM|NANO|OLED|PN|PB|PA|PJ|PK|PQ|PT)[0-9A-Z]{2,})"),
        java.util.regex.Pattern.compile("\\b((?:KDL|KD|XBR|KF|KV)-?(\\d{2})[A-Z0-9]{2,})"),
        java.util.regex.Pattern.compile("\\b((\\d{2})P[FUHO][A-Z]?\\d{3,}[A-Z0-9/]*)"),
        java.util.regex.Pattern.compile("\\b(PTV(\\d{2})[A-Z0-9]*)"),
    };
    private static final java.util.regex.Pattern INCH = java.util.regex.Pattern.compile("\\b(\\d{2})\\s*(?:\"|''|pol\\b|polegadas|inch)", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** TV models (with size in inches) that the base mentions for this remote, or "" (most remotes have none). */
    static String tvSizes(Db.Model m) {
        if (m == null || !"tv".equals(m.brand.cat.kind)) return "";
        String t = m.label + " " + m.info.optString("n");
        LinkedHashMap<String, String> found = new LinkedHashMap<>();
        for (java.util.regex.Pattern p : TV_CODE) {
            java.util.regex.Matcher x = p.matcher(t.toUpperCase(Locale.ROOT));
            while (x.find() && found.size() < 4) {
                int in = Integer.parseInt(x.group(2));
                String code = x.group(1);
                boolean dup = false;
                for (String k : found.keySet()) if (k.startsWith(code) || code.startsWith(k)) dup = true;
                if (!dup && in >= 14 && in <= 98) found.put(code, code + " (" + in + " pol.)");
            }
        }
        if (found.isEmpty()) {
            java.util.regex.Matcher x = INCH.matcher(t);
            if (x.find()) { int in = Integer.parseInt(x.group(1)); if (in >= 14 && in <= 98) return "TV de " + in + " polegadas (citada na base)"; }
            return "";
        }
        StringBuilder b = new StringBuilder("Serve para TV ");
        int k = 0;
        for (String s : found.values()) { if (k++ > 0) b.append(", "); b.append(s); }
        return b.toString();
    }

    private void pair(Db.Cat cat, BrandItem it, String replaceId) {
        PairState st = new PairState();
        st.cat = cat; st.brand = it; st.replaceId = replaceId;
        st.screen = () -> pairScreen(st);
        if (current != null) stack.push(current);
        current = st.screen;
        anim = 1;
        LinearLayout outer = page(it.name, cat.name, true);
        anim = 0;
        LinearLayout c = Ui.col(this);
        c.setGravity(Gravity.CENTER);
        c.addView(new ProgressBar(this));
        c.addView(Ui.text(this, "Separando os controles dessa marca…", 14, MUTED, false));
        outer.addView(c, Ui.lp(-1, 0, 1));
        new Thread(() -> {
            List<Cand> l;
            try { l = candidates(cat, it); } catch (Exception e) { l = new ArrayList<>(); }
            final List<Cand> fl = l;
            h.post(() -> { st.raw = fl; if (current == st.screen) { anim = 3; st.screen.run(); anim = 0; } });
        }).start();
    }

    /** "12 botões" or "12 botões (completo: até 130)". */
    private static String buttonsText(Db.Model m) {
        org.json.JSONArray x = m.info.optJSONArray("x");
        String s = m.buttons + (m.buttons == 1 ? " botão" : " botões");
        if (x != null && x.optInt(2) > m.buttons) s += " (completo: até " + x.optInt(2) + ")";
        return s;
    }

    private void sendCand(PairState st, Cand c, boolean second) {
        if (c.ac != null) {
            Ac.State s = new Ac.State();
            s.power = true; s.mode = Ac.COOL; s.fan = Ac.FAN_AUTO;
            boolean tempFirst = "temp_up".equals(st.key);
            if (!second && !tempFirst) { s.temp = 24; s.changed = "power"; s.powerChanged = true; }
            else { s.temp = second == tempFirst ? 24 : 25; s.changed = "temp"; s.powerChanged = false; }
            sendFrame(new Ir.Frame(c.ac.freq(), c.ac.encode(s)));
        } else {
            Db.Btn b = second ? c.second : c.test;
            if (b != null) sendBtn(b);
        }
    }

    /** Before the test: is the device on? which button to test with? */
    private void pairPrep(PairState st) {
        LinearLayout outer = page(st.brand.name, st.cat.name, true);
        LinearLayout body = scroll(outer);
        boolean ac = "ac".equals(st.cat.kind);
        int models = 0;
        for (Cand c : st.raw) if (c.ac == null) models++;
        if (st.raw.isEmpty()) {
            note(body, "Não há controles gravados dessa marca para " + st.cat.name + ". Tente a busca de modelo na tela inicial ou outra marca parecida (muitas marcas usam o mesmo controle).");
            return;
        }
        TextView t = Ui.text(this, "Antes de testar", 20, TEXT, true);
        t.setPadding(0, px(6), 0, px(4));
        body.addView(t);
        if (st.on == null) {
            note(body, "O " + (ac ? "ar" : "aparelho") + " está ligado agora?");
            TextView yes = Ui.pill(this, "SIM, ESTÁ LIGADO", ACC);
            yes.setOnClickListener(v -> { st.on = true; redraw(); });
            body.addView(yes, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 8));
            TextView no = Ui.pill(this, "NÃO, ESTÁ DESLIGADO", KEY);
            no.setOnClickListener(v -> { st.on = false; startTest(st, "power", ac ? 2 : 3); });
            body.addView(no, Ui.lp(-1, -2));
            note(body, "Com ele ligado dá para testar com o volume, que responde na hora. Desligado, o teste é com LIGA — e muitos aparelhos demoram alguns segundos para acender.");
        } else {
            note(body, "Com qual botão testar? Escolha um que mostre resposta rápida na tela.");
            Map<String, Integer> have = new HashMap<>();
            for (Cand c : st.raw) if (c.bs != null) for (String[] k : TEST_KEYS) if (Db.find(c.bs, k[0]) != null) inc(have, k[0]);
            int shown = 0;
            for (String[] k : TEST_KEYS) {
                int n = get0(have, k[0]);
                boolean acKey = "temp_up".equals(k[0]);
                if (ac ? !(acKey || "power".equals(k[0])) : acKey) continue;
                if (!ac && !"power".equals(k[0]) && n * 5 < models) continue;   // the brand's remotes rarely have it
                if (shown >= 5 && !"power".equals(k[0])) continue;
                String sub = k[2] + (n > 0 && !ac ? " · " + n + " de " + models + " controles têm" : "");
                final String key = k[0];
                int sp = "power".equals(key) ? 2 : 1;
                body.addView(settingRow(iconFor(key).isEmpty() ? "remote" : iconFor(key), (shown == 0 ? "★ " : "") + k[1], sub, v -> startTest(st, key, sp)),
                    Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
                shown++;
            }
            TextView back = link("‹ Na verdade está desligado");
            back.setOnClickListener(v -> { st.on = null; redraw(); });
            body.addView(back);
        }
        section(body, "Sabe o modelo?");
        note(body, "Atrás do controle original costuma ter um código (ex.: BN59-01199F, AKB75095307). Também dá para digitar o modelo da TV — mas a base quase sempre guarda o código do controle, não o da TV.");
        body.addView(settingRow("search", "Buscar modelo de " + st.brand.name, models + " controles dessa marca", v -> go(() -> modelList(st, true))), Ui.lp(-1, -2));
    }

    private void startTest(PairState st, String key, int speed) {
        st.key = key;
        st.speed = speed;
        st.list = arrange(st);
        st.i = 0; st.stage = 0; st.auto = false; st.autoToken = null; st.autoSent = -1;
        redraw();
    }

    private void pairScreen(PairState st) {
        if (st.raw == null) return;
        if (st.key == null || st.list == null) { pairPrep(st); return; }
        View d = dot();
        LinearLayout outer = page(st.brand.name, st.cat.name, true, d);
        irDot = d;
        LinearLayout body = scroll(outer);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        int n = st.list.size();
        boolean power = "power".equals(st.key);
        if (n == 0) {
            note(body, "Nenhum controle dessa marca tem " + keyName(st.key) + ". Escolha outro botão.");
            TextView other = Ui.pill(this, "Trocar o botão do teste", ACC);
            other.setOnClickListener(v -> { st.key = null; redraw(); });
            body.addView(other, Ui.lp(-1, -2));
            return;
        }
        if (st.i >= n) {
            body.addView(Ui.icon(this, "remote", MUTED, 64));
            TextView t = Ui.text(this, "Testei os " + n + " controles dessa marca", 18, TEXT, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, px(14), 0, px(6));
            body.addView(t);
            note(body, "Nenhum respondeu? Confira se o celular está apontado para o aparelho, perto (até uns 3 metros), e tente de novo — no automático, use \"Devagar\". Também dá para buscar o modelo.");
            TextView again = Ui.pill(this, "Recomeçar o teste", ACC);
            again.setOnClickListener(v -> { st.i = 0; st.stage = 0; redraw(); });
            body.addView(again, Ui.margins(Ui.lp(-1, -2), 0, 14, 0, 8));
            TextView other = Ui.pill(this, "Trocar o botão do teste", KEY);
            other.setOnClickListener(v -> { st.key = null; redraw(); });
            body.addView(other, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
            TextView list = Ui.pill(this, "Buscar o modelo", KEY);
            list.setOnClickListener(v -> go(() -> modelList(st, true)));
            body.addView(list, Ui.lp(-1, -2));
            return;
        }
        Cand c = st.list.get(st.i);

        LinearLayout tip = Ui.row(this);
        tip.setGravity(Gravity.CENTER);
        tip.addView(Ui.icon(this, "ir", ACC, 22));
        tip.addView(Ui.text(this, "  Aponte o celular para o aparelho", 14, TEXT, false));
        body.addView(tip, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 4));

        TextView count = Ui.text(this, "Controle " + (st.i + 1) + " de " + n, 22, TEXT, true);
        count.setGravity(Gravity.CENTER);
        count.setPadding(0, px(14), 0, px(2));
        body.addView(count);
        TextView lab = Ui.text(this, c.label + (c.detail == null ? "" : "\n" + c.detail), 12.5f, MUTED, false);
        lab.setGravity(Gravity.CENTER);
        body.addView(lab, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 18));

        if (st.auto) {
            String wait = st.speed == 1 ? "1,5 segundo" : st.speed == 2 ? "3 segundos" : "8 segundos";
            TextView a = Ui.text(this, "Testando sozinho com " + keyName(st.key) + ", um a cada " + wait + ".\nQuando o aparelho reagir, toque no botão vermelho.", 15, TEXT, false);
            a.setGravity(Gravity.CENTER);
            body.addView(a, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 12));
            body.addView(speedRow(st), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 16));
            TextView yes = Ui.pill(this, "ELE RESPONDEU!", ACC);
            yes.setTextSize(17);
            yes.setPadding(px(16), px(18), px(16), px(18));
            yes.setOnClickListener(v -> {
                st.auto = false; st.autoToken = null;
                if (st.autoSent >= 0) st.i = st.autoSent;
                st.stage = 0;
                toast("Toque no botão para conferir se é este (às vezes é o anterior).");
                redraw();
            });
            body.addView(yes, Ui.lp(-1, -2));
            TextView stop = Ui.pill(this, "Parar", KEY);
            stop.setOnClickListener(v -> { st.auto = false; st.autoToken = null; redraw(); });
            body.addView(stop, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 0));
            if (st.autoToken == null) {
                final Object at = new Object();
                st.autoToken = at;
                h.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (st.autoToken != at || current != st.screen || !st.auto) { if (st.autoToken == at) st.autoToken = null; st.auto = false; return; }
                        if (st.i >= st.list.size()) { st.auto = false; st.autoToken = null; redraw(); return; }
                        sendCand(st, st.list.get(st.i), false);
                        st.autoSent = st.i;
                        st.i++;
                        if (st.i < st.list.size()) pairScreen(st);
                        h.postDelayed(this, SPEED_MS[st.speed]);
                    }
                }, 600);
            }
            return;
        }

        boolean secondStage = st.stage >= 2;
        String testKey = c.ac != null ? ("temp_up".equals(st.key) ? "temp_up" : "power") : c.test.key;
        String keyIcon = secondStage ? (c.ac != null ? "plus" : iconFor(c.second == null ? "" : c.second.key)) : iconFor(testKey);
        if (keyIcon.isEmpty()) keyIcon = "power";
        String keyLabel = secondStage ? (c.secondKey == null ? "BOTÃO" : c.secondKey)
            : c.ac != null ? ("temp_up".equals(st.key) ? "TEMP +" : "LIGA") : lbl(c.test.key, c.test);
        body.addView(Ui.text(this, secondStage ? "Agora teste este botão" : "Toque no botão", 15, MUTED, false), Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 10));
        FrameLayout big = Ui.key(this, keyIcon, keyLabel, 120, secondStage ? KEY : ACC);
        big.setOnClickListener(v -> {
            Ui.tap(v);
            sendCand(st, c, secondStage);
            st.stage = secondStage ? 3 : 1;
            redraw();
        });
        body.addView(big);
        TextView kl = Ui.text(this, keyLabel, 13, TEXT, true);
        kl.setPadding(0, px(8), 0, px(4));
        body.addView(kl);
        if (power && !secondStage && Boolean.FALSE.equals(st.on)) {
            TextView w = Ui.text(this, "Espere uns segundos: muitas TVs demoram para acender.", 12.5f, MUTED, false);
            w.setGravity(Gravity.CENTER);
            body.addView(w);
        }
        body.addView(Ui.gap(this, 12));

        boolean asked = st.stage == 1 || st.stage == 3;
        body.addView(Ui.text(this, asked ? "O aparelho respondeu?" : " ", 18, TEXT, true), Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 12));
        LinearLayout yn = Ui.row(this);
        TextView no = Ui.pill(this, "NÃO, PRÓXIMO", KEY);
        TextView yes = Ui.pill(this, "SIM", ACC);
        no.setEnabled(asked); yes.setEnabled(asked);
        no.setAlpha(asked ? 1f : 0.35f); yes.setAlpha(asked ? 1f : 0.35f);
        no.setOnClickListener(v -> { st.i++; st.stage = 0; redraw(); });
        yes.setOnClickListener(v -> {
            if (st.stage == 1 && (c.second != null || c.ac != null)) { st.stage = 2; redraw(); }
            else pairDone(st, c);
        });
        yn.addView(no, Ui.margins(Ui.lp(0, -2, 1), 0, 0, 6, 0));
        yn.addView(yes, Ui.margins(Ui.lp(0, -2, 1), 6, 0, 0, 0));
        body.addView(yn, Ui.lp(-1, -2));

        LinearLayout links = Ui.row(this);
        links.setGravity(Gravity.CENTER);
        if (st.i > 0) {
            TextView prev = link("‹ Anterior");
            prev.setOnClickListener(v -> { st.i--; st.stage = 0; redraw(); });
            links.addView(prev);
        }
        if (n > 1) {
            TextView auto = link("Automático");
            auto.setOnClickListener(v -> { st.auto = true; st.autoToken = null; st.stage = 0; redraw(); });
            links.addView(auto);
        }
        TextView other = link("Outro botão");
        other.setOnClickListener(v -> { st.key = null; st.stage = 0; redraw(); });
        links.addView(other);
        body.addView(links, Ui.margins(Ui.lp(-1, -2), 0, 22, 0, 0));
        TextView find = link("Buscar o modelo (" + st.raw.size() + ")");
        find.setOnClickListener(v -> go(() -> modelList(st, true)));
        body.addView(find);
    }

    /** Fast · Normal · Slow for the automatic test. */
    private View speedRow(PairState st) {
        LinearLayout r = Ui.row(this);
        String[] names = {"", "Rápido", "Normal", "Devagar"};
        for (int k = 1; k <= 3; k++) {
            final int sp = k;
            TextView p = Ui.pill(this, names[k], st.speed == k ? ACC : KEY);
            p.setTextSize(13);
            p.setOnClickListener(v -> { st.speed = sp; redraw(); });
            r.addView(p, Ui.margins(Ui.lp(0, -2, 1), k == 1 ? 0 : 4, 0, k == 3 ? 0 : 4, 0));
        }
        return r;
    }

    private TextView link(String s) {
        TextView t = Ui.text(this, s, 14, ACC, true);
        t.setPadding(px(12), px(10), px(12), px(10));
        t.setBackground(Ui.press(Ui.round(0x00000000, 10)));
        return t;
    }

    private void pairDone(PairState st, Cand c) {
        Store.Remote r = st.replaceId != null ? Store.remote(this, st.replaceId) : null;
        boolean isNew = r == null;
        if (isNew) {
            r = new Store.Remote();
            r.name = brandOf(st, c) + " " + catShort(st.cat.name);
        }
        r.cat = st.cat.name; r.kind = st.cat.kind; r.brand = brandOf(st, c);
        r.model = c.model == null ? null : c.model.id();
        r.ac = c.ac == null ? null : c.ac.id;
        final Store.Remote fr = r;
        if (!isNew) { Store.save(this, fr); toast("Controle trocado."); openSaved(fr); return; }
        ask("Nome do controle", r.name, "SALVAR", name -> { fr.name = name; Store.save(this, fr); openSaved(fr); });
    }

    private static String brandOf(PairState st, Cand c) {
        if (!st.brand.any) return st.brand.name;
        if (c.model != null) return c.model.brand.name;
        return c.ac != null ? c.ac.name : "Ar";
    }

    private void openSaved(Store.Remote r) {
        stack.clear();
        current = this::home;
        go(() -> remoteScreen(r));
    }

    private static String squash(String s) { return Db.fold(s).replace(" ", "").replace("-", "").replace(".", "").replace("/", ""); }

    /** Every remote of the brand (most common first), with a search by remote code or TV model. */
    private void modelList(PairState st, boolean focus) {
        LinearLayout outer = page(st.brand.name, "Buscar modelo · " + st.raw.size() + " controles", true);
        EditText q = field("", "Código do controle ou modelo da TV");
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        outer.addView(q, Ui.margins(Ui.lp(-1, -2), 16, 4, 16, 8));
        final List<Object> items = new ArrayList<>();
        ListView lv = lazyList(items, i -> {
            LinearLayout w = Ui.col(this);
            w.setPadding(0, 0, 0, px(8));
            Object o = items.get(i);
            if (o instanceof String) { note(w, (String) o); return w; }
            Cand c = (Cand) o;
            LinearLayout r = Ui.row(this);
            r.setBackground(Ui.press(Ui.round(CARD, 14)));
            r.setPadding(px(14), px(12), px(10), px(12));
            LinearLayout t = Ui.col(this);
            t.addView(Ui.text(this, c.label, 15, TEXT, true));
            String sz = tvSizes(c.model);
            String d = c.model != null
                ? buttonsText(c.model) + " · " + c.model.protocols() + (c.uses > 1 ? " · código comum (" + c.uses + ")" : "") + (sz.isEmpty() ? "" : "\n" + sz)
                : c.detail;
            t.addView(Ui.text(this, d, 12, MUTED, false));
            r.addView(t, Ui.lp(0, -2, 1));
            r.addView(Ui.icon(this, "right", MUTED, 18));
            r.setOnClickListener(v -> {
                Store.Remote tmp = new Store.Remote();
                tmp.name = brandOf(st, c) + " " + catShort(st.cat.name);
                tmp.cat = st.cat.name; tmp.kind = st.cat.kind; tmp.brand = brandOf(st, c);
                tmp.model = c.model == null ? null : c.model.id();
                tmp.ac = c.ac == null ? null : c.ac.id;
                go(() -> remoteScreen(tmp));
            });
            w.addView(r, Ui.lp(-1, -2));
            return w;
        });
        lv.setPadding(px(16), px(4), px(16), px(28));
        outer.addView(lv, Ui.lp(-1, 0, 1));
        Runnable fill = () -> {
            items.clear();
            String f = squash(q.getText().toString().trim());
            int shown = 0;
            for (Cand c : st.raw) {
                if (!f.isEmpty()) {
                    String hay = c.model == null ? squash(c.label) : squash(c.label + " " + c.model.label + " " + c.model.info.optString("n"));
                    if (!hay.contains(f)) continue;
                }
                items.add(c);
                shown++;
            }
            if (f.isEmpty()) items.add(0, "Os mais comuns da marca vêm primeiro. Toque num modelo para ver o controle e testar os botões; gostou, toque em SALVAR.");
            else if (shown == 0) items.add("Nenhum controle com \"" + q.getText().toString().trim() + "\". Tente só o começo do código (ex.: BN59, AKB7). A base quase nunca tem o modelo da TV, só o do controle.");
            ((BaseAdapter) lv.getAdapter()).notifyDataSetChanged();
            lv.setSelection(0);
        };
        fill.run();
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { h.removeCallbacks(fill); h.postDelayed(fill, 200); }
        });
        if (focus) {
            q.requestFocus();
            h.postDelayed(() -> { InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE); if (im != null) im.showSoftInput(q, 0); }, 250);
        }
    }

    private static void inc(Map<String, Integer> m, String k) { Integer v = m.get(k); m.put(k, v == null ? 1 : v + 1); }

    private static int get0(Map<String, Integer> m, String k) { Integer v = m.get(k); return v == null ? 0 : v; }

    // ------------------------------------------------------------------ sending

    private final Runnable dotOff = () -> { if (irDot != null) irDot.setBackground(Ui.oval(Ui.KEY_DOWN)); };

    private void flash() {
        View d = irDot;
        if (d == null) return;
        d.setBackground(Ui.oval(ACC));
        d.removeCallbacks(dotOff);
        d.postDelayed(dotOff, 220);
    }

    private final Ir.Done onSent = err -> { if (err != null) toast(err); };

    private void sendBtn(Db.Btn b) {
        if (lcd != null) lcd.setText(lbl(b.key, b));
        if (Ir.send(this, b.sig, onSent)) flash();
    }

    private void sendFrame(Ir.Frame f) { if (Ir.send(this, f, onSent)) flash(); }

    private View dot() {
        View d = new View(this);
        d.setBackground(Ui.oval(Ui.KEY_DOWN));
        d.setLayoutParams(Ui.margins(Ui.lp(px(10), px(10)), 6, 0, 10, 0));
        d.setContentDescription("Luz do infravermelho");
        return d;
    }

    // ------------------------------------------------------------------ the remote (recorded buttons)

    private static final Map<String, String> ICON = new HashMap<>();
    static {
        for (String k : new String[]{"power", "vol_up", "vol_dn", "mute", "home", "back", "menu", "input", "exit", "info", "guide",
            "settings", "play", "pause", "play_pause", "stop", "next", "prev", "ff", "rew", "up", "down", "left", "right", "ok"}) ICON.put(k, k);
        ICON.put("on", "power"); ICON.put("off", "power"); ICON.put("ch_up", "up"); ICON.put("ch_dn", "down");
        ICON.put("temp_up", "plus"); ICON.put("temp_dn", "minus"); ICON.put("mode", "auto"); ICON.put("fan", "fan");
        ICON.put("speed", "fan"); ICON.put("swing", "swing"); ICON.put("timer", "timer"); ICON.put("sleep", "timer");
        ICON.put("cool", "cool"); ICON.put("heat", "heat"); ICON.put("dry", "dry"); ICON.put("turbo", "bolt"); ICON.put("light", "light");
    }

    private static String iconFor(String key) { String i = ICON.get(key); return i == null ? "" : i; }

    private String kindOf(Store.Remote r) {
        if (r.kind != null && !r.kind.equals("remote")) return r.kind;
        if (Db.cats != null) for (Db.Cat c : Db.cats) if (c.name.equals(r.cat)) return c.kind;
        return r.kind;
    }

    private void remoteScreen(Store.Remote r) {
        lcd = null;
        if (r.wifi != null && !r.wifi.isEmpty()) { wifiScreen(r); return; }
        if (r.ac != null) { acScreen(r); return; }
        View right = r.saved() ? iconKey("more", "Opções", v -> remoteMenu(r)) : savePill(r);
        View d = dot();
        LinearLayout outer = page(r.name, r.brand + " · " + catShort(r.cat), true, d, right);
        irDot = d;
        shown = r;
        LinearLayout body = scroll(outer);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        Db.Model m = r.dbModel();
        if (m == null) {
            note(body, "Não achei esse controle na base (a base do app mudou). Use ⋮ › Trocar modelo para escolher de novo.");
            return;
        }
        List<Db.Btn> bs;
        try { bs = Db.buttons(m); } catch (Exception e) { note(body, "Erro ao abrir o controle: " + e.getMessage()); return; }
        bs = personalize(r, bs);
        topExtras(body, r, bs);
        boolean digits = false, one = false, two = false;
        List<Db.Btn> own;
        try { own = Db.own(m); } catch (Exception e) { own = bs; }
        for (Db.Btn b : own) { if (b.key.equals("0")) digits = true; if (b.key.equals("1")) one = true; if (b.key.equals("2")) two = true; }
        String kind = kindOf(r);
        Look look = Look.of(kind, r.brand, digits && one && two);
        boolean simple = look == null || simpleLook();
        if (look != null) body.addView(lookSwitch(simple));
        if (simple) buildRemote(body, bs, "ac".equals(kind));
        else buildLook(body, look, bs);
        int extra = 0;
        for (Db.Btn b : bs) if (b.extra) extra++;
        if (r.saved()) note(body, "Dica: segure um botão para mudar o nome, esconder ou pôr em Meus botões.");
        if (extra > 0) note(body, "Controle completado: " + (bs.size() - extra) + " botões gravados deste modelo + " + extra
            + " de controles irmãos (mesma marca e mesmo código). Quase todos funcionam; se algum não existir no seu aparelho, ele só não reage.");
    }

    private View savePill(Store.Remote r) {
        TextView s = Ui.pill(this, "SALVAR", ACC);
        s.setPadding(px(16), px(8), px(16), px(8));
        s.setOnClickListener(v -> ask("Nome do controle", r.name, "SALVAR", name -> {
            r.name = name;
            Store.save(this, r);
            toast("Salvo em Meus controles.");
            openSaved(r);
        }));
        return s;
    }

    private void buildRemote(LinearLayout body, List<Db.Btn> bs, boolean climate) {
        final Map<String, Db.Btn> k = new LinkedHashMap<>();
        for (Db.Btn b : bs) if (!b.key.isEmpty() && !k.containsKey(b.key)) k.put(b.key, b);
        final Set<String> used = new HashSet<>();

        // top row: power on the left, input and mute on the right
        LinearLayout top = Ui.row(this);
        Db.Btn pw = k.get("power");
        if (pw != null) top.addView(mark(roundKey(pw, 64, ACC), pw, used));
        else {
            Db.Btn on = k.get("on"), off = k.get("off");
            if (on != null) top.addView(mark(pillKey(on, ACC), on, used));
            if (off != null) { top.addView(Ui.gap(this, 8)); top.addView(mark(pillKey(off, KEY), off, used)); }
        }
        top.addView(new View(this), Ui.lp(0, 1, 1));
        for (String key : new String[]{"input", "mute"}) {
            Db.Btn b = k.get(key);
            if (b != null) { top.addView(Ui.gap(this, 12)); top.addView(mark(roundKey(b, 56, KEY), b, used)); }
        }
        if (top.getChildCount() > 1) body.addView(top, Ui.margins(Ui.lp(-1, -2), 4, 8, 4, 18));

        // arrows + OK
        Db.Btn up = k.get("up"), dn = k.get("down"), lf = k.get("left"), rt = k.get("right"), ok = k.get("ok");
        if (up != null || dn != null || lf != null || rt != null || ok != null) {
            Widgets.DPad pad = new Widgets.DPad(this, up != null, rt != null, dn != null, lf != null, ok != null, key -> { Db.Btn b = k.get(key); if (b != null) sendBtn(b); });
            for (Db.Btn b : new Db.Btn[]{up, dn, lf, rt, ok}) if (b != null) used.add(b.sigKey());
            body.addView(pad, Ui.margins(Ui.lp(px(236), px(236)), 0, 0, 0, 16));
        }

        // back / home / menu …
        List<View> nav = new ArrayList<>();
        for (String key : new String[]{"back", "home", "menu", "exit", "info", "guide", "settings"}) {
            Db.Btn b = k.get(key);
            if (b != null && !used.contains(b.sigKey())) nav.add(labeled(mark(roundKey(b, 54, KEY), b, used), b.label));
        }
        centerRows(body, nav, 4);

        // volume | 123 | channel
        Db.Btn vu = k.get("vol_up"), vd = k.get("vol_dn"), cu = k.get("ch_up"), cd = k.get("ch_dn");
        boolean digits = k.containsKey("1") && k.containsKey("2") && k.containsKey("0");
        final LinearLayout keypad = Ui.col(this);
        if (vu != null || vd != null || cu != null || cd != null || digits) {
            LinearLayout vc = Ui.row(this);
            vc.setGravity(Gravity.CENTER);
            if (vu != null || vd != null) vc.addView(rocker(vu, vd, "VOL", used));
            LinearLayout mid = Ui.col(this);
            mid.setGravity(Gravity.CENTER_HORIZONTAL);
            if (digits) {
                FrameLayout kp = Ui.key(this, "keypad", "123", 56, KEY);
                kp.setOnClickListener(v -> keypad.setVisibility(keypad.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
                mid.addView(labeled(kp, "123"));
            }
            Db.Btn last = k.get("last");
            if (last != null) { mid.addView(Ui.gap(this, 10)); mid.addView(labeled(mark(roundKey(last, 56, KEY), last, used), "ÚLTIMO")); }
            vc.addView(mid, Ui.margins(Ui.lp(-2, -2), 22, 0, 22, 0));
            if (cu != null || cd != null) vc.addView(rocker(cu, cd, "CANAL", used));
            body.addView(vc, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 12));
        }
        if (digits) {
            List<View> nums = new ArrayList<>();
            for (String d : new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", ""}) {
                Db.Btn b = k.get(d);
                if (b == null) { View sp = new View(this); sp.setLayoutParams(Ui.lp(px(64), px(64))); nums.add(sp); continue; }
                nums.add(mark(roundKey(b, 64, KEY), b, used));
            }
            centerRows(keypad, nums, 3);
            boolean noNav = up == null && ok == null && vu == null;
            keypad.setVisibility(noNav ? View.VISIBLE : View.GONE);
            body.addView(keypad, Ui.lp(-1, -2));
        }

        // climate / fan functions
        Db.Btn tu = k.get("temp_up"), td = k.get("temp_dn");
        List<View> fn = new ArrayList<>();
        for (String key : new String[]{"mode", "cool", "heat", "dry", "auto", "fan", "speed", "swing", "turbo", "eco", "sleep", "timer", "light"}) {
            Db.Btn b = k.get(key);
            if (b != null && !used.contains(b.sigKey())) fn.add(labeled(mark(roundKey(b, 54, KEY), b, used), b.label));
        }
        if (tu != null || td != null || !fn.isEmpty()) {
            section(body, climate ? "Clima" : "Funções");
            if (tu != null || td != null) {
                LinearLayout tr = Ui.row(this);
                tr.setGravity(Gravity.CENTER);
                tr.addView(rockerH(td, tu, "TEMPERATURA", used));
                body.addView(tr, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 12));
            }
            centerRows(body, fn, 4);
        }

        // media
        List<View> media = new ArrayList<>();
        for (String key : new String[]{"prev", "rew", "play", "play_pause", "pause", "ff", "next", "stop", "rec", "eject"}) {
            Db.Btn b = k.get(key);
            if (b != null && !used.contains(b.sigKey())) media.add(mark(roundKey(b, 50, KEY), b, used));
        }
        if (!media.isEmpty()) { section(body, "Mídia"); centerRows(body, media, 5); }

        // colors and apps
        List<View> colors = new ArrayList<>();
        int[] cc = {0xFFD93B3B, 0xFF2FA84F, 0xFFE0B020, 0xFF2F6FD9};
        String[] ck = {"red", "green", "yellow", "blue"};
        for (int i = 0; i < 4; i++) {
            Db.Btn b = k.get(ck[i]);
            if (b == null || used.contains(b.sigKey())) continue;
            TextView t = pillKey(b, cc[i]);
            t.setText(" ");
            t.setContentDescription(b.label);
            colors.add(mark(t, b, used));
        }
        if (!colors.isEmpty()) { section(body, "Cores"); flowRow(body, colors); }
        List<View> apps = new ArrayList<>();
        for (String key : new String[]{"netflix", "youtube", "prime"}) {
            Db.Btn b = k.get(key);
            if (b != null && !used.contains(b.sigKey())) apps.add(mark(pillKey(b, KEY), b, used));
        }
        if (!apps.isEmpty()) { section(body, "Apps"); flowRow(body, apps); }

        // everything else
        restButtons(body, bs, used, false);
        if (body.getChildCount() == 0) note(body, "Esse controle não tem botões.");
    }

    private static boolean isRepeat(String key) {
        switch (key) {
            case "vol_up": case "vol_dn": case "ch_up": case "ch_dn": case "temp_up": case "temp_dn": case "up": case "down":
            case "left": case "right": case "bright_up": case "bright_dn": case "ff": case "rew":
                return true;
            default:
                return false;
        }
    }

    private <T extends View> T mark(T v, Db.Btn b, Set<String> used) {
        used.add(b.sigKey());
        return v;
    }

    private FrameLayout roundKey(Db.Btn b, int size, int color) {
        FrameLayout f = Ui.key(this, iconFor(b.key), b.label, size, color);
        bind(f, b);
        return f;
    }

    private TextView pillKey(Db.Btn b, int color) {
        TextView t = Ui.pill(this, b.label, color);
        t.setTextSize(12);
        t.setPadding(px(6), px(12), px(6), px(12));
        bind(t, b);
        return t;
    }

    private void bind(View v, Db.Btn b) {
        if (isRepeat(b.key)) Ui.hold(v, () -> sendBtn(b));
        else {
            v.setOnClickListener(x -> { Ui.tap(x); sendBtn(b); });
            v.setOnLongClickListener(x -> { btnMenu(b); return true; });
        }
    }

    private View labeled(View key, String label) {
        LinearLayout c = Ui.col(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(key);
        TextView t = Ui.text(this, label, 10.5f, MUTED, false);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, px(4), 0, 0);
        c.addView(t, Ui.lp(px(68), -2));
        return c;
    }

    /** Vertical "+ / name / −" pill (volume, channel). */
    private View rocker(Db.Btn plus, Db.Btn minus, String name, Set<String> used) {
        return rocker(plus, minus, name, used, KEY, TEXT, MUTED, 68);
    }

    private View rocker(Db.Btn plus, Db.Btn minus, String name, Set<String> used, int bg, int fg, int label, int w) {
        LinearLayout p = Ui.col(this);
        p.setGravity(Gravity.CENTER_HORIZONTAL);
        p.setBackground(Ui.round(bg, w / 2f));
        FrameLayout a = Ui.key(this, "plus", "+", w, w, 0x00000000, fg, -1);
        FrameLayout b = Ui.key(this, "minus", "−", w, w, 0x00000000, fg, -1);
        if (plus != null) { Ui.hold(a, () -> sendBtn(plus)); used.add(plus.sigKey()); } else a.setAlpha(0.25f);
        if (minus != null) { Ui.hold(b, () -> sendBtn(minus)); used.add(minus.sigKey()); } else b.setAlpha(0.25f);
        p.addView(a);
        TextView t = Ui.text(this, name, w < 60 ? 9.5f : 11, label, true);
        t.setPadding(0, px(4), 0, px(4));
        p.addView(t);
        p.addView(b);
        p.setLayoutParams(Ui.lp(px(w), -2));
        return p;
    }

    /** Horizontal "− name +" pill (temperature). */
    private View rockerH(Db.Btn minus, Db.Btn plus, String name, Set<String> used) {
        return rockerH(minus, plus, name, used, KEY, TEXT, MUTED);
    }

    private View rockerH(Db.Btn minus, Db.Btn plus, String name, Set<String> used, int bg, int fg, int label) {
        LinearLayout p = Ui.row(this);
        p.setBackground(Ui.round(bg, 34));
        FrameLayout b = Ui.key(this, "minus", "−", 64, 64, 0x00000000, fg, -1);
        FrameLayout a = Ui.key(this, "plus", "+", 64, 64, 0x00000000, fg, -1);
        if (minus != null) { Ui.hold(b, () -> sendBtn(minus)); used.add(minus.sigKey()); } else b.setAlpha(0.25f);
        if (plus != null) { Ui.hold(a, () -> sendBtn(plus)); used.add(plus.sigKey()); } else a.setAlpha(0.25f);
        p.addView(b);
        TextView t = Ui.text(this, name, 12, label, true);
        t.setPadding(px(14), 0, px(14), 0);
        p.addView(t);
        p.addView(a);
        return p;
    }

    private void centerRows(LinearLayout body, List<View> items, int per) {
        for (int i = 0; i < items.size(); i += per) {
            LinearLayout r = Ui.row(this);
            r.setGravity(Gravity.CENTER);
            for (int j = i; j < Math.min(items.size(), i + per); j++) {
                if (j > i) r.addView(Ui.gap(this, 10));
                r.addView(items.get(j));
            }
            body.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 14));
        }
    }

    private void flowRow(LinearLayout body, List<View> items) {
        LinearLayout box = Ui.col(this);
        grid(box, items, Math.min(4, items.size()), 8);
        body.addView(box, Ui.lp(-1, -2));
    }

    // ------------------------------------------------------------------ "visual do controle original" (Look.java)

    private TextView lcd;        // recorded air conditioner: shows the last button pressed

    private boolean simpleLook() { return Store.p(this).getBoolean("look_simple", false); }

    private View lookSwitch(boolean simple) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.round(CARD, 20));
        r.setPadding(px(4), px(4), px(4), px(4));
        String[] n = {"CONTROLE", "SIMPLES"};
        for (int i = 0; i < 2; i++) {
            final boolean s = i == 1;
            boolean on = s == simple;
            TextView t = Ui.text(this, n[i], 12, on ? TEXT : MUTED, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(18), px(7), px(18), px(7));
            if (on) t.setBackground(Ui.round(ACC, 16));
            t.setOnClickListener(v -> {
                if (s == simpleLook()) return;
                Ui.tap(v);
                Store.p(this).edit().putBoolean("look_simple", s).apply();
                redraw();
            });
            r.addView(t);
        }
        LinearLayout.LayoutParams lp = Ui.margins(Ui.lp(-2, -2), 0, 2, 0, 16);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        r.setLayoutParams(lp);
        return r;
    }

    private static final Map<String, String> LBL = new HashMap<>();
    static {
        String[] p = {"power", "LIGA", "on", "LIGA", "off", "DESL.", "input", "FONTE", "mute", "MUDO", "menu", "MENU", "home", "INÍCIO",
            "back", "VOLTAR", "exit", "SAIR", "info", "INFO", "guide", "GUIA", "settings", "AJUSTES", "last", "ÚLTIMO",
            "play_pause", "PLAY", "subtitle", "LEGENDA", "eject", "EJETAR", "setup", "SETUP", "list", "LISTA",
            "mode", "MODO", "fan", "VENT.", "speed", "VENT.", "swing", "ALETA", "timer", "TIMER", "sleep", "SLEEP", "turbo", "TURBO",
            "cool", "FRIO", "heat", "QUENTE", "dry", "SECAR", "auto", "AUTO", "eco", "ECO", "light", "LUZ"};
        for (int i = 0; i < p.length; i += 2) LBL.put(p[i], p[i + 1]);
    }

    private static String lbl(String key, Db.Btn b) {
        if (b != null && b.custom != null) return b.custom.toUpperCase(Locale.ROOT);
        String l = LBL.get(key);
        if (l != null) return l;
        if (b != null) return b.label.toUpperCase(Locale.ROOT);
        return key.toUpperCase(Locale.ROOT);
    }

    private static Db.Btn pick(Map<String, Db.Btn> k, String alts) {
        for (String a : alts.split("\\|")) { Db.Btn b = k.get(a); if (b != null) return b; }
        return null;
    }

    private void buildLook(LinearLayout body, Look L, List<Db.Btn> bs) {
        final Map<String, Db.Btn> k = new LinkedHashMap<>();
        for (Db.Btn b : bs) if (!b.key.isEmpty() && !k.containsKey(b.key)) k.put(b.key, b);
        Set<String> used = new HashSet<>();
        LinearLayout r = Ui.col(this);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setBackground(L.shape());
        r.setPadding(px(L.pad), px(Math.max(18, L.rTop * 0.42f)), px(L.pad), px(Math.max(22, L.rBottom * 0.5f)));
        View ir = new View(this);
        ir.setBackground(Ui.round(L.light ? 0xFF2A2A2C : 0xFF060607, 4));
        r.addView(ir, Ui.margins(Ui.lp(px(36), px(7)), 0, 0, 0, 16));
        for (String row : L.rows) lookRow(r, L, row, k, used);
        body.addView(r, Ui.margins(Ui.lp(px(L.width), -2), 0, 0, 0, 18));
        restButtons(body, bs, used, true);
    }

    private void lookRow(LinearLayout r, Look L, String row, Map<String, Db.Btn> k, Set<String> used) {
        boolean opt = row.startsWith("?");
        if (opt) row = row.substring(1);
        boolean digits = k.containsKey("1") && k.containsKey("2") && k.containsKey("0");
        if (row.equals("DPAD")) {
            Db.Btn up = k.get("up"), dn = k.get("down"), lf = k.get("left"), rt = k.get("right"), ok = k.get("ok");
            if (up == null && dn == null && lf == null && rt == null && ok == null) return;
            Widgets.DPad pad = new Widgets.DPad(this, up != null, rt != null, dn != null, lf != null, ok != null, key -> { Db.Btn b = k.get(key); if (b != null) sendBtn(b); });
            pad.colors(L.key, L.keyDown(), L.center, L.fg, L.body);
            for (Db.Btn b : new Db.Btn[]{up, dn, lf, rt, ok}) if (b != null) used.add(b.sigKey());
            int s = Math.min(L.width - 2 * L.pad - 16, 196);
            r.addView(pad, Ui.margins(Ui.lp(px(s), px(s)), 0, 2, 0, 16));
        } else if (row.startsWith("NUM")) {
            if (!digits) return;
            r.addView(numPad(L, k, used, row.length() > 4 ? row.substring(4) : "_,0,_"), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        } else if (row.startsWith("VOLCH")) {
            Db.Btn vu = k.get("vol_up"), vd = k.get("vol_dn"), cu = k.get("ch_up"), cd = k.get("ch_dn");
            if (vu == null && vd == null && cu == null && cd == null) return;
            LinearLayout vc = Ui.row(this);
            vc.setGravity(Gravity.CENTER);
            int rw = L.keySize + 10;
            if (vu != null || vd != null) vc.addView(rocker(vu, vd, "VOL", used, L.key, L.fg, L.label, rw));
            LinearLayout mid = Ui.col(this);
            mid.setGravity(Gravity.CENTER_HORIZONTAL);
            String m = row.length() > 6 ? row.substring(6) : "";
            for (String t : m.split(",")) {
                if (t.isEmpty()) continue;
                View v = lookKey(L, k, t, used, true);
                if (v == null) continue;
                if (mid.getChildCount() > 0) mid.addView(Ui.gap(this, 8));
                mid.addView(v);
            }
            if (mid.getChildCount() == 0) mid.addView(Ui.gap(this, 30));
            vc.addView(mid, Ui.margins(Ui.lp(-2, -2), 14, 0, 14, 0));
            if (cu != null || cd != null) vc.addView(rocker(cu, cd, "CANAL", used, L.key, L.fg, L.label, rw));
            r.addView(vc, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 16));
        } else if (row.equals("COLORS")) {
            int[] cc = {0xFFD93B3B, 0xFF2FA84F, 0xFFE0B020, 0xFF2F6FD9};
            String[] ck = {"red", "green", "yellow", "blue"};
            LinearLayout cr = Ui.row(this);
            cr.setGravity(Gravity.CENTER);
            int n = 0;
            for (int i = 0; i < 4; i++) {
                Db.Btn b = k.get(ck[i]);
                View v = new View(this);
                if (b != null) { v.setBackground(Ui.press(Ui.round(cc[i], 7))); v.setClickable(true); v.setContentDescription(b.label); bind(v, b); used.add(b.sigKey()); n++; }
                else v.setBackground(Ui.round(Ui.alpha(cc[i], 0.25f), 7));
                cr.addView(v, Ui.margins(Ui.lp(0, px(16), 1), 5, 0, 5, 0));
            }
            if (n > 0) r.addView(cr, Ui.margins(Ui.lp(-1, -2), 4, 4, 4, 18));
        } else if (row.equals("MEDIA")) {
            List<View> vs = new ArrayList<>();
            for (String key : new String[]{"rew", "play", "play_pause", "pause", "stop", "ff", "prev", "next", "rec"}) {
                Db.Btn b = k.get(key);
                if (b == null || used.contains(b.sigKey())) continue;
                FrameLayout f = Ui.key(this, iconFor(b.key), lbl(key, b), L.keySize - 8, L.keySize - 8, L.key, L.fg, -1);
                bind(f, b);
                used.add(b.sigKey());
                vs.add(f);
            }
            cells(r, vs, 4);
        } else if (row.equals("APPS")) {
            List<View> vs = new ArrayList<>();
            for (String key : new String[]{"netflix", "youtube", "prime"}) {
                Db.Btn b = k.get(key);
                if (b == null) continue;
                TextView t = Ui.text(this, b.label.toUpperCase(Locale.ROOT), 10.5f, L.fg, true);
                t.setGravity(Gravity.CENTER);
                t.setSingleLine(true);
                t.setBackground(Ui.press(Ui.round(L.key, 9)));
                t.setPadding(px(4), px(7), px(4), px(7));
                t.setClickable(true);
                bind(t, b);
                used.add(b.sigKey());
                vs.add(t);
            }
            if (vs.isEmpty()) return;
            LinearLayout ar = Ui.row(this);
            for (View v : vs) ar.addView(v, Ui.margins(Ui.lp(0, -2, 1), 4, 0, 4, 0));
            r.addView(ar, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 16));
        } else if (row.equals("LCD")) {
            LinearLayout panel = lcdPanel();
            lcd = Ui.text(this, "PRONTO", 20, 0xFF1F2A1C, true);
            lcd.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
            lcd.setGravity(Gravity.CENTER);
            lcd.setSingleLine(true);
            lcd.setEllipsize(TextUtils.TruncateAt.END);
            panel.addView(lcd, Ui.lp(-1, px(58)));
            TextView hint = Ui.text(this, "último botão apertado", 10, 0xFF4E5A4A, false);
            hint.setGravity(Gravity.CENTER);
            panel.addView(hint, Ui.lp(-1, -2));
            r.addView(panel, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 18));
        } else if (row.equals("ACPOWER")) {
            Db.Btn pw = k.get("power"), on = k.get("on"), off = k.get("off");
            LinearLayout pr = Ui.row(this);
            if (pw != null) pr.addView(acPill(pw, "LIGA / DESLIGA", L.power, 0xFFFFFFFF, used), Ui.lp(0, px(50), 1));
            else {
                if (on != null) pr.addView(acPill(on, "LIGA", L.power, 0xFFFFFFFF, used), Ui.margins(Ui.lp(0, px(50), 1), 0, 0, on != null && off != null ? 6 : 0, 0));
                if (off != null) pr.addView(acPill(off, "DESLIGA", L.key, L.fg, used), Ui.margins(Ui.lp(0, px(50), 1), 6, 0, 0, 0));
            }
            if (pr.getChildCount() > 0) r.addView(pr, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 16));
        } else if (row.equals("TEMP")) {
            Db.Btn tu = k.get("temp_up"), td = k.get("temp_dn");
            if (tu == null && td == null) return;
            LinearLayout tr = Ui.row(this);
            tr.setGravity(Gravity.CENTER);
            tr.addView(rockerH(td, tu, "TEMP", used, L.key, L.fg, L.label));
            r.addView(tr, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 16));
        } else {
            List<View> vs = new ArrayList<>();
            int present = 0;
            for (String t : row.split(" ")) {
                if (t.equals("_")) { vs.add(new View(this)); continue; }
                if (t.equals("KP")) {
                    if (!digits) continue;
                    FrameLayout kp = Ui.key(this, "keypad", "123", L.keySize, L.keySize, L.key, L.fg, -1);
                    LinearLayout pad = numPad(L, k, used, "_,0,_");
                    pad.setVisibility(View.GONE);
                    kp.setOnClickListener(v -> { Ui.tap(v); pad.setVisibility(pad.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE); });
                    vs.add(underLabel(kp, "123", L));
                    pendingPad = pad;
                    present++;
                    continue;
                }
                boolean o = opt || t.startsWith("?");
                View v = lookKey(L, k, o ? t.replace("?", "") : t, used, !o);
                if (v == null) continue;
                if (v.getTag() == null) present++;
                vs.add(v);
            }
            if (present == 0) { pendingPad = null; return; }
            cells(r, vs, 9);
            if (pendingPad != null) { r.addView(pendingPad, Ui.lp(-1, -2)); pendingPad = null; }
        }
    }

    private LinearLayout pendingPad;

    /** One labeled key; a dim placeholder when the base has no such button (tag "ph"); null when optional and missing. */
    private View lookKey(Look L, Map<String, Db.Btn> k, String alts, Set<String> used, boolean placeholder) {
        Db.Btn b = pick(k, alts);
        String key0 = alts.split("\\|")[0];
        int s = L.keySize;
        if (b == null) {
            if (!placeholder) return null;
            FrameLayout f = Ui.key(this, iconFor(key0), lbl(key0, null), s, s, L.key, L.fg, -1);
            f.setOnClickListener(v -> toast("Esse botão não veio na base deste modelo."));
            View c = underLabel(f, lbl(key0, null), L);
            c.setAlpha(0.3f);
            c.setTag("ph");
            return c;
        }
        boolean pw = b.key.equals("power") || b.key.equals("on");
        FrameLayout f = Ui.key(this, iconFor(b.key), lbl(b.key, b), s, s, pw ? L.power : L.key, pw ? 0xFFFFFFFF : L.fg, -1);
        bind(f, b);
        used.add(b.sigKey());
        return underLabel(f, lbl(b.key, b), L);
    }

    private View underLabel(View key, String label, Look L) {
        LinearLayout c = Ui.col(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(key);
        TextView t = Ui.text(this, label, 9, L.label, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, px(3), 0, 0);
        c.addView(t, Ui.lp(px(L.keySize + 18), -2));
        return c;
    }

    /** Equal-width cells, centered, wrapping every {@code per}. */
    private void cells(LinearLayout r, List<View> vs, int per) {
        for (int i = 0; i < vs.size(); i += per) {
            LinearLayout row = Ui.row(this);
            row.setGravity(Gravity.CENTER);
            for (int j = i; j < Math.min(vs.size(), i + per); j++) {
                FrameLayout cell = new FrameLayout(this);
                View v = vs.get(j);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
                lp.gravity = Gravity.CENTER;
                cell.addView(v, lp);
                row.addView(cell, Ui.lp(0, -2, 1));
            }
            r.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 12));
        }
    }

    private LinearLayout numPad(Look L, Map<String, Db.Btn> k, Set<String> used, String last) {
        LinearLayout pad = Ui.col(this);
        String[] lastRow = last.split(",");
        String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, lastRow};
        int w = L.keySize + 12, h = L.keySize - 8;
        for (String[] rr : rows) {
            LinearLayout row = Ui.row(this);
            for (String t : rr) {
                FrameLayout cell = new FrameLayout(this);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
                lp.gravity = Gravity.CENTER;
                if (!t.equals("_")) {
                    Db.Btn b = k.get(t);
                    boolean digit = t.length() == 1 && Character.isDigit(t.charAt(0));
                    String label = digit ? t : lbl(t, b);
                    FrameLayout f = Ui.key(this, digit ? "" : iconFor(t), label, w, h, L.key, L.fg, 12);
                    if (b != null) { bind(f, b); used.add(b.sigKey()); }
                    else { f.setAlpha(0.3f); f.setOnClickListener(v -> toast("Esse botão não veio na base deste modelo.")); }
                    cell.addView(f, lp);
                }
                row.addView(cell, Ui.lp(0, px(h), 1));
            }
            pad.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 9));
        }
        pad.setPadding(0, 0, 0, px(8));
        return pad;
    }

    private TextView acPill(Db.Btn b, String label, int bg, int fg, Set<String> used) {
        TextView t = Ui.text(this, label, 13, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.press(Ui.round(bg, 25)));
        t.setClickable(true);
        bind(t, b);
        used.add(b.sigKey());
        return t;
    }

    private LinearLayout lcdPanel() {
        LinearLayout panel = Ui.col(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFC4CFBC, 0xFFB2BEAA});
        g.setCornerRadius(px(12));
        g.setStroke(px(3), 0xFF2E2E31);
        panel.setBackground(g);
        panel.setPadding(px(14), px(10), px(14), px(10));
        return panel;
    }

    /** Every button not on the remote yet, organized by subject ("Avançado"). */
    private static final String[][] GROUPS = {
        {"Liga e desliga", "k:on off", "^LIGA|^DESLIGA$|^DESLIGAR$|POWER|STANDBY|ON/OFF|^ON$|^OFF$|^TV ON|^TV OFF"},
        {"Entradas", "k:input tv aux usb dvd", "HDMI|\\bAV\\b|\\bAV ?\\d|USB|\\bPC\\b|VGA|COMPON|SCART|\\bEXT|FONTE|ENTRADA|SOURCE|INPUT|TV/|/TV|\\bSAT\\b|VCR|\\bDTV|\\bATV|CATV|CABO|ANTEN|\\bANT\\b|V[IÍ]DEO|DVI|MHL|^DVD$|^AUX"},
        {"Imagem", "k:zoom freeze bright_up bright_dn", "PICTURE|IMAGEM|P\\.? ?MODE|P\\.? ?SIZE|FORMAT|ASPECT|WIDE|ZOOM|\\bSIZE|SCREEN|TELA|\\b3D|CONGEL|FREEZE|STILL|BRILHO|LUMINOS|BRIGHT|CONTRAST|NITIDEZ|SHARP|\\bPIP|SWAP|\\bPOP\\b|SPLIT|BACKLIGHT|ENERG|\\bECO\\b|PICT|COLOR\\b|\\bCOR\\b|RATIO|POSITION|INVERT|JOGO|GAME|\\bVIEW\\b|CINEMA|FILME|MOVIE|ESPORTE|SPORT"},
        {"Som", "k:audio", "\\bSOM\\b|SOUND|[AÁ]UDIO|S\\.? ?MODE|SURROUND|\\bSRS|\\bMTS|\\bSAP\\b|EST[EÉ]REO|STEREO|MONO|\\bEQ|BASS|GRAVE|AGUDO|TREBLE|IDIOMA|LANG|DUAL|\\bI/II|NICAM|LOUD|BALAN|^I-II$|^I$|BYPASS|\\bDTS|DOLBY|MUTE"},
        {"Legenda e teletexto", "k:subtitle", "LEGENDA|SUBT|\\bSUB\\b|\\bCC\\b|CAPTION|TEXT|\\bTXT|\\bTTX|TELETEX|REVEAL|\\bHOLD|INDEX|PAGE|\\bMIX\\b"},
        {"Canais e guia", "k:last guide", "FAVORIT|\\bFAV|LISTA|\\bLIST|CANA|\\bCH\\b|CHANNEL|PRE-?CH|[UÚ]LTIMO|RECALL|Q\\.? ?VIEW|GUIA|GUIDE|\\bEPG|R[AÁ]DIO|\\+10|10\\+|\\b100\\b|-/--|DASH|^-$|^\\.$|SINTONIA|TUNE|\\bPROG|PRESET|MEM[OÓ]|STORE|SCAN|^\\*$|^#$|POUND|ASTERISK|STAR\\b|^\\+$|KPPLUS|KPMINUS|^10$|^0\\+$|102ND|DIRECT|^DOT$|\\bAM\\b|\\bFM\\b|BANDA|\\bBAND\\b"},
        {"Sleep e relógio", "k:sleep timer", "SLEEP|TIMER|\\bHORA|CLOCK|REL[OÓ]GIO|DESLIGA |DORMIR|COUNTER"},
        {"Mídia e gravação", "k:play pause stop ff rew next prev rec play_pause repeat eject", "REPET|DE NOVO|REPEAT|ALEAT|SHUFFLE|RANDOM|LENTO|SLOW|SKIP|PULAR|A-B|A/B|^AB$|GRAVA|\\bREC\\b|TIMESHIFT|[AÂ]NGULO|ANGLE|T[IÍ]TULO|TITLE|MENU DO DISCO|\\bPBC|INTRO|JUMP|GOTO|\\bSTEP|BUSCAR|SEARCH|PLAYLIST|M[IÍ]DIA|MEDIA|M[UÚ]SICA|MUSIC|FOTO|PHOTO|EJECT|OPEN|CLOSE|ABRIR|FITA|\\bCD\\b|DISC|REPLAY|RESUME|\\bLIVE|\\bDVR|TIVO|FLASHBACK|SP/EP|SP/LP|\\bX2\\b|TRK|\\bMARK|REVIEW|PLAY|PAUSE|PARAR|AVAN[CÇ]|VOLTA R|VELOCIDADE|SPEED"},
        {"Smart e apps", "k:netflix youtube prime home", "NETFLIX|YOUTUBE|PRIME|GLOBO|\\bAPPS?\\b|SMART|\\bHUB\\b|\\bWEB\\b|INTERNET|BROWSER|DISNEY|\\bHBO|SPOTIFY|\\bMIC|VOZ|VOICE|GOOGLE|ALEXA|ASSIST|NAVEGA|DISH HOME|IN[IÍ]CIO"},
        {"Ajustes e menus", "k:menu settings info exit back clear", "MENU|AJUSTE|SETTING|SETUP|CONFIG|OP[CÇ][OÕ]ES|OPTION|FERRAMENTA|TOOLS|\\bINFO|DISPLAY|\\bOSD|STATUS|AJUDA|HELP|MANUAL|\\bEXIT|\\bSAIR|VOLTAR|RETURN|\\bBACK|CANCEL|CLEAR|LIMPAR|APAGAR|DELETE|\\bSET\\b|ENTER|\\bOK\\b|\\bENT\\b|EXECUTE|SYSTEM|FUNCTION|\\bDISP|\\bEDIT|CHECK|UPDATE|^MODO$|^MODE$|ARROW|CURSOR|^M$|SHIFT|ACTION|ACTIVE|\\bCALL\\b|REINICIAR|RESET|^AUTO$|TESTE|\\bMEMO|^\\?$|CYCLEWINDOWS"},
        {"Teclas coloridas e F", "k:red green yellow blue white", "^[RGBYABCDEF]$|^F\\d+$|VERMELH|VERDE|AMAREL|AZUL|^RED|^GREEN|^YELLOW|^BLUE"},
    };

    private static java.util.regex.Pattern[] GROUP_RX;

    private static String groupOf(Db.Btn b) {
        String lab = b.label.toUpperCase(Locale.ROOT);
        for (String[] g : GROUPS) {
            if (!b.key.isEmpty() && (" " + g[1].substring(2) + " ").contains(" " + b.key + " ")) return g[0];
        }
        if (GROUP_RX == null) {
            java.util.regex.Pattern[] rx = new java.util.regex.Pattern[GROUPS.length];
            for (int i = 0; i < GROUPS.length; i++) rx[i] = java.util.regex.Pattern.compile(GROUPS[i][2]);
            GROUP_RX = rx;
        }
        for (int i = 0; i < GROUPS.length; i++) if (GROUP_RX[i].matcher(lab).find()) return GROUPS[i][0];
        return "Outros";
    }

    private static int colorOf(Db.Btn b) {
        String k = b.key, l = b.label.toUpperCase(Locale.ROOT).trim();
        if (k.equals("red") || l.equals("R") || l.startsWith("VERMELH") || l.equals("RED")) return 0xFFB22A2A;
        if (k.equals("green") || l.equals("G") || l.startsWith("VERDE") || l.equals("GREEN")) return 0xFF23803D;
        if (k.equals("yellow") || l.equals("Y") || l.startsWith("AMAREL") || l.equals("YELLOW")) return 0xFFA88512;
        if (k.equals("blue") || l.equals("B") || l.startsWith("AZUL") || l.equals("BLUE")) return 0xFF2552A8;
        return KEY;
    }

    private void restButtons(LinearLayout body, List<Db.Btn> bs, Set<String> used, boolean lookMode) {
        final Map<String, Db.Btn> k = new LinkedHashMap<>();
        for (Db.Btn b : bs) if (!b.key.isEmpty() && !k.containsKey(b.key)) k.put(b.key, b);
        Map<String, List<Db.Btn>> groups = new LinkedHashMap<>();
        for (String[] g : GROUPS) groups.put(g[0], new ArrayList<>());
        groups.put("Outros", new ArrayList<>());
        Set<String> seen = new HashSet<>();
        int n = 0;
        for (Db.Btn b : bs) {
            if (used.contains(b.sigKey())) continue;
            if (!seen.add(b.label + "|" + b.sigKey())) continue;
            groups.get(groupOf(b)).add(b);
            n++;
        }
        boolean digits = true;
        for (String d : new String[]{"0", "1", "2", "3", "4", "5", "6", "7", "8", "9"}) if (!k.containsKey(d)) digits = false;
        if (n == 0 && !digits) return;

        TextView head = section(body, "Avançado" + (n > 0 ? " · " + n + " botões" : ""));
        head.setTextColor(ACC);
        if (digits) {
            TextView ch = Ui.pill(this, "DIGITAR O CANAL  (ex.: 13 ou 4.1)", Ui.ACC_DARK);
            ch.setTextColor(ACC);
            ch.setTextSize(12);
            ch.setOnClickListener(v -> askChannel(k));
            body.addView(ch, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        }
        for (Map.Entry<String, List<Db.Btn>> e : groups.entrySet()) {
            List<Db.Btn> l = e.getValue();
            if (l.isEmpty()) continue;
            TextView t = section(body, e.getKey() + " (" + l.size() + ")");
            List<View> pills = new ArrayList<>();
            for (Db.Btn b : l) {
                TextView p = pillKey(b, colorOf(b));
                pills.add(p);
            }
            LinearLayout box = Ui.col(this);
            int show = 12;
            if (pills.size() > show + 3) {
                grid(box, pills.subList(0, show), 3, 8);
                LinearLayout more = Ui.col(this);
                grid(more, pills.subList(show, pills.size()), 3, 8);
                more.setVisibility(View.GONE);
                TextView tg = Ui.text(this, "VER MAIS " + (pills.size() - show) + "  ▾", 12, ACC, true);
                tg.setGravity(Gravity.CENTER);
                tg.setPadding(0, px(6), 0, px(10));
                tg.setOnClickListener(v -> { boolean open = more.getVisibility() == View.VISIBLE; more.setVisibility(open ? View.GONE : View.VISIBLE); ((TextView) v).setText(open ? "VER MAIS " + (pills.size() - show) + "  ▾" : "MOSTRAR MENOS  ▴"); });
                box.addView(more, Ui.lp(-1, -2));
                box.addView(tg, Ui.lp(-1, -2));
            } else grid(box, pills, 3, 8);
            body.addView(box, Ui.lp(-1, -2));
        }
    }

    /** Types a channel number: sends each digit with a short pause (dot or dash for digital subchannels like 4.1). */
    private void askChannel(Map<String, Db.Btn> k) {
        ask("Digite o canal", "", "IR", s -> {
            Db.Btn dot = null;
            for (Db.Btn b : k.values()) {
                String l = b.label.trim().toUpperCase(Locale.ROOT);
                if (l.equals("-") || l.equals(".") || l.equals("DASH") || l.equals("-/--") || l.equals("PONTO") || l.equals("DOT")) { dot = b; break; }
            }
            List<Db.Btn> seq = new ArrayList<>();
            for (char c : s.toCharArray()) {
                if (Character.isDigit(c)) { Db.Btn b = k.get(String.valueOf(c)); if (b != null) seq.add(b); }
                else if ((c == '.' || c == '-' || c == ',') && dot != null) seq.add(dot);
            }
            if (seq.isEmpty()) { toast("Digite só números (e ponto para subcanal)."); return; }
            if (s.matches(".*[.,-].*") && dot == null) toast("Esse controle não tem a tecla de ponto/traço; mandei só os números.");
            for (int i = 0; i < seq.size(); i++) { Db.Btn b = seq.get(i); h.postDelayed(() -> sendBtn(b), i * 450L); }
        });
    }

    // ------------------------------------------------------------------ air conditioner built by the app

    private static final String[] MODE_ICON = {"auto", "cool", "dry", "fan", "heat"};

    private void acScreen(Store.Remote r) {
        Ac.Proto p = r.acProto();
        View right = r.saved() ? iconKey("more", "Opções", v -> remoteMenu(r)) : savePill(r);
        View d = dot();
        LinearLayout outer = page(r.name, r.brand + " · ar-condicionado", true, d, right);
        irDot = d;
        shown = r;
        LinearLayout body = scroll(outer);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        if (p == null) { note(body, "Tipo de sinal desconhecido. Use ⋮ › Trocar modelo."); return; }
        topExtras(body, r, new ArrayList<>());
        Ac.State st = r.state();

        boolean simple = simpleLook();
        body.addView(lookSwitch(simple));
        if (simple) acSimple(body, r, p, st);
        else acLook(body, r, p, st);

        acAdvanced(body, r, p, st);

        section(body, "Modo direto");
        List<View> modes = new ArrayList<>();
        String[] short5 = {"AUTO", "FRIO", "SECAR", "VENTILAR", "QUENTE"};
        for (int i = 0; i < 5; i++) {
            final int mi = i;
            TextView t = Ui.pill(this, short5[i], st.mode == i && st.power ? Ui.ACC_DARK : KEY);
            t.setTextSize(11);
            t.setPadding(px(2), px(10), px(2), px(10));
            t.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.mode = mi; s.changed = "mode"; }); });
            modes.add(t);
        }
        LinearLayout mbox = Ui.col(this);
        grid(mbox, modes, 5, 6);
        body.addView(mbox, Ui.lp(-1, -2));

        note(body, "Sinal montado pelo app: " + p.name + ". O celular manda a configuração inteira a cada toque, igual ao controle original. "
            + "Se o ar não responder, use ⋮ › Trocar modelo e teste outro tipo.");
    }

    private void acSimple(LinearLayout body, Store.Remote r, Ac.Proto p, Ac.State st) {
        LinearLayout card = Ui.col(this);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(Ui.round(CARD, 26));
        card.setPadding(px(16), px(22), px(16), px(22));
        LinearLayout ml = Ui.row(this);
        ml.setGravity(Gravity.CENTER);
        ml.addView(Ui.icon(this, MODE_ICON[st.mode], st.power ? ACC : MUTED, 22));
        ml.addView(Ui.text(this, "  " + (st.power ? Ac.MODES[st.mode] : "DESLIGADO"), 15, st.power ? TEXT : MUTED, true));
        card.addView(ml);
        TextView temp = Ui.text(this, st.mode != Ac.FAN ? st.temp + "°" : "—", 84, st.power ? TEXT : 0xFF555559, false);
        temp.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        card.addView(temp);
        card.addView(Ui.text(this, "Ventilação " + Ac.FANS[st.fan] + "  ·  Aleta " + (st.swing ? "balançando" : "parada"), 13, MUTED, false));
        body.addView(card, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 20));

        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER);
        FrameLayout minus = Ui.key(this, "minus", "−", 68, KEY);
        FrameLayout power = Ui.key(this, "power", "Liga/desliga", 88, st.power ? ACC : KEY);
        FrameLayout plus = Ui.key(this, "plus", "+", 68, KEY);
        Ui.hold(minus, () -> acChange(r, s -> { s.temp = Math.max(p.min, s.temp - 1); s.changed = "temp"; }));
        Ui.hold(plus, () -> acChange(r, s -> { s.temp = Math.min(p.max, s.temp + 1); s.changed = "temp"; }));
        power.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.power = !s.power; s.changed = "power"; s.powerChanged = true; }); });
        row.addView(minus);
        row.addView(Ui.gap(this, 26));
        row.addView(power);
        row.addView(Ui.gap(this, 26));
        row.addView(plus);
        body.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 22));

        List<View> keys = new ArrayList<>();
        FrameLayout mode = Ui.key(this, MODE_ICON[st.mode], "Modo", 58, KEY);
        mode.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.mode = (s.mode + 1) % 5; s.changed = "mode"; }); });
        keys.add(labeled(mode, "MODO"));
        FrameLayout fan = Ui.key(this, "fan", "Ventilação", 58, KEY);
        fan.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.fan = (s.fan + 1) % 4; s.changed = "fan"; }); });
        keys.add(labeled(fan, "VENTILAÇÃO"));
        FrameLayout sw = Ui.key(this, "swing", "Aleta", 58, st.swing ? Ui.ACC_DARK : KEY);
        sw.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.swing = !s.swing; s.changed = "swing"; }); });
        keys.add(labeled(sw, "ALETA"));
        FrameLayout tm = Ui.key(this, "timer", "Timer", 58, KEY);
        tm.setOnClickListener(v -> { if (r.saved()) timerDialog(r); else toast("Salve o controle para usar o timer."); });
        keys.add(labeled(tm, "TIMER"));
        centerRows(body, keys, 4);

    }

    /** White split remote with the green LCD, drawn from the state the app keeps. */
    private void acLook(LinearLayout body, Store.Remote r, Ac.Proto p, Ac.State st) {
        Look L = Look.AC;
        LinearLayout b = Ui.col(this);
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        b.setBackground(L.shape());
        b.setPadding(px(L.pad), px(18), px(L.pad), px(26));
        View ir = new View(this);
        ir.setBackground(Ui.round(0xFF2A2A2C, 4));
        b.addView(ir, Ui.margins(Ui.lp(px(36), px(7)), 0, 0, 0, 16));

        int ink = 0xFF1F2A1C, faint = 0x401F2A1C, c = st.power ? ink : faint;
        LinearLayout panel = lcdPanel();
        LinearLayout top = Ui.row(this);
        top.addView(Ui.icon(this, MODE_ICON[st.mode], c, 18));
        top.addView(Ui.text(this, " " + Ac.MODES[st.mode], 11, c, true));
        top.addView(new View(this), Ui.lp(0, 1, 1));
        if (!st.power) top.addView(Ui.text(this, "DESLIGADO", 11, ink, true));
        panel.addView(top);
        TextView t = Ui.text(this, st.mode != Ac.FAN ? st.temp + "°C" : "--", 44, c, true);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        panel.addView(t, Ui.lp(-1, -2));
        LinearLayout bot = Ui.row(this);
        String bars = st.fan == Ac.FAN_AUTO ? "AUTO" : "▮▮▮".substring(0, st.fan) + "▯▯▯".substring(st.fan);
        bot.addView(Ui.text(this, "VENT " + bars, 11, c, true));
        bot.addView(new View(this), Ui.lp(0, 1, 1));
        bot.addView(Ui.text(this, st.swing ? "ALETA ⇅" : "ALETA ─", 11, c, true));
        panel.addView(bot);
        StringBuilder on = new StringBuilder();
        for (String f : p.feats()) if (!f.equals("vpos") && !Ac.isAction(f) && !f.equals("light") && st.get(f)) on.append(on.length() > 0 ? " · " : "").append(Ac.featureLabel(f));
        if (!st.swing && st.vpos > 0) on.append(on.length() > 0 ? " · " : "").append("ALETA ").append(Ac.VPOS[st.vpos]);
        if (on.length() > 0 && st.power) {
            TextView ft = Ui.text(this, on.toString(), 9.5f, ink, true);
            ft.setPadding(0, px(4), 0, 0);
            panel.addView(ft);
        }
        b.addView(panel, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 18));

        TextView pw = Ui.text(this, st.power ? "DESLIGAR" : "LIGAR", 14, 0xFFFFFFFF, true);
        pw.setGravity(Gravity.CENTER);
        pw.setBackground(Ui.press(Ui.round(L.power, 25)));
        pw.setClickable(true);
        pw.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.power = !s.power; s.changed = "power"; s.powerChanged = true; }); });
        b.addView(pw, Ui.margins(Ui.lp(-1, px(50)), 0, 0, 0, 16));

        LinearLayout tr = Ui.row(this);
        tr.setGravity(Gravity.CENTER);
        tr.setBackground(Ui.round(L.key, 32));
        FrameLayout minus = Ui.key(this, "minus", "−", 64, 64, 0x00000000, L.fg, -1);
        FrameLayout plus = Ui.key(this, "plus", "+", 64, 64, 0x00000000, L.fg, -1);
        Ui.hold(minus, () -> acChange(r, s -> { s.temp = Math.max(p.min, s.temp - 1); s.changed = "temp"; }));
        Ui.hold(plus, () -> acChange(r, s -> { s.temp = Math.min(p.max, s.temp + 1); s.changed = "temp"; }));
        tr.addView(minus);
        TextView tl = Ui.text(this, "TEMP", 12, L.label, true);
        tl.setGravity(Gravity.CENTER);
        tr.addView(tl, Ui.lp(0, -2, 1));
        tr.addView(plus);
        b.addView(tr, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 18));

        List<View> keys = new ArrayList<>();
        FrameLayout mode = Ui.key(this, MODE_ICON[st.mode], "Modo", L.keySize, L.keySize, L.key, L.fg, -1);
        mode.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.mode = (s.mode + 1) % 5; s.changed = "mode"; }); });
        keys.add(underLabel(mode, "MODO", L));
        FrameLayout fan = Ui.key(this, "fan", "Ventilação", L.keySize, L.keySize, L.key, L.fg, -1);
        fan.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.fan = (s.fan + 1) % 4; s.changed = "fan"; }); });
        keys.add(underLabel(fan, "VENT.", L));
        FrameLayout sw = Ui.key(this, "swing", "Aleta", L.keySize, L.keySize, st.swing ? 0xFFF2C9CB : L.key, L.fg, -1);
        sw.setOnClickListener(v -> { Ui.tap(v); acChange(r, s -> { s.swing = !s.swing; s.changed = "swing"; }); });
        keys.add(underLabel(sw, "ALETA", L));
        FrameLayout tm = Ui.key(this, "timer", "Timer", L.keySize, L.keySize, L.key, L.fg, -1);
        tm.setOnClickListener(v -> { if (r.saved()) timerDialog(r); else toast("Salve o controle para usar o timer."); });
        keys.add(underLabel(tm, "TIMER", L));
        cells(b, keys, 4);
        body.addView(b, Ui.margins(Ui.lp(px(L.width), -2), 0, 0, 0, 10));
    }

    /** Turbo, econômico, silencioso, sleep, luz, íons, autolimpeza, aleta dos lados, posição da aleta… (only what this type has). */
    private void acAdvanced(LinearLayout body, Store.Remote r, Ac.Proto p, Ac.State st) {
        String[] fs = p.feats();
        if (fs.length == 0) return;
        List<View> pills = new ArrayList<>();
        boolean vpos = false;
        for (String f : fs) {
            if (f.equals("vpos")) { vpos = true; continue; }
            boolean on = !Ac.isAction(f) && st.get(f) && st.power;
            TextView t = Ui.pill(this, Ac.featureLabel(f) + (Ac.isAction(f) ? "" : on ? "  ●" : ""), on ? Ui.ACC_DARK : KEY);
            t.setTextSize(11);
            if (on) t.setTextColor(ACC);
            t.setPadding(px(4), px(12), px(4), px(12));
            t.setOnClickListener(v -> {
                Ui.tap(v);
                if (Ac.isAction(f)) acChange(r, s -> s.changed = f);
                else acChange(r, s -> s.toggle(f));
            });
            pills.add(t);
        }
        section(body, "Funções avançadas");
        LinearLayout box = Ui.col(this);
        grid(box, pills, 2, 8);
        body.addView(box, Ui.lp(-1, -2));
        if (vpos) {
            section(body, "Posição da aleta (vertical)");
            List<View> ps = new ArrayList<>();
            for (int i = 0; i <= 5; i++) {
                final int pos = i;
                boolean on = i == 0 ? st.swing : (!st.swing && st.vpos == i);
                TextView t = Ui.pill(this, i == 0 ? "BALANÇAR" : Ac.VPOS[i], on && st.power ? Ui.ACC_DARK : KEY);
                t.setTextSize(10.5f);
                if (on && st.power) t.setTextColor(ACC);
                t.setPadding(px(2), px(10), px(2), px(10));
                t.setOnClickListener(v -> {
                    Ui.tap(v);
                    if (pos == 0) acChange(r, s -> { s.swing = true; s.vpos = 0; s.changed = "swing"; });
                    else acChange(r, s -> { s.swing = false; s.vpos = pos; s.changed = "vpos"; });
                });
                ps.add(t);
            }
            LinearLayout pb = Ui.col(this);
            grid(pb, ps, 3, 6);
            body.addView(pb, Ui.lp(-1, -2));
        }
    }

    interface AcEdit { void edit(Ac.State s); }

    private void acChange(Store.Remote r, AcEdit e) {
        Ac.Proto p = r.acProto();
        if (p == null) return;
        Ac.State s = r.state();
        Ac.State probe = new Ac.State();
        probe.power = false;
        e.edit(probe);
        if (!s.power && !"power".equals(probe.changed)) { toast("O ar está desligado. Toque no botão vermelho para ligar."); return; }
        s.powerChanged = false;
        e.edit(s);
        sendFrame(new Ir.Frame(p.freq(), p.encode(s)));
        r.acState = s.save();
        if (r.saved()) Store.save(this, r);
        redrawKeepScroll();
    }

    private void redrawKeepScroll() {
        ScrollView sv = findScroll(top());
        int y = sv == null ? 0 : sv.getScrollY();
        redraw();
        ScrollView n = findScroll(top());
        if (n != null) n.post(() -> n.scrollTo(0, y));
    }

    /** The page in front (an old one may still be fading out under it). */
    private View top() { return root.getChildCount() == 0 ? root : root.getChildAt(root.getChildCount() - 1); }

    private static ScrollView findScroll(View v) {
        if (v instanceof ScrollView) return (ScrollView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { ScrollView s = findScroll(g.getChildAt(i)); if (s != null) return s; }
        }
        return null;
    }

    // ------------------------------------------------------------------ remote options (⋮)

    private void remoteMenu(Store.Remote r) {
        long at = Store.timer(this, r.id);
        boolean timer = at > System.currentTimeMillis();
        boolean wifi = r.wifi != null && !r.wifi.isEmpty();
        boolean isMain = r.id.equals(Quick.mainId(this));
        int hidden = Custom.hiddenCount(this, r);
        List<String> items = new ArrayList<>();
        items.add("Renomear");
        items.add(isMain ? "✓ É o controle principal (widget e notificação)" : "Usar como controle principal (widget e notificação)");
        items.add("Criar ícone na tela inicial");
        items.add(timer ? "Cancelar timer (desliga às " + hhmm(at) + ")" : "Timer para desligar");
        items.add(Custom.hasPhoto(this, r) ? "Trocar a foto do controle" : "Pôr foto do meu controle");
        if (Custom.hasPhoto(this, r)) items.add("Tirar a foto");
        if (hidden > 0) items.add("Botões escondidos (" + hidden + "): mostrar de novo");
        items.add("Informações do controle");
        if (!wifi) items.add("Trocar modelo (testar de novo)");
        items.add("Excluir");
        dialog().setTitle(r.name).setItems(items.toArray(new String[0]), (dlg, w) -> {
            String it = items.get(w);
            if (it.equals("Renomear")) ask("Novo nome", r.name, "OK", n -> { r.name = n; Store.save(this, r); Quick.refreshAll(this); redraw(); });
            else if (it.startsWith("Usar como controle principal")) { Quick.setMain(this, r.id); toast(r.name + " agora é o controle principal."); }
            else if (it.startsWith("✓")) toast("Ele já é o controle principal. Troque em Ajustes.");
            else if (it.equals("Criar ícone na tela inicial")) pinShortcut("r_" + r.id, r.name, r.kind, new Intent().putExtra("remote", r.id));
            else if (it.startsWith("Cancelar timer")) { Store.cancelTimer(this, r.id); toast("Timer cancelado."); redraw(); }
            else if (it.equals("Timer para desligar")) timerDialog(r);
            else if (it.contains("foto do") ) pickPhoto(r);
            else if (it.equals("Tirar a foto")) { Custom.removePhoto(this, r); redraw(); }
            else if (it.startsWith("Botões escondidos")) { Custom.unhideAll(this, r); toast("Todos os botões voltaram."); redraw(); }
            else if (it.equals("Informações do controle")) info(r);
            else if (it.startsWith("Trocar modelo")) {
                Db.Cat cat = null;
                for (Db.Cat c : Db.cats) if (c.name.equals(r.cat)) cat = c;
                if (cat == null) { toast("Categoria não encontrada."); return; }
                BrandItem bi = null;
                for (BrandItem b : brandItems(cat)) if (b.name.equals(r.brand)) bi = b;
                if (bi == null) { bi = new BrandItem(); bi.name = r.brand; }
                pair(cat, bi, r.id);
            } else if (it.equals("Excluir")) {
                dialog().setTitle("Excluir " + r.name + "?").setMessage("O controle sai de Meus controles. Dá para adicionar de novo depois.")
                    .setPositiveButton("EXCLUIR", (x, y) -> { Store.delete(this, r); Quick.refreshAll(this); goHome(); })
                    .setNegativeButton("Cancelar", null).show();
            }
        }).show();
    }

    /** The phone has to be near the device, pointed at it, when the time comes. */
    private void timerDialog(Store.Remote r) {
        final int[] mins = {15, 30, 45, 60, 90, 120, 180};
        String[] labels = {"15 minutos", "30 minutos", "45 minutos", "1 hora", "1 hora e meia", "2 horas", "3 horas"};
        dialog().setTitle("Desligar " + r.name + " daqui a…").setItems(labels, (d, w) -> {
            long at = System.currentTimeMillis() + mins[w] * 60_000L;
            boolean exact = Store.setTimer(this, r.id, at);
            boolean wifi = r.wifi != null && !r.wifi.isEmpty();
            toast("Desliga às " + hhmm(at) + (exact ? "." : " (pode atrasar uns minutos).") + (wifi ? " Deixe o celular no mesmo Wi-Fi da TV." : " Deixe o celular apontado para o aparelho."));
            redraw();
        }).setNegativeButton("Cancelar", null).show();
    }

    private void info(Store.Remote r) {
        StringBuilder s = new StringBuilder();
        s.append("Aparelho: ").append(r.cat).append("\nMarca: ").append(r.brand);
        if (r.ac != null) {
            Ac.Proto p = r.acProto();
            s.append("\nTipo de sinal: ").append(p == null ? r.ac : p.name);
            if (p != null) s.append("\nTemperatura: ").append(p.min).append(" a ").append(p.max).append(" °C");
            s.append("\n\nO app monta o sinal completo (regras da biblioteca IRremoteESP8266).");
        } else {
            Db.Model m = r.dbModel();
            if (m != null) {
                s.append("\nModelo na base: ").append(m.label)
                    .append("\nBotões: ").append(buttonsText(m))
                    .append("\nProtocolo: ").append(m.protocols())
                    .append("\nFonte: ").append(m.info.optString("s", "Flipper-IRDB"))
                    .append("\nAno: não informado pela base");
                String sz = tvSizes(m);
                s.append("\nPolegadas: ").append(sz.isEmpty() ? "não informado pela base (ela guarda o controle, não a TV)" : sz);
                String n = m.info.optString("n");
                if (!n.isEmpty()) s.append("\n\nNotas: ").append(n);
            }
        }
        s.append("\n\nSe algum botão não funcionar, use Trocar modelo e teste outro.");
        dialog().setTitle(r.name).setMessage(s.toString()).setPositiveButton("OK", null).show();
    }

    // ------------------------------------------------------------------ home-screen icons

    private void pinShortcut(String id, String label, String icon, Intent extras) {
        Intent i = new Intent(this, MainActivity.class).setAction(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtras(extras);
        Bitmap bmp = shortcutBitmap(icon);
        if (Build.VERSION.SDK_INT >= 26) {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) { toast("A tela inicial deste celular não aceita ícones de atalho."); return; }
            ShortcutInfo si = new ShortcutInfo.Builder(this, id).setShortLabel(label.length() > 24 ? label.substring(0, 24) : label)
                .setLongLabel(label).setIcon(android.graphics.drawable.Icon.createWithBitmap(bmp)).setIntent(i).build();
            try {
                sm.requestPinShortcut(si, null);
                toast("Confirme na janela que apareceu para criar o ícone.");
            } catch (Exception e) {
                toast("Não deu para criar o ícone: " + e.getMessage());
            }
        } else {
            Intent add = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            add.putExtra(Intent.EXTRA_SHORTCUT_INTENT, i);
            add.putExtra(Intent.EXTRA_SHORTCUT_NAME, label);
            add.putExtra(Intent.EXTRA_SHORTCUT_ICON, bmp);
            sendBroadcast(add);
            toast("Ícone enviado para a tela inicial.");
        }
    }

    private Bitmap shortcutBitmap(String icon) {
        int s = 192;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF111113);
        c.drawCircle(s / 2f, s / 2f, s / 2f, p);
        p.setColor(ACC);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s / 28f);
        c.drawCircle(s / 2f, s / 2f, s / 2f - s / 40f, p);
        Ui.Icon ic = new Ui.Icon(Ui.Icon.has(icon) ? icon : "remote", 0xFFF2F2F2);
        int pad = s / 4;
        ic.setBounds(pad, pad, s - pad, s - pad);
        ic.draw(c);
        return b;
    }

    // ------------------------------------------------------------------ sequences ("atalhos")

    private View macroRow(Store.Macro m) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.press(Ui.round(CARD, 16)));
        r.setPadding(px(14), px(10), px(10), px(10));
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(Ui.oval(KEY));
        ic.addView(Ui.icon(this, "bolt", ACC, 22), new FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER));
        r.addView(ic, Ui.lp(px(42), px(42)));
        LinearLayout t = Ui.col(this);
        t.setPadding(px(12), 0, 0, 0);
        t.addView(Ui.text(this, m.name, 15, TEXT, true));
        t.addView(Ui.text(this, m.steps.size() + (m.steps.size() == 1 ? " botão" : " botões"), 12, MUTED, false));
        r.addView(t, Ui.lp(0, -2, 1));
        FrameLayout play = Ui.key(this, "play", "Executar", 44, ACC);
        play.setOnClickListener(v -> { Ui.tap(v); whenDb(() -> runMacro(m)); });
        r.addView(play);
        r.setOnClickListener(v -> whenDb(() -> go(() -> macroEdit(m))));
        r.setOnLongClickListener(v -> {
            dialog().setTitle(m.name).setItems(new String[]{"Executar", "Editar", "Criar ícone na tela inicial", "Excluir"}, (d, w) -> {
                if (w == 0) runMacro(m);
                else if (w == 1) whenDb(() -> go(() -> macroEdit(m)));
                else if (w == 2) pinShortcut("m_" + m.id, m.name, "bolt", new Intent().putExtra("macro", m.id));
                else { Store.delete(this, m); redraw(); }
            }).show();
            return true;
        });
        return r;
    }

    private void runMacro(Store.Macro m) {
        if (m.steps.isEmpty()) { toast("Essa sequência ainda não tem botões."); return; }
        toast("Executando " + m.name + "…");
        Store.run(this, m, err -> toast(err == null ? m.name + ": pronto." : err));
    }

    private static final int[] DELAYS = {300, 500, 1000, 2000, 3000, 5000, 10000};
    private static final String[] DELAY_LABELS = {"quase nada (0,3 s)", "0,5 segundo", "1 segundo", "2 segundos", "3 segundos", "5 segundos", "10 segundos"};

    private static String delayText(int ms) {
        if (ms < 1000) return String.format(Locale.ROOT, "%.1f s", ms / 1000f).replace('.', ',');
        return (ms / 1000) + " s";
    }

    private void macroEdit(Store.Macro m) {
        TextView save = Ui.pill(this, "SALVAR", ACC);
        save.setPadding(px(16), px(8), px(16), px(8));
        LinearLayout outer = page(m.id == null ? "Nova sequência" : "Editar sequência", "Atalho de vários botões", true, save);
        LinearLayout body = scroll(outer);
        EditText name = field(m.name, "Nome (ex.: Cinema)");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { m.name = s.toString(); }
        });
        body.addView(name, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 6));
        save.setOnClickListener(v -> {
            if (m.name == null || m.name.trim().isEmpty()) m.name = "Minha sequência";
            if (m.steps.isEmpty()) { toast("Adicione pelo menos um botão."); return; }
            Store.save(this, m);
            toast("Sequência salva.");
            onBackPressed();
        });
        stepsUi(body, m);
    }

    private void stepsUi(LinearLayout body, Store.Macro m) {
        section(body, "Botões, na ordem");
        if (m.steps.isEmpty()) note(body, "Toque em Adicionar botão. Ex.: TV › LIGA/DESL, espera 3 s, Som › LIGA/DESL.");
        for (int i = 0; i < m.steps.size(); i++) {
            final int idx = i;
            Store.Step s = m.steps.get(i);
            LinearLayout r = Ui.row(this);
            r.setBackground(Ui.round(CARD, 14));
            r.setPadding(px(12), px(8), px(4), px(8));
            TextView n = Ui.text(this, String.valueOf(i + 1), 15, ACC, true);
            n.setPadding(0, 0, px(10), 0);
            r.addView(n);
            LinearLayout t = Ui.col(this);
            t.addView(Ui.text(this, s.label, 14.5f, TEXT, true));
            TextView dl = Ui.text(this, "depois espera " + delayText(s.delay) + "  ✎", 12, MUTED, false);
            dl.setOnClickListener(v -> dialog().setTitle("Esperar depois deste botão").setItems(DELAY_LABELS, (d, w) -> { s.delay = DELAYS[w]; redraw(); }).show());
            t.addView(dl);
            r.addView(t, Ui.lp(0, -2, 1));
            FrameLayout upk = Ui.key(this, "up", "Subir", 38, 0x00000000);
            upk.setOnClickListener(v -> { if (idx > 0) { Collections.swap(m.steps, idx, idx - 1); redraw(); } });
            FrameLayout dnk = Ui.key(this, "down", "Descer", 38, 0x00000000);
            dnk.setOnClickListener(v -> { if (idx < m.steps.size() - 1) { Collections.swap(m.steps, idx, idx + 1); redraw(); } });
            FrameLayout del = Ui.key(this, "close", "Tirar", 38, 0x00000000);
            del.setOnClickListener(v -> { m.steps.remove(idx); redraw(); });
            r.addView(upk); r.addView(dnk); r.addView(del);
            body.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        }
        TextView add = Ui.pill(this, "+  Adicionar botão", KEY);
        add.setOnClickListener(v -> addStep(m));
        body.addView(add, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 8));
        if (!m.steps.isEmpty()) {
            TextView test = Ui.pill(this, "▶  Testar agora", Ui.ACC_DARK);
            test.setOnClickListener(v -> runMacro(m));
            body.addView(test, Ui.lp(-1, -2));
        }
    }

    private void addStep(Store.Macro m) {
        List<Store.Remote> rs = Store.remotes(this);
        if (rs.isEmpty()) { toast("Salve um controle primeiro (Adicionar controle)."); return; }
        String[] names = new String[rs.size()];
        for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).name;
        dialog().setTitle("De qual controle?").setItems(names, (d, w) -> pickButton(m, rs.get(w))).show();
    }

    private void pickButton(Store.Macro m, Store.Remote r) {
        if (r.ac != null) {
            final String[] labels = {"Ligar (último ajuste)", "Desligar", "Ligar no frio 18°", "Ligar no frio 20°", "Ligar no frio 22°", "Ligar no frio 24°", "Ligar no frio 26°", "Ligar escolhendo modo, temperatura e ventilação…"};
            dialog().setTitle(r.name).setItems(labels, (d, w) -> {
                if (w == 7) { acCustomStep(m, r); return; }
                Ac.State s = r.state();
                if (w == 1) s.power = false;
                else { s.power = true; if (w >= 2) { s.mode = Ac.COOL; s.temp = 18 + (w - 2) * 2; } }
                Store.Step st = new Store.Step();
                st.label = r.name + " › " + labels[w];
                st.acp = r.ac;
                st.acs = s.save();
                m.steps.add(st);
                redraw();
            }).show();
            return;
        }
        if (r.wifi != null && !r.wifi.isEmpty()) { toast("TVs pelo Wi-Fi ainda não entram em atalhos e rotinas (use o controle infravermelho dela)."); return; }
        Db.Model mo = r.dbModel();
        if (mo == null) { toast("Controle não encontrado na base."); return; }
        List<Db.Btn> bs;
        try { bs = Db.buttons(mo); } catch (Exception e) { toast(String.valueOf(e.getMessage())); return; }
        List<Db.Btn> uniq = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Db.Btn b : bs) if (seen.add(b.label + "|" + b.sigKey())) uniq.add(b);
        String[] labels = new String[uniq.size()];
        for (int i = 0; i < uniq.size(); i++) labels[i] = uniq.get(i).label;
        dialog().setTitle(r.name).setItems(labels, (d, w) -> {
            Store.Step st = new Store.Step();
            st.label = r.name + " › " + labels[w];
            st.sig = uniq.get(w).sig;
            m.steps.add(st);
            redraw();
        }).show();
    }

    // ------------------------------------------------------------------ phone volume keys, voice, files picked

    private static final int REQ_VOICE = 41, REQ_PHOTO = 42, REQ_BACKUP_SAVE = 43, REQ_BACKUP_OPEN = 44, REQ_NOTIF = 45;
    private Store.Remote shown;          // the remote on screen (volume keys act on it)
    private String photoFor;             // remote waiting for a picked photo
    private final java.util.concurrent.ExecutorService wifiQ = java.util.concurrent.Executors.newSingleThreadExecutor();

    private boolean volKeys() { return Store.p(this).getBoolean("vol_keys", true); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && shown != null && volKeys()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) volumeKey(shown, code == KeyEvent.KEYCODE_VOLUME_UP);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void volumeKey(Store.Remote r, boolean up) {
        if (r.wifi != null && !r.wifi.isEmpty()) { wifiSend(r, up ? "vol_up" : "vol_dn"); return; }
        Ac.Proto p = r.acProto();
        if (p != null) {
            acChange(r, s -> { s.temp = up ? Math.min(p.max, s.temp + 1) : Math.max(p.min, s.temp - 1); s.changed = "temp"; });
            return;
        }
        Db.Model m = r.dbModel();
        if (m == null) return;
        try {
            List<Db.Btn> bs = Db.buttons(m);
            boolean ac = Quick.isAc(r);
            Db.Btn b = Db.find(bs, ac ? (up ? "temp_up" : "temp_dn") : (up ? "vol_up" : "vol_dn"));
            if (b != null) sendBtn(b);
            else toast("Esse controle não tem " + (ac ? "TEMP" : "VOL") + (up ? " +" : " −") + ".");
        } catch (Exception ignored) { }
    }

    private void startVoice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Ex.: liga a TV · aumenta o volume · canal 13 · ar 23 graus");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try { startActivityForResult(i, REQ_VOICE); }
        catch (Exception e) { toast("Este celular não tem reconhecimento de voz (instale o app Google)."); }
    }

    private void voiceHeard(List<String> said) {
        Voz.Cmd best = null;
        String text = said.isEmpty() ? "" : said.get(0);
        for (String s : said) { Voz.Cmd k = Voz.parse(this, s); if (k.understood()) { best = k; text = s; break; } }
        if (best == null) {
            dialog().setTitle("Não entendi").setMessage("Ouvi: \"" + text + "\"\n\nExemplos:\n• liga a TV / desliga o ar\n• aumenta o volume / abaixa 5 vezes\n• canal 13 / próximo canal\n• ar 23 graus / ar no frio\n• o nome de um atalho (ex.: cinema)")
                .setPositiveButton("FALAR DE NOVO", (d, w) -> startVoice()).setNegativeButton("Fechar", null).show();
            return;
        }
        final Voz.Cmd k = best;
        String who = k.macro != null ? "" : (k.remote == null ? "" : k.remote.name + ": ");
        toast("Entendi: " + who + k.what);
        flash();
        wifiQ.execute(() -> {
            String err;
            try { err = Voz.run(this, k); } catch (Exception e) { err = e.getMessage(); }
            final String fe = err;
            h.post(() -> {
                if (fe != null) toast(fe);
                if (shown != null && shown.ac != null) {
                    Store.Remote n = Store.remote(this, shown.id);
                    if (n != null) { shown.acState = n.acState; redrawKeepScroll(); }
                }
            });
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_VOICE) {
            ArrayList<String> l = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (l != null) whenDb(() -> voiceHeard(l));
        } else if (req == REQ_PHOTO && photoFor != null && data.getData() != null) {
            Store.Remote r = Store.remote(this, photoFor);
            if (r == null) return;
            try { Custom.savePhoto(this, r, data.getData()); toast("Foto guardada."); redraw(); }
            catch (Exception e) { toast("Não consegui usar essa foto: " + e.getMessage()); }
        } else if (req == REQ_BACKUP_SAVE && data.getData() != null) {
            try { int n = Backup.write(this, data.getData()); toast("Backup salvo (" + n + " controles)."); }
            catch (Exception e) { toast("Não consegui salvar: " + e.getMessage()); }
        } else if (req == REQ_BACKUP_OPEN && data.getData() != null) {
            try { String s = Backup.restore(this, data.getData()); toast(s); goHome(); }
            catch (Exception e) { toast("Não consegui restaurar: " + e.getMessage()); }
        }
    }

    // ------------------------------------------------------------------ settings ("Ajustes")

    private void ajustes() {
        LinearLayout body = scroll(page("Ajustes", "Fora do app, voz, Wi-Fi, backup", true));

        section(body, "Controle principal");
        Store.Remote main = Quick.main(this);
        note(body, "É o controle do widget, da notificação e do botão rápido (o que aparece ao puxar a barra de cima do celular).");
        body.addView(settingRow("remote", "Controle principal", main == null ? "Nenhum controle salvo" : main.name, v -> chooseMain()), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        body.addView(switchRow("Controle na notificação", "Botões na barra de notificações, sem abrir o app", Quick.notifOn(this), on -> {
            if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
            Quick.setNotif(this, on);
        }), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        body.addView(switchRow("Botões de volume do celular", "Com um controle aberto: VOL do celular muda o volume do aparelho (no ar, a temperatura)", volKeys(),
            on -> Store.p(this).edit().putBoolean("vol_keys", on).apply()), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        note(body, "Widget: segure num espaço vazio da tela inicial › Widgets › KAMUI Control. Toque no nome do controle no widget para trocar de controle.\nBotão rápido: puxe a barra de cima duas vezes › lápis (editar) › arraste \"KAMUI Control\".");

        section(body, "Voz");
        body.addView(settingRow("mic", "Comando de voz", "Ex.: \"liga a TV\", \"canal 13\", \"ar 23 graus\"", v -> startVoice()), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        section(body, "TVs pelo Wi-Fi");
        body.addView(settingRow("wifi", "Adicionar TV pelo Wi-Fi", "Samsung, LG e Roku no mesmo Wi-Fi — funciona de outro cômodo", v -> go(this::wifiAdd)), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        section(body, "Backup");
        note(body, "Guarda os controles, atalhos, rotinas, nomes de botões e fotos num arquivo. Use para trocar de celular ou se reinstalar o app.");
        body.addView(settingRow("backup", "Salvar backup", "Escolha onde guardar o arquivo", v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "kamui-control-backup-" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()) + ".json");
            try { startActivityForResult(i, REQ_BACKUP_SAVE); } catch (Exception e) { toast("Este celular não abriu o seletor de arquivos."); }
        }), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        body.addView(settingRow("backup", "Restaurar backup", "Junta com o que já está no celular", v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try { startActivityForResult(i, REQ_BACKUP_OPEN); } catch (Exception e) { toast("Este celular não abriu o seletor de arquivos."); }
        }), Ui.lp(-1, -2));

        section(body, "Problemas");
        note(body, "Se o app travar ou fechar sozinho, ele anota o que aconteceu aqui.");
        body.addView(settingRow("info", "Mandar relatório de erros", Crash.has(this) ? "Tem coisa anotada" : "Nada anotado até agora", v -> {
            if (Crash.has(this)) Crash.share(this); else toast("Nenhum erro anotado.");
        }), Ui.lp(-1, -2));
    }

    private View settingRow(String icon, String title, String sub, View.OnClickListener l) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.press(Ui.round(CARD, 14)));
        r.setPadding(px(14), px(12), px(10), px(12));
        r.addView(Ui.icon(this, icon, ACC, 24));
        LinearLayout t = Ui.col(this);
        t.setPadding(px(12), 0, 0, 0);
        t.addView(Ui.text(this, title, 15, TEXT, true));
        if (sub != null) t.addView(Ui.text(this, sub, 12, MUTED, false));
        r.addView(t, Ui.lp(0, -2, 1));
        r.addView(Ui.icon(this, "right", MUTED, 18));
        r.setOnClickListener(l);
        return r;
    }

    interface OnOff { void set(boolean on); }

    private View switchRow(String title, String sub, boolean on, OnOff l) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.press(Ui.round(CARD, 14)));
        r.setPadding(px(14), px(12), px(12), px(12));
        LinearLayout t = Ui.col(this);
        t.addView(Ui.text(this, title, 15, TEXT, true));
        if (sub != null) t.addView(Ui.text(this, sub, 12, MUTED, false));
        r.addView(t, Ui.lp(0, -2, 1));
        TextView sw = Ui.pill(this, on ? "LIGADO" : "DESLIGADO", on ? ACC : KEY);
        sw.setTextSize(12);
        sw.setPadding(px(12), px(8), px(12), px(8));
        r.addView(sw);
        r.setOnClickListener(v -> { Ui.tap(v); l.set(!on); redraw(); });
        return r;
    }

    private void chooseMain() {
        List<Store.Remote> rs = Store.remotes(this);
        if (rs.isEmpty()) { toast("Salve um controle primeiro."); return; }
        String[] names = new String[rs.size()];
        for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).name;
        dialog().setTitle("Controle principal").setItems(names, (d, w) -> { Quick.setMain(this, rs.get(w).id); toast(names[w] + " é o controle principal."); redraw(); }).show();
    }

    // ------------------------------------------------------------------ personalizing buttons and the photo

    /** Hides and renames buttons of a saved remote; returns what the screen should show. */
    private List<Db.Btn> personalize(Store.Remote r, List<Db.Btn> bs) {
        if (r == null || !r.saved()) return bs;
        List<Db.Btn> out = new ArrayList<>();
        for (Db.Btn b : bs) {
            if (Custom.hidden(this, r, b)) continue;
            if (Custom.renamed(this, r, b)) { b.custom = Custom.label(this, r, b); b.label = b.custom; }
            out.add(b);
        }
        return out;
    }

    /** Photo of the real remote + "Meus botões" at the top of a saved remote. */
    private void topExtras(LinearLayout body, Store.Remote r, List<Db.Btn> bs) {
        if (r == null || !r.saved()) return;
        Bitmap ph = Custom.photo(this, r, 700);
        if (ph != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(ph);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(CARD, 14));
            iv.setClipToOutline(true);
            iv.setOnClickListener(v -> {
                ImageView big = new ImageView(this);
                big.setImageBitmap(Custom.photo(this, r, 1400));
                big.setAdjustViewBounds(true);
                dialog().setView(big).setPositiveButton("Fechar", null).show();
            });
            body.addView(iv, Ui.margins(Ui.lp(-1, px(110)), 0, 0, 0, 10));
        }
        List<String> pins = Custom.pinned(this, r);
        if (pins.isEmpty()) return;
        Map<String, Db.Btn> bySig = new HashMap<>();
        for (Db.Btn b : bs) if (!bySig.containsKey(b.sigKey())) bySig.put(b.sigKey(), b);
        List<View> keys = new ArrayList<>();
        for (String s : pins) {
            Db.Btn b = bySig.get(s);
            if (b == null) continue;
            TextView t = pillKey(b, Ui.ACC_DARK);
            t.setText(lbl(b.key, b));
            keys.add(t);
        }
        if (keys.isEmpty()) return;
        TextView hd = Ui.text(this, "MEUS BOTÕES", 11, MUTED, true);
        hd.setLetterSpacing(0.08f);
        body.addView(hd, Ui.margins(Ui.lp(-1, -2), 4, 0, 0, 6));
        LinearLayout wrap = Ui.col(this);
        grid(wrap, keys, 3, 8);
        body.addView(wrap, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 12));
    }

    /** Long press on a button of a saved remote. */
    private void btnMenu(Db.Btn b) {
        Store.Remote r = shown;
        if (r == null || !r.saved()) { toast("Salve o controle para personalizar os botões."); return; }
        boolean pinned = Custom.isPinned(this, r, b), renamed = Custom.renamed(this, r, b);
        List<String> items = new ArrayList<>();
        items.add("Mudar o nome");
        if (renamed) items.add("Voltar o nome original");
        items.add(pinned ? "Tirar de Meus botões" : "Pôr em Meus botões (no topo)");
        if (pinned) { items.add("Mover para a esquerda"); items.add("Mover para a direita"); }
        items.add("Esconder este botão");
        items.add("Usar este botão num atalho");
        dialog().setTitle(b.label).setItems(items.toArray(new String[0]), (d, w) -> {
            switch (items.get(w)) {
                case "Mudar o nome": ask("Nome do botão", b.label, "OK", n -> { Custom.rename(this, r, b, n); redrawKeepScroll(); }); break;
                case "Voltar o nome original": Custom.rename(this, r, b, null); redrawKeepScroll(); break;
                case "Tirar de Meus botões": Custom.setPinned(this, r, b, false); redrawKeepScroll(); break;
                case "Mover para a esquerda": Custom.movePinned(this, r, b, -1); redrawKeepScroll(); break;
                case "Mover para a direita": Custom.movePinned(this, r, b, 1); redrawKeepScroll(); break;
                case "Esconder este botão": Custom.setHidden(this, r, b, true); toast("Escondido. Para mostrar de novo: ⋮ › Botões escondidos."); redrawKeepScroll(); break;
                case "Usar este botão num atalho": {
                    Store.Macro m = new Store.Macro();
                    m.name = b.label;
                    Store.Step st = new Store.Step();
                    st.label = r.name + " › " + b.label;
                    st.sig = b.sig;
                    m.steps.add(st);
                    go(() -> macroEdit(m));
                    break;
                }
                default: Custom.setPinned(this, r, b, true); toast("Está em Meus botões, no topo do controle."); redrawKeepScroll(); break;
            }
        }).show();
    }

    private void pickPhoto(Store.Remote r) {
        photoFor = r.id;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(Intent.createChooser(i, "Foto do controle"), REQ_PHOTO); }
        catch (Exception e) { toast("Não achei um app de fotos."); }
    }

    // ------------------------------------------------------------------ routines (time of day)

    private View rotinaRow(Rotina.R r) {
        LinearLayout row = Ui.row(this);
        row.setBackground(Ui.press(Ui.round(CARD, 14)));
        row.setPadding(px(14), px(10), px(8), px(10));
        row.addView(Ui.text(this, r.time(), 22, r.on ? TEXT : MUTED, true));
        LinearLayout t = Ui.col(this);
        t.setPadding(px(12), 0, 0, 0);
        t.addView(Ui.text(this, r.name, 14.5f, r.on ? TEXT : MUTED, true));
        t.addView(Ui.text(this, r.daysText() + " · " + r.act.steps.size() + (r.act.steps.size() == 1 ? " botão" : " botões") + (r.on ? "" : Rotina.missed(this, r.id) ? " · não rodou: o celular estava desligado na hora" : " · desligada"), 12, MUTED, false));
        row.addView(t, Ui.lp(0, -2, 1));
        TextView sw = Ui.pill(this, r.on ? "LIGADA" : "DESLIG.", r.on ? ACC : KEY);
        sw.setTextSize(11);
        sw.setPadding(px(10), px(7), px(10), px(7));
        sw.setOnClickListener(v -> { r.on = !r.on; Rotina.save(this, r); redraw(); });
        row.addView(sw);
        row.setOnClickListener(v -> { Rotina.R fresh = Rotina.get(this, r.id); go(() -> rotinaEdit(fresh)); });
        return row;
    }

    private void rotinaEdit(Rotina.R r0) {
        final Rotina.R r = r0 == null ? new Rotina.R() : r0;
        TextView save = Ui.pill(this, "SALVAR", ACC);
        save.setPadding(px(16), px(8), px(16), px(8));
        LinearLayout outer = page(r.id == null ? "Nova rotina" : "Editar rotina", "Na hora marcada o celular aperta os botões", true, save);
        LinearLayout body = scroll(outer);
        EditText name = field(r.name, "Nome (ex.: Dormir)");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { r.name = s.toString(); }
        });
        body.addView(name, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 6));
        save.setOnClickListener(v -> {
            if (r.name == null || r.name.trim().isEmpty()) r.name = "Minha rotina";
            if (r.act.steps.isEmpty()) { toast("Adicione pelo menos um botão."); return; }
            r.on = true;
            Rotina.save(this, r);
            boolean exact = Build.VERSION.SDK_INT < 31 || ((android.app.AlarmManager) getSystemService(ALARM_SERVICE)).canScheduleExactAlarms();
            long at = Rotina.nextAt(r, System.currentTimeMillis());
            toast("Rotina salva. Próxima: " + new SimpleDateFormat("EEE dd/MM HH:mm", new Locale("pt", "BR")).format(new Date(at)) + (exact ? "" : " (pode atrasar uns minutos)"));
            onBackPressed();
        });

        section(body, "Horário");
        TextView time = Ui.text(this, r.time(), 44, TEXT, true);
        time.setGravity(Gravity.CENTER);
        time.setBackground(Ui.press(Ui.round(CARD, 18)));
        time.setPadding(0, px(10), 0, px(10));
        time.setOnClickListener(v -> new android.app.TimePickerDialog(this, android.R.style.Theme_Material_Dialog_Alert,
            (tp, hh, mm) -> { r.hour = hh; r.min = mm; redraw(); }, r.hour, r.min, true).show());
        body.addView(time, Ui.lp(-1, -2));

        section(body, "Dias");
        LinearLayout days = Ui.row(this);
        for (int i = 0; i < 7; i++) {
            final int bit = 1 << i;
            boolean on = (r.days & bit) != 0;
            TextView d = Ui.pill(this, Rotina.DAYS[i], on ? ACC : KEY);
            d.setTextSize(11);
            d.setPadding(0, px(10), 0, px(10));
            d.setOnClickListener(v -> { r.days ^= bit; redraw(); });
            LinearLayout.LayoutParams lp = Ui.lp(0, -2, 1);
            if (i < 6) lp.rightMargin = px(4);
            days.addView(d, lp);
        }
        body.addView(days, Ui.lp(-1, -2));
        LinearLayout quick = Ui.row(this);
        String[][] presets = {{"Todo dia", "127"}, {"Seg a sex", "62"}, {"Fim de semana", "65"}, {"Só uma vez", "0"}};
        for (String[] p : presets) {
            TextView q = Ui.pill(this, p[0], r.days == Integer.parseInt(p[1]) ? Ui.ACC_DARK : CARD);
            q.setTextSize(11);
            q.setPadding(px(4), px(8), px(4), px(8));
            q.setOnClickListener(v -> { r.days = Integer.parseInt(p[1]); redraw(); });
            LinearLayout.LayoutParams lp = Ui.lp(0, -2, 1);
            lp.rightMargin = px(4);
            quick.addView(q, lp);
        }
        body.addView(quick, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
        note(body, r.days == 0 ? "Sem dia marcado: acontece uma vez, na próxima vez que der " + r.time() + "." : "Repete: " + r.daysText() + ".");

        stepsUi(body, r.act);
        note(body, "Na hora, o celular precisa estar apontado para os aparelhos. Pode estar com a tela apagada.");
        if (r.id != null) {
            TextView del = Ui.pill(this, "Excluir rotina", KEY);
            del.setOnClickListener(v -> dialog().setTitle("Excluir " + r.name + "?").setPositiveButton("EXCLUIR", (x, y) -> { Rotina.delete(this, r); onBackPressed(); })
                .setNegativeButton("Cancelar", null).show());
            body.addView(del, Ui.margins(Ui.lp(-1, -2), 0, 14, 0, 0));
        }
    }

    /** AC step with mode, temperature and fan chosen by the owner. */
    private void acCustomStep(Store.Macro m, Store.Remote r) {
        Ac.Proto p = r.acProto();
        if (p == null) return;
        final Ac.State s = r.state();
        s.power = true;
        dialog().setTitle("Modo").setItems(Ac.MODES, (d1, mode) -> {
            s.mode = mode;
            String[] temps = new String[p.max - p.min + 1];
            for (int i = 0; i < temps.length; i++) temps[i] = (p.min + i) + "°";
            dialog().setTitle("Temperatura").setItems(temps, (d2, ti) -> {
                s.temp = p.min + ti;
                dialog().setTitle("Ventilação").setItems(Ac.FANS, (d3, fan) -> {
                    s.fan = fan;
                    Store.Step st = new Store.Step();
                    st.label = r.name + " › ligar " + Ac.MODES[mode].toLowerCase(Locale.ROOT) + " " + s.temp + "° vent. " + Ac.FANS[fan].toLowerCase(Locale.ROOT);
                    st.acp = r.ac;
                    st.acs = s.save();
                    m.steps.add(st);
                    redraw();
                }).show();
            }).show();
        }).show();
    }

    // ------------------------------------------------------------------ TVs over Wi-Fi

    private void wifiAdd() {
        LinearLayout outer = page("TV pelo Wi-Fi", "Samsung, LG (webOS) e Roku", true);
        LinearLayout body = scroll(outer);
        note(body, "O celular e a TV precisam estar no mesmo Wi-Fi, e a TV ligada. Na primeira vez a TV pergunta se pode — escolha PERMITIR/ACEITAR com o controle da TV.");
        LinearLayout res = Ui.col(this);
        body.addView(res, Ui.lp(-1, -2));
        TextView scan = Ui.pill(this, "PROCURAR TVs", ACC);
        scan.setTextSize(15);
        scan.setPadding(px(16), px(14), px(16), px(14));
        body.addView(scan, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 8));
        TextView manual = Ui.pill(this, "Digitar o IP da TV", KEY);
        body.addView(manual, Ui.lp(-1, -2));
        note(body, "Onde ver o IP: na TV, Configurações › Rede › Status da rede (ou Sobre). Ex.: 192.168.0.25.\nAndroid TV / Google TV pelo Wi-Fi ainda não: use o infravermelho.");
        scan.setOnClickListener(v -> {
            res.removeAllViews();
            LinearLayout w = Ui.row(this);
            w.setGravity(Gravity.CENTER);
            w.addView(new ProgressBar(this), Ui.lp(px(30), px(30)));
            w.addView(Ui.text(this, "  Procurando (uns 5 segundos)…", 14, MUTED, false));
            res.addView(w, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 6));
            wifiQ.execute(() -> {
                List<Wifi.Tv> l = Wifi.discover(this);
                h.post(() -> {
                    res.removeAllViews();
                    if (l.isEmpty()) { note(res, "Não achei TV. Confira se a TV está ligada e no mesmo Wi-Fi, ou digite o IP."); return; }
                    for (Wifi.Tv t : l) {
                        View r = settingRow("tv", t.name, Wifi.typeName(t.type) + " · " + t.ip + (t.model.isEmpty() ? "" : " · " + t.model), x -> wifiPair(t));
                        res.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
                    }
                });
            });
        });
        manual.setOnClickListener(v -> ask("IP da TV", "192.168.", "PROCURAR", ip -> {
            toast("Procurando " + ip + "…");
            wifiQ.execute(() -> {
                Wifi.Tv t = Wifi.identify(ip.trim(), "");
                h.post(() -> { if (t == null) toast("Nada respondeu nesse IP como Samsung, LG ou Roku."); else wifiPair(t); });
            });
        }));
    }

    private void wifiPair(Wifi.Tv t) {
        AlertDialog d = dialog().setTitle(t.name).setMessage("Conectando…").setNegativeButton("Fechar", null).create();
        d.show();
        wifiQ.execute(() -> {
            try {
                org.json.JSONObject w = Wifi.pair(t, s -> h.post(() -> d.setMessage(s)));
                h.post(() -> {
                    d.dismiss();
                    Store.Remote r = new Store.Remote();
                    r.name = t.name;
                    r.brand = t.type.equals("samsung") ? "Samsung" : t.type.equals("lg") ? "LG" : "Roku";
                    r.cat = "TV"; r.kind = "tv"; r.wifi = w.toString();
                    for (Db.Cat c : Db.cats) if ("tv".equals(c.kind)) r.cat = c.name;
                    ask("Nome do controle", r.name + " (Wi-Fi)", "SALVAR", n -> { r.name = n; Store.save(this, r); openSaved(r); });
                });
            } catch (Exception e) {
                h.post(() -> d.setMessage("Não deu: " + e.getMessage() + "\n\nA TV está ligada e no mesmo Wi-Fi? Em algumas Samsung: Configurações › Geral › Gerenciador de dispositivos externos › Notificação de acesso: ligada."));
            }
        });
    }

    private void wifiSend(Store.Remote r, String key) {
        flash();
        wifiQ.execute(() -> {
            String err = Wifi.press(this, r, key);
            if (err != null) h.post(() -> toast(err));
        });
    }

    private FrameLayout wifiKey(Store.Remote r, String type, String key, String icon, String label, int size, int color) {
        FrameLayout f = Ui.key(this, icon, label, size, color);
        if (!Wifi.supports(type, key)) { f.setAlpha(0.25f); f.setOnClickListener(v -> toast("Essa TV não aceita esse botão pelo Wi-Fi.")); return f; }
        if (isRepeat(key)) Ui.hold(f, () -> wifiSend(r, key));
        else f.setOnClickListener(v -> { Ui.tap(v); wifiSend(r, key); });
        return f;
    }

    private void wifiScreen(Store.Remote r) {
        String type = "";
        try { type = new org.json.JSONObject(r.wifi).optString("t"); } catch (Exception ignored) { }
        final String ty = type;
        View right = r.saved() ? iconKey("more", "Opções", v -> remoteMenu(r)) : savePill(r);
        View d = dot();
        LinearLayout outer = page(r.name, Wifi.typeName(ty) + " · pelo Wi-Fi", true, d, right);
        irDot = d;
        shown = r;
        LinearLayout body = scroll(outer);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        topExtras(body, r, new ArrayList<>());

        LinearLayout top = Ui.row(this);
        boolean roku = ty.equals("roku");
        top.addView(labeled(wifiKey(r, ty, roku ? "power" : "off", "power", "Desligar", 64, ACC), roku ? "LIGA/DESL" : "DESLIGAR"));
        top.addView(new View(this), Ui.lp(0, 1, 1));
        if (!roku) { top.addView(labeled(wifiKey(r, ty, "on", "power", "Ligar", 56, KEY), "LIGAR*")); top.addView(Ui.gap(this, 10)); }
        top.addView(labeled(wifiKey(r, ty, "input", "input", "Fonte", 56, KEY), "FONTE"));
        top.addView(Ui.gap(this, 10));
        top.addView(labeled(wifiKey(r, ty, "mute", "mute", "Mudo", 56, KEY), "MUDO"));
        body.addView(top, Ui.margins(Ui.lp(-1, -2), 4, 8, 4, 16));

        Widgets.DPad pad = new Widgets.DPad(this, true, true, true, true, true, key -> wifiSend(r, key));
        body.addView(pad, Ui.margins(Ui.lp(px(236), px(236)), 0, 0, 0, 16));

        List<View> nav = new ArrayList<>();
        String[][] navs = {{"back", "back", "VOLTAR"}, {"home", "home", "INÍCIO"}, {"menu", "menu", "MENU"}, {"info", "info", "INFO"}, {"exit", "exit", "SAIR"}};
        for (String[] n : navs) if (Wifi.supports(ty, n[0])) nav.add(labeled(wifiKey(r, ty, n[0], n[1], n[2], 54, KEY), n[2]));
        centerRows(body, nav, 5);

        LinearLayout vc = Ui.row(this);
        vc.setGravity(Gravity.CENTER);
        vc.addView(wifiRocker(r, "vol_up", "vol_dn", "VOL"));
        LinearLayout mid = Ui.col(this);
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        final LinearLayout keypad = Ui.col(this);
        keypad.setVisibility(View.GONE);
        FrameLayout kp = Ui.key(this, "keypad", "123", 56, KEY);
        kp.setOnClickListener(v -> keypad.setVisibility(keypad.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        mid.addView(labeled(kp, "123"));
        vc.addView(mid, Ui.margins(Ui.lp(-2, -2), 22, 0, 22, 0));
        vc.addView(wifiRocker(r, "ch_up", "ch_dn", "CANAL"));
        body.addView(vc, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 12));
        List<View> nums = new ArrayList<>();
        for (String n : new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", ""}) {
            if (n.isEmpty()) { nums.add(new View(this)); continue; }
            nums.add(wifiKey(r, ty, n, "", n, 58, KEY));
        }
        centerRows(keypad, nums, 3);
        body.addView(keypad, Ui.lp(-1, -2));

        List<View> media = new ArrayList<>();
        for (String m : new String[]{"rew", "play_pause", "ff", "stop"}) if (Wifi.supports(ty, m)) media.add(wifiKey(r, ty, m, m, m, 54, KEY));
        centerRows(body, media, 4);

        List<View> apps = new ArrayList<>();
        for (String[] a : new String[][]{{"netflix", "NETFLIX"}, {"youtube", "YOUTUBE"}}) {
            if (!Wifi.supports(ty, a[0])) continue;
            TextView p = Ui.pill(this, a[1], KEY);
            p.setOnClickListener(v -> { Ui.tap(v); wifiSend(r, a[0]); });
            apps.add(p);
        }
        if (!apps.isEmpty()) { LinearLayout w = Ui.col(this); grid(w, apps, 2, 8); body.addView(w, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 6)); }

        if (ty.equals("samsung") || ty.equals("lg")) {
            LinearLayout cols = Ui.row(this);
            int[] cs = {0xFFE53935, 0xFF43A047, 0xFFFDD835, 0xFF1E88E5};
            String[] ck = {"red", "green", "yellow", "blue"};
            for (int i = 0; i < 4; i++) {
                final String k = ck[i];
                View c = new View(this);
                c.setBackground(Ui.press(Ui.round(cs[i], 8)));
                c.setOnClickListener(v -> { Ui.tap(v); wifiSend(r, k); });
                LinearLayout.LayoutParams lp = Ui.lp(0, px(30), 1);
                if (i < 3) lp.rightMargin = px(8);
                cols.addView(c, lp);
            }
            body.addView(cols, Ui.margins(Ui.lp(-1, -2), 8, 10, 8, 6));
        }
        note(body, (roku ? "" : "* LIGAR pelo Wi-Fi só funciona se a TV deixar (opção \"ligar pela rede\"/\"ligar com o celular\"). Se não ligar, use um controle infravermelho. ")
            + "Pelo Wi-Fi o celular não precisa estar apontado: funciona de qualquer lugar da casa.");
    }

    private View wifiRocker(Store.Remote r, String plus, String minus, String name) {
        LinearLayout p = Ui.col(this);
        p.setGravity(Gravity.CENTER_HORIZONTAL);
        p.setBackground(Ui.round(KEY, 34));
        FrameLayout a = Ui.key(this, "plus", "+", 68, 68, 0x00000000, TEXT, -1);
        FrameLayout b = Ui.key(this, "minus", "−", 68, 68, 0x00000000, TEXT, -1);
        Ui.hold(a, () -> wifiSend(r, plus));
        Ui.hold(b, () -> wifiSend(r, minus));
        p.addView(a);
        TextView t = Ui.text(this, name, 11, MUTED, true);
        t.setPadding(0, px(4), 0, px(4));
        p.addView(t);
        p.addView(b);
        p.setLayoutParams(Ui.lp(px(68), -2));
        return p;
    }

    // ------------------------------------------------------------------ search all models

    private void search() {
        LinearLayout outer = page("Buscar modelo", "Marca, modelo ou tipo (ex.: samsung tv, springer)", true);
        EditText q = field("", "Digite aqui");
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        outer.addView(q, Ui.margins(Ui.lp(-1, -2), 16, 4, 16, 8));
        LinearLayout body = scroll(outer);
        final Runnable[] run = new Runnable[1];
        run[0] = () -> {
            body.removeAllViews();
            String s = q.getText().toString().trim();
            if (s.length() < 2) { note(body, "Digite pelo menos 2 letras. Dica: \"ar\" mostra os ar-condicionados."); return; }
            List<Db.Model> res = Db.search(s, 120);
            if (res.isEmpty()) { note(body, "Nada encontrado. Tente só a marca."); return; }
            note(body, res.size() >= 120 ? "Mostrando os 120 primeiros. Escreva mais para filtrar." : res.size() + " encontrados");
            for (Db.Model m : res) {
                LinearLayout r = Ui.row(this);
                r.setBackground(Ui.press(Ui.round(CARD, 14)));
                r.setPadding(px(12), px(10), px(10), px(10));
                r.addView(Ui.icon(this, m.brand.cat.kind, TEXT, 26));
                LinearLayout t = Ui.col(this);
                t.setPadding(px(12), 0, 0, 0);
                t.addView(Ui.text(this, m.brand.name + " — " + m.label, 14.5f, TEXT, true));
                t.addView(Ui.text(this, m.brand.cat.name + " · " + buttonsText(m), 12, MUTED, false));
                r.addView(t, Ui.lp(0, -2, 1));
                r.setOnClickListener(v -> {
                    Store.Remote tmp = new Store.Remote();
                    tmp.name = m.brand.name + " " + catShort(m.brand.cat.name);
                    tmp.cat = m.brand.cat.name; tmp.kind = m.brand.cat.kind; tmp.brand = m.brand.name; tmp.model = m.id();
                    go(() -> remoteScreen(tmp));
                });
                body.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
            }
        };
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { h.removeCallbacks(run[0]); h.postDelayed(run[0], 250); }
        });
        run[0].run();
        q.requestFocus();
    }

    // ------------------------------------------------------------------ about

    private void about() {
        LinearLayout body = scroll(page("Sobre", "KAMUI Control", true));
        String range = Ir.range(this);
        String ir = Ir.has(this) ? "sim" + (range.isEmpty() ? "" : " (" + range + ")") : "não encontrado neste celular";
        note(body, "Infravermelho: " + ir);
        note(body, "Base: " + thousands(Db.totalModels) + " controles, " + thousands(Db.totalButtons) + " botões, " + Db.cats.size() + " tipos de aparelho.");
        note(body, "Fontes:\n• Códigos: Flipper-IRDB (github.com/Lucaslhm/Flipper-IRDB), domínio público (CC0)\n• Ar-condicionado completo: adaptado da biblioteca IRremoteESP8266 (LGPL-2.1)\n• TV LG pelo Wi-Fi: pareamento da PyWebOSTV (MIT, © 2017 Srivatsan Iyer)\n\nKAMUI Control é um programa livre: o código está no repositório do projeto, com todas as licenças.");
        note(body, "Ano dos aparelhos: as bases quase nunca informam. Quando existe, aparece nas notas do controle (⋮ › Informações).");
        note(body, "Como usar: aponte a ponta de cima do celular para o aparelho, a até uns 3 metros. Segure VOL, CANAL, TEMP e as setas para repetir.");
        note(body, "Atalhos: sequência de botões de vários controles; dá para criar ícone na tela inicial. Timer: o celular precisa estar apontado para o aparelho na hora.");
    }
}
