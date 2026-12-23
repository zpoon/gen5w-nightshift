package com.nemesis.nightshift;
import com.nemesis.nightshift.core.Job;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Where jobs may come from, on a made-up unit. */
public class JobsTest {
    static void put(Path p, String t) throws IOException { Files.createDirectories(p.getParent()); Files.write(p, t.getBytes()); }
    static void ok(boolean b, String w) { if (!b) throw new AssertionError(w); }
    public static void main(String[] a) throws Exception {
        Path r = Files.createTempDirectory("ns"), apps = r.resolve("apps"), st = r.resolve("state"), data = r.resolve("data");
        String run = "at=07:00\nrun=/data/nemesis/apps/one/x.sh\n", call = "at=07:00\nbroadcast=com.my.app/.R\n";
        put(apps.resolve("one/nightshift/a.job"), run);
        put(st.resolve("jobs/one/b.job"), run); put(st.resolve("jobs/one/a.job"), "junk");      // the package's own a counts
        put(st.resolve("jobs/gone/c.job"), run.replace("one", "gone"));                          // package not installed
        put(apps.resolve("two/nightshift/app"), "com.my.app\n");
        put(data.resolve("com.my.app/files/nightshift/x.job"), call); put(data.resolve("com.my.app/files/nightshift/evil.job"), run.replace("one", "two"));
        put(data.resolve("com.other/files/nightshift/y.job"), call);                             // nobody named it
        put(r.resolve("secret"), "password"); Files.createSymbolicLink(data.resolve("com.my.app/files/nightshift/link.job"), r.resolve("secret"));
        put(data.resolve("com.my.app/files/nightshift/big.job"), new String(new char[5000]).replace('\0', '#'));
        put(r.resolve("mods/m1/nightshift/app"), "com.mod.app"); put(data.resolve("com.mod.app/files/nightshift/z.job"), call.replace("my", "mod"));
        put(r.resolve("mods/m2/nightshift/app"), "com.off.app"); put(r.resolve("mods/m2/.disabled"), ""); put(data.resolve("com.off.app/files/nightshift/z.job"), call.replace("my", "off"));
        List<String> got = new ArrayList<String>();
        for (Job j : new Jobs(apps.toFile(), r.resolve("mods").toFile(), st.toFile(), data.toFile()).read()) got.add(j.id + (j.error == null ? "" : "!"));
        ok(got.equals(Arrays.asList("one/a", "one/b", "two/app.evil!", "two/app.x", "m1/app.z")), "got " + got);
        System.out.println("jobs ok");
    }
}
