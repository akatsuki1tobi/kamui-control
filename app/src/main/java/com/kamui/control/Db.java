package com.kamui.control;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.Inflater;

/** The code base packed in assets: kc_index.json (categories › brands › models) and kc_codes.bin (each model's buttons). */
final class Db {
    private Db() {}

    static final class Cat {
        String name, kind;
        final List<Brand> brands = new ArrayList<>();
        int models;
    }

    static final class Brand {
        String name;
        Cat cat;
        final List<Model> models = new ArrayList<>();
    }

    static final class Model {
        Brand brand;
        String label;
        int buttons, off, len;
        JSONObject info;
        private String search;
        private int twin;   // > 0: another model has the same name and number of buttons

        /** Text used by the model search (made on first use: doing it for all 11 mil models made the app slow to open). */
        String search() {
            if (search == null) search = fold(brand.cat.name + " " + brand.name + " " + label + " " + info.optString("n"));
            return search;
        }

        String id() { return brand.cat.name + "|" + brand.name + "|" + label + "|" + buttons + (twin > 0 ? "|g" + twin : ""); }
        String protocols() {
            JSONArray p = info.optJSONArray("p");
            StringBuilder b = new StringBuilder();
            for (int i = 0; p != null && i < p.length(); i++) {
                if (b.length() > 0) b.append(", ");
                String s = p.optString(i);
                b.append("RAW".equals(s) ? "gravado (bruto)" : s);
            }
            return b.toString();
        }
    }

    static final class Btn {
        String custom;   // name the owner gave it
        String key, label, orig;
        JSONArray sig;
        boolean extra;     // borrowed from a sibling remote (same brand and device code)
        String sigKey() { return sig.toString(); }
    }

    static final List<Cat> cats = new ArrayList<>();
    static final Map<String, Model> byId = new HashMap<>();
    static int totalModels, totalButtons;
    static String source = "";
    private static byte[] codes;
    private static boolean loaded;

    static synchronized void load(Context c) throws Exception {
        if (loaded) return;
        long t0 = System.currentTimeMillis();
        JSONObject ix = new JSONObject(new String(read(c, "kc_index.json"), StandardCharsets.UTF_8));
        codes = read(c, "kc_codes.bin");
        totalModels = ix.optInt("models");
        totalButtons = ix.optInt("buttons");
        source = ix.optString("source");
        JSONArray cs = ix.getJSONArray("cats");
        for (int i = 0; i < cs.length(); i++) {
            JSONObject co = cs.getJSONObject(i);
            Cat cat = new Cat();
            cat.name = co.getString("name");
            cat.kind = co.getString("kind");
            JSONArray bs = co.getJSONArray("brands");
            for (int j = 0; j < bs.length(); j++) {
                JSONObject bo = bs.getJSONObject(j);
                Brand b = new Brand();
                b.name = bo.getString("n");
                b.cat = cat;
                JSONArray ms = bo.getJSONArray("m");
                for (int k = 0; k < ms.length(); k++) {
                    JSONArray mo = ms.getJSONArray(k);
                    Model m = new Model();
                    m.brand = b;
                    m.label = mo.getString(0);
                    m.buttons = mo.getInt(1);
                    m.off = mo.getInt(2);
                    m.len = mo.getInt(3);
                    m.info = mo.optJSONObject(4);
                    if (m.info == null) m.info = new JSONObject();
                    b.models.add(m);
                    // The plain id stays with the last one (what already saved remotes open); the earlier ones get their own.
                    Model same = byId.put(m.id(), m);
                    for (int t = 1; same != null; t++) {
                        same.twin = t;
                        if (!byId.containsKey(same.id())) { byId.put(same.id(), same); same = null; }
                    }
                }
                cat.models += b.models.size();
                cat.brands.add(b);
            }
            cats.add(cat);
        }
        loaded = true;
        android.util.Log.i("KAMUI", "base aberta em " + (System.currentTimeMillis() - t0) + " ms");
    }

    private static byte[] read(Context c, String name) throws Exception {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    /** The model's own buttons plus the ones its siblings have and it lacks ("controle completo"). */
    static List<Btn> buttons(Model m) throws Exception {
        List<Btn> own = own(m);
        JSONArray x = m.info.optJSONArray("x");
        if (x == null) return own;
        Set<String> sigs = new HashSet<>(), keys = new HashSet<>(), labels = new HashSet<>();
        for (Btn b : own) { sigs.add(b.sigKey()); if (!b.key.isEmpty()) keys.add(b.key); labels.add(b.label); }
        List<Btn> all = new ArrayList<>(own);
        for (Btn b : block(x.getInt(0), x.getInt(1))) {
            if (sigs.contains(b.sigKey()) || (!b.key.isEmpty() && keys.contains(b.key)) || labels.contains(b.label)) continue;
            if ("SEM NOME".equals(b.label)) continue;
            b.extra = true;
            all.add(b);
            sigs.add(b.sigKey()); labels.add(b.label);
            if (!b.key.isEmpty()) keys.add(b.key);
        }
        return all;
    }

    /** Only the buttons recorded for this model. */
    static List<Btn> own(Model m) throws Exception { return block(m.off, m.len); }

    private static List<Btn> block(int off, int len) throws Exception {
        Inflater inf = new Inflater();
        inf.setInput(codes, off, len);
        ByteArrayOutputStream out = new ByteArrayOutputStream(len * 4);
        byte[] buf = new byte[8192];
        while (!inf.finished()) {
            int n = inf.inflate(buf);
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
            out.write(buf, 0, n);
        }
        inf.end();
        JSONArray a = new JSONArray(new String(out.toByteArray(), StandardCharsets.UTF_8));
        List<Btn> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONArray x = a.getJSONArray(i);
            Btn b = new Btn();
            b.key = x.optString(0);
            b.label = x.optString(1);
            b.sig = x.getJSONArray(2);
            b.orig = x.optString(3);
            l.add(b);
        }
        return l;
    }

    /** First button with that key; for "power" falls back to on/off (many air conditioners only have those). */
    static Btn find(List<Btn> bs, String key) {
        for (Btn b : bs) if (key.equals(b.key)) return b;
        if ("power".equals(key)) {
            for (Btn b : bs) if ("on".equals(b.key)) return b;
            for (Btn b : bs) if ("off".equals(b.key)) return b;
        }
        return null;
    }

    private static final java.util.regex.Pattern MARKS = java.util.regex.Pattern.compile("\\p{M}");

    static String fold(String s) {
        if (s == null) s = "";
        boolean ascii = true;
        for (int i = 0; i < s.length() && ascii; i++) if (s.charAt(i) > 127) ascii = false;
        String n = ascii ? s : MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        return n.toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ');
    }

    /** Every word must appear (brand, model, category or the notes). "ar" also finds air conditioners. */
    static List<Model> search(String q, int max) {
        List<Model> out = new ArrayList<>();
        String[] words = fold(q).trim().split("\\s+");
        if (words.length == 0 || words[0].isEmpty()) return out;
        for (int i = 0; i < words.length; i++) {
            if (words[i].equals("ar") || words[i].equals("arcondicionado")) words[i] = "ar condicionado";
        }
        for (Cat c : cats) for (Brand b : c.brands) for (Model m : b.models) {
            boolean all = true;
            String ms = m.search();
            for (String w : words) if (!ms.contains(w)) { all = false; break; }
            if (all) { out.add(m); if (out.size() >= max) return out; }
        }
        return out;
    }

    // ------------------------------------------------------------------ "meus aparelhos"

    static final class Fav { String id, nick; Model model; }

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("control", Context.MODE_PRIVATE); }

    static List<Fav> favs(Context c) {
        List<Fav> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("favs", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Fav f = new Fav();
                f.id = o.optString("id");
                f.nick = o.optString("nick");
                f.model = byId.get(f.id);
                if (f.model != null) l.add(f);
            }
        } catch (Exception ignored) { }
        return l;
    }

    static boolean isFav(Context c, Model m) {
        for (Fav f : favs(c)) if (f.id.equals(m.id())) return true;
        return false;
    }

    static void saveFav(Context c, Model m, String nick) {
        Map<String, String> all = new LinkedHashMap<>();
        for (Fav f : favs(c)) all.put(f.id, f.nick);
        all.put(m.id(), nick == null ? "" : nick.trim());
        write(c, all);
    }

    static void removeFav(Context c, Model m) {
        Map<String, String> all = new LinkedHashMap<>();
        for (Fav f : favs(c)) if (!f.id.equals(m.id())) all.put(f.id, f.nick);
        write(c, all);
    }

    private static void write(Context c, Map<String, String> all) {
        JSONArray a = new JSONArray();
        try { for (Map.Entry<String, String> e : all.entrySet()) a.put(new JSONObject().put("id", e.getKey()).put("nick", e.getValue())); }
        catch (Exception ignored) { }
        p(c).edit().putString("favs", a.toString()).apply();
    }
}
