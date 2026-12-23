# Nightshift

A shared scheduler for Gen5W head units (Hyundai, Kia, Genesis), as a [NEMESIS](https://github.com/xwtk/hmg_nemesis) package. It wakes the head unit at set times while the car is parked, runs other packages' jobs, and lets it switch off again.

It does nothing by itself: install it because another package needs it, or write a job of your own.

> **Early.** The wake timer has worked on one car (Ioniq 5, US, 260903). Nightshift itself has been tested only off-car.

## For package makers

Add `depends=nightshift@>=0.1.1` and one small file:

```ini
at=07:00
days=12345
run=/data/nemesis/apps/your.package/scripts/morning.sh
```

Everything else is in [docs/JOBS.md](docs/JOBS.md); a complete example is in [examples/hello](examples/hello).

## Looking after the 12 V battery

Every wake is a full start of the head unit. The limits are in `/data/nemesis/state/nightshift/config`:

| | Default |
|---|---|
| `wakes_per_day` | 6 (one more now and then, when tomorrow's first job is over 15 hours away) |
| `gap` | 30 minutes between wakes |
| `min_12v` | no wakes under 60 % until the car has been on |
| `idle_days` | no wakes once the car hasn't been on for 7 days, except for jobs that pause by themselves |

A job gets 40 minutes at most, and Nightshift keeps the head unit on for 45 minutes at most per start. Some cars don't report the 12 V level; there the other limits still hold.

## Looking at it

```sh
sh /data/nemesis/apps/nightshift/bin/nightshift status   # next wake, and every job
sh /data/nemesis/apps/nightshift/bin/nightshift log
sh /data/nemesis/apps/nightshift/bin/nightshift check    # what this head unit answers
```

## Good to know

- The car's own update app uses the same wake timer. If it plans an update for the night, one of the two may not come.
- It wakes the head unit only, not the rest of the car.
- After about two weeks parked, the car cuts the head unit's power completely and nothing wakes it.

## Build

`tools/build.sh` (Android platform 19, build-tools 34, JDK 17). Tests: `tests/run.sh`, `tests/test_cli.sh`.

AGPL-3.0.
