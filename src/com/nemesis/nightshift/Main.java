package com.nemesis.nightshift;

import com.nemesis.nightshift.core.Job;
import com.nemesis.nightshift.core.Shift;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TimeZone;

/** The service: a plain process as root (app_process), no app. svc/nightshift.sh starts it. */
public final class Main implements Shift.World {
    private static final int STEP = 10000;
    private final File state = new File("/data/nemesis/state/nightshift"), logs = new File("/data/nemesis/logs/nightshift/jobs");
    private final File data = new File("/data/data");
    private final Jobs jobs = new Jobs(new File("/data/nemesis/apps"), new File("/data/hmgapi/mods"), state, data);
    private final Map<String, Process> running = new HashMap<String, Process>();
    private Shift shift;
    private List<Job> seen = new ArrayList<Job>();

    public static void main(String[] a) throws Exception {
        if (a.length > 0 && a[0].equals("check")) { check(); return; }
        if (a.length > 0 && a[0].equals("release")) { release(); return; }
        new Main().loop();
    }

    /** nightshift check: what this head unit answers. Changes nothing. */
    private static void check() {
        System.out.println("start reason: " + Car.bootReason() + " (18: the wake timer)");
        System.out.println("ignition: " + Car.ignition() + " (1 on, 0 off, -1 not known)");
        System.out.println("12 V battery: " + Car.battery12v() + " (%, -1 not known)");
    }

    /** uninstall, or the service stopped for good: give back what we asked for */
    private static void release() {
        Main m = new Main();
        Properties p = load(new File(m.state, "state"));
        try { if ("1".equals(p.getProperty("held"))) { Car.keepPower(false); p.setProperty("held", "0"); } } catch (Exception e) { System.out.println("keep power off: " + e); }
        try { if ("1".equals(p.getProperty("armed"))) { Car.timer(false, 0); p.setProperty("armed", "0"); } } catch (Exception e) { System.out.println("wake timer off: " + e); }
        wakeLock(false);
        if (!p.isEmpty()) m.save(p);   // so a later start doesn't take back a timer somebody else has set since
    }

    private void loop() throws Exception {
        state.mkdirs(); logs.mkdirs();
        shift = new Shift(this, load(new File(state, "state")), zone());
        shift.begin();
        while (true) {
            try {
                shift.zone(zone());
                limits();
                shift.tick();
                status();
            } catch (RuntimeException e) {
                log("error: " + e);
            }
            Thread.sleep(STEP);
        }
    }

    private static TimeZone zone() {
        String z = Car.property("persist.sys.timezone");
        return z.isEmpty() ? TimeZone.getDefault() : TimeZone.getTimeZone(z);
    }

    private void limits() {
        Properties p = load(new File(state, "config"));
        shift.limits.wakesPerDay = limit(p, "wakes_per_day", 6, 0, 24);
        shift.limits.gap = limit(p, "gap", 30, 15, 1440);
        shift.limits.min12v = limit(p, "min_12v", 60, 50, 95);
        shift.limits.idleDays = limit(p, "idle_days", 7, 1, 30);
    }

    private static int limit(Properties p, String k, int def, int lo, int hi) {
        try { return Math.max(lo, Math.min(hi, Integer.parseInt(p.getProperty(k, "" + def).trim()))); } catch (NumberFormatException e) { return def; }
    }

    private String shown = "";

    private void status() {
        SimpleDateFormat f = new SimpleDateFormat("EEE MMM d HH:mm", java.util.Locale.US);
        f.setTimeZone(zone());
        long now = now();
        int ign = Car.ignition();
        StringBuilder s = new StringBuilder();
        s.append("car: ").append(ign == 1 ? "on" : ign == 0 ? "off" : "not known").append('\n');
        s.append("next wake: ").append(ign == 1 ? "set when the car goes off" : shift.nextWake > 0 ? f.format(new Date(shift.nextWake))
                : shift.stopped != null ? "none, " + shift.stopped : "none").append('\n');
        s.append("wakes today: ").append(shift.wakesToday()).append(" of ").append(shift.limits.wakesPerDay).append('\n');
        for (Job j : seen) {
            s.append(j.id).append(": ");
            if (j.error != null) s.append("not used, ").append(j.error);
            else if (shift.isRunning(j.id)) s.append("running");
            else {
                long n = j.next(now, shift.last(j.id), zone());
                s.append(n == 0 ? "done" : "next " + f.format(new Date(n))).append(j.wake ? "" : " (only if the head unit is up)");
            }
            s.append('\n');
        }
        if (s.toString().equals(shown)) return;
        shown = s.toString();
        write(new File(state, "status"), shown.getBytes());
    }

    // ---- World ----

    public long now() { return System.currentTimeMillis(); }
    public long uptime() { return Car.uptime(); }
    public String bootId() { String t = Jobs.text(new File("/proc/sys/kernel/random/boot_id")); return t == null ? null : t.trim(); }
    public int ignition() { return Car.ignition(); }
    public int battery12v() { return Car.battery12v(); }
    public int bootReason() { return Car.bootReason(); }
    public void timer(boolean on, int minutes) throws Exception { Car.timer(on, minutes); }
    public void keepPower(boolean on) throws Exception { wakeLock(on); Car.keepPower(on); }
    public List<Job> jobs() { return seen = jobs.read(); }

    private static void wakeLock(boolean on) {
        try {
            FileOutputStream o = new FileOutputStream(on ? "/sys/power/wake_lock" : "/sys/power/wake_unlock");
            try { o.write("nightshift".getBytes()); } finally { o.close(); }
        } catch (IOException e) { /* not on this kernel, or not held */ }
    }

    private File doneFile(Job j) {
        String app = j.broadcast.substring(0, j.broadcast.indexOf('/'));
        return new File(data, app + "/files/nightshift/" + name(j) + ".done");
    }

    /** the name its owner knows it by: without our "app." */
    private static String name(Job j) {
        String n = j.id.substring(j.id.indexOf('/') + 1);
        return j.app != null ? n.substring(4) : n;
    }

    public void start(Job j) throws Exception {
        ProcessBuilder b;
        if (j.run != null) {
            if (!new File(j.run).isFile() || !new File(j.run).getCanonicalPath().equals(j.run)) throw new IOException("no file " + j.run);
            b = new ProcessBuilder("/system/bin/sh", j.run);
        } else {
            doneFile(j).delete();
            b = new ProcessBuilder("/system/bin/sh", "/system/bin/am", "broadcast", "--user", "0", "-f", "32",   // 32: also an app never opened
                    "-n", j.broadcast, "-a", "com.nemesis.nightshift.JOB", "--es", "job", name(j));
        }
        b.environment().remove("CLASSPATH");   // ours: am would load it
        b.environment().put("NIGHTSHIFT_JOB", name(j));
        b.redirectErrorStream(true);
        final Process p = b.start();
        p.getOutputStream().close();
        running.put(j.id, p);
        final File out = new File(logs, j.id.replace('/', '.') + ".log");
        Thread t = new Thread() { public void run() { copy(p, out); } };
        t.setDaemon(true);
        t.start();
    }

    /** the last run's output, its first 64 KB; the rest is read and dropped, so the job never blocks on it */
    private static void copy(Process p, File f) {
        byte[] b = new byte[4096];
        int n, all = 0;
        try {
            FileOutputStream o = new FileOutputStream(f);
            try {
                while ((n = p.getInputStream().read(b)) > 0) if (all < 65536) { o.write(b, 0, n); all += n; }
            } finally { o.close(); }
        } catch (IOException e) { /* it was stopped */ }
    }

    public boolean ended(Job j) {
        Process p = running.get(j.id);
        if (p == null) return true;
        try {
            int c = p.exitValue();
            if (j.broadcast != null && c == 0) {
                if (!doneFile(j).exists()) return false;   // sent; the app says when it's done
                doneFile(j).delete();
            }
            if (c != 0) log(j.id + ": ended with " + c);
            running.remove(j.id);
            return true;
        } catch (IllegalThreadStateException e) {
            return false;
        }
    }

    public void stop(Job j) {
        Process p = running.remove(j.id);
        if (p == null) return;
        try {   // what it started first: destroy() ends only the shell
            java.lang.reflect.Field f = p.getClass().getDeclaredField("pid");
            f.setAccessible(true);
            int pid = f.getInt(p);
            boolean alive; try { p.exitValue(); alive = false; } catch (IllegalThreadStateException e) { alive = true; }
            if (alive) for (int c : children(pid)) Class.forName("android.os.Process").getMethod("killProcess", int.class).invoke(null, c);
        } catch (Exception e) {
            log(j.id + ": what it started may still run: " + e);
        }
        p.destroy();
    }

    private static List<Integer> children(int root) {
        Map<Integer, Integer> parent = new HashMap<Integer, Integer>();
        String[] l = new File("/proc").list();
        if (l != null) for (String s : l) {
            if (!s.matches("[0-9]+")) continue;
            try {
                FileInputStream in = new FileInputStream("/proc/" + s + "/stat");
                byte[] b = new byte[512];
                int n; try { n = in.read(b); } finally { in.close(); }
                String t = new String(b, 0, Math.max(n, 0));
                parent.put(Integer.parseInt(s), Integer.parseInt(t.substring(t.lastIndexOf(')') + 2).split(" ")[1]));
            } catch (Exception e) { /* it has just ended */ }
        }
        List<Integer> r = new ArrayList<Integer>();
        for (int pid : parent.keySet()) {
            Integer p = parent.get(pid);
            for (int i = 0; p != null && p > 1 && i < 50; i++) {
                if (p == root) { r.add(pid); break; }
                p = parent.get(p);
            }
        }
        return r;
    }

    public void save(Properties p) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        try { p.store(o, null); } catch (IOException e) { return; }
        write(new File(state, "state"), o.toByteArray());
    }

    private static Properties load(File f) {
        Properties p = new Properties();
        try {
            FileInputStream in = new FileInputStream(f);
            try { p.load(in); } finally { in.close(); }
        } catch (Exception e) { /* none yet */ }
        return p;
    }

    /** whole or not at all: the power can go at any moment */
    private void write(File f, byte[] b) {
        File t = new File(f.getPath() + ".new");
        try {
            FileOutputStream o = new FileOutputStream(t);
            try { o.write(b); o.flush(); o.getFD().sync(); } finally { o.close(); }
            if (!f.getName().equals("state")) t.setReadable(true, false);   // apps may show the status
            if (!t.renameTo(f)) throw new IOException("rename");
        } catch (IOException e) {
            System.out.println("can't write " + f + ": " + e);
        }
    }

    private String said = "";

    public void log(String line) {
        if (line.equals(said)) return;   // the same failure every few seconds, while Android goes down
        said = line;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
        f.setTimeZone(zone());
        line = f.format(new Date()) + " " + line.replace('\n', ' ');
        File l = new File(state, "nightshift.log");
        if (l.length() > 262144) l.renameTo(new File(state, "nightshift.log.1"));
        try {
            FileOutputStream o = new FileOutputStream(l, true);
            try { o.write((line + "\n").getBytes()); o.getFD().sync(); } finally { o.close(); }
            l.setReadable(true, false);   // for an app's own export: job names and times, nothing else
        } catch (IOException e) {
            System.out.println(line);
        }
    }
}
