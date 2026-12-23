package com.nemesis.nightshift;

import com.nemesis.nightshift.core.Job;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where jobs come from, all plain *.job files (docs/JOBS.md):
 * - /data/nemesis/apps/PACKAGE/nightshift/: shipped inside a NEMESIS package, gone with it
 * - /data/nemesis/state/nightshift/jobs/PACKAGE/: written by a package's scripts, as root
 * - /data/data/APP/files/nightshift/: written by the app a package names in nightshift/app. An
 *   app isn't root, so its jobs can only call that same app back.
 */
final class Jobs {
    static final int MAX_EACH = 8, MAX_BYTES = 4096;
    final File apps, state, data;

    Jobs(File apps, File state, File data) { this.apps = apps; this.state = state; this.data = data; }

    List<Job> read() {
        List<Job> r = new ArrayList<Job>();
        String[] pkgs = apps.list();
        if (pkgs == null) return r;
        Arrays.sort(pkgs);
        for (String pkg : pkgs) {
            if (!pkg.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}") || !new File(apps, pkg).isDirectory()) continue;
            List<Job> mine = new ArrayList<Job>();
            from(new File(apps, pkg + "/nightshift"), pkg, null, "", mine);
            from(new File(state, "jobs/" + pkg), pkg, null, "", mine);
            String app = app(pkg);
            if (app != null) from(new File(data, app + "/files/nightshift"), pkg, app, "app.", mine);
            r.addAll(mine);
        }
        return r;
    }

    private String app(String pkg) {
        String a = text(new File(apps, pkg + "/nightshift/app"));
        a = a == null ? "" : a.trim();
        return a.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+") ? a : null;
    }

    private static void from(File dir, String pkg, String app, String prefix, List<Job> to) {
        String[] names = dir.list();
        if (names == null) return;
        Arrays.sort(names);
        int n = 0;
        for (String f : names) {
            if (!f.endsWith(".job")) continue;
            String name = prefix + f.substring(0, f.length() - 4);
            String t = text(new File(dir, f));
            if (t == null) continue;
            Job j = Job.parse(pkg, app, name, t);
            boolean twice = false;
            for (Job o : to) twice |= o.id.equals(j.id);
            if (twice) continue;   // the package's own copy counts
            if (++n > MAX_EACH) j.error = "more than " + MAX_EACH + " jobs";
            to.add(j);
        }
    }

    /** a small plain file's text; null for anything else. A link isn't followed: this reads as root. */
    static String text(File f) {
        try {
            File d = f.getParentFile().getCanonicalFile();
            if (!new File(d, f.getName()).getCanonicalFile().equals(new File(d, f.getName())) || !f.isFile() || f.length() > MAX_BYTES) return null;
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] b = new byte[MAX_BYTES];
                int n = 0, k;
                while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
                return new String(b, 0, n, "UTF-8").replace("\r", "");
            } finally { in.close(); }
        } catch (IOException e) {
            return null;
        }
    }
}
