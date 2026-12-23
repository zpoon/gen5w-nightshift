import com.nemesis.nightshift.core.*;
import java.util.*;

/** Plays days of a car through Shift: a head unit that is cut off a few minutes after the car, and MICOM's one timer. */
public class ShiftTest {
    static int checks, failed;
    static void ok(boolean b, String what) { checks++; if (!b) { failed++; System.out.println("FAILED: " + what); } }
    static final TimeZone TZ = TimeZone.getTimeZone("America/New_York");
    static long at(int d, int h, int m) { Calendar c = Calendar.getInstance(TZ); c.clear(); c.set(2026, Calendar.DECEMBER, d, h, m, 0); return c.getTimeInMillis(); }

    static class Car implements Shift.World {
        long t, bootAt; int boots; boolean ign = true, up = true, held; int reason = 1, v12 = 85, lag = 60;
        long offAt, cutAt, timerMs; boolean timer;     // MICOM counts from the power cut
        int timerSets, timerOffs, keepFail, upMinutes, jobMinutes = 1;
        Properties state = new Properties(), saved = new Properties();
        Map<String, String[]> files = new LinkedHashMap<String, String[]>();   // id: app, text
        Map<String, Long> run = new HashMap<String, Long>();
        List<String> ran = new ArrayList<String>(), log = new ArrayList<String>();
        Shift s; long bootClock;
        Car(long t) { this.t = t; boot(1); }
        void boot(int why) { up = true; boots++; reason = why; bootAt = t; offAt = t; held = false; run.clear();
            Properties p = new Properties(); p.putAll(saved); s = new Shift(this, p, TZ); s.begin(); }
        public long now() { return t - bootAt < 20000 && boots > 1 ? 1420070400000L + (t - bootAt) : t; }   // 2015 at first
        public long uptime() { return t - bootAt + 1000; }
        public String bootId() { return "b" + boots; }
        public int ignition() { return ign ? 1 : 0; }
        public int battery12v() { return v12; }
        public int bootReason() { return reason; }
        public void timer(boolean on, int m) { if (m < 0 || m > 900 || on && m == 0) throw new RuntimeException("bad minutes " + m); timer = on; timerMs = m * 60000L; if (on) timerSets++; else timerOffs++; }
        public void keepPower(boolean on) { held = on; }
        public List<Job> jobs() { List<Job> l = new ArrayList<Job>(); for (Map.Entry<String, String[]> e : files.entrySet()) { String[] p = e.getKey().split("/"); l.add(Job.parse(p[0], e.getValue()[0], p[1], e.getValue()[1])); } return l; }
        public void start(Job j) { run.put(j.id, t); ran.add(j.id + "@" + fmt(t)); }
        String[] then;   // an app's next job, written as it ends
        public boolean ended(Job j) { boolean e = t - run.get(j.id) >= jobMinutes * 60000L; if (e && then != null) { files.put(j.id, then); then = null; } return e; }
        public void stop(Job j) { run.remove(j.id); ran.add("stop " + j.id); }
        public void save(Properties p) { saved = new Properties(); saved.putAll(p); }
        public void log(String l) { log.add(fmt(t) + " " + l); }
        void job(String id, String text) { files.put(id, new String[] { null, text }); }
        void ign(boolean on) { ign = on; if (on && !up) boot(1); offAt = t; }
        void go(long until) {
            while (t < until) {
                t += 10000;
                if (up) {
                    s.tick();
                    if (t % 60000 == 0) upMinutes++;
                    if (ign || held) offAt = Math.max(offAt, held ? t - 200000 : t);
                    if (!ign && !held && t - offAt > 240000) { up = false; cutAt = t; }
                } else if (timer && t >= cutAt + timerMs + lag * 1000L) { timer = false; boot(18); }
            }
        }
    }
    static String fmt(long t) { java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d HH:mm"); f.setTimeZone(TZ); return f.format(new Date(t)); }
    static final String RUN = "run=/data/nemesis/apps/p/x.sh\n";
    static int count(List<String> l, String s) { int n = 0; for (String x : l) if (x.contains(s)) n++; return n; }
    static long when(String ran) { String[] p = ran.substring(ran.indexOf('@') + 1).split("[ :]"); return at(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])); }

    static void bad(String app, String text, String why) {
        String e = Job.parse("p", app, "j", text).error;
        ok(e != null && e.contains(why), "refused (" + why + "), got " + e + " for " + text.replace('\n', '|'));
    }

    public static void main(String[] a) {
        ok(Job.parse("p", null, "j", "# hi\nat=7:05, 18:30\ndays=12345\n" + RUN).error == null, "a good job");
        ok(Job.parse("p", "com.x.y", "j", "every=60\nbroadcast=com.x.y/.R\n").error == null, "an app's job");
        bad(null, "at=25:00\n" + RUN, "not a time"); bad(null, "at=7:00\nevery=60\n" + RUN, "one of at"); bad(null, RUN, "one of at");
        bad(null, "every=20\n" + RUN, "at least 60"); bad(null, "at=7:00\n", "one of run"); bad(null, "at=7:00\nrun=/system/bin/reboot\n", "run must be");
        bad(null, "at=7:00\nrun=/data/nemesis/apps/p/../q/x.sh\n", "run must be"); bad(null, "at=7:00\nrun=/data/nemesis/apps/p/x.sh;reboot\n", "run must be");
        bad(null, "at=7:00\nmax=41\n" + RUN, "max must be"); ok(Job.parse("p", null, "j", "at=7:00\nmax=40\n" + RUN).error == null, "40 minutes"); bad(null, "at=7:00\ntime=8\n" + RUN, "unknown key"); bad(null, "every=x\n" + RUN, "number");
        bad("com.x.y", "at=7:00\n" + RUN, "can't run a script"); bad("com.x.y", "at=7:00\nbroadcast=com.other/.R\n", "only call that app");
        bad("com.x.y", "at=7:00\nbroadcast=com.x.y.z/.R\n", "only call that app"); bad(null, "at=7:00\nat=8:00\n" + RUN, "twice"); bad(null, "at=7:00\ndays=89\n" + RUN, "days");
        ok(Job.parse("p", null, "../x", "at=7:00\n" + RUN).error != null, "a bad name");
        ok(Job.parse("p", null, "j", "every=15\nwake=no\n" + RUN).error == null, "every 15 without waking");

        // a weekday morning job, car parked at 18:00 on Tue the 22nd
        Car c = new Car(at(22, 17, 0)); c.job("p/am", "at=07:00\ndays=12345\n" + RUN);
        c.go(at(22, 18, 0)); ok(!c.timer && c.timerSets == 0, "no timer while the car is on");
        c.ign(false); c.go(at(23, 12, 0));
        ok(count(c.ran, "p/am@") == 1, "ran once: " + c.ran);
        long late = when(c.ran.get(0)) - at(23, 7, 0);
        ok(late >= 0 && late <= 3 * 60000, "within 3 min of its time, " + late / 60000);
        ok(!c.up && c.timer, "off again, the next one armed");
        c.go(at(28, 12, 0));   // Thu, Fri, not the weekend, Mon
        ok(count(c.ran, "p/am@") == 4 && count(c.ran, "@26") == 0 && count(c.ran, "@27") == 0, "weekdays only: " + c.ran);
        ok(c.upMinutes < 60 + 12 * 15, "not up long: " + c.upMinutes + " min");
        c.go(at(31, 12, 0));
        ok(count(c.ran, "p/am@") == 5 && !c.timer, "stops after a week without the car: " + c.ran);
        c.ign(true); c.go(at(31, 12, 30)); c.ign(false); c.go(at(31, 12, 40)); ok(c.timer, "and starts again once it has been on");

        c = new Car(at(22, 17, 0)); c.job("p/u", "at=07:00\nunused=yes\n" + RUN); c.job("p/n", "at=12:00\n" + RUN); c.go(at(22, 17, 5)); c.ign(false); c.go(at(31, 23, 0));
        ok(count(c.ran, "p/u@") == 9 && count(c.ran, "p/n@") == 7, "unused=yes goes on, the other stops: " + c.ran);
        // an app's job, moved on to its next time only once it's done
        c = new Car(at(22, 17, 0)); c.jobMinutes = 33; String call = "broadcast=com.x.y/.R\nmax=40\nlate=20\nunused=yes\n";
        c.files.put("p/app.c", new String[] { "com.x.y", "once=" + at(22, 20, 0) / 1000 + "\n" + call }); c.then = new String[] { "com.x.y", "once=" + at(23, 7, 30) / 1000 + "\n" + call }; c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 20, 30));
        ok(c.up && c.held, "kept on for all of a long run"); c.go(at(23, 9, 0));
        ok(count(c.ran, "p/app.c@") == 2 && !c.up && c.ran.get(1).contains("@23 07:3"), "and again at its next time: " + c.ran);

        // the timer comes late, a job skipped when far too late
        c = new Car(at(22, 17, 0)); c.lag = 240; c.job("p/a", "at=20:00\n" + RUN); c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 21, 0));
        ok(c.ran.size() == 1, "a late timer: " + c.ran); 
        c = new Car(at(22, 17, 0)); c.lag = 7200; c.job("p/a", "at=20:00\n" + RUN); c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 23, 0));
        ok(c.ran.isEmpty() && count(c.log, "missed") == 1, "two hours late is missed, once: " + c.ran);

        // every hour: the daily limit and the gap
        c = new Car(at(22, 8, 0)); c.job("p/h", "every=60\n" + RUN); c.go(at(22, 8, 5)); c.ign(false); c.go(at(24, 0, 0));
        ok(c.boots - 1 <= 13, "six wakes a day at most: " + (c.boots - 1)); ok(count(c.ran, "@23 0") >= 3, "and again after midnight: " + c.ran);

        // two jobs 10 min apart: the second is pushed back, not lost
        c = new Car(at(22, 17, 0)); c.job("p/a", "at=20:00\n" + RUN); c.job("p/b", "at=20:15\n" + RUN); c.job("p/o", "once=" + at(22, 20, 20) / 1000 + "\n" + RUN);
        c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 23, 0));
        ok(count(c.ran, "p/a@") == 1 && count(c.ran, "p/b@") == 1 && count(c.ran, "p/o@") == 1, "all ran: " + c.ran);
        c.go(at(23, 12, 0)); ok(count(c.ran, "p/o@") == 1, "once is once");

        // 12 V low: nothing, except a job that says so; back once the car has been on
        c = new Car(at(22, 17, 0)); c.job("p/a", "at=20:00\n" + RUN); c.go(at(22, 17, 5)); c.v12 = 40; c.ign(false); c.go(at(23, 12, 0));
        ok(c.ran.isEmpty() && c.boots == 1, "12 V low: no wake");
        c.v12 = 90; c.ign(true); c.go(at(23, 12, 30)); c.ign(false); c.go(at(23, 23, 0)); ok(c.ran.size() == 1, "and after a drive it runs: " + c.ran);
        c = new Car(at(22, 17, 0)); c.job("p/a", "at=20:00\nlow12v=yes\n" + RUN); c.v12 = 40; c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 23, 0)); ok(c.ran.size() == 1, "low12v=yes still runs");
        c = new Car(at(22, 17, 0)); c.job("p/a", "at=20:00\n" + RUN); c.v12 = -1; c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 23, 0)); ok(c.ran.size() == 1, "not known isn't low");

        // a job that hangs is stopped, and the power let go
        c = new Car(at(22, 17, 0)); c.jobMinutes = 999; c.job("p/a", "at=20:00\nmax=10\n" + RUN); c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 23, 0));
        ok(c.ran.contains("stop p/a") && !c.held && !c.up, "stopped after its time: " + c.ran);
        // many long ones in a row: 30 min in all
        c = new Car(at(22, 17, 0)); c.jobMinutes = 999; for (int i = 0; i < 6; i++) c.job("p/" + i, "at=20:" + i + "5\nmax=20\n" + RUN);
        c.go(at(22, 17, 5)); c.ign(false); int before = c.upMinutes; c.go(at(22, 21, 30)); ok(c.upMinutes - before < 95, "held 45 min per start: " + (c.upMinutes - before));

        // removed: the timer goes with the last job; not ours, not touched
        c = new Car(at(22, 17, 0)); c.job("p/a", "at=20:00\n" + RUN); c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 17, 7)); ok(c.timer, "armed");
        c.files.clear(); c.go(at(22, 17, 8)); ok(!c.timer && c.timerOffs == 1, "taken back");
        c = new Car(at(22, 17, 0)); c.ign(false); c.go(at(22, 17, 3)); ok(c.timerOffs == 0 && c.timerSets == 0, "no jobs: the timer isn't touched");
        c = new Car(at(22, 17, 0)); c.job("p/a", "every=30\nwake=no\n" + RUN); c.go(at(22, 18, 1)); ok(c.ran.size() == 1 || c.ran.size() == 2, "wake=no runs while up: " + c.ran);
        c.ign(false); c.go(at(23, 8, 0)); ok(c.boots == 1 && c.timerSets == 0, "and never wakes");
        // restarted in the middle of a job: not twice, and the hold is given back
        c = new Car(at(22, 17, 0)); c.jobMinutes = 5; c.job("p/a", "at=17:10\n" + RUN); c.go(at(22, 17, 5)); c.ign(false); c.go(at(22, 17, 11)); ok(c.held, "held while it runs");
        Properties p = new Properties(); p.putAll(c.saved); c.run.clear(); c.s = new Shift(c, p, TZ); c.s.begin(); ok(!c.held, "given back"); c.go(at(22, 17, 30)); ok(count(c.ran, "p/a@") == 1, "not twice");
        // 15 h at most: a job in 40 h, in hops
        c = new Car(at(22, 5, 0)); c.job("p/o", "once=" + at(23, 21, 0) / 1000 + "\n" + RUN); c.go(at(22, 5, 5)); c.ign(false); c.go(at(24, 0, 0));
        ok(c.ran.size() == 1 && c.boots == 4, "chained: " + c.ran + " " + c.boots);
        // clocks go forward and back
        long n = Job.parse("p", null, "j", "at=02:30\n" + RUN).next(1772953200000L /* 2026-03-08 02:00 EST-ish */, 0, TZ); ok(n > 1772953200000L, "a time the clock skips still comes");

        Random r = new Random(7);   // months of random days: never more than the limits, no job twice in its minute
        for (int seed = 0; seed < 60; seed++) {
            c = new Car(at(1, 8, 0)); c.lag = r.nextInt(400); c.jobMinutes = r.nextInt(25);
            for (int i = 0; i < 3; i++) c.job("p/" + i, (r.nextBoolean() ? "at=" + r.nextInt(24) + ":" + (10 + r.nextInt(50)) + "\n" : "every=" + (60 + r.nextInt(900)) + "\n") + RUN);
            Map<String, Integer> perDay = new HashMap<String, Integer>();
            for (int k = 0; k < 40; k++) {
                c.go(c.t + 60000L * (5 + r.nextInt(900)) / 10000 * 10000); c.ign(!c.ign);
            }
            for (String l : c.log) if (l.contains("reason 18")) { String d = l.split(" ")[0]; perDay.put(d, perDay.containsKey(d) ? perDay.get(d) + 1 : 1); }
            for (int v : perDay.values()) ok(v <= 7, "wakes a day: " + v);   // 7: one more hop when tomorrow is over 15 h away
            ok(new HashSet<String>(c.ran).size() >= c.ran.size() - count(c.ran, "stop"), "no job twice at once");
        }
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
