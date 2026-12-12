package com.kamui.control;

import android.content.Context;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Saves everything the owner set up (remotes, atalhos, rotinas, button changes, photos) to one file, and reads it back. */
final class Backup {
    private Backup() {}

    static final String MAGIC = "KAMUI Control";

    static JSONObject build(Context c) throws Exception {
        JSONObject o = new JSONObject();
        o.put("app", MAGIC).put("v", 1).put("when", System.currentTimeMillis());
        JSONArray rs = new JSONArray(), photos = new JSONArray();
        JSONObject custom = new JSONObject();
        for (Store.Remote r : Store.remotes(c)) {
            rs.put(r.json());
            String cj = Store.p(c).getString("custom_" + r.id, null);
            if (cj != null) custom.put(r.id, new JSONObject(cj));
            File f = Custom.photoFile(c, r);
            if (f.exists() && f.length() < 3_000_000) photos.put(new JSONObject().put("id", r.id).put("jpg", Base64.encodeToString(read(f), Base64.NO_WRAP)));
        }
        o.put("remotes", rs).put("custom", custom).put("photos", photos);
        JSONArray ms = new JSONArray();
        for (Store.Macro m : Store.macros(c)) ms.put(m.json());
        o.put("macros", ms);
        JSONArray ro = new JSONArray();
        for (Rotina.R r : Rotina.all(c)) ro.put(r.json());
        o.put("routines", ro);
        o.put("favs", new JSONArray(Store.p(c).getString("favs", "[]")));
        o.put("main_remote", Store.p(c).getString("main_remote", ""));
        return o;
    }

    static int write(Context c, Uri uri) throws Exception {
        JSONObject o = build(c);
        try (OutputStream out = c.getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new Exception("não consegui abrir o arquivo");
            out.write(o.toString(1).getBytes(StandardCharsets.UTF_8));
        }
        return o.getJSONArray("remotes").length();
    }

    /** Merges the file into what is on the phone: same id = replaced, new id = added. @return a summary for the owner. */
    static String restore(Context c, Uri uri) throws Exception {
        byte[] data;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("não consegui abrir o arquivo");
            data = readAll(in);
        }
        JSONObject o = new JSONObject(new String(data, StandardCharsets.UTF_8));
        if (!MAGIC.equals(o.optString("app"))) throw new Exception("esse arquivo não é um backup do KAMUI Control");
        int nr = 0, nm = 0, nt = 0;
        JSONArray rs = o.optJSONArray("remotes");
        JSONObject custom = o.optJSONObject("custom");
        for (int i = 0; rs != null && i < rs.length(); i++) {
            Store.Remote r = Store.Remote.of(rs.getJSONObject(i));
            if (r.id == null || r.id.isEmpty()) continue;
            Store.save(c, r);
            if (custom != null && custom.has(r.id)) Custom.copyRaw(c, r.id, custom.getJSONObject(r.id).toString());
            nr++;
        }
        JSONArray photos = o.optJSONArray("photos");
        for (int i = 0; photos != null && i < photos.length(); i++) {
            JSONObject p = photos.getJSONObject(i);
            Store.Remote r = Store.remote(c, p.optString("id"));
            if (r == null) continue;
            try (FileOutputStream out = new FileOutputStream(Custom.photoFile(c, r))) { out.write(Base64.decode(p.optString("jpg"), Base64.DEFAULT)); }
        }
        JSONArray ms = o.optJSONArray("macros");
        for (int i = 0; ms != null && i < ms.length(); i++) {
            JSONObject mo = ms.getJSONObject(i);
            Store.Macro m = new Store.Macro();
            m.id = mo.optString("id", null);
            m.name = mo.optString("name");
            JSONArray s = mo.optJSONArray("steps");
            for (int k = 0; s != null && k < s.length(); k++) m.steps.add(Store.Step.of(s.getJSONObject(k)));
            Store.save(c, m);
            nm++;
        }
        JSONArray ro = o.optJSONArray("routines");
        for (int i = 0; ro != null && i < ro.length(); i++) {
            Rotina.R r = Rotina.R.of(ro.getJSONObject(i));
            if (r.id == null || r.id.isEmpty()) continue;
            // "só uma vez" whose time passed after the backup was made: comes back switched off
            if (r.days == 0 && Rotina.nextAt(r, o.optLong("when")) <= System.currentTimeMillis()) r.on = false;
            Rotina.save(c, r);
            nt++;
        }
        JSONArray favs = o.optJSONArray("favs");
        if (favs != null && favs.length() > 0 && !Store.p(c).contains("favs")) Store.p(c).edit().putString("favs", favs.toString()).apply();
        String main = o.optString("main_remote");
        if (!main.isEmpty()) Store.p(c).edit().putString("main_remote", main).apply();
        Quick.refreshAll(c);
        return nr + " controles, " + nm + " atalhos e " + nt + " rotinas restaurados.";
    }

    private static byte[] read(File f) throws Exception { try (InputStream in = new FileInputStream(f)) { return readAll(in); } }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        return out.toByteArray();
    }
}
