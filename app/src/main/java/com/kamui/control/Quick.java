package com.kamui.control;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.RemoteViews;
import android.widget.Toast;

import java.util.List;

/**
 * The "principal" remote outside the app: home-screen widget, notification remote, quick-settings tile
 * and the phone's volume keys. Every button goes through {@link #press}.
 */
final class Quick {
    private Quick() {}

    static final String ACTION = "com.kamui.control.QUICK";
    static final String CHANNEL = "controle";
    static final int NOTIF_ID = 77;

    /** Button slots on the widget / notification, and the view ids that show them. */
    static final String[] KEYS = {"power", "vol_dn", "vol_up", "mute", "ch_dn", "ch_up", "input", "left", "up", "ok", "down", "right", "back", "home", "menu"};
    static final int[] IDS = {R.id.q_power, R.id.q_voldn, R.id.q_volup, R.id.q_mute, R.id.q_chdn, R.id.q_chup, R.id.q_input,
        R.id.q_left, R.id.q_up, R.id.q_ok, R.id.q_down, R.id.q_right, R.id.q_back, R.id.q_home, R.id.q_menu};
    static final String[] TV_LABELS = {"LIGA", "VOL −", "VOL +", "MUDO", "CANAL −", "CANAL +", "FONTE", "◀", "▲", "OK", "▼", "▶", "VOLTAR", "INÍCIO", "MENU"};
    static final String[] AC_LABELS = {"LIGA", "TEMP −", "TEMP +", "ALETA", "VENT.", "MODO", "TURBO", "", "", "", "", "", "", "", ""};

    // ------------------------------------------------------------------ which remote

    static String mainId(Context c) {
        String id = Store.p(c).getString("main_remote", null);
        List<Store.Remote> rs = Store.remotes(c);
        if (id != null) for (Store.Remote r : rs) if (r.id.equals(id)) return id;
        return rs.isEmpty() ? null : rs.get(0).id;
    }

    static Store.Remote main(Context c) { String id = mainId(c); return id == null ? null : Store.remote(c, id); }

    static void setMain(Context c, String id) {
        Store.p(c).edit().putString("main_remote", id).apply();
        refreshAll(c);
    }

    /** Switches to the next saved remote (tap on the name in the widget / notification). */
    static void next(Context c) {
        List<Store.Remote> rs = Store.remotes(c);
        if (rs.isEmpty()) return;
        String id = mainId(c);
        int i = 0;
        for (int k = 0; k < rs.size(); k++) if (rs.get(k).id.equals(id)) i = k;
        setMain(c, rs.get((i + 1) % rs.size()).id);
    }

    static boolean isAc(Store.Remote r) { return r != null && (r.ac != null || "ac".equals(r.kind) || "Ar-condicionado".equals(r.cat)); }

    static String title(Store.Remote r) {
        if (r == null) return "KAMUI · nenhum controle salvo";
        if (r.ac != null) {
            Ac.State s = r.state();
            return r.name + (s.power ? " · " + s.temp + "° " + Ac.MODES[s.mode] : " · desligado");
        }
        return r.name;
    }

    // ------------------------------------------------------------------ pressing a button

    interface Result { void done(String message); }

    /** One press at a time, in the order they were tapped: two quick taps on TEMP + must count as two. */
    private static final java.util.concurrent.ExecutorService LINE = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Sends one slot of the main remote (or of the given remote), on a background thread. */
    static void press(Context c, String remoteId, String key, Result res) {
        final Context app = c.getApplicationContext();
        LINE.execute(() -> {
            String msg;
            try { msg = pressNow(app, remoteId, key); } catch (Exception e) { msg = "Erro: " + e.getMessage(); }
            final String m = msg;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (res != null) res.done(m);
                refreshAll(app);
            });
        });
    }

    /** @return null when sent, or a message for the user. */
    static synchronized String pressNow(Context c, String remoteId, String key) throws Exception {
        Store.Remote r = remoteId == null ? main(c) : Store.remote(c, remoteId);
        if (r == null) return "Salve um controle no KAMUI Control primeiro.";
        if (r.wifi != null && !r.wifi.isEmpty()) return Wifi.press(c, r, key);
        Ac.Proto p = r.acProto();
        if (p != null) {
            Ac.State s = r.state();
            s.powerChanged = false;
            switch (key) {
                case "power": s.power = !s.power; s.changed = "power"; s.powerChanged = true; break;
                case "vol_up": case "temp_up": s.temp = Math.min(p.max, s.temp + 1); s.changed = "temp"; break;
                case "vol_dn": case "temp_dn": s.temp = Math.max(p.min, s.temp - 1); s.changed = "temp"; break;
                case "mute": case "swing": s.swing = !s.swing; s.changed = "swing"; break;
                case "ch_dn": case "fan": s.fan = (s.fan + 1) % 4; s.changed = "fan"; break;
                case "ch_up": case "mode": s.mode = (s.mode + 1) % 5; s.changed = "mode"; break;
                case "input": case "turbo": s.toggle("turbo"); break;
                default: return "Esse botão não existe no ar.";
            }
            if (!s.power && !"power".equals(s.changed)) return "O ar está desligado.";
            String err = Ir.sendNow(c, new Ir.Frame(p.freq(), p.encode(s)));
            r.acState = s.save();
            Store.save(c, r);
            return err;
        }
        Db.load(c);
        Db.Model m = r.dbModel();
        if (m == null) return "Controle não encontrado na base.";
        List<Db.Btn> bs = Db.buttons(m);
        String k = key;
        if (isAc(r)) {
            if (k.equals("vol_up")) k = "temp_up";
            else if (k.equals("vol_dn")) k = "temp_dn";
            else if (k.equals("mute")) k = "swing";
            else if (k.equals("ch_up")) k = "mode";
            else if (k.equals("ch_dn")) k = "fan";
            else if (k.equals("input")) k = "turbo";
        }
        Db.Btn b = Db.find(bs, k);
        if (b == null && k.equals("fan")) b = Db.find(bs, "speed");
        if (b == null) {
            for (Db.Btn x : bs) if (Custom.label(c, r, x).equalsIgnoreCase(k)) { b = x; break; }
        }
        if (b == null) return "O controle " + r.name + " não tem esse botão.";
        return Ir.sendNow(c, Ir.build(b.sig));
    }

    // ------------------------------------------------------------------ widget & notification views

    private static int flags() { return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0); }

    private static PendingIntent keyIntent(Context c, String key, int code) {
        Intent i = new Intent(c, Act.class).setAction(ACTION).putExtra("k", key);
        return PendingIntent.getBroadcast(c, code, i, flags());
    }

    /** compact = the one-line notification (only the first 6 buttons, no extra rows). */
    static void wire(Context c, RemoteViews v, boolean compact) {
        Store.Remote r = main(c);
        boolean ac = isAc(r);
        v.setTextViewText(R.id.q_title, title(r));
        v.setOnClickPendingIntent(R.id.q_title, keyIntent(c, "_next", 900));
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (r != null) open.putExtra("remote", r.id);
        v.setOnClickPendingIntent(R.id.q_open, PendingIntent.getActivity(c, 901, open, flags()));
        int n = compact ? 6 : IDS.length;
        for (int i = 0; i < n; i++) {
            String label = ac ? AC_LABELS[i] : TV_LABELS[i];
            v.setTextViewText(IDS[i], label);
            v.setViewVisibility(IDS[i], label.isEmpty() ? android.view.View.INVISIBLE : android.view.View.VISIBLE);
            v.setOnClickPendingIntent(IDS[i], keyIntent(c, KEYS[i], 910 + i));
        }
        if (compact) return;
        v.setViewVisibility(R.id.q_row3, ac ? android.view.View.GONE : android.view.View.VISIBLE);
        v.setViewVisibility(R.id.q_row4, ac ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    static void refreshAll(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, Widget.class));
            if (ids != null && ids.length > 0) {
                RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.quick_widget);
                wire(c, v, false);
                m.updateAppWidget(ids, v);
            }
        } catch (Exception ignored) { }
        if (notifOn(c)) showNotif(c);
        if (Build.VERSION.SDK_INT >= 24) {
            try { TileService.requestListeningState(c, new ComponentName(c, QTile.class)); } catch (Exception ignored) { }
        }
    }

    static boolean notifOn(Context c) { return Store.p(c).getBoolean("notif_remote", false); }

    static void setNotif(Context c, boolean on) {
        Store.p(c).edit().putBoolean("notif_remote", on).apply();
        if (on) showNotif(c);
        else ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NOTIF_ID);
    }

    static void showNotif(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Controle na notificação", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            ch.enableVibration(false);
            nm.createNotificationChannel(ch);
        }
        RemoteViews small = new RemoteViews(c.getPackageName(), R.layout.quick_notif);
        wire(c, small, true);
        RemoteViews big = new RemoteViews(c.getPackageName(), R.layout.quick_widget);
        wire(c, big, false);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_tile).setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
            .setCustomContentView(small).setCustomBigContentView(big)
            .setContentTitle(title(main(c)));
        if (Build.VERSION.SDK_INT >= 24) b.setStyle(new Notification.DecoratedCustomViewStyle());
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_LOW);
        try { nm.notify(NOTIF_ID, b.build()); } catch (SecurityException ignored) { }
    }

    // ------------------------------------------------------------------ receivers & tile

    /** Button pressed on the widget or the notification. */
    public static final class Act extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            String k = i.getStringExtra("k");
            if (k == null) return;
            if (k.equals("_next")) { next(c); return; }
            final PendingResult pr = goAsync();
            final Context app = c.getApplicationContext();
            press(app, null, k, msg -> {
                if (msg != null) Toast.makeText(app, msg, Toast.LENGTH_SHORT).show();
                pr.finish();
            });
        }
    }

    /** Home-screen widget. */
    public static final class Widget extends AppWidgetProvider {
        @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.quick_widget);
            wire(c, v, false);
            m.updateAppWidget(ids, v);
        }
    }

    /** Quick-settings tile: turns the main remote's device on / off. */
    public static final class QTile extends TileService {
        @Override public void onStartListening() {
            Tile t = getQsTile();
            if (t == null) return;
            Store.Remote r = main(this);
            t.setLabel(r == null ? "KAMUI Control" : r.name);
            t.setState(r == null ? Tile.STATE_UNAVAILABLE : Tile.STATE_INACTIVE);
            t.setIcon(Icon.createWithResource(this, R.drawable.ic_tile));
            t.updateTile();
        }

        @Override public void onClick() {
            Tile t = getQsTile();
            if (t != null) { t.setState(Tile.STATE_ACTIVE); t.updateTile(); }
            press(this, null, "power", msg -> {
                if (msg != null) Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
                Tile u = getQsTile();
                if (u != null) { u.setState(Tile.STATE_INACTIVE); u.updateTile(); }
            });
        }
    }
}
