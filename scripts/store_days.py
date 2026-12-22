#!/usr/bin/env python3
"""Adds up a store's daily report since the app is there, for play-stats.yml and appgallery-stats.yml.

    store_days.py play       REPORTS_DIR SAVED_DIR OUT_DIR   (play.json, play-daily.csv)
    store_days.py appgallery REPORTS_DIR SAVED_DIR OUT_DIR   (appgallery.json, appgallery-daily.csv)
    store_days.py play-log   REPORTS_DIR                     (a summary to print, writes nothing)

REPORTS_DIR holds the CSV files just downloaded, one per month; SAVED_DIR the files published last time
(the badges branch). Every day read before is kept in <store>-daily.csv and a day read again replaces it,
so a month that cannot be read keeps its last good figures. If a month was never saved and the total
would go down, nothing is written: the published figure stays. scripts/downloads.py reads the totals.
"""
import collections
import csv
import datetime
import io
import json
import sys
from pathlib import Path

START = (2026, 11)  # the first month on Google Play and AppGallery
PLAY_SUMS = ["Daily Device Installs", "Daily Device Uninstalls", "Daily User Installs", "Daily User Uninstalls",
             "Install events", "Update events", "Uninstall events"]
KIND = "appDownloadExport"


def read(path):
    """The rows of a CSV file (Google writes UTF-16, Huawei UTF-8), keyed by column; [] if it is not one."""
    try:
        raw = path.read_bytes()
        text = raw.decode("utf-16") if raw[:2] in (b"\xff\xfe", b"\xfe\xff") else raw.decode("utf-8-sig")
        rows = list(csv.DictReader(io.StringIO(text, newline="")))
    except (OSError, UnicodeError, csv.Error) as e:
        print(f"::warning::{path.name} can't be read: {type(e).__name__}")
        return []
    return [{k.strip(): (v or "").strip() for k, v in r.items() if k} for r in rows]


def number(value):
    """A figure of a report, or None ("", "-", "0.00%", a name)."""
    try:
        return float((value or "").replace(",", ""))
    except ValueError:
        return None


def total(rows, column):
    return sum(number(r.get(column)) or 0 for r in rows)


def month(row):
    return row["Date"].replace("-", "")[:6]


def months(today):
    y, m = START
    while (y, m) <= (today.year, today.month):
        yield f"{y}{m:02d}"
        y, m = (y, m + 1) if m < 12 else (y + 1, 1)


def play_json(rows, now):
    last = rows[-1]
    return {
        "checked": now,
        "first_day": rows[0]["Date"],
        "last_day": last["Date"],
        "days": len(rows),
        "totals": {k: int(total(rows, k)) for k in PLAY_SUMS},
        "active_devices": int(number(last.get("Active Device Installs")) or 0),
        "total_user_installs": int(number(last.get("Total User Installs")) or 0),
        "last": last,
    }


def appgallery_json(rows, now):
    columns = list(rows[-1])
    totals = {c: total(rows, c) for c in columns
              if c != "Date" and all(r.get(c, "") in ("", "-") or number(r[c]) is not None for r in rows)}
    return {"checked": now, "reports": {KIND: {
        "columns": columns, "days": len(rows), "totals": totals, "last_day": rows[-1]}}}


# What each store publishes: how it is written, and the figure downloads.py takes from it.
STORES = {
    "play": (play_json, lambda d: d["totals"]["Daily User Installs"]),
    "appgallery": (appgallery_json, lambda d: d["reports"][KIND]["totals"]["Total downloads"]),
}


def publish(store, reports, saved, out, today):
    build, figure = STORES[store]
    fresh = [r for f in sorted(reports.glob("*.csv")) for r in read(f) if r.get("Date")]
    if not fresh:
        print(f"::warning::No {store} report could be read: the published figures stay.")
        return
    daily = f"{store}-daily.csv"
    kept = [r for r in read(saved / daily) if r.get("Date")] if (saved / daily).exists() else []
    days = {r["Date"]: r for r in kept}
    days.update({r["Date"]: r for r in fresh})
    rows = [days[d] for d in sorted(days)]
    data = build(rows, datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"))

    have, read_now = {month(r) for r in rows}, {month(r) for r in fresh}
    for m in months(today):
        if m not in read_now:
            print(f"::notice::{store} {m}: not read now, " + ("the days saved before are kept." if m in have else "and never saved."))
    before = figure(json.loads((saved / f"{store}.json").read_text())) if (saved / f"{store}.json").exists() else 0
    if figure(data) < before and any(m not in have for m in months(today)):
        print(f"::warning::{store}: {figure(data):g} is under the {before:g} published, with a month missing: nothing written.")
        return
    out.mkdir(parents=True, exist_ok=True)
    (out / f"{store}.json").write_text(json.dumps(data, indent=1))
    with open(out / daily, "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, list(dict.fromkeys(c for r in rows for c in r)), restval="", lineterminator="\n")
        w.writeheader()
        w.writerows(rows)
    print(json.dumps(data, indent=1)[:3000])


def play_log(reports):
    """Installs by country and app version, and visits by traffic source: in the run's log, never published.
    Names with fewer than 10 are counted together, and search terms and campaigns are not read."""
    for kind, column, what in (("country", "Country", "Daily User Installs"),
                               ("app_version", "App Version Code", "Daily User Installs"),
                               ("traffic_source", "Traffic source", "Store listing acquisitions")):
        rows = [r for f in sorted(reports.glob(f"*_{kind}.csv")) for r in read(f)]
        if not rows or column not in rows[0] or what not in rows[0]:
            print(f"::notice::No {kind} report from Google Play" + (" with the columns expected." if rows else "."))
            continue
        by = collections.Counter()
        for r in rows:
            by[r[column] or "?"] += int(number(r[what]) or 0)
        top = [(k, n) for k, n in by.most_common(8) if n >= 10]
        rest = sum(by.values()) - sum(n for _, n in top)
        print(f"{what} by {column.lower()}: " + ", ".join([f"{k} {n}" for k, n in top] + [f"others {rest}"]))


if __name__ == "__main__":
    if sys.argv[1] == "play-log":
        play_log(Path(sys.argv[2]))
    else:
        publish(sys.argv[1], *map(Path, sys.argv[2:5]), datetime.datetime.now(datetime.timezone.utc).date())
