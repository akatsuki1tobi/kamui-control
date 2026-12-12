package com.kamui.control;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Smart TVs on the same Wi-Fi: Samsung (Tizen), LG (webOS) and Roku. No infrared needed: works from any room.
 * The TV has to be on (Wi-Fi control can't wake most TVs; Samsung/LG may wake with "ligar pela rede" if the MAC is known).
 * Protocols: Samsung remote-control WebSocket (8002 wss / 8001 ws), LG SSAP WebSocket (3000 ws / 3001 wss),
 * Roku External Control Protocol (HTTP 8060).
 */
final class Wifi {
    private Wifi() {}

    static final String APP_NAME = "KAMUI Control";

    static final class Tv {
        String type, ip, name, model = "", mac = "";
        String label() { return name + "  ·  " + typeName(type) + "  ·  " + ip; }
    }

    static String typeName(String t) {
        switch (t) { case "samsung": return "Samsung Smart TV"; case "lg": return "LG webOS"; case "roku": return "Roku TV"; default: return t; }
    }

    // ------------------------------------------------------------------ finding TVs

    /** Looks for TVs on the Wi-Fi for ~3 s (SSDP), then asks each one what it is. Blocking. */
    static List<Tv> discover(Context c) {
        Map<String, String> found = new LinkedHashMap<>();   // ip -> ssdp headers
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiManager.MulticastLock lock = null;
        try {
            if (wm != null) { lock = wm.createMulticastLock("kamui-ssdp"); lock.setReferenceCounted(false); lock.acquire(); }
            try (MulticastSocket s = new MulticastSocket(null)) {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(0));
                s.setSoTimeout(400);
                InetAddress group = InetAddress.getByName("239.255.255.250");
                String[] sts = {"ssdp:all", "roku:ecp", "urn:samsung.com:device:RemoteControlReceiver:1", "urn:lge-com:service:webos-second-screen:1",
                    "urn:dial-multiscreen-org:service:dial:1"};
                for (int round = 0; round < 2; round++) for (String st : sts) {
                    byte[] q = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + st + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
                    s.send(new DatagramPacket(q, q.length, group, 1900));
                }
                long end = System.currentTimeMillis() + 3200;
                byte[] buf = new byte[4096];
                while (System.currentTimeMillis() < end) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try { s.receive(p); } catch (SocketTimeoutException e) { continue; }
                    String ip = p.getAddress().getHostAddress();
                    String txt = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    String old = found.get(ip);
                    found.put(ip, old == null ? txt : old + "\n" + txt);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (lock != null) try { lock.release(); } catch (Exception ignored) { }
        }
        List<Tv> out = new ArrayList<>();
        for (Map.Entry<String, String> e : found.entrySet()) {
            Tv t = identify(e.getKey(), e.getValue().toLowerCase(Locale.ROOT));
            if (t != null) out.add(t);
        }
        return out;
    }

    /** What is at this address? (also used when the owner types the IP). Blocking. */
    static Tv identify(String ip, String ssdp) {
        String h = ssdp == null ? "" : ssdp;
        if (h.isEmpty() || h.contains("roku")) {
            String x = http("GET", "http://" + ip + ":8060/query/device-info", 1500);
            if (x != null && x.contains("<device-info")) {
                Tv t = new Tv();
                t.type = "roku"; t.ip = ip;
                t.name = firstNonEmpty(tag(x, "user-device-name"), tag(x, "friendly-device-name"), tag(x, "model-name"), "Roku");
                t.model = tag(x, "model-name");
                return t;
            }
        }
        if (h.isEmpty() || h.contains("samsung") || h.contains("tizen")) {
            String x = http("GET", "http://" + ip + ":8001/api/v2/", 1500);
            if (x != null && x.contains("\"device\"")) {
                try {
                    JSONObject d = new JSONObject(x).getJSONObject("device");
                    Tv t = new Tv();
                    t.type = "samsung"; t.ip = ip;
                    t.name = firstNonEmpty(d.optString("name"), "Samsung TV");
                    t.model = d.optString("modelName");
                    t.mac = d.optString("wifiMac");
                    return t;
                } catch (Exception ignored) { }
            }
        }
        boolean lgHint = h.contains("webos") || h.contains("lge") || h.contains("lg smart");
        if (lgHint || (h.isEmpty() && (open(ip, 3000) || open(ip, 3001)))) {
            Tv t = new Tv();
            t.type = "lg"; t.ip = ip;
            Matcher m = Pattern.compile("friendlyname>([^<]+)<").matcher(h);
            t.name = m.find() ? m.group(1).trim().toUpperCase(Locale.ROOT) : "LG TV";
            return t;
        }
        return null;
    }

    private static boolean open(String ip, int port) {
        try (Socket s = new Socket()) { s.connect(new InetSocketAddress(ip, port), 800); return true; } catch (Exception e) { return false; }
    }

    private static String tag(String xml, String t) {
        Matcher m = Pattern.compile("<" + t + ">([^<]*)</" + t + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String firstNonEmpty(String... s) { for (String x : s) if (x != null && !x.isEmpty()) return x; return ""; }

    static String http(String method, String url, int timeout) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(timeout);
            c.setReadTimeout(timeout);
            if ("POST".equals(method)) { c.setDoOutput(true); c.setFixedLengthStreamingMode(0); c.getOutputStream().close(); }
            int code = c.getResponseCode();
            if (code >= 400) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------------ pairing

    interface Progress { void say(String s); }

    /** Pairs with the TV (the TV shows "permitir?" — the owner accepts on the TV). @return the JSON kept in Store.Remote.wifi. Blocking. */
    static JSONObject pair(Tv t, Progress pr) throws Exception {
        JSONObject w = new JSONObject().put("t", t.type).put("ip", t.ip).put("mac", t.mac == null ? "" : t.mac).put("model", t.model);
        switch (t.type) {
            case "roku":
                pr.say("Roku não precisa de permissão. Testando…");
                if (http("GET", "http://" + t.ip + ":8060/query/device-info", 2500) == null) throw new Exception("o Roku não respondeu");
                return w;
            case "samsung": {
                pr.say("Olhe a TV e escolha PERMITIR (tem 30 segundos)…");
                String token = samsungConnect(t.ip, "", 30000, null);
                w.put("token", token == null ? "" : token);
                return w;
            }
            case "lg": {
                pr.say("Olhe a TV e escolha ACEITAR (tem 60 segundos)…");
                String key = lgRegister(t.ip, "", w, 60000);
                w.put("key", key);
                return w;
            }
            default: throw new Exception("tipo de TV desconhecido");
        }
    }

    // ------------------------------------------------------------------ sending a button

    private static final Map<String, String> SAMSUNG = new HashMap<>(), LG = new HashMap<>(), ROKU = new HashMap<>();
    static {
        String[][] s = {{"power", "KEY_POWER"}, {"off", "KEY_POWER"}, {"vol_up", "KEY_VOLUP"}, {"vol_dn", "KEY_VOLDOWN"}, {"mute", "KEY_MUTE"},
            {"ch_up", "KEY_CHUP"}, {"ch_dn", "KEY_CHDOWN"}, {"up", "KEY_UP"}, {"down", "KEY_DOWN"}, {"left", "KEY_LEFT"}, {"right", "KEY_RIGHT"},
            {"ok", "KEY_ENTER"}, {"back", "KEY_RETURN"}, {"home", "KEY_HOME"}, {"menu", "KEY_MENU"}, {"input", "KEY_SOURCE"}, {"info", "KEY_INFO"},
            {"guide", "KEY_GUIDE"}, {"exit", "KEY_EXIT"}, {"play", "KEY_PLAY"}, {"pause", "KEY_PAUSE"}, {"play_pause", "KEY_PLAY"}, {"stop", "KEY_STOP"},
            {"ff", "KEY_FF"}, {"rew", "KEY_REWIND"}, {"red", "KEY_RED"}, {"green", "KEY_GREEN"}, {"yellow", "KEY_YELLOW"}, {"blue", "KEY_CYAN"},
            {"last", "KEY_PRECH"}, {"settings", "KEY_MENU"}, {"subtitle", "KEY_CAPTION"}, {"list", "KEY_CH_LIST"}, {"dash", "KEY_PLUS100"}};
        for (String[] x : s) SAMSUNG.put(x[0], x[1]);
        String[][] l = {{"up", "UP"}, {"down", "DOWN"}, {"left", "LEFT"}, {"right", "RIGHT"}, {"ok", "ENTER"}, {"back", "BACK"}, {"home", "HOME"},
            {"menu", "MENU"}, {"settings", "MENU"}, {"exit", "EXIT"}, {"info", "INFO"}, {"red", "RED"}, {"green", "GREEN"}, {"yellow", "YELLOW"},
            {"blue", "BLUE"}, {"guide", "GUIDE"}, {"list", "LIST"}, {"dash", "DASH"}, {"play", "PLAY"}, {"pause", "PAUSE"}, {"play_pause", "PLAY"},
            {"stop", "STOP"}, {"ff", "FASTFORWARD"}, {"rew", "REWIND"}, {"vol_up", "VOLUMEUP"}, {"vol_dn", "VOLUMEDOWN"}, {"mute", "MUTE"},
            {"ch_up", "CHANNELUP"}, {"ch_dn", "CHANNELDOWN"}, {"last", "BACK"}, {"subtitle", "CC"}};
        for (String[] x : l) LG.put(x[0], x[1]);
        String[][] r = {{"power", "Power"}, {"off", "PowerOff"}, {"on", "PowerOn"}, {"vol_up", "VolumeUp"}, {"vol_dn", "VolumeDown"}, {"mute", "VolumeMute"},
            {"ch_up", "ChannelUp"}, {"ch_dn", "ChannelDown"}, {"up", "Up"}, {"down", "Down"}, {"left", "Left"}, {"right", "Right"}, {"ok", "Select"},
            {"back", "Back"}, {"home", "Home"}, {"info", "Info"}, {"menu", "Info"}, {"settings", "Info"}, {"play", "Play"}, {"pause", "Play"},
            {"play_pause", "Play"}, {"ff", "Fwd"}, {"rew", "Rev"}, {"replay", "InstantReplay"}, {"search", "Search"}, {"input", "InputTuner"},
            {"exit", "Home"}};
        for (String[] x : r) ROKU.put(x[0], x[1]);
        for (int d = 0; d <= 9; d++) { SAMSUNG.put(String.valueOf(d), "KEY_" + d); LG.put(String.valueOf(d), String.valueOf(d)); ROKU.put(String.valueOf(d), "Lit_" + d); }
    }

    /** Buttons this kind of TV accepts over Wi-Fi (the screen only shows these). */
    static boolean supports(String type, String key) {
        switch (type) {
            case "samsung": return SAMSUNG.containsKey(key) || key.equals("on");
            case "lg": return LG.containsKey(key) || key.equals("power") || key.equals("off") || key.equals("on") || key.equals("input") || key.equals("netflix") || key.equals("youtube");
            case "roku": return ROKU.containsKey(key) || key.equals("netflix") || key.equals("youtube");
            default: return false;
        }
    }

    /** Sends one button. Blocking. If the TV is no longer at that address (the router changed it), looks for it once. */
    static synchronized String press(Context c, Store.Remote r, String key) {
        String err = pressOnce(c, r, key);
        if (err == null || key.equals("on") || !moved(c, r)) return err;
        return pressOnce(c, r, key);
    }

    /** Sleep timer: turns the TV off, and never on (Samsung's button is the same for both). */
    static String turnOff(Context c, Store.Remote r) {
        try {
            JSONObject w = new JSONObject(r.wifi);
            if ("samsung".equals(w.optString("t"))) {
                String x = http("GET", "http://" + w.optString("ip") + ":8001/api/v2/", 2500);
                if (x != null && asleep(x)) return null;
            }
        } catch (Exception ignored) { }
        return press(c, r, "off");
    }

    /** Newer Samsung TVs still answer while off, and say so. */
    static boolean asleep(String info) {
        try {
            JSONObject d = new JSONObject(info).optJSONObject("device");
            return d != null && "standby".equalsIgnoreCase(d.optString("PowerState"));
        } catch (Exception e) { return false; }
    }

    private static final Map<String, Long> LOOKED = new HashMap<>();

    /** @return true when the TV was found at another address (already saved in r). Looks at most once a minute per TV. */
    private static boolean moved(Context c, Store.Remote r) {
        try {
            JSONObject w = new JSONObject(r.wifi);
            String type = w.optString("t"), ip = w.optString("ip");
            int[] ports = type.equals("roku") ? new int[]{8060} : type.equals("lg") ? new int[]{3000, 3001} : new int[]{8001, 8002};
            for (int p : ports) if (open(ip, p)) return false;   // it is there; the problem is another one
            String who = r.id == null ? ip : r.id;
            Long last = LOOKED.get(who);
            long now = System.currentTimeMillis();
            if (last != null && now - last < 60_000) return false;
            LOOKED.put(who, now);
            int same = 0;
            for (Store.Remote o : Store.remotes(c))
                if (o.wifi != null && !o.wifi.isEmpty() && type.equals(new JSONObject(o.wifi).optString("t"))) same++;
            Tv t = sameTv(discover(c), type, w.optString("mac"), w.optString("model"), same <= 1);
            if (t == null || t.ip.equals(ip)) return false;
            w.put("ip", t.ip);
            r.wifi = w.toString();
            if (r.saved()) Store.save(c, r);
            return true;
        } catch (Exception e) { return false; }
    }

    /** The saved TV among the ones found: by its MAC; without MAC, only when there is a single candidate. */
    static Tv sameTv(List<Tv> found, String type, String mac, String model, boolean onlyOneSaved) {
        Tv one = null;
        int n = 0;
        for (Tv t : found) {
            if (!t.type.equals(type)) continue;
            if (!mac.isEmpty() && !t.mac.isEmpty()) { if (mac.equalsIgnoreCase(t.mac)) return t; continue; }
            if (!model.isEmpty() && !t.model.isEmpty() && !model.equals(t.model)) continue;
            one = t;
            n++;
        }
        return n == 1 && onlyOneSaved ? one : null;
    }

    private static String pressOnce(Context c, Store.Remote r, String key) {
        try {
            JSONObject w = new JSONObject(r.wifi);
            String type = w.optString("t"), ip = w.optString("ip");
            switch (type) {
                case "roku": {
                    String k;
                    if (key.equals("netflix")) return http("POST", "http://" + ip + ":8060/launch/12", 2500) != null ? null : "O Roku não respondeu.";
                    if (key.equals("youtube")) return http("POST", "http://" + ip + ":8060/launch/837", 2500) != null ? null : "O Roku não respondeu.";
                    k = ROKU.get(key);
                    if (k == null) return "Esse botão não existe no Roku.";
                    return http("POST", "http://" + ip + ":8060/keypress/" + k, 2500) != null ? null : "O Roku não respondeu. Ele está ligado e no mesmo Wi-Fi?";
                }
                case "samsung": {
                    if (key.equals("on")) return wake(w.optString("mac"), ip);
                    String k = SAMSUNG.get(key);
                    if (k == null) return "Esse botão não existe na Samsung pelo Wi-Fi.";
                    String token = samsungConnect(ip, w.optString("token"), 6000, k);
                    if (token != null && !token.equals(w.optString("token"))) { w.put("token", token); r.wifi = w.toString(); if (r.saved()) Store.save(c, r); }
                    return null;
                }
                case "lg": return lgPress(c, r, w, key);
                default: return "Tipo de TV desconhecido.";
            }
        } catch (Exception e) {
            String m = e.getMessage();
            return "A TV não respondeu pelo Wi-Fi" + (m == null ? "." : " (" + m + ").") + " Ela está ligada e no mesmo Wi-Fi do celular?";
        }
    }

    /** Wake-on-LAN magic packet ("ligar pela rede"; has to be enabled on the TV). */
    static String wake(String mac, String ip) {
        if (mac == null || mac.isEmpty()) return "Essa TV não liga pelo Wi-Fi. Use o controle infravermelho para ligar.";
        try {
            String[] hx = mac.split("[:-]");
            byte[] m = new byte[6];
            for (int i = 0; i < 6; i++) m[i] = (byte) Integer.parseInt(hx[i], 16);
            byte[] p = new byte[102];
            for (int i = 0; i < 6; i++) p[i] = (byte) 0xFF;
            for (int i = 6; i < p.length; i += 6) System.arraycopy(m, 0, p, i, 6);
            try (DatagramSocket s = new DatagramSocket()) {
                s.setBroadcast(true);
                for (int k = 0; k < 3; k++) {
                    s.send(new DatagramPacket(p, p.length, InetAddress.getByName("255.255.255.255"), 9));
                    String bc = ip.substring(0, ip.lastIndexOf('.')) + ".255";
                    s.send(new DatagramPacket(p, p.length, InetAddress.getByName(bc), 9));
                }
            }
            return null;
        } catch (Exception e) {
            return "Não consegui mandar o sinal de ligar pela rede.";
        }
    }

    // ------------------------------------------------------------------ Samsung

    /** Connects (wss 8002, then ws 8001), optionally sends a key. @return the token the TV gave (or the old one). */
    private static String samsungConnect(String ip, String token, int waitMs, String key) throws Exception {
        String name = Base64.encodeToString(APP_NAME.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            boolean tls = attempt == 0;
            String path = "/api/v2/channels/samsung.remote.control?name=" + name + (tls && token != null && !token.isEmpty() ? "&token=" + token : "");
            try (WS ws = WS.open(ip, tls ? 8002 : 8001, tls, path, 3000)) {
                long end = System.currentTimeMillis() + waitMs;
                String newToken = token;
                while (true) {
                    ws.timeout((int) Math.max(200, end - System.currentTimeMillis()));
                    String msg;
                    try { msg = ws.recv(); } catch (SocketTimeoutException e) { throw new Exception("a TV não deu permissão a tempo"); }
                    JSONObject o = new JSONObject(msg);
                    String ev = o.optString("event");
                    if (ev.equals("ms.channel.connect")) {
                        JSONObject d = o.optJSONObject("data");
                        if (d != null && d.has("token")) newToken = d.optString("token");
                        break;
                    }
                    if (ev.equals("ms.channel.unauthorized")) throw new Exception("a TV recusou (escolha PERMITIR na TV)");
                    if (System.currentTimeMillis() > end) throw new Exception("a TV não respondeu");
                }
                if (key != null) {
                    JSONObject p = new JSONObject().put("Cmd", "Click").put("DataOfCmd", key).put("Option", "false").put("TypeOfRemote", "SendRemoteKey");
                    ws.send(new JSONObject().put("method", "ms.remote.control").put("params", p).toString());
                    Thread.sleep(120);
                }
                return newToken;
            } catch (Exception e) {
                last = e;
                if (e.getMessage() != null && e.getMessage().contains("recusou")) throw e;
            }
        }
        throw last;
    }

    // ------------------------------------------------------------------ LG webOS

    private static final String LG_SIGNATURE = "eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbmctY2VydCIsInNpZ25hdHVyZVZlcnNpb24iOjF9."
        + "hrVRgjCwXVvE2OOSpDZ58hR+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDzNhMBWRyaMOv5zWSrthlf7G128qvIlpMT0YNY+n/FaOHE73uLrS/"
        + "g7swl3/qH/BGFG2Hu4RlL48eb3lLKqTt2xKHdCs6Cd4RMfJPYnzgvI4BNrFUKsjkcu+WD4OO2A27Pq1n50cMchmcaXadJhGrOqH5YmHdOCj5NSHzJYrsW0HPlpuAx/"
        + "ECMeIZYDh6RMqaFM2DXzdKX9NmmyqzJ3o/0lkk/N97gfVRLW5hA29yeAwaCViZNCP8iC9aO0q9fQojoa7NQnAtw==";

    /** The handshake LG's own remote app uses (same as the open-source PyWebOSTV library, MIT). */
    private static JSONObject lgRegisterPayload(String clientKey) throws Exception {
        String[] perms = {"LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "TEST_OPEN", "TEST_PROTECTED", "CONTROL_AUDIO", "CONTROL_DISPLAY",
            "CONTROL_INPUT_JOYSTICK", "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV", "CONTROL_POWER",
            "READ_APP_STATUS", "READ_CURRENT_CHANNEL", "READ_INPUT_DEVICE_LIST", "READ_NETWORK_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST",
            "WRITE_NOTIFICATION_TOAST", "READ_POWER_STATE", "READ_COUNTRY_INFO", "READ_SETTINGS", "CONTROL_TV_SCREEN", "CONTROL_TV_STANBY",
            "CONTROL_FAVORITE_GROUP", "CONTROL_USER_INFO", "CHECK_BLUETOOTH_DEVICE", "CONTROL_BLUETOOTH", "CONTROL_TIMER_INFO",
            "STB_INTERNAL_CONNECTION", "CONTROL_RECORDING", "READ_RECORDING_STATE", "WRITE_RECORDING_LIST", "READ_RECORDING_LIST",
            "READ_RECORDING_SCHEDULE", "WRITE_RECORDING_SCHEDULE", "READ_STORAGE_DEVICE_LIST", "READ_TV_PROGRAM_INFO", "CONTROL_BOX_CHANNEL",
            "READ_TV_ACR_AUTH_TOKEN", "READ_TV_CONTENT_STATE", "READ_TV_CURRENT_TIME", "ADD_LAUNCHER_CHANNEL", "SET_CHANNEL_SKIP",
            "RELEASE_CHANNEL_SKIP", "CONTROL_CHANNEL_BLOCK", "DELETE_SELECT_CHANNEL", "CONTROL_CHANNEL_GROUP", "SCAN_TV_CHANNELS",
            "CONTROL_TV_POWER", "CONTROL_WOL"};
        String[] signedPerms = {"TEST_SECURE", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS", "READ_LGE_SDX",
            "READ_NOTIFICATIONS", "SEARCH", "WRITE_SETTINGS", "WRITE_NOTIFICATION_ALERT", "CONTROL_POWER", "READ_CURRENT_CHANNEL",
            "READ_RUNNING_APPS", "READ_UPDATE_INFO", "UPDATE_FROM_REMOTE_APP", "READ_LGE_TV_INPUT_EVENTS", "READ_TV_CURRENT_TIME"};
        JSONObject names = new JSONObject().put("", "LG Remote App").put("ko-KR", "리모컨 앱").put("zxx-XX", "ЛГ Rэмotэ AПП");
        JSONObject signed = new JSONObject().put("appId", "com.lge.test").put("created", "20140509").put("localizedAppNames", names)
            .put("localizedVendorNames", new JSONObject().put("", "LG Electronics")).put("permissions", new JSONArray(signedPerms))
            .put("serial", "2f930e2d2cfe083771f68e4fe7bb07").put("vendorId", "com.lge");
        JSONObject manifest = new JSONObject().put("appVersion", "1.1").put("manifestVersion", 1).put("permissions", new JSONArray(perms))
            .put("signatures", new JSONArray().put(new JSONObject().put("signature", LG_SIGNATURE).put("signatureVersion", 1)))
            .put("signed", signed);
        JSONObject p = new JSONObject().put("forcePairing", false).put("manifest", manifest).put("pairingType", "PROMPT");
        if (clientKey != null && !clientKey.isEmpty()) p.put("client-key", clientKey);
        return p;
    }

    /** Opens the SSAP socket (ws 3000, then wss 3001); "port" is remembered in w. */
    private static WS lgOpen(String ip, JSONObject w) throws Exception {
        int port = w.optInt("port", 0);
        Exception last = null;
        int[] ports = port == 3001 ? new int[]{3001, 3000} : new int[]{3000, 3001};
        for (int p : ports) {
            try { WS ws = WS.open(ip, p, p == 3001, "/", 3000); w.put("port", p); return ws; } catch (Exception e) { last = e; }
        }
        throw last;
    }

    /** Registers; waits for the owner to accept on the TV the first time. @return the client-key. */
    private static String lgRegister(String ip, String key, JSONObject w, int waitMs) throws Exception {
        try (WS ws = lgOpen(ip, w)) { return lgHello(ws, key, waitMs); }
    }

    private static String lgHello(WS ws, String key, int waitMs) throws Exception {
        ws.send(new JSONObject().put("type", "register").put("id", "reg0").put("payload", lgRegisterPayload(key)).toString());
        long end = System.currentTimeMillis() + waitMs;
        while (true) {
            ws.timeout((int) Math.max(200, end - System.currentTimeMillis()));
            String msg;
            try { msg = ws.recv(); } catch (SocketTimeoutException e) { throw new Exception("a TV não aceitou a tempo"); }
            JSONObject o = new JSONObject(msg);
            if ("registered".equals(o.optString("type"))) return o.optJSONObject("payload").optString("client-key");
            if ("error".equals(o.optString("type"))) throw new Exception("a TV recusou: " + o.optString("error"));
            if (System.currentTimeMillis() > end) throw new Exception("a TV não respondeu");
        }
    }

    private static JSONObject lgRequest(WS ws, String uri, JSONObject payload) throws Exception {
        String id = "q" + UUID.randomUUID().toString().substring(0, 6);
        JSONObject m = new JSONObject().put("type", "request").put("id", id).put("uri", uri);
        if (payload != null) m.put("payload", payload);
        ws.send(m.toString());
        long end = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < end) {
            ws.timeout((int) Math.max(200, end - System.currentTimeMillis()));
            JSONObject o = new JSONObject(ws.recv());
            if (id.equals(o.optString("id"))) {
                if ("error".equals(o.optString("type"))) throw new Exception(o.optString("error"));
                return o.optJSONObject("payload");
            }
        }
        throw new Exception("sem resposta");
    }

    private static String lgPress(Context c, Store.Remote r, JSONObject w, String key) throws Exception {
        String ip = w.optString("ip");
        if (key.equals("on")) return wake(w.optString("mac"), ip);
        try (WS ws = lgOpen(ip, w)) {
            String k = lgHello(ws, w.optString("key"), 8000);
            if (!k.equals(w.optString("key"))) { w.put("key", k); }
            r.wifi = w.toString();
            if (r.saved()) Store.save(c, r);
            switch (key) {
                case "power": case "off": lgRequest(ws, "ssap://system/turnOff", null); return null;
                case "vol_up": lgRequest(ws, "ssap://audio/volumeUp", null); return null;
                case "vol_dn": lgRequest(ws, "ssap://audio/volumeDown", null); return null;
                case "ch_up": lgRequest(ws, "ssap://tv/channelUp", null); return null;
                case "ch_dn": lgRequest(ws, "ssap://tv/channelDown", null); return null;
                case "mute": {
                    JSONObject st = lgRequest(ws, "ssap://audio/getStatus", null);
                    boolean muted = st != null && st.optBoolean("mute");
                    lgRequest(ws, "ssap://audio/setMute", new JSONObject().put("mute", !muted));
                    return null;
                }
                case "input": lgRequest(ws, "ssap://system.launcher/launch", new JSONObject().put("id", "com.webos.app.inputpicker")); return null;
                case "netflix": lgRequest(ws, "ssap://system.launcher/launch", new JSONObject().put("id", "netflix")); return null;
                case "youtube": lgRequest(ws, "ssap://system.launcher/launch", new JSONObject().put("id", "youtube.leanback.v4")); return null;
                default: break;
            }
            String b = LG.get(key);
            if (b == null) return "Esse botão não existe na LG pelo Wi-Fi.";
            JSONObject s = lgRequest(ws, "ssap://com.webos.service.networkinput/getPointerInputSocket", null);
            String path = s == null ? null : s.optString("socketPath");
            if (path == null || path.isEmpty()) return "A TV não abriu o canal das setas.";
            URL u = new URL(path.replace("wss://", "https://").replace("ws://", "http://"));
            int port = u.getPort() > 0 ? u.getPort() : (path.startsWith("wss") ? 3001 : 3000);
            try (WS pw = WS.open(u.getHost(), port, path.startsWith("wss"), u.getFile(), 3000)) {
                pw.send("type:button\nname:" + b + "\n\n");
                Thread.sleep(150);
            }
            return null;
        }
    }

    // ------------------------------------------------------------------ a tiny WebSocket client (text frames only)

    static final class WS implements Closeable {
        private final Socket s;
        private final InputStream in;
        private final OutputStream out;
        private static final SecureRandom RND = new SecureRandom();

        private WS(Socket s) throws Exception { this.s = s; in = s.getInputStream(); out = s.getOutputStream(); }

        /** TVs use self-made certificates on the home network, so any certificate is accepted (only for the TV's local address). */
        private static Socket tlsSocket(String host, int port, int timeout) throws Exception {
            TrustManager[] all = {new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] c, String a) { }
                public void checkServerTrusted(X509Certificate[] c, String a) { }
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, all, RND);
            Socket raw = new Socket();
            raw.connect(new InetSocketAddress(host, port), timeout);
            SSLSocket ss = (SSLSocket) ctx.getSocketFactory().createSocket(raw, host, port, true);
            ss.setSoTimeout(timeout);
            ss.startHandshake();
            return ss;
        }

        static WS open(String host, int port, boolean tls, String path, int timeout) throws Exception {
            Socket s;
            if (tls) s = tlsSocket(host, port, timeout);
            else { s = new Socket(); s.connect(new InetSocketAddress(host, port), timeout); }
            s.setSoTimeout(timeout);
            s.setTcpNoDelay(true);
            WS ws = new WS(s);
            byte[] k = new byte[16];
            RND.nextBytes(k);
            String req = "GET " + path + " HTTP/1.1\r\nHost: " + host + ":" + port + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + Base64.encodeToString(k, Base64.NO_WRAP) + "\r\nSec-WebSocket-Version: 13\r\n\r\n";
            ws.out.write(req.getBytes(StandardCharsets.US_ASCII));
            ws.out.flush();
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                int b = ws.in.read();
                if (b < 0) throw new Exception("conexão fechada");
                head.append((char) b);
                if (head.length() > 8192) throw new Exception("resposta estranha");
            }
            if (!head.toString().startsWith("HTTP/1.1 101")) { ws.close(); throw new Exception("a TV recusou a conexão"); }
            return ws;
        }

        void timeout(int ms) throws Exception { s.setSoTimeout(ms); }

        void send(String text) throws Exception { frame(0x1, text.getBytes(StandardCharsets.UTF_8)); }

        private synchronized void frame(int opcode, byte[] p) throws Exception {
            ByteArrayOutputStream f = new ByteArrayOutputStream(p.length + 14);
            f.write(0x80 | opcode);
            if (p.length < 126) f.write(0x80 | p.length);
            else if (p.length < 65536) { f.write(0x80 | 126); f.write(p.length >> 8); f.write(p.length & 0xFF); }
            else { f.write(0x80 | 127); for (int i = 7; i >= 0; i--) f.write((int) (((long) p.length >> (8 * i)) & 0xFF)); }
            byte[] mask = new byte[4];
            RND.nextBytes(mask);
            f.write(mask);
            for (int i = 0; i < p.length; i++) f.write(p[i] ^ mask[i & 3]);
            out.write(f.toByteArray());
            out.flush();
        }

        private int read1() throws Exception { int b = in.read(); if (b < 0) throw new Exception("conexão fechada"); return b; }

        /** Next text message (answers pings on the way). */
        String recv() throws Exception {
            ByteArrayOutputStream msg = new ByteArrayOutputStream();
            while (true) {
                int b0 = read1(), b1 = read1();
                boolean fin = (b0 & 0x80) != 0;
                int op = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) len = (read1() << 8) | read1();
                else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | read1(); }
                byte[] mask = null;
                if ((b1 & 0x80) != 0) { mask = new byte[4]; for (int i = 0; i < 4; i++) mask[i] = (byte) read1(); }
                if (len > 4_000_000) throw new Exception("mensagem grande demais");
                byte[] p = new byte[(int) len];
                int got = 0;
                while (got < len) { int n = in.read(p, got, (int) len - got); if (n < 0) throw new Exception("conexão fechada"); got += n; }
                if (mask != null) for (int i = 0; i < p.length; i++) p[i] ^= mask[i & 3];
                if (op == 0x9) { frame(0xA, p); continue; }
                if (op == 0xA) continue;
                if (op == 0x8) throw new Exception("a TV fechou a conexão");
                msg.write(p);
                if (fin) return new String(msg.toByteArray(), StandardCharsets.UTF_8);
            }
        }

        @Override public void close() {
            try { frame(0x8, new byte[0]); } catch (Exception ignored) { }
            try { s.close(); } catch (Exception ignored) { }
        }
    }
}
