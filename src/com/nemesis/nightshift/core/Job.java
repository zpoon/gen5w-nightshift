package com.nemesis.nightshift.core;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;

/**
 * One job: when it runs and what it does. A text file of key=value lines (docs/JOBS.md); a line
 * that isn't understood makes the whole job invalid, with the reason, rather than half right.
 */
public final class Job {
    public static final int MIN_EVERY = 15, MIN_EVERY_WAKE = 60, MAX_RUN = 40;   // minutes

    public String id = "";                       // package/name
    public String pkg = "";                      // the NEMESIS package it belongs to
    public String app;                           // the Android package, for a job an app wrote; null: a package's own
    public int[] at = {};                        // minutes of the day
    public boolean[] days = { true, true, true, true, true, true, true };   // Mon..Sun
    public int every;                            // minutes; 0: none
    public long once;                            // ms; 0: none
    public boolean wake = true;                  // may wake the head unit; false: only when it's up anyway
    public boolean low12v;                       // true: also with a low 12 V battery
    public boolean unused;                       // true: also once the car has stood for idle_days
    public int max = 5;                          // minutes it may take
    public int late = 60;                        // minutes: missed by more than this, it's skipped
    public String run, broadcast;
    public String text = "";                     // the file as read: a change starts it afresh
    public String error;                         // why it's invalid; null: it's fine

    public static Job parse(String pkg, String app, String name, String text) {
        Job j = new Job();
        j.pkg = pkg; j.app = app; j.id = pkg + "/" + name; j.text = text;
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) { j.error = "bad name"; return j; }
        Map<String, String> k = new HashMap<String, String>();
        for (String l : text.split("\n")) {
            l = l.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            int i = l.indexOf('=');
            if (i < 1) { j.error = "not key=value: " + l; return j; }
            if (k.put(l.substring(0, i).trim(), l.substring(i + 1).trim()) != null) { j.error = l.substring(0, i).trim() + " is there twice"; return j; }
        }
        try {
            j.read(k);
        } catch (IllegalArgumentException e) {
            j.error = e instanceof NumberFormatException ? "not a number: " + e.getMessage() : e.getMessage();
        }
        return j;
    }

    private void read(Map<String, String> k) {
        for (Map.Entry<String, String> e : k.entrySet()) {
            String n = e.getKey(), v = e.getValue();
            if (n.equals("package")) { if (!v.equals(pkg)) throw new IllegalArgumentException("package doesn't match"); }
            else if (n.equals("at")) at = times(v);
            else if (n.equals("days")) days = days(v);
            else if (n.equals("every")) every = number(v, MIN_EVERY, 7 * 1440, n);
            else if (n.equals("once")) once = Long.parseLong(v) * 1000L;
            else if (n.equals("wake")) wake = yes(v, n);
            else if (n.equals("low12v")) low12v = yes(v, n);
            else if (n.equals("unused")) unused = yes(v, n);
            else if (n.equals("max")) max = number(v, 1, MAX_RUN, n);
            else if (n.equals("late")) late = number(v, 1, 1440, n);
            else if (n.equals("run")) run = v;
            else if (n.equals("broadcast")) broadcast = v;
            else throw new IllegalArgumentException("unknown key: " + n);
        }
        if ((at.length > 0 ? 1 : 0) + (every > 0 ? 1 : 0) + (once > 0 ? 1 : 0) != 1) throw new IllegalArgumentException("needs one of at, every, once");
        if (every > 0 && wake && every < MIN_EVERY_WAKE) throw new IllegalArgumentException("every is at least " + MIN_EVERY_WAKE + " for a job that wakes the car");
        if (k.containsKey("days") && at.length == 0) throw new IllegalArgumentException("days goes with at");
        if ((run == null) == (broadcast == null)) throw new IllegalArgumentException("needs one of run, broadcast");
        if (app != null && run != null) throw new IllegalArgumentException("an app's job can't run a script");
        if (run != null) {   // root runs it: only the package's own files
            String home = "/data/nemesis/apps/" + pkg + "/";
            if (!run.startsWith(home) || run.contains("..") || !run.matches("[A-Za-z0-9/._-]+")) throw new IllegalArgumentException("run must be a script in " + home);
        }
        if (broadcast != null) {
            if (!broadcast.matches("[A-Za-z][A-Za-z0-9_.]*/[A-Za-z0-9_.$]+")) throw new IllegalArgumentException("broadcast must be package/receiver");
            if (app != null && !broadcast.startsWith(app + "/")) throw new IllegalArgumentException("an app's job can only call that app");
        }
    }

    /** the first time after t; 0: never again. last: when it last ran or was skipped (every, once) */
    public long next(long t, long last, TimeZone tz) {
        if (error != null) return 0;
        if (once > 0) return last < once && once > t ? once : 0;
        if (every > 0) { long n = last + every * 60000L; return n > t ? n : t + 1; }
        long best = 0;
        for (int d = 0; d <= 8 && best == 0; d++) {
            for (int m : at) {
                Calendar c = Calendar.getInstance(tz);
                c.setTimeInMillis(t);
                c.add(Calendar.DAY_OF_MONTH, d);
                c.set(Calendar.HOUR_OF_DAY, m / 60); c.set(Calendar.MINUTE, m % 60);
                c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
                long n = c.getTimeInMillis();
                if (n > t && days[(c.get(Calendar.DAY_OF_WEEK) + 5) % 7] && (best == 0 || n < best)) best = n;
            }
        }
        return best;
    }

    /** the time it should have run by now and hasn't, the latest one; 0: nothing due */
    public long due(long now, long last, TimeZone tz) {
        long n = next(last, last, tz), d = 0;
        for (int i = 0; n > 0 && n <= now && i < 5000; i++) {
            d = n;
            if (at.length == 0) break;
            n = next(n, last, tz);
        }
        return d;
    }

    /** too late to still run: an "every" job never is, it just runs when the car is next up */
    public boolean missed(long due, long now) { return every == 0 && now - due > late * 60000L; }

    private static int number(String v, int lo, int hi, String n) {
        int i = Integer.parseInt(v);
        if (i < lo || i > hi) throw new IllegalArgumentException(n + " must be " + lo + " to " + hi);
        return i;
    }

    private static boolean yes(String v, String n) {
        if (v.equals("yes")) return true;
        if (v.equals("no")) return false;
        throw new IllegalArgumentException(n + " must be yes or no");
    }

    private static int[] times(String v) {
        String[] p = v.split(",");
        if (p.length > 24) throw new IllegalArgumentException("too many times");
        int[] r = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            String s = p[i].trim();
            if (!s.matches("([01]?[0-9]|2[0-3]):[0-5][0-9]")) throw new IllegalArgumentException("not a time: " + s);
            int c = s.indexOf(':');
            r[i] = Integer.parseInt(s.substring(0, c)) * 60 + Integer.parseInt(s.substring(c + 1));
        }
        return r;
    }

    private static boolean[] days(String v) {
        if (!v.matches("[1-7]{1,7}")) throw new IllegalArgumentException("days must be digits, 1 (Monday) to 7 (Sunday)");
        boolean[] d = new boolean[7];
        for (char c : v.toCharArray()) d[c - '1'] = true;
        return d;
    }
}
