package com.kamui.control;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** "Meus controles", shortcut sequences ("atalhos") and sleep timers, kept in SharedPreferences. */
final class Store {
    private Store() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("control", Context.MODE_PRIVATE); }

    // ------------------------------------------------------------------ saved remotes

    static final class Remote {
        String id, name, cat, kind, brand;
        String model;      // Db.Model id (recorded buttons), or null
        String ac;         // Ac.Proto id (air conditioner built by the app), or null
        String acState = "";
        String wifi = "";  // Wi-Fi TV: {"t": "roku|samsung|lg", "ip": …, "token": …}, or ""

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("name", name).put("cat", cat).put("kind", kind).put("brand", brand)
                .put("model", model == null ? "" : model).put("ac", ac == null ? "" : ac).put("acs", acState).put("wifi", wifi == null ? "" : wifi);
        }

        static Remote of(JSONObject o) {
            Remote r = new Remote();
            r.id = o.optString("id");
            r.name = o.optString("name");
            r.cat = o.optString("cat");
            r.kind = o.optString("kind", "remote");
            r.brand = o.optString("brand");
            r.model = o.optString("model");
            if (r.model.isEmpty()) r.model = null;
            r.ac = o.optString("ac");
            if (r.ac.isEmpty()) r.ac = null;
            r.acState = o.optString("acs");
            r.wifi = o.optString("wifi");
            return r;
        }

        Db.Model dbModel() { return model == null ? null : Db.byId.get(model); }
        Ac.Proto acProto() { return ac == null ? null : Ac.byId(ac); }
        Ac.State state() { return acState == null || acState.isEmpty() ? new Ac.State() : Ac.State.load(acState); }
        boolean saved() { return id != null; }
    }

    static List<Remote> remotes(Context c) {
        List<Remote> l = new ArrayList<>();
        try {
            migrate(c);
            JSONArray a = new JSONArray(p(c).getString("remotes", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(Remote.of(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        return l;
    }

    static Remote remote(Context c, String id) {
        if (id == null) return null;
        for (Remote r : remotes(c)) if (id.equals(r.id)) return r;
        return null;
    }

    static synchronized void save(Context c, Remote r) {
        if (r.id == null) r.id = UUID.randomUUID().toString().substring(0, 8);
        List<Remote> l = remotes(c);
        boolean found = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(r.id)) { l.set(i, r); found = true; }
        if (!found) l.add(r);
        writeRemotes(c, l);
    }

    static synchronized void delete(Context c, Remote r) {
        List<Remote> l = remotes(c);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id.equals(r.id)) l.remove(i);
        writeRemotes(c, l);
        cancelTimer(c, r.id);
        Custom.forget(c, r);
    }

    private static void writeRemotes(Context c, List<Remote> l) {
        JSONArray a = new JSONArray();
        try { for (Remote r : l) a.put(r.json()); } catch (Exception ignored) { }
        p(c).edit().putString("remotes", a.toString()).apply();
    }

    /** Version 1 kept "favs" (model id + nickname): turn them into saved remotes once. */
    private static void migrate(Context c) {
        SharedPreferences sp = p(c);
        if (sp.contains("remotes") || !sp.contains("favs")) return;
        JSONArray out = new JSONArray();
        try {
            JSONArray a = new JSONArray(sp.getString("favs", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String[] part = o.optString("id").split("\\|");
                if (part.length < 3) continue;
                Remote r = new Remote();
                r.id = UUID.randomUUID().toString().substring(0, 8);
                r.cat = part[0]; r.brand = part[1]; r.kind = "remote";
                r.name = o.optString("nick").isEmpty() ? part[1] + " " + part[0] : o.optString("nick");
                r.model = o.optString("id");
                out.put(r.json());
            }
        } catch (Exception ignored) { }
        sp.edit().putString("remotes", out.toString()).apply();
    }

    // ------------------------------------------------------------------ sequences ("atalhos")

    static final class Step {
        String label;
        JSONArray sig;     // recorded / protocol button
        String acp, acs;   // or an air conditioner state
        int delay = 1000;  // wait after this step, ms

        JSONObject json() throws Exception {
            JSONObject o = new JSONObject().put("label", label).put("d", delay);
            if (sig != null) o.put("sig", sig);
            if (acp != null) o.put("acp", acp).put("acs", acs);
            return o;
        }

        static Step of(JSONObject o) {
            Step s = new Step();
            s.label = o.optString("label");
            s.delay = o.optInt("d", 1000);
            s.sig = o.optJSONArray("sig");
            if (o.has("acp")) { s.acp = o.optString("acp"); s.acs = o.optString("acs"); }
            return s;
        }
    }

    static final class Macro {
        String id, name;
        final List<Step> steps = new ArrayList<>();

        JSONObject json() throws Exception {
            JSONArray a = new JSONArray();
            for (Step s : steps) a.put(s.json());
            return new JSONObject().put("id", id).put("name", name).put("steps", a);
        }
    }

    static List<Macro> macros(Context c) {
        List<Macro> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("macros", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Macro m = new Macro();
                m.id = o.optString("id");
                m.name = o.optString("name");
                JSONArray s = o.optJSONArray("steps");
                for (int k = 0; s != null && k < s.length(); k++) m.steps.add(Step.of(s.getJSONObject(k)));
                l.add(m);
            }
        } catch (Exception ignored) { }
        return l;
    }

    static Macro macro(Context c, String id) {
        if (id == null) return null;
        for (Macro m : macros(c)) if (id.equals(m.id)) return m;
        return null;
    }

    static void save(Context c, Macro m) {
        if (m.id == null) m.id = "m" + UUID.randomUUID().toString().substring(0, 7);
        List<Macro> l = macros(c);
        boolean found = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(m.id)) { l.set(i, m); found = true; }
        if (!found) l.add(m);
        writeMacros(c, l);
    }

    static void delete(Context c, Macro m) {
        List<Macro> l = macros(c);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id.equals(m.id)) l.remove(i);
        writeMacros(c, l);
    }

    private static void writeMacros(Context c, List<Macro> l) {
        JSONArray a = new JSONArray();
        try { for (Macro m : l) a.put(m.json()); } catch (Exception ignored) { }
        p(c).edit().putString("macros", a.toString()).apply();
    }

    /** The frame a step sends. */
    static Ir.Frame frame(Step s) throws Exception {
        if (s.sig != null) return Ir.build(s.sig);
        Ac.Proto p = Ac.byId(s.acp);
        if (p == null) return null;
        Ac.State st = Ac.State.load(s.acs);
        st.changed = "power"; st.powerChanged = true;
        return new Ir.Frame(p.freq(), p.encode(st));
    }

    /** Sends every step in order, waiting between them, on a background thread. */
    static void run(Context c, Macro m, Ir.Done done) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            String err = null;
            for (Step s : m.steps) {
                try {
                    Ir.Frame f = frame(s);
                    if (f != null) { String e = Ir.sendNow(app, f); if (e != null) err = e; }
                } catch (Exception e) { err = e.getMessage(); }
                try { Thread.sleep(Math.max(250, s.delay)); } catch (InterruptedException ignored) { }
            }
            final String fe = err;
            if (done != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> done.done(fe));
        }).start();
    }

    // ------------------------------------------------------------------ sleep timer

    static long timer(Context c, String remoteId) { return p(c).getLong("timer_" + remoteId, 0); }

    private static PendingIntent alarmIntent(Context c, String remoteId) {
        Intent i = new Intent(c, Alarm.class).setAction("com.kamui.control.TIMER").putExtra("remote", remoteId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getBroadcast(c, remoteId.hashCode(), i, flags);
    }

    /** @return false when only an inexact alarm could be set (it may fire a few minutes late). */
    static boolean setTimer(Context c, String remoteId, long at) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = alarmIntent(c, remoteId);
        boolean exact = true;
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); exact = false;
            } else if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, at, pi); exact = false;
        }
        p(c).edit().putLong("timer_" + remoteId, at).apply();
        return exact;
    }

    static void cancelTimer(Context c, String remoteId) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(alarmIntent(c, remoteId));
        p(c).edit().remove("timer_" + remoteId).apply();
    }

    /** The frame that turns a saved remote off: the AC "off" state, or the off / power button. */
    static Ir.Frame offFrame(Context c, Remote r) throws Exception {
        Ac.Proto p = r.acProto();
        if (p != null) {
            Ac.State st = r.state();
            st.power = false; st.changed = "power"; st.powerChanged = true;
            return new Ir.Frame(p.freq(), p.encode(st));
        }
        Db.Model m = r.dbModel();
        if (m == null) return null;
        List<Db.Btn> bs = Db.buttons(m);
        Db.Btn b = null;
        for (Db.Btn x : bs) if ("off".equals(x.key)) { b = x; break; }
        if (b == null) b = Db.find(bs, "power");
        return b == null ? null : Ir.build(b.sig);
    }

    /** Fires the sleep timer: turns the remote's device off. */
    public static final class Alarm extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            final String id = i.getStringExtra("remote");
            final PendingResult pr = goAsync();
            new Thread(() -> {
                try {
                    Remote r = remote(c, id);
                    p(c).edit().remove("timer_" + id).apply();
                    if (r != null && r.wifi != null && !r.wifi.isEmpty()) {
                        Wifi.turnOff(c, r);
                    } else if (r != null) {
                        Db.load(c);
                        Ir.Frame f = offFrame(c, r);
                        if (f != null) {
                            Ir.sendNow(c, f);
                            if (r.ac != null) {
                                Ac.State st = r.state(); st.power = false; r.acState = st.save(); save(c, r);
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    pr.finish();
                }
            }).start();
        }
    }
}
