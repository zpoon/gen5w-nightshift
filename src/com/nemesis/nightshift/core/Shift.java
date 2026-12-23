package com.nemesis.nightshift.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;

/**
 * Decides what runs now and when to be woken next. Plain Java: the car, the clock, the files and
 * running a job are behind {@link World}, so whole weeks can be played through in a test.
 *
 * The power controller (MICOM) has one wake timer: minutes from now, 15 h at most, and once the
 * head unit is off nothing else can wake it. It seems to count from the power cut rather than from
 * when it's set, so it's set again every minute while the car is off and the unit is still up.
 */
public final class Shift {
    public static final int LEAD = 3, WAKE_MAX = 15 * 60;       // minutes
    public static final int TIMER_BOOT = 18;                    // MICOM's reason: our timer
    static final int HOLD_MAX = 45;                             // minutes kept up in one go
    static final long MIN = 60000L, CLOCK_SET = 1577836800000L; // before 2020: the clock isn't set yet

    public interface World {
        long now();
        long uptime();                          // ms, for limits a clock change can't stretch
        String bootId();
        /** 1 on, 0 off, -1 unknown */
        int ignition();
        /** %, or -1 */
        int battery12v();
        int bootReason();
        void timer(boolean on, int minutes) throws Exception;
        void keepPower(boolean on) throws Exception;
        List<Job> jobs();
        void start(Job j) throws Exception;
        /** true once it has ended by itself */
        boolean ended(Job j);
        void stop(Job j);
        void save(Properties p);
        void log(String line);
    }

    /** the owner's limits (config file) */
    public static final class Limits {
        public int wakesPerDay = 6, gap = 30, min12v = 60, idleDays = 7;
    }

    private final World w;
    private TimeZone tz;
    private final Properties state;
    public Limits limits = new Limits();
    private final Map<String, Running> running = new HashMap<String, Running>();
    private final Set<String> told = new HashSet<String>();
    private boolean held, armed, holdSpent;
    private long heldAt;
    /** for the status: the next wake planned, 0 none, and what stops it, null nothing */
    public long nextWake;
    public String stopped;

    private static final class Running { Job job; long since; }

    public Shift(World w, Properties state, TimeZone tz) {
        this.w = w; this.state = state; this.tz = tz;
        armed = "1".equals(state.getProperty("armed"));
    }

    private long num(String k) { try { return Long.parseLong(state.getProperty(k, "0")); } catch (NumberFormatException e) { return 0; } }
    private void set(String k, long v) { state.setProperty(k, String.valueOf(v)); }

    public void zone(TimeZone z) { tz = z; }

    /** once a new process: takes back the power hold a killed one left */
    public void begin() {
        if ("1".equals(state.getProperty("held"))) { held = true; hold(false); }
    }

    private void boot(long now) {
        String b = w.bootId();
        if (b == null || b.equals(state.getProperty("boot"))) return;
        state.setProperty("boot", b);
        int why = w.bootReason();
        w.log("head unit started, reason " + why);
        if (why == TIMER_BOOT) {
            day(now);
            set("wakes", num("wakes") + 1);
            set("lastWake", now);
        }
        w.save(state);
    }

    private long midnight(long t, int days) {
        java.util.Calendar c = java.util.Calendar.getInstance(tz);
        c.setTimeInMillis(t);
        c.add(java.util.Calendar.DAY_OF_MONTH, days);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private void day(long now) {
        long d = midnight(now, 0);
        if (num("day") != d) { set("day", d); set("wakes", 0); }
    }

    /** every few seconds */
    public void tick() {
        long now = w.now();
        if (now < CLOCK_SET) return;
        boot(now);
        day(now);
        int ign = w.ignition();
        if (num("used") == 0 || num("used") > now + MIN) { set("used", now); w.save(state); }
        if (ign == 1) {   // driven: the 12 V charges, somebody's here
            holdSpent = false;
            if (num("low") > 0 || now - num("used") > 10 * MIN) { set("low", 0); set("used", now); w.save(state); }
        }
        finish(null);   // before the jobs are read: an app writes its next time first, then that it's done
        List<Job> jobs = new ArrayList<Job>();
        Set<String> ids = new HashSet<String>();
        for (Job j : w.jobs()) {
            if (j.error != null) {
                if (told.add(j.id + j.text)) w.log(j.id + ": not used: " + j.error);
                continue;
            }
            jobs.add(j); ids.add(j.id);
            String h = Integer.toHexString(j.text.hashCode());
            if (!h.equals(state.getProperty("job." + j.id))) {   // new or changed: from now on, nothing to catch up
                state.setProperty("job." + j.id, h);
                set("last." + j.id, j.once > 0 ? 0 : now);
                w.save(state);
                w.log(j.id + ": added");
            }
            if (num("last." + j.id) > now + 2 * 1440 * MIN) set("last." + j.id, now);   // a clock that was once ahead
        }
        forget(ids);
        finish(ids);

        boolean soon = false;
        for (Job j : jobs) {
            if (running.containsKey(j.id)) continue;
            long last = num("last." + j.id), due = j.due(now, last, tz);
            if (due == 0) {
                long n = j.next(now, last, tz);
                soon |= j.wake && n > 0 && n - now <= (LEAD + 2) * MIN;
                continue;
            }
            set("last." + j.id, now);   // before it runs: a restart in the middle doesn't run it twice
            w.save(state);
            if (j.missed(due, now)) { w.log(j.id + ": missed, the head unit wasn't up"); continue; }
            if (ign != 1 && !j.low12v && low()) { w.log(j.id + ": skipped, the 12 V battery is low"); continue; }
            Running r = new Running(); r.job = j; r.since = w.uptime();
            try {
                w.start(j);
                running.put(j.id, r);
                w.log(j.id + ": started");
            } catch (Exception e) {
                w.log(j.id + ": couldn't start: " + e);
            }
        }
        hold(ign != 1 && (!running.isEmpty() || (soon && num("low") == 0)));
        if (ign == 1) { nextWake = 0; stopped = null; timerOff(); return; }   // set as the car goes off
        plan(now, jobs);
    }

    private void forget(Set<String> ids) {
        List<String> gone = new ArrayList<String>();
        for (Object k : state.keySet()) {
            String s = (String) k;
            if (s.startsWith("job.") && !ids.contains(s.substring(4))) gone.add(s.substring(4));
        }
        for (String g : gone) { state.remove("job." + g); state.remove("last." + g); w.log(g + ": removed"); }
        if (!gone.isEmpty()) w.save(state);
    }

    private void finish(Set<String> ids) {
        for (Running r : new ArrayList<Running>(running.values())) {
            String how = null;
            if (ids == null && w.ended(r.job)) how = "done";
            else if (ids == null && w.uptime() - r.since > r.job.max * MIN) how = "stopped after " + r.job.max + " min";
            else if (ids != null && !ids.contains(r.job.id)) how = "stopped, the job is gone";
            if (how == null) continue;
            if (!how.equals("done")) w.stop(r.job);
            running.remove(r.job.id);
            w.log(r.job.id + ": " + how);
        }
    }

    /** read once per check that matters; unknown isn't low (some cars don't give it) */
    private boolean low() {
        int v = w.battery12v();
        boolean l = v >= 0 && v < limits.min12v;
        if (l && num("low") == 0) { set("low", 1); w.save(state); w.log("12 V battery at " + v + "%: no more wakes until the car has been on"); }
        return num("low") == 1;
    }

    private void hold(boolean on) {
        if (held && w.uptime() - heldAt > HOLD_MAX * MIN) {   // a limit on the whole, however jobs line up
            holdSpent = true;
            w.log("kept the head unit up for " + HOLD_MAX + " min: letting go until the car has been on");
        }
        if (holdSpent) on = false;
        if (on == held) return;
        try {
            w.keepPower(on);
            held = on; heldAt = w.uptime();
            state.setProperty("held", on ? "1" : "0");
            w.save(state);
        } catch (Exception e) {
            w.log("keep power " + (on ? "on" : "off") + ": " + e);
        }
    }

    private long armedAt = -1, armedFor;

    /** only when it's ours: the car's update app uses the same timer */
    private void timerOff() {
        armedFor = 0;
        if (!armed) return;
        try {
            w.timer(false, 0);
            armed = false; state.setProperty("armed", "0"); w.save(state);
        } catch (Exception e) {
            w.log("wake timer off: " + e);
        }
    }

    private void plan(long now, List<Job> jobs) {
        long from = now;
        stopped = null;
        if (num("wakes") >= limits.wakesPerDay) from = midnight(now, 1) + (LEAD + 2) * MIN;   // so the early start is tomorrow's too
        if (num("lastWake") > 0) from = Math.max(from, num("lastWake") + limits.gap * MIN);
        boolean idle = limits.idleDays > 0 && now - num("used") > limits.idleDays * 1440L * MIN;
        if (armedAt < 0 || w.uptime() - armedAt >= MIN) low();
        long next = 0;
        for (Job j : jobs) {
            if (!j.wake || (num("low") == 1 && !j.low12v) || (idle && !j.unused)) continue;
            long last = num("last." + j.id), n = j.next(now, last, tz);
            if (n > 0 && n < from) n = j.every > 0 || from - n < j.late * MIN ? from + 1 : j.next(from, last, tz);   // pushed back by a limit
            if (n > 0 && (next == 0 || n < next)) next = n;
        }
        if (num("low") == 1 && next == 0) stopped = "the 12 V battery is low";
        if (idle && next == 0) stopped = "the car hasn't been on for " + limits.idleDays + " days";
        nextWake = next;
        if (next == 0) { timerOff(); return; }
        try {
            if (next == armedFor && armedAt >= 0 && w.uptime() - armedAt < MIN) return;
            int m = (int) Math.max(1, Math.min((next - now) / MIN - LEAD, WAKE_MAX));
            w.timer(true, m);
            if (next != armedFor) w.log("next wake in " + m / 60 + " h " + m % 60 + " min");
            armedAt = w.uptime(); armedFor = next;
            if (!armed) { armed = true; state.setProperty("armed", "1"); w.save(state); }
        } catch (Exception e) {
            w.log("wake timer: " + e);
        }
    }

    public boolean isRunning(String id) { return running.containsKey(id); }
    public long last(String id) { return num("last." + id); }
    public long wakesToday() { return num("wakes"); }
}
