package com.kamui.control;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Routines: at a time of day (on chosen weekdays, or just once) the phone sends a list of buttons,
 * e.g. "22:00 — ar do quarto: ligar no frio 23°". The phone must be pointed at the devices at that time.
 */
final class Rotina {
    private Rotina() {}

    static final String[] DAYS = {"DOM", "SEG", "TER", "QUA", "QUI", "SEX", "SÁB"};

    static final class R {
        String id, name = "Minha rotina";
        int hour = 22, min = 0;
        int days = 0;          // bit 0 = domingo … bit 6 = sábado; 0 = só uma vez
        boolean on = true;
        final Store.Macro act = new Store.Macro();

        JSONObject json() throws Exception {
            act.name = name;
            return new JSONObject().put("id", id).put("name", name).put("h", hour).put("m", min).put("days", days).put("on", on)
                .put("act", act.json());
        }

        static R of(JSONObject o) {
            R r = new R();
            r.id = o.optString("id");
            r.name = o.optString("name", "Rotina");
            r.hour = o.optInt("h", 22);
            r.min = o.optInt("m", 0);
            r.days = o.optInt("days", 0);
            r.on = o.optBoolean("on", true);
            JSONObject a = o.optJSONObject("act");
            JSONArray s = a == null ? null : a.optJSONArray("steps");
            for (int k = 0; s != null && k < s.length(); k++) {
                try { r.act.steps.add(Store.Step.of(s.getJSONObject(k))); } catch (Exception ignored) { }
            }
            r.act.name = r.name;
            return r;
        }

        String time() { return String.format(Locale.ROOT, "%02d:%02d", hour, min); }

        String daysText() {
            if (days == 0) return "só uma vez";
            if (days == 0x7F) return "todo dia";
            if (days == 0x3E) return "seg a sex";
            if (days == 0x41) return "fim de semana";
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) { if (b.length() > 0) b.append(", "); b.append(DAYS[i].toLowerCase(Locale.ROOT)); }
            return b.toString();
        }
    }

    // ------------------------------------------------------------------ storage

    static List<R> all(Context c) {
        List<R> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Store.p(c).getString("routines", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(R.of(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        return l;
    }

    static R get(Context c, String id) {
        for (R r : all(c)) if (r.id.equals(id)) return r;
        return null;
    }

    static synchronized void save(Context c, R r) {
        if (r.id == null) r.id = "r" + UUID.randomUUID().toString().substring(0, 7);
        List<R> l = all(c);
        boolean found = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(r.id)) { l.set(i, r); found = true; }
        if (!found) l.add(r);
        write(c, l);
        Store.p(c).edit().remove("routine_missed_" + r.id).apply();
        schedule(c, r);
    }

    /** A "só uma vez" routine that already had its turn. */
    static synchronized void switchOff(Context c, String id) {
        List<R> l = all(c);
        for (R r : l) if (r.id.equals(id)) r.on = false;
        write(c, l);
        cancel(c, id);
    }

    /** Was the last "só uma vez" lost because the phone was off at that time? */
    static boolean missed(Context c, String id) { return Store.p(c).contains("routine_missed_" + id); }

    static synchronized void delete(Context c, R r) {
        List<R> l = all(c);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id.equals(r.id)) l.remove(i);
        write(c, l);
        cancel(c, r.id);
        Store.p(c).edit().remove("routine_missed_" + r.id).remove("routine_last_" + r.id).apply();
    }

    static void write(Context c, List<R> l) {
        JSONArray a = new JSONArray();
        try { for (R r : l) a.put(r.json()); } catch (Exception ignored) { }
        Store.p(c).edit().putString("routines", a.toString()).apply();
    }

    // ------------------------------------------------------------------ scheduling

    /** Next time this routine fires, after {@code now}. */
    static long nextAt(R r, long now) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.set(Calendar.HOUR_OF_DAY, r.hour);
        cal.set(Calendar.MINUTE, r.min);
        for (int i = 0; i < 8; i++) {
            if (cal.getTimeInMillis() > now) {
                int dow = cal.get(Calendar.DAY_OF_WEEK) - 1;   // 0 = domingo
                if (r.days == 0 || (r.days & (1 << dow)) != 0) return cal.getTimeInMillis();
            }
            cal.add(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, r.hour);
            cal.set(Calendar.MINUTE, r.min);
        }
        return cal.getTimeInMillis();
    }

    private static PendingIntent intent(Context c, String id) {
        Intent i = new Intent(c, Fire.class).setAction("com.kamui.control.ROUTINE").putExtra("id", id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getBroadcast(c, ("rot" + id).hashCode(), i, flags);
    }

    /** @return false when only an inexact alarm was possible. */
    static boolean schedule(Context c, R r) {
        if (!r.on || r.act.steps.isEmpty()) { cancel(c, r.id); return true; }
        return scheduleAt(c, r.id, nextAt(r, System.currentTimeMillis()));
    }

    private static boolean scheduleAt(Context c, String id, long at) {
        Store.p(c).edit().putLong("routine_next_" + id, at).apply();
        return alarm(c, at, intent(c, id));
    }

    static void cancel(Context c, String id) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(intent(c, id));
        Store.p(c).edit().remove("routine_next_" + id).apply();
    }

    static final int RUN_NOW = 1, LEAVE = 2, LOST = 3, AS_PLANNED = 4, RECOUNT = 5;
    private static final long LATE = 10 * 60_000L;

    /** What to do with a routine whose alarm may be gone. {@code planned} = when it should have fired (0 = not known). */
    static int rescue(boolean once, long planned, long now, boolean alarmsGone) {
        if (planned <= 0) return RECOUNT;
        if (planned > now) return once ? AS_PLANNED : RECOUNT;
        if (now - planned <= LATE) return alarmsGone ? RUN_NOW : LEAVE;   // a few minutes late: still worth it
        return once ? LOST : RECOUNT;
    }

    /** Sets every alarm again. alarmsGone = after a restart or update; false = the app was just opened (the alarms may still be there). */
    static synchronized void scheduleAll(Context c, boolean alarmsGone) {
        long now = System.currentTimeMillis();
        for (R r : all(c)) {
            if (!r.on || r.act.steps.isEmpty()) { cancel(c, r.id); continue; }
            long planned = Store.p(c).getLong("routine_next_" + r.id, 0);
            switch (rescue(r.days == 0, planned, now, alarmsGone)) {
                case RUN_NOW: scheduleAt(c, r.id, now + 3000); break;
                case LEAVE: break;
                case AS_PLANNED: scheduleAt(c, r.id, planned); break;
                case LOST:
                    switchOff(c, r.id);
                    Store.p(c).edit().putLong("routine_missed_" + r.id, planned).apply();
                    break;
                default: schedule(c, r);
            }
        }
        for (Store.Remote r : Store.remotes(c)) {   // sleep timers
            long at = Store.timer(c, r.id);
            if (at > now) Store.setTimer(c, r.id, at);
            else if (at > 0 && (alarmsGone || now - at > LATE)) Store.p(c).edit().remove("timer_" + r.id).apply();
        }
    }

    static boolean alarm(Context c, long at, PendingIntent pi) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); return false; }
            if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            return true;
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, at, pi);
            return false;
        }
    }

    /** Runs the routine's buttons in order (blocking; call off the main thread). */
    static String runNow(Context c, Store.Macro m) {
        String err = null;
        for (Store.Step s : m.steps) {
            try {
                Ir.Frame f = Store.frame(s);
                if (f != null) { String e = Ir.sendNow(c, f); if (e != null) err = e; }
            } catch (Exception e) { err = e.getMessage(); }
            try { Thread.sleep(Math.max(250, Math.min(s.delay, 10000))); } catch (InterruptedException ignored) { }
        }
        return err;
    }

    /** Runs one routine (blocking). What comes next is decided BEFORE the buttons: if Android closes the app halfway, it still repeats. */
    static void runRoutine(Context c, String id) {
        R r = get(c, id);
        if (r == null || !r.on) return;
        if (r.days == 0) switchOff(c, id);
        else schedule(c, r);
        PowerManager.WakeLock awake = null;
        try {
            long most = 10_000;
            for (Store.Step s : r.act.steps) most += Math.max(250, Math.min(s.delay, 10000)) + 1000;
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null) { awake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kamui:rotina"); awake.acquire(most); }
        } catch (Exception ignored) { }
        try {
            runNow(c, r.act);
            Store.p(c).edit().putLong("routine_last_" + id, System.currentTimeMillis()).apply();
        } finally {
            if (awake != null) try { if (awake.isHeld()) awake.release(); } catch (Exception ignored) { }
        }
    }

    /** The alarm went off: the buttons go out from a short foreground service, so a long routine is not cut in the middle. */
    public static final class Fire extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            final String id = i.getStringExtra("id");
            final Context app = c.getApplicationContext();
            try {
                Intent run = new Intent(app, Run.class).putExtra("id", id);
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(run); else app.startService(run);
                return;
            } catch (Exception ignored) { }   // Android may refuse it (alarm without exact time): run right here
            final PendingResult pr = goAsync();
            new Thread(() -> {
                try { runRoutine(app, id); } catch (Exception ignored) { } finally { pr.finish(); }
            }).start();
        }
    }

    /** Only lives while a routine is sending its buttons. */
    public static final class Run extends Service {
        private static final String CHANNEL = "rotina";
        private final ExecutorService line = Executors.newSingleThreadExecutor();

        @Override public IBinder onBind(Intent i) { return null; }

        @Override public int onStartCommand(Intent i, int flags, int startId) {
            final String id = i == null ? null : i.getStringExtra("id");
            R r = id == null ? null : get(this, id);
            Notification n = notice(r == null ? "Rotina" : r.name);
            if (Build.VERSION.SDK_INT >= 34) startForeground(78, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
            else startForeground(78, n);
            final Context app = getApplicationContext();
            line.execute(() -> {
                try { if (id != null) runRoutine(app, id); } catch (Exception ignored) { } finally { stopSelf(startId); }
            });
            return START_NOT_STICKY;
        }

        private Notification notice(String name) {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    NotificationChannel ch = new NotificationChannel(CHANNEL, "Rotina em andamento", NotificationManager.IMPORTANCE_LOW);
                    ch.setShowBadge(false);
                    nm.createNotificationChannel(ch);
                }
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
            return b.setSmallIcon(com.kamui.control.R.drawable.ic_tile).setContentTitle(name).setContentText("Apertando os botões…").setOngoing(true).build();
        }

        /** Android 14+: a short service has about 3 minutes. */
        @Override public void onTimeout(int startId) { stopSelf(startId); }

        @Override public void onDestroy() { line.shutdown(); super.onDestroy(); }
    }

    /** After the phone restarts (or the app is updated): alarms are lost, set them again. */
    public static final class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            Context app = c.getApplicationContext();
            scheduleAll(app, true);
            if (Quick.notifOn(app)) Quick.showNotif(app);
        }
    }
}
