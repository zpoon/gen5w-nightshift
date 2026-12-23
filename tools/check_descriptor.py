"""What NEMESIS refuses at install, checked before it gets there."""
import os, re, sys
d = sys.argv[1]
kv, paths = {}, []
for l in open(d + "/NEMESIS.data", encoding="utf-8"):
    m = re.match(r"([a-z][a-z-]*)=(.*)", l.strip())
    if not m: continue
    kv.setdefault(*m.groups())
    if m[1] in ("path", "preinstall", "postinstall", "preuninstall"): paths.append(m[2])
errs = [f"{k} isn't dotted numbers" for k in ("version", "package-version") if not re.fullmatch(r"\d+(\.\d+)*", kv.get(k, ""))]
errs += [f"{k} over {n} characters" for k, n in (("short-desc", 64), ("detailed-desc", 256)) if len(kv.get(k, "")) > n]
errs += ["missing " + p for p in paths if not os.path.isfile(d + "/" + p)]
if errs: sys.exit(d + ": " + "; ".join(errs))
