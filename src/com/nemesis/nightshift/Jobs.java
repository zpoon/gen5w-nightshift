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
 * An HMG-API mod can name its app the same way: /data/hmgapi/mods/MOD/nightshift/app.
 */
final class Jobs {
    static final int MAX_EACH = 8, MAX_BYTES = 4096;
    final File apps, mods, state, data;

    Jobs(File apps, File mods, File state, File data) { this.apps = apps; this.mods = mods; this.state = state; this.data = data; }

    List<Job> read() {
        List<Job> r = new ArrayList<Job>();
        String[] pkgs = apps.list();
        if (pkgs == null) pkgs = new String[0];
        Arrays.sort(pkgs);
        for (String pkg : pkgs) {
            if (!pkg.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}") || !new File(apps, pkg).isDirectory()) continue;
            List<Job> mine = new ArrayList<Job>();
            from(new File(apps, pkg + "/nightshift"), pkg, null, "", mine);
            from(new File(state, "jobs/" + pkg), pkg, null, "", mine);
            String app = app(new File(apps, pkg));
            if (app != null) from(new File(data, app + "/files/nightshift"), pkg, app, "app.", mine);
            r.addAll(mine);
        }
        String[] m = mods.list();
        if (m == null) return r;
        Arrays.sort(m);
        for (String mod : m) {   // only its app's own jobs: HMG-API's mods don't run scripts through us
            File d = new File(mods, mod);
            if (!mod.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}") || new File(d, ".disabled").exists() || Arrays.asList(pkgs).contains(mod)) continue;
            String app = app(d);
            if (app != null) from(new File(data, app + "/files/nightshift"), mod, app, "app.", r);
        }
        return r;
    }

    private static String app(File pkg) {
        String a = text(new File(pkg, "nightshift/app"));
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
