# Using Nightshift from your package

Nightshift is a root service. Your package says what to run and when; Nightshift wakes the head unit, runs it, and lets the unit switch off again. With several packages installed there is still only one wake timer (the head unit has one), and Nightshift shares it out.

## 1. Depend on it

```ini
depends=nightshift@>=0.1.1
```

NEMESIS then installs yours only with Nightshift there, and won't remove Nightshift while yours needs it.

## 2. Ship a job

Put a file in your package: `nightshift/morning.job`. That's all: it's picked up within seconds of the install and is gone when your package is.

```ini
# weekdays at 7:00 and 18:30
at=07:00,18:30
days=12345
run=/data/nemesis/apps/your.package/scripts/morning.sh
max=3
```

| Key | |
|---|---|
| `at` | times of day, `HH:MM`, separated by commas |
| `days` | with `at`: digits, 1 Monday to 7 Sunday (every day without it) |
| `every` | minutes between runs: 60 or more, or 15 or more with `wake=no` |
| `once` | one time, in seconds since 1970 |
| `run` | a script inside your own package, run as root |
| `broadcast` | `app.package/.Receiver`: calls an app instead |
| `max` | minutes it may take, 1 to 40 (default 5); then it's stopped |
| `late` | with `at` or `once`: skip it if it's later than this many minutes (default 60) |
| `wake` | `no`: only when the head unit is up anyway |
| `low12v` | `yes`: also run with a low 12 V battery. Only for something the owner would want even then |
| `unused` | `yes`: also run once the car hasn't been on for `idle_days`. Only if your package pauses by itself |

One of `at`, `every`, `once`, and one of `run`, `broadcast`. A job with a mistake isn't used; `nightshift status` says why. At most 8 jobs per package.

The script gets `NIGHTSHIFT_JOB` (the job's name). Its output is in `/data/nemesis/logs/nightshift/jobs/`.

## Jobs that change

From a root script:

```sh
sh /data/nemesis/apps/nightshift/bin/nightshift add your.package morning /path/to/morning.job
sh /data/nemesis/apps/nightshift/bin/nightshift remove your.package morning
```

From your app: name the app in your package, in a one-line file `nightshift/app` (e.g. `com.example.app`). Nightshift then also reads `files/nightshift/*.job` in that app's data folder. An app isn't root, so these jobs can only call that same app:

```ini
at=06:40
broadcast=com.example.app/.NightReceiver
```

Write the file under another name first and rename it to `.job`. For the next run, change `once` to the new time when the job is done, not before: a job whose file is gone is stopped.

An HMG-API mod's app works the same way, with `nightshift/app` in the mod. HMG-API can't check for Nightshift, so the app should: `/data/nemesis/apps/nightshift/NEMESIS.data` is there when it's installed.

`/data/nemesis/state/nightshift/status` and `nightshift.log` are readable for apps.

## Being called

The receiver gets the action `com.nemesis.nightshift.JOB` with the string extra `job`. It needn't be exported (the call comes from root). When the work is done, create an empty `files/nightshift/<job>.done` in your app's data folder; until then (or until `max`) Nightshift keeps the head unit on. Always write it, or every run costs `max` minutes of battery.

## What to expect after a wake

- The head unit starts cold: nothing from before is running.
- Nightshift starts about 3 minutes early and runs the job at its time. Later than that is possible.
- The clock is right by then, but Wi-Fi, the mobile connection and GPS may not be. Check, and wait a little.
- The rest of the car is still asleep. Readings can be missing or old. Don't send the car commands from a job without testing exactly that.
- A run can be skipped: the 12 V battery is low, the day's wakes are used up, or the car has stood too long. Nothing is caught up later than `late`.

## Don't

- set the wake timer (`setDownloadReservationWithMinute`) yourself: there is only one, and the last to set it wins;
- keep the unit on in some other way than `max`.
