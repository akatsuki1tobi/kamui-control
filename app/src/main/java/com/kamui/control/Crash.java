package com.kamui.control;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Error report kept inside the app: when it closes by itself (uncaught error) or the screen freezes for
 * more than 5 seconds, the details are written to files/relatorio.txt. The next time the app opens it
 * offers to send the report (WhatsApp, e-mail…), so the owner can pass it on.
 */
final class Crash {
    private Crash() {}

    private static final String FILE = "relatorio.txt";
    private static final int MAX = 40_000;
    private static boolean installed;
    /** Screen the person was on (set by MainActivity.page). */
    static volatile String where = "";

    static synchronized void install(Context c) {
        if (installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try { save(app, "FECHOU SOZINHO (erro)", "Linha de execução: " + t.getName() + "\n" + stack(e)); } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
            else { android.os.Process.killProcess(android.os.Process.myPid()); System.exit(10); }
        });
        watchdog(app);
    }

    /** Checks every 5 s that the screen thread still answers; if not, writes down what it was doing. */
    private static void watchdog(final Context app) {
        final Handler main = new Handler(Looper.getMainLooper());
        final AtomicLong tick = new AtomicLong();
        Thread w = new Thread(() -> {
            boolean reported = false;
            while (true) {
                final long want = tick.get() + 1;
                main.post(() -> tick.set(want));
                try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
                if (tick.get() < want) {
                    if (!reported) {
                        reported = true;
                        try {
                            StackTraceElement[] st = Looper.getMainLooper().getThread().getStackTrace();
                            StringBuilder b = new StringBuilder();
                            for (StackTraceElement s : st) b.append("    at ").append(s).append('\n');
                            save(app, "TRAVOU (mais de 5 segundos sem responder)", b.toString());
                        } catch (Throwable ignored) { }
                    }
                } else reported = false;
            }
        }, "kamui-vigia");
        w.setDaemon(true);
        w.setPriority(Thread.MIN_PRIORITY);
        w.start();
    }

    private static String stack(Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    static synchronized void save(Context c, String what, String detail) {
        Runtime rt = Runtime.getRuntime();
        String version = "";
        try { version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception ignored) { }
        StringBuilder b = new StringBuilder();
        b.append("=== KAMUI Control — ").append(what).append(" ===\n");
        b.append("Quando: ").append(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.ROOT).format(new Date())).append('\n');
        b.append("Tela: ").append(where).append('\n');
        b.append("App: ").append(version).append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")")
            .append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        b.append("Memória: usada ").append((rt.totalMemory() - rt.freeMemory()) >> 20).append(" MB de ").append(rt.maxMemory() >> 20).append(" MB\n");
        b.append(detail).append("\n\n");
        String old = read(c);
        String all = old + b;
        if (all.length() > MAX) all = all.substring(all.length() - MAX);
        try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), FILE))) {
            out.write(all.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
    }

    static String read(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return "";
        try {
            byte[] d = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int n = 0;
                while (n < d.length) { int r = in.read(d, n, d.length - n); if (r < 0) break; n += r; }
            }
            return new String(d, StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    static boolean has(Context c) { return new File(c.getFilesDir(), FILE).length() > 0; }

    static void clear(Context c) { new File(c.getFilesDir(), FILE).delete(); }

    /** Opens the "share" sheet with the report as text. */
    static void share(Activity a) {
        String r = read(a);
        if (r.isEmpty()) r = "Nenhum erro anotado.";
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Relatório do KAMUI Control")
            .putExtra(Intent.EXTRA_TEXT, r);
        try { a.startActivity(Intent.createChooser(i, "Mandar relatório")); } catch (Exception ignored) { }
    }
}
