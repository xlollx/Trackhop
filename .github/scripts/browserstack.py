#!/usr/bin/env python3
"""Runs our UI tests on real phones, on BrowserStack App Automate (.github/workflows/browserstack.yml).

  browserstack.py check                                     the two secrets are there and accepted
  browserstack.py iphone <app.ipa> <runner.zip> <Class or Class/test,…>
  browserstack.py android <app.apk> <tests.apk> <Class,Class>
  browserstack.py clean                                     stops what still runs, deletes what was uploaded

Only curl and the documented REST API (browserstack.com/docs/app-automate/api-reference). The log of a run is public: only
phones, test names and results are printed, never an answer of the API as it is, nor an id or a link of a session. The
username and the access key come from the environment and reach curl through its standard input, not its arguments.
With OUT, a folder: each phone's video, the tests' log and the phone's own, without links and ids. They show our app on made-up services.
DEVICES ("iPhone 17-26, iPhone 13-15") replaces the choice of phones; "last" starts nothing and reads the newest run again.
"""
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import zipfile

API = os.environ.get("BROWSERSTACK_API", "https://api-cloud.browserstack.com/app-automate")
NOTES = os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "browserstack.json")
EVERY = float(os.environ.get("BROWSERSTACK_EVERY", "30"))
LONGEST = float(os.environ.get("BROWSERSTACK_LONGEST", 80 * 60))
# A video is ready a little after the run has ended: asked for again, every 15 seconds.
WAITS = os.environ.get("BROWSERSTACK_WAITS", "8")
FLOWS = "com.xlollx.songport.flows."


def stop(message):
    print(f"::error::{message}")
    sys.exit(1)


def plain(text):
    """An error of the API, without what could be an id or a link."""
    return re.sub(r"\w+://\S+|[0-9a-fA-F]{20,}", "…", str(text))[:300]


def login():
    """What curl reads from its standard input."""
    user, key = os.environ.get("BROWSERSTACK_USERNAME", "").strip(), os.environ.get("BROWSERSTACK_ACCESS_KEY", "").strip()
    if not user or not key:
        stop("The secrets BROWSERSTACK_USERNAME and BROWSERSTACK_ACCESS_KEY are not both set in this repository "
             "(Settings, Secrets and variables, Actions). Nothing was sent.")
    quoted = f"{user}:{key}".replace("\\", "\\\\").replace('"', '\\"')
    return f'user = "{quoted}"\n'


def fetch(url, file):
    """A video or a log of a session, only from BrowserStack's own API: the login goes with the request."""
    if not url or not url.startswith((API + "/", "https://api.browserstack.com/", "https://api-cloud.browserstack.com/")):
        return False
    done = subprocess.run(["curl", "--silent", "--location", "--fail", "--config", "-", "--max-time", "300", "--retry", WAITS, "--retry-delay", "15", "--retry-all-errors", "--output", file, url.split("#")[0]],
                          input=login(), capture_output=True, text=True)
    return done.returncode == 0 and os.path.exists(file) and os.path.getsize(file) > 0


def call(method, path, body=None, form=(), needed=True):
    """The API's answer, or None when it refuses and the call was not [needed]."""
    config = login()
    command = ["curl", "--silent", "--config", "-", "--request", method, "--max-time", "900", "--write-out", "\n%{http_code}"]
    # Nothing that starts something is sent twice.
    if method != "POST":
        command += ["--retry", "4", "--retry-all-errors"]
    if body is not None:
        command += ["--header", "Content-Type: application/json", "--data", json.dumps(body)]
    for field in form:
        command += ["--form", field]
    done = subprocess.run(command + [f"{API}/{path}"], input=config, capture_output=True, text=True)
    text, _, code = done.stdout.rpartition("\n")
    try:
        answer = json.loads(text)
    except ValueError:
        answer = {}
    if code.startswith("2"):
        return answer
    said = (answer.get("error") or answer.get("message") or "") if isinstance(answer, dict) else ""
    message = f"BrowserStack refused {method} {plain(path)}: HTTP {code or '?'} {plain(said)}"
    if code == "401":
        stop("BrowserStack does not accept the username and access key in the secrets (HTTP 401).")
    if needed:
        stop(message)
    print(message)
    return None


def notes():
    try:
        with open(NOTES) as f:
            return json.load(f)
    except (OSError, ValueError):
        return {"uploads": [], "build": None}


def note(**more):
    """Written at once, so that `clean` finds it whatever happens next."""
    now = {**notes(), **more}
    with open(NOTES, "w") as f:
        json.dump(now, f)


def upload(path, file, answer_key, delete):
    answer = call("POST", path, form=[f"file=@{file}"])
    url = answer.get(answer_key)
    if not url:
        stop(f"No {answer_key} in the answer to the upload.")
    note(uploads=notes()["uploads"] + [f"{delete}/{url.split('://')[-1]}"])
    print(f"Uploaded {os.path.basename(file)}, {os.path.getsize(file) / 1e6:.1f} MB")
    return url


def version(phone):
    return [int(n) for n in re.findall(r"\d+", str(phone["os_version"]))] or [0]


def model(phone):
    """The number in the name: "iPhone 17 Pro" 17, "Samsung Galaxy S26" 26, "iPhone SE 2022" 0."""
    found = re.search(r"\b[A-Z]?(\d{1,2})\b", phone["device"])
    return int(found.group(1)) if found else 0


def choose(kind, phones):
    """The phones of a run, from the list BrowserStack gives that day."""
    picked = []

    def add(why, wanted, best):
        found = sorted((p for p in phones if wanted(p) and p not in picked), key=best)
        if found:
            picked.append(found[-1])
            print(f"{why}: {found[-1]['device']}, {found[-1]['os_version']}")
        else:
            print(f"{why}: none today")

    if kind == "iphone":
        phones = [p for p in phones if p["os"].lower() == "ios" and p["device"].startswith("iPhone") and version(p)[0] >= 15]
        small = re.compile(r"\b(SE|7|8|mini)\b(?! Plus)")
        add("The oldest iOS we support, on a small iPhone if there is one", lambda p: True,
            lambda p: ([-n for n in version(p)[:1]], bool(small.search(p["device"])), -model(p)))
        add("The newest iOS, on the newest iPhone", lambda p: True, lambda p: (version(p), model(p), -len(p["device"])))
    else:
        tablet = re.compile(r"\bTab\b|\bPad\b|Tablet|Fold|Flip")
        phones = [p for p in phones if p["os"].lower() == "android" and not tablet.search(p["device"]) and version(p)[0] >= 8]
        # The app runs on Android 8 and later; BrowserStack's list begins where it begins (10 on 24/12/2026).
        add("The oldest Android on offer", lambda p: True, lambda p: ([-n for n in version(p)], model(p)))
        add("The newest Android", lambda p: "Pixel" in p["device"], lambda p: (version(p), model(p), -len(p["device"])))
        add("Samsung", lambda p: "Samsung" in p["device"], lambda p: (model(p), version(p), -len(p["device"])))
        add("Another make, Xiaomi if there is one", lambda p: not re.search("Samsung|Pixel", p["device"]),
            lambda p: (bool(re.search("Xiaomi|Redmi|POCO", p["device"])), version(p), model(p)))
    print("On offer: " + ", ".join(sorted(f"{p['device']} ({p['os_version']})" for p in phones)))
    if not picked:
        stop("BrowserStack lists no phone that fits.")
    return [f"{p['device']}-{p['os_version']}" for p in picked]


def run(kind, app, tests, extra):
    api = "xcuitest/v2" if kind == "iphone" else "espresso/v2"
    # Named one by one: asked for a whole class, BrowserStack once left a test out, and nothing said so (run 51821219779).
    wanted = [n.strip() for n in extra.split(",") if n.strip()] if kind == "iphone" else []
    asked = [d.strip() for d in os.environ.get("DEVICES", "").split(",") if d.strip()]
    if asked == ["last"]:
        # Nothing is started: the results of the newest run again.
        newest = next(iter(call("GET", f"{api}/builds?limit=1&project=Trackhop")), None) or stop("BrowserStack has no run of ours.")
        answer = call("GET", f"{api}/builds/{newest['id']}")
        print(f"The run of {answer.get('start_time')}, {answer.get('duration')} seconds")
        sys.exit(0 if report(api, newest["id"], answer, len(answer.get("devices", [])), wanted) else 1)
    devices = asked or choose(kind, call("GET", "devices.json"))
    app_url = upload(f"{api}/app", app, "app_url", f"{api}/apps")
    tests_url = upload(f"{api}/test-suite", tests, "test_suite_url", f"{api}/test-suites")
    # One run of the test program for all: our tests build on each other, and the iPhone's bring their servers with them.
    build = {"app": app_url, "testSuite": tests_url, "devices": devices, "project": "Trackhop",
             "customBuildName": f"{kind} {os.environ.get('GITHUB_SHA', 'local')[:9]}", "singleRunnerInvocation": "true", "deviceLogs": "true"}
    if kind == "iphone":
        # The pictures the tests take, sharper than the video, are in it.
        build["enableResultBundle"] = "true"
    if kind == "iphone":
        # Not the file import: this plan puts no file of ours on a phone (HTTP 422, run 51665452593).
        build["only-testing"] = wanted
    else:
        build["class"] = [FLOWS + c.strip() for c in extra.split(",") if c.strip()]
        build["disableAnimations"] = "true"
    build_id = call("POST", f"{api}/build", body=build).get("build_id")
    if not build_id:
        stop("BrowserStack started nothing.")
    note(build=f"{api}/builds/{build_id}")
    print(f"Started on {len(devices)} phones: {', '.join(devices)}", flush=True)

    end, before, answer, late = time.time() + LONGEST, None, {}, False
    while time.time() < end:
        time.sleep(EVERY)
        answer = call("GET", f"{api}/builds/{build_id}", needed=False) or answer
        now = [f"{d['device']}: {s['status']}" for d in answer.get("devices", []) for s in d.get("sessions", [])]
        if now != before:
            print("; ".join(now) or "waiting for a phone", flush=True)
            before = now
        if answer.get("status") not in (None, "running", "queued"):
            break
    else:
        # What the other phones did is worth having; it is never a success.
        late = True
        print("::error::Not finished in time: the run is stopped, and this is what there is.", flush=True)
        call("POST", f"{api}/builds/{build_id}/stop", needed=False)
        time.sleep(EVERY)
        answer = call("GET", f"{api}/builds/{build_id}", needed=False) or answer
    note(build=None)
    sys.exit(0 if report(api, build_id, answer, len(devices), wanted) and not late else 1)


def report(api, build_id, answer, phones, wanted=()):
    """A table for the run's page. True: every test of every phone passed, there was at least one on each, and none of [wanted] is missing."""
    lines, good = ["| phone | test | result | seconds |", "|---|---|---|---|"], 0
    for device in answer.get("devices", []):
        for session in device.get("sessions", []):
            phone = f"{device['device']}, {device['os_version']}"
            cases = (call("GET", f"{api}/builds/{build_id}/sessions/{session['id']}", needed=False) or {}).get("testcases") or {}
            rows = [(g.get("class", ""), t) for g in cases.get("data") or [] for t in g.get("testcases", [])]
            bring(phone, [t for _, t in rows])
            if api.startswith("xcuitest"):
                pictures(phone, f"{API}/{api}/builds/{build_id}/sessions/{session['id']}/resultbundle")
            lines += [f"| {phone} | {c.split('.')[-1]}.{t.get('name')} | {t.get('status')} | {t.get('duration', '')} |" for c, t in rows]
            missing = [n for n in wanted if "/" in n and n.split("/")[-1] not in {str(t.get("name")) for _, t in rows}]
            lines += [f"| {phone} | {n.replace('/', '.')} | never ran | |" for n in missing]
            if not rows:
                lines.append(f"| {phone} | no test ran | {session.get('status')} | |")
            # Tests a phone never came to are "skipped" too: they count only where the phone finished.
            finished = session.get("status") not in ("failed", "error", "timedout", "timeout", "running", "queued")
            good += finished and not missing and all(t.get("status") in ("passed", "skipped") for _, t in rows) and any(t.get("status") == "passed" for _, t in rows)
    passed = good == phones
    lines += ["", f"{good} of {phones} phones passed. " + ("" if passed else "Pictures, videos and logs: App Automate's dashboard, after signing in.")]
    print("\n".join(lines))
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write("\n".join(lines) + "\n")
    return passed


def pictures(phone, url):
    """The pictures our tests took, out of Xcode's result bundle, under the names their logs give; the rest of it (the phone's ids, each step's own picture) stays out."""
    if not os.environ.get("OUT"):
        return
    folder, names, found = os.path.join(os.environ["OUT"], re.sub(r"\W+", "-", phone)), {}, 0
    os.makedirs(folder, exist_ok=True)
    for log in [f for f in os.listdir(folder) if f.endswith(".txt")]:
        with open(os.path.join(folder, log), errors="replace") as f:
            names.update({int(size): name for name, size in re.findall(r"SHOT: ([\w-]+) (\d+)", f.read())})
    with tempfile.TemporaryDirectory() as tmp:
        if not fetch(url, os.path.join(tmp, "bundle.zip")) or not zipfile.is_zipfile(os.path.join(tmp, "bundle.zip")):
            print(f"{phone}: no pictures of the tests")
            return
        with zipfile.ZipFile(os.path.join(tmp, "bundle.zip")) as z:
            for entry in z.infolist():
                data = z.read(entry) if "/Data/data." in "/" + entry.filename else b""
                if data[:4] == b"\x28\xb5\x2f\xfd":
                    data = subprocess.run(["zstd", "-dcq"], input=data, capture_output=True).stdout
                if data[:4] == b"\x89PNG":
                    found += 1
                    with open(os.path.join(folder, names.get(len(data), f"picture-{found:02}") + ".png"), "wb") as f:
                        f.write(data)
    print(f"{phone}: {found} pictures of the tests")


def bring(phone, tests):
    """The video and the logs in the folder OUT. Android gives the same ones for every test of a run, the iPhones a log for each."""
    if not os.environ.get("OUT") or not tests:
        return
    folder = os.path.join(os.environ["OUT"], re.sub(r"\W+", "-", phone))
    os.makedirs(folder, exist_ok=True)
    wrong = [t for t in tests if t.get("status") not in ("passed", "skipped")]
    kept, told, seen = [], [], set()

    def log(test, key, name, most):
        """True: there is one, and it is not the same as another."""
        file = os.path.join(folder, name)
        if not fetch(test.get(key), file):
            return False
        with open(file, errors="replace") as f:
            text = re.sub(r"https?://(?!127\.0\.0\.1)\S+|\b[0-9a-f]{32,}\b|\b[0-9A-F]{8}-[0-9A-F]{16}\b", "…", f.read()[-most:])
        # GitHub hides the secrets in the run's log, not in an artifact.
        for secret in ("BROWSERSTACK_USERNAME", "BROWSERSTACK_ACCESS_KEY"):
            text = text.replace(os.environ[secret].strip(), "…")
        os.remove(file)
        if text in seen:
            return False
        with open(file, "w") as f:
            f.write(text)
        seen.add(text)
        kept.append(name)
        # What only a real phone can tell (PhoneUITests).
        told.extend(re.findall(r"PHONE: (.*)", text))
        return True

    if fetch((wrong or tests)[0].get("video"), os.path.join(folder, "video.mp4")):
        kept.append("the video")
    log((wrong or tests)[0], "device_log", "device.txt", 2_000_000)
    # The failed ones first; the second that is the same as another says that they all are.
    for test in (wrong + [t for t in tests if t not in wrong])[:12]:
        if not log(test, "instrumentation_log", re.sub(r"\W+", "-", str(test.get("name"))) + ".txt", 5_000_000):
            break
    for said in dict.fromkeys(told):
        print(f"{phone}: {said[:300]}")
    print(f"{phone}: kept {', '.join(kept) or 'nothing'}", flush=True)


def clean():
    left = notes()
    if left["build"]:
        print("Stopping the run")
        call("POST", f"{left['build']}/stop", needed=False)
    gone = [call("DELETE", path, needed=False) is not None for path in left["uploads"]]
    print(f"Uploads deleted: {sum(gone)} of {len(gone)}")
    if not all(gone):
        print("::warning::Not every upload could be deleted. BrowserStack deletes them by itself after 30 days.")


if __name__ == "__main__":
    what = sys.argv[1:]
    if what == ["check"]:
        call("GET", "devices.json")
        print("BrowserStack accepts the two secrets.")
    elif what == ["clean"]:
        clean()
    elif len(what) == 4 and what[0] in ("iphone", "android"):
        run(*what)
    else:
        sys.exit(__doc__)
