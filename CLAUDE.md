# Nightshift: notes for Claude

Shared scheduler for Gen5W head units (Android 4.4), NEMESIS package id `nightshift`. Maintainer: zpoon (Nick). Working name.

## Rules
- It calls the power controller for two things only: the wake timer (`setDownloadReservationWithMinute`) and keeping the unit on (`requestPwrKeepStart/Stop(3)`). No vehicle commands. Anything new needs its own review and the owner's OK.
- An app's jobs never run anything as root: broadcasts to that same app only. `run=` only inside the package's own folder. Job files are read as root: no links followed, 4 KB at most.
- The timer is shared with the car's update app: switch it off only when `armed` says it's ours.
- Never read or log VIN, serials, location or raw CAN frames.
- Commits authored as Nick (`Nick <n.torkos@gmail.com>`), Claude only as co-author, no links to sessions. Builds for cars come from GitHub Actions.

## Layout
- `src/.../core/Job` (format, next/due), `core/Shift` (all decisions, behind `World`; `tests/java/ShiftTest` plays weeks of a parked car: add a case for every change).
- `Main` (files, processes, log, status), `Jobs` (where jobs come from), `Car` (services by name through the framework's own classes, so no transaction numbers).
- `package/`: `svc/nightshift.sh` runs the jar with `app_process`; no APK. Unit shell: no `tail`, `printf`; `mv` takes no options; `cmp` has no `-s`.

## Facts
- MICOM cuts the unit's power 3-5 min after the car is off; every wake is a cold boot, clock 2015 for ~11-24 s. Start reason 18 = the timer (seen on a US Ioniq 5 260903). 15 h at most, so longer waits hop. It came ~4 min late: probably counts from the power cut, so it's set again every minute.
- NEMESIS stops our service around preuninstall; `release` gives back the timer and the hold.

## Not known yet
- Whether power hold mode 3 really keeps the unit on past its usual few minutes; how exact a wake is over a night; whether `com.hkmc.ext.hcan.jar` loads in our process for the 12 V level (`nightshift check` shows it).
