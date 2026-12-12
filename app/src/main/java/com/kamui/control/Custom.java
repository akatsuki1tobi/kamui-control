package com.kamui.control;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The owner's changes to a saved remote: renamed buttons, hidden buttons, "Meus botões" (pinned at the top)
 * and a photo of the real remote. Buttons are identified by their signal (Db.Btn.sigKey()).
 */
final class Custom {
    private Custom() {}

    private static String prefKey(Store.Remote r) { return "custom_" + r.id; }

    static JSONObject get(Context c, Store.Remote r) {
        if (r == null || r.id == null) return new JSONObject();
        try { return new JSONObject(Store.p(c).getString(prefKey(r), "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private static void put(Context c, Store.Remote r, JSONObject o) {
        Store.p(c).edit().putString(prefKey(r), o.toString()).apply();
    }

    static String label(Context c, Store.Remote r, Db.Btn b) {
        JSONObject n = get(c, r).optJSONObject("n");
        String s = n == null ? null : n.optString(b.sigKey(), null);
        return s == null || s.isEmpty() ? b.label : s;
    }

    static boolean renamed(Context c, Store.Remote r, Db.Btn b) {
        JSONObject n = get(c, r).optJSONObject("n");
        return n != null && n.has(b.sigKey());
    }

    static void rename(Context c, Store.Remote r, Db.Btn b, String name) {
        try {
            JSONObject o = get(c, r);
            JSONObject n = o.optJSONObject("n");
            if (n == null) { n = new JSONObject(); o.put("n", n); }
            if (name == null || name.trim().isEmpty()) n.remove(b.sigKey());
            else n.put(b.sigKey(), name.trim());
            put(c, r, o);
        } catch (Exception ignored) { }
    }

    private static List<String> list(Context c, Store.Remote r, String which) {
        List<String> l = new ArrayList<>();
        JSONArray a = get(c, r).optJSONArray(which);
        if (a != null) for (int i = 0; i < a.length(); i++) l.add(a.optString(i));
        return l;
    }

    private static void setList(Context c, Store.Remote r, String which, List<String> l) {
        try {
            JSONObject o = get(c, r);
            o.put(which, new JSONArray(l));
            put(c, r, o);
        } catch (Exception ignored) { }
    }

    static boolean hidden(Context c, Store.Remote r, Db.Btn b) { return list(c, r, "h").contains(b.sigKey()); }

    static void setHidden(Context c, Store.Remote r, Db.Btn b, boolean hide) {
        List<String> l = list(c, r, "h");
        l.remove(b.sigKey());
        if (hide) l.add(b.sigKey());
        setList(c, r, "h", l);
    }

    static int hiddenCount(Context c, Store.Remote r) { return list(c, r, "h").size(); }

    static void unhideAll(Context c, Store.Remote r) { setList(c, r, "h", new ArrayList<>()); }

    /** "Meus botões": pinned in this order at the top of the remote. */
    static List<String> pinned(Context c, Store.Remote r) { return list(c, r, "f"); }

    static boolean isPinned(Context c, Store.Remote r, Db.Btn b) { return pinned(c, r).contains(b.sigKey()); }

    static void setPinned(Context c, Store.Remote r, Db.Btn b, boolean pin) {
        List<String> l = list(c, r, "f");
        l.remove(b.sigKey());
        if (pin) l.add(b.sigKey());
        setList(c, r, "f", l);
    }

    /** Moves a pinned button one place to the left (-1) or right (+1). */
    static void movePinned(Context c, Store.Remote r, Db.Btn b, int dir) {
        List<String> l = list(c, r, "f");
        int i = l.indexOf(b.sigKey()), j = i + dir;
        if (i < 0 || j < 0 || j >= l.size()) return;
        l.set(i, l.get(j));
        l.set(j, b.sigKey());
        setList(c, r, "f", l);
    }

    /** Copies one remote's changes to another id (used when a remote is restored from a backup). */
    static void copyRaw(Context c, String remoteId, String json) {
        Store.p(c).edit().putString("custom_" + remoteId, json).apply();
    }

    static void forget(Context c, Store.Remote r) {
        Store.p(c).edit().remove(prefKey(r)).apply();
        File f = photoFile(c, r);
        if (f.exists()) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    // ------------------------------------------------------------------ photo of the real remote

    static File photoFile(Context c, Store.Remote r) { return new File(c.getFilesDir(), "foto_" + r.id + ".jpg"); }

    static Bitmap photo(Context c, Store.Remote r, int maxPx) {
        if (r == null || r.id == null) return null;
        File f = photoFile(c, r);
        if (!f.exists()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getPath(), d);
    }

    /** Reads a picked picture, shrinks it to at most 900 px and keeps it in the app's own folder. */
    static void savePhoto(Context c, Store.Remote r, Uri uri) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        if (o.outWidth <= 0) throw new Exception("não é uma imagem");
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 900) s *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = s;
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, d); }
        if (b == null) throw new Exception("não consegui abrir a imagem");
        float k = 900f / Math.max(b.getWidth(), b.getHeight());
        if (k < 1f) b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
        try (FileOutputStream out = new FileOutputStream(photoFile(c, r))) { b.compress(Bitmap.CompressFormat.JPEG, 85, out); }
    }

    static void removePhoto(Context c, Store.Remote r) {
        File f = photoFile(c, r);
        if (f.exists()) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    static boolean hasPhoto(Context c, Store.Remote r) { return r != null && r.id != null && photoFile(c, r).exists(); }

    @SuppressWarnings("unused")
    static List<String> keys(JSONObject o) { List<String> l = new ArrayList<>(); for (Iterator<String> it = o.keys(); it.hasNext(); ) l.add(it.next()); return l; }
}
