package com.kamui.control;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Voice commands in Portuguese, e.g. "liga a TV", "aumenta o volume", "canal 13", "ar 23 graus", "desliga o ar do quarto",
 * "cinema" (runs the atalho with that name). The phone's own speech recognizer turns speech into text; this class reads the text.
 */
final class Voz {
    private Voz() {}

    static final class Cmd {
        Store.Remote remote;
        Store.Macro macro;
        final List<String> keys = new ArrayList<>();   // buttons, in order
        String digits;                                 // channel number
        Boolean power;                                 // AC / on-off
        Integer temp, mode, fan;
        String what = "";                              // shown to the owner
        boolean understood() { return macro != null || !keys.isEmpty() || digits != null || power != null || temp != null || mode != null || fan != null; }
    }

    private static final String[][] KINDS = {
        {"ac", "ar condicionado", "ar-condicionado", "o ar", " ar ", "do ar", "climatizador", "split"},
        {"tv", "televisao", "televisão", "tv", "televisor"},
        {"box", "tv box", "tvbox", "android box", "kamui"},
        {"sat", "receptor", "parabolica", "parabólica", "sky", "claro", "decodificador"},
        {"speaker", "som", "caixa de som", "soundbar", "home theater"},
        {"receiver", "receiver", "amplificador"},
        {"projector", "projetor", "datashow"},
        {"fan", "ventilador"},
        {"light", "luz", "lampada", "lâmpada"},
        {"dvd", "dvd", "blu ray", "bluray"},
    };

    private static final String[] UNITS = {"zero", "um", "dois", "tres", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze",
        "treze", "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove"};
    private static final String[] TENS = {"", "", "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa"};

    /** "vinte e tres" → "23", "uma" → "1"; digits are kept. */
    static String numbers(String s) {
        String t = " " + s.replace("uma ", "um ").replace("duas", "dois").replace("quatorze", "catorze") + " ";
        for (int d = 9; d >= 2; d--) {
            for (int u = 9; u >= 1; u--) t = t.replace(" " + TENS[d] + " e " + UNITS[u] + " ", " " + (d * 10 + u) + " ");
            t = t.replace(" " + TENS[d] + " ", " " + (d * 10) + " ");
        }
        for (int u = 19; u >= 0; u--) t = t.replace(" " + UNITS[u] + " ", " " + u + " ");
        return t.trim();
    }

    static Cmd parse(Context c, String heard) {
        Cmd k = new Cmd();
        String t = " " + numbers(Db.fold(heard).replaceAll("[^a-z0-9., ]", " ").replaceAll("\\s+", " ").trim()) + " ";

        // an atalho said by name
        for (Store.Macro m : Store.macros(c)) {
            String n = Db.fold(m.name).trim();
            if (n.length() >= 3 && t.contains(" " + n + " ")) { k.macro = m; k.what = "Atalho " + m.name; return k; }
        }

        // which device: by its saved name first, then by kind
        List<Store.Remote> rs = Store.remotes(c);
        int best = 0;
        for (Store.Remote r : rs) {
            String n = Db.fold(r.name).trim();
            if (n.length() >= 2 && t.contains(" " + n + " ") && n.length() > best) { k.remote = r; best = n.length(); }
        }
        if (k.remote == null) {
            for (String[] kind : KINDS) {
                boolean hit = false;
                for (int i = 1; i < kind.length; i++) if (t.contains(" " + Db.fold(kind[i]).trim() + " ") || (kind[i].startsWith(" ") && t.contains(kind[i]))) hit = true;
                if (!hit) continue;
                for (Store.Remote r : rs) if (kind[0].equals(kindOf(r))) { k.remote = r; break; }
                if (k.remote != null) break;
            }
        }
        if (k.remote == null) k.remote = Quick.main(c);
        boolean ac = Quick.isAc(k.remote);

        int times = 1;
        Matcher mt = Pattern.compile(" (\\d{1,2}) vezes ").matcher(t);
        if (mt.find()) times = Math.min(20, Integer.parseInt(mt.group(1)));

        if (has(t, "desliga", "desligar", "apaga", "apagar")) { k.power = false; k.what = "Desligar"; }
        else if (has(t, "liga", "ligar", "acende", "acender", "ligue")) { k.power = true; k.what = "Ligar"; }

        if (ac) {
            Matcher m = Pattern.compile(" (\\d{2})( graus| grau)? ").matcher(t);
            Matcher m2 = Pattern.compile(" (temperatura|temp|em|no|para|pra) (\\d{2}) ").matcher(t);
            Integer temp = null;
            if (m2.find()) temp = Integer.parseInt(m2.group(2));
            else if (m.find()) temp = Integer.parseInt(m.group(1));
            if (temp != null && temp >= 10 && temp <= 32) { k.temp = temp; k.what = (k.what.isEmpty() ? "" : k.what + ", ") + temp + "°"; }
            if (has(t, "frio", "gelar", "gelado", "resfriar", "esfriar")) k.mode = Ac.COOL;
            else if (has(t, "quente", "aquecer", "esquentar", "calor", "aquecimento")) k.mode = Ac.HEAT;
            else if (has(t, "seco", "desumidificar", "umidade")) k.mode = Ac.DRY;
            else if (has(t, "ventilar", "ventilacao", "so ventilar")) k.mode = Ac.FAN;
            else if (has(t, "automatico")) k.mode = Ac.AUTO;
            if (k.mode != null) k.what = (k.what.isEmpty() ? "" : k.what + ", ") + Ac.MODES[k.mode].toLowerCase(Locale.ROOT);
            if (has(t, "mais frio", "mais gelado", "abaixa a temperatura", "diminui a temperatura", "baixa a temperatura")) { for (int i = 0; i < Math.max(1, times); i++) k.keys.add("temp_dn"); k.what = "Temperatura −" + Math.max(1, times); }
            if (has(t, "menos frio", "aumenta a temperatura", "sobe a temperatura", "mais quente")) { for (int i = 0; i < Math.max(1, times); i++) k.keys.add("temp_up"); k.what = "Temperatura +" + Math.max(1, times); }
            if (has(t, "ventilacao", "velocidade", "vento") && !has(t, "ventilar")) {
                if (has(t, "alta", "forte", "maxima")) k.fan = Ac.FAN_HIGH;
                else if (has(t, "media")) k.fan = Ac.FAN_MED;
                else if (has(t, "baixa", "fraca", "minima")) k.fan = Ac.FAN_LOW;
                else if (has(t, "auto", "automatica")) k.fan = Ac.FAN_AUTO;
                if (k.fan != null) k.what = (k.what.isEmpty() ? "" : k.what + ", ") + "ventilação " + Ac.FANS[k.fan].toLowerCase(Locale.ROOT);
            }
            if (has(t, "turbo")) { k.keys.add("turbo"); k.what = "Turbo"; }
            if (has(t, "aleta", "balancar", "swing", "movimento")) { k.keys.add("swing"); k.what = "Aleta"; }
            return k;
        }

        if (has(t, "aumenta", "aumentar", "sobe o volume", "mais alto", "volume mais", "volume +", "aumente")) {
            int n = mt.find(0) ? times : 3;
            for (int i = 0; i < n; i++) k.keys.add("vol_up");
            k.what = "Volume +" + n;
        } else if (has(t, "abaixa", "abaixar", "diminui", "diminuir", "mais baixo", "volume menos", "baixa o volume", "abaixe")) {
            int n = mt.find(0) ? times : 3;
            for (int i = 0; i < n; i++) k.keys.add("vol_dn");
            k.what = "Volume −" + n;
        }
        if (has(t, "mudo", "silencio", "silencia", "sem som", "tira o som", "volta o som")) { k.keys.add("mute"); k.what = "Mudo"; }

        Matcher ch = Pattern.compile(" canal (\\d{1,4}([.,]\\d{1,2})?) ").matcher(t);
        if (ch.find()) { k.digits = ch.group(1).replace(',', '.'); k.what = "Canal " + k.digits; }
        else if (has(t, "proximo canal", "sobe o canal", "canal acima", "canal mais", "passa o canal", "muda o canal")) { for (int i = 0; i < times; i++) k.keys.add("ch_up"); k.what = "Canal +"; }
        else if (has(t, "canal anterior", "desce o canal", "canal abaixo", "canal menos", "volta o canal")) { for (int i = 0; i < times; i++) k.keys.add("ch_dn"); k.what = "Canal −"; }

        String[][] simple = {
            {"netflix", "netflix"}, {"youtube", "youtube"}, {"prime video", "amazon"}, {"menu", "menu"}, {"inicio", "home"}, {"tela inicial", "home"},
            {"voltar", "back"}, {"volta", "back"}, {"sair", "exit"}, {"confirma", "ok"}, {" ok ", "ok"}, {"pausa", "pause"}, {"pausar", "pause"},
            {"continua", "play"}, {"play", "play"}, {"fonte", "input"}, {"entrada", "input"}, {"hdmi", "input"}, {"guia", "guide"},
            {"informacao", "info"}, {"cima", "up"}, {"baixo", "down"}, {"esquerda", "left"}, {"direita", "right"}};
        if (k.keys.isEmpty() && k.digits == null) {
            for (String[] s : simple) if (t.contains(s[0].startsWith(" ") ? s[0] : " " + s[0] + " ")) { for (int i = 0; i < times; i++) k.keys.add(s[1]); k.what = s[0].trim(); break; }
        }
        return k;
    }

    private static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(" " + w + " ")) return true;
        return false;
    }

    static String kindOf(Store.Remote r) {
        if (r.ac != null) return "ac";
        if (r.kind != null && !r.kind.equals("remote")) return r.kind;
        if (Db.cats != null) for (Db.Cat c : Db.cats) if (c.name.equals(r.cat)) return c.kind;
        return r.kind;
    }

    /** Sends the command (blocking; call off the main thread). @return null when all went out, or a message. */
    static String run(Context c, Cmd k) throws Exception {
        if (k.macro != null) return Rotina.runNow(c, k.macro);
        Store.Remote r = k.remote;
        if (r == null) return "Salve um controle primeiro.";
        Ac.Proto p = r.acProto();
        String err = null;
        if (p != null && (k.power != null || k.temp != null || k.mode != null || k.fan != null)) {
            synchronized (Quick.class) {   // not at the same time as a tap on the widget
            Store.Remote now = r.id == null ? null : Store.remote(c, r.id);
            if (now != null) r = now;
            Ac.State s = r.state();
            boolean wasOn = s.power;
            s.powerChanged = false;
            s.changed = "temp";
            if (k.mode != null) { s.mode = k.mode; s.changed = "mode"; }
            if (k.fan != null) { s.fan = k.fan; s.changed = "fan"; }
            if (k.temp != null) { s.temp = Math.max(p.min, Math.min(p.max, k.temp)); s.changed = "temp"; }
            if (k.power != null) s.power = k.power;
            else if (k.temp != null || k.mode != null) s.power = true;
            if (s.power != wasOn) { s.changed = "power"; s.powerChanged = true; }
            err = Ir.sendNow(c, new Ir.Frame(p.freq(), p.encode(s)));
            r.acState = s.save();
            Store.save(c, r);
            }
        } else if (k.power != null) {
            String e = Quick.pressNow(c, r.id, pick(c, r, k.power ? "on" : "off"));
            if (e != null) err = e;
        }
        for (String key : k.keys) {
            String e = Quick.pressNow(c, r.id, key);
            if (e != null) err = e;
            Thread.sleep(350);
        }
        if (k.digits != null) {
            for (char ch : k.digits.toCharArray()) {
                String key = ch == '.' ? "_dot" : String.valueOf(ch);
                String e = key.equals("_dot") ? sendDot(c, r) : Quick.pressNow(c, r.id, key);
                if (e != null) err = e;
                Thread.sleep(450);
            }
        }
        return err;
    }

    /** "on"/"off" when the model has them, otherwise the power toggle. */
    private static String pick(Context c, Store.Remote r, String key) throws Exception {
        Db.Model m = r.dbModel();
        if (m == null) return "power";
        for (Db.Btn b : Db.buttons(m)) if (key.equals(b.key)) return key;
        return "power";
    }

    private static String sendDot(Context c, Store.Remote r) throws Exception {
        Db.Model m = r.dbModel();
        if (m == null) return "sem botão de ponto";
        for (Db.Btn b : Db.buttons(m)) {
            String l = b.label.trim().toUpperCase(Locale.ROOT);
            if (l.equals("-") || l.equals(".") || l.equals("DASH") || l.equals("-/--") || l.equals("PONTO") || l.equals("DOT"))
                return Ir.sendNow(c, Ir.build(b.sig));
        }
        return "O controle não tem o botão de ponto/traço.";
    }
}
