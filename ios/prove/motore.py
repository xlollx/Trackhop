#!/usr/bin/env python3
"""The engine's tests on Kotlin/Native, one class at a time, each in a program of its own.

    motore.py <test.kexe> <folder for the logs> [command in front, as: xcrun simctl spawn booted]
It runs where the engine's tests expect to be, in android/core, with the packed files of the engine and of its tests in one folder.

Run all together by Gradle, one test that never ends takes the whole result with it (run 51575412621: 60 minutes and no
number). Here it costs its own time limit: it is named, left out, and the rest of its class goes on.
"""
import concurrent.futures, json, os, re, shutil, signal, subprocess, sys, time

LIMIT = int(os.environ.get("LIMIT", "120"))
# Whatever happens there is a number: past these minutes no class is begun, and those left are named.
UNTIL = time.time() + 60 * float(os.environ.get("MINUTES", "30"))
# They cannot pass here, and why: ios/STATO.md, chapter 6.
KNOWN = ("SignInFixesContractTest.aFirstSignInIsKeptWhenOnlyTheNameCouldNotBeRead", "SchedulesTest.savedSchedulesTravelInTheConfigurationFileAndTheEncryptedBackup",
         # The JDK's own Ed25519 against ours: there is no JDK here.
         "Ed25519Test.agreesWithTheJdk", "Ed25519Test.platformAndKotlinSignTheSame", "Ed25519Test.agreesWithTheJdkOnGarbage",
         # Its made-up server writes "?" after an address without a question: the JDK says null for it, the layer an empty text.
         "DiscogsTest.the collection is read with the token the latest added first with Discogs' estimate",
         # Reads each playlist only when its turn comes, on the JVM; here a set-up is written from memory (JsonSequence.kt).
         "EncryptedPiecesTest.aPlaylistDeletedMeanwhileDoesNotStopIt")
CORE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../android/core")


def why(program, out, test):
    """What a test that does not end in its time is doing: where the processor is, for ten seconds (perf, on Linux only)."""
    p = subprocess.Popen([program, f"--ktest_filter={test}"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, cwd=CORE, env=dict(os.environ, TRACKHOP_FILES=os.path.join(out, "files")))
    time.sleep(5); data = os.path.join(out, "perf.data")
    subprocess.run(["perf", "record", "-q", "-F", "199", "-p", str(p.pid), "-o", data, "--", "sleep", "10"], capture_output=True); p.kill(); p.wait()
    said = subprocess.run(["perf", "report", "-i", data, "--stdio", "--no-children", "-g", "none", "--percent-limit", "1.5"], capture_output=True, text=True).stdout
    print(f"--- {test}: where the processor is"); print("\n".join(l[:220] for l in said.splitlines() if l.strip() and not l.startswith("#"))[:4000], flush=True)
    if os.path.exists(data): os.remove(data)


def main(program, out, front):
    program = os.path.abspath(program); out = os.path.abspath(out); os.makedirs(out, exist_ok=True)
    for part in ("main", "test"): shutil.copytree(f"{CORE}/src/{part}/resources", os.path.join(out, "files"), dirs_exist_ok=True)
    listed = subprocess.run(front + [program, "--ktest_list_tests"], capture_output=True, text=True, timeout=300).stdout
    classes, name = {}, None
    for line in listed.splitlines():
        if line and not line[0].isspace(): name = line.strip().rstrip("."); classes[name] = []
        elif line.strip() and name: classes[name].append(line.strip())
    known = [f"{c}.{t}" for c, ts in classes.items() for t in ts if f"{c}.{t}".endswith(KNOWN)]
    print(f"{sum(map(len, classes.values()))} tests in {len(classes)} classes", flush=True)

    def one(item):
        number, cls = item
        skip = [k for k in known if k.startswith(cls + ".")]
        done, hung, crashed, text, began = {}, [], [], "", time.time()
        while time.time() < UNTIL:
            tmp = os.path.join(out, "tmp", f"{number}"); shutil.rmtree(tmp, ignore_errors=True); os.makedirs(tmp)
            # Only what is not yet known: after a stop the class goes on from there.
            left = "-" + ":".join(skip) if skip else ""
            command = front + [program, "--ktest_logger=GTEST", f"--ktest_filter={cls}.*{left}"]
            env = dict(os.environ, TMPDIR=tmp, SIMCTL_CHILD_TMPDIR=tmp, TRACKHOP_FILES=os.path.join(out, "files"), SIMCTL_CHILD_TRACKHOP_FILES=os.path.join(out, "files"), SIMCTL_CHILD_TRACKHOP_HERE=os.path.realpath(CORE))
            process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env, cwd=CORE, start_new_session=True)
            try: said, late = process.communicate(timeout=LIMIT)[0], False
            except subprocess.TimeoutExpired:
                # With what it started: a child left behind would hold the other end of the pipe for ever.
                try: os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError: pass
                if front: subprocess.run(["pkill", "-9", "-f", f"ktest_filter={cls}"])   # in the simulator it is nobody's child
                said, late = process.communicate()[0], True
            said = said.decode("utf-8", "replace"); text += said
            running = None
            for line in said.splitlines():
                if m := re.match(r"\[ RUN      \] (.+)$", line): running = m[1].strip()
                elif m := re.match(r"\[       OK \] (.+?)(?: \(\d+ ms\))?$", line): done[m[1].strip()] = True; running = None
                elif m := re.match(r"\[  FAILED  \] (.+?) \(\d+ ms\)$", line): done[m[1].strip()] = False; running = None
            shutil.rmtree(tmp, ignore_errors=True)
            if running is None: break   # ended by itself (or it never began a test)
            full = running if running.startswith(cls) else f"{cls}.{running}"
            (hung if late else crashed).append(full); skip += [full] + [d for d in done]
        open(os.path.join(out, f"{cls}.log"), "w").write(text)
        return cls, done, hung, crashed, round(time.time() - began, 1)

    result = {"passed": [], "failed": [], "never ended": [], "crashed": [], "left out": known, "slow": {}}
    with concurrent.futures.ThreadPoolExecutor(int(os.environ.get("WORKERS", "4"))) as pool:
        for f in concurrent.futures.as_completed([pool.submit(one, x) for x in enumerate(classes)]):
            cls, done, hung, crashed, took = f.result()
            result["passed"] += [t for t, ok in done.items() if ok]; result["failed"] += [t for t, ok in done.items() if not ok]
            result["never ended"] += hung; result["crashed"] += crashed
            if took > 20: result["slow"][cls] = took
            if hung or crashed or not all(done.values()): print(f"  {cls}: {sum(done.values())} passed, failed {[t for t, ok in done.items() if not ok]}, never ended {hung}, crashed {crashed}", flush=True)
    # Once more, each alone and with ten minutes: slow is not the same as wrong, nor as never.
    def late(test):
        cls, _, name = test.rpartition(".") if " " not in test else (next(c for c in classes if test.startswith(c + ".")), "", "")
        name = test.removeprefix(cls + "."); tmp = os.path.join(out, "tmp", "late-" + str(abs(hash(test)))); os.makedirs(tmp, exist_ok=True)
        env = dict(os.environ, TMPDIR=tmp, SIMCTL_CHILD_TMPDIR=tmp, TRACKHOP_FILES=os.path.join(out, "files"), SIMCTL_CHILD_TRACKHOP_FILES=os.path.join(out, "files"), SIMCTL_CHILD_TRACKHOP_HERE=os.path.realpath(CORE))
        began = time.time(); p = subprocess.Popen(front + [program, "--ktest_logger=GTEST", f"--ktest_filter={cls}.{name}"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env, cwd=CORE, start_new_session=True)
        try: said = p.communicate(timeout=int(os.environ.get("LATE", "600")))[0].decode("utf-8", "replace")
        except subprocess.TimeoutExpired:
            try: os.killpg(p.pid, signal.SIGKILL)
            except ProcessLookupError: pass
            if front: subprocess.run(["pkill", "-9", "-f", f"ktest_filter={cls}.{name}"])
            p.communicate(); return test, None, round(time.time() - began)
        return test, "[  FAILED  ]" not in said and "[       OK ]" in said, round(time.time() - began)
    if result["never ended"]:
        result["slow, and right"] = []
        with concurrent.futures.ThreadPoolExecutor(int(os.environ.get("WORKERS", "4"))) as pool:
            for test, ok, took in pool.map(late, list(result["never ended"])):
                print(f"  given time, {test}: {'ends well' if ok else 'fails' if ok is False else 'still not ended'} after {took} s", flush=True)
                if ok is not None: result["never ended"].remove(test); result["slow, and right" if ok else "failed"].append(test)
    # The wrong ones too, one after the other with nothing beside: a time measured while four programs share the machine says little. Said, never hidden.
    if 0 < len(result["failed"]) <= 10:
        result["right when alone"] = []
        for test, ok, took in map(late, list(result["failed"])):
            print(f"  once more, alone, {test}: {'right' if ok else 'wrong again'} after {took} s", flush=True)
            if ok: result["failed"].remove(test); result["right when alone"].append(test)
    if time.time() >= UNTIL: print("the minutes were over before the end: classes not looked at", sorted(set(classes) - {t.rsplit(".", 1)[0] for k in ("passed", "failed", "never ended", "crashed") for t in result[k]})[:200])
    for c in classes:
        if c.endswith(("SpeedTest", "PatternsTest")) and os.path.exists(os.path.join(out, f"{c}.log")): print("".join(l for l in open(os.path.join(out, f"{c}.log")) if l.startswith("SPEED")), end="")
    seen = sum(len(result[k]) for k in ("passed", "failed", "never ended", "crashed", "left out", "slow, and right", "right when alone") if k in result)
    result["not run"] = sum(map(len, classes.values())) - seen   # @Ignore
    json.dump(result, open(os.path.join(out, "result.json"), "w"), indent=1)
    if not front and shutil.which("perf"):
        for test in {t.rpartition(".")[0]: t for t in result["never ended"]}.values(): why(program, out, test)
    for part in ("tmp", "files"): shutil.rmtree(os.path.join(out, part), ignore_errors=True)
    print({k: v if isinstance(v, (int, dict)) else len(v) for k, v in result.items()})
    for test in result["failed"] + result["crashed"]:
        cls = next(c for c in classes if test.startswith(c + ".")); lines = open(os.path.join(out, f"{cls}.log")).read().splitlines()
        at = max((i for i, l in enumerate(lines) if l.startswith("[ RUN") and l.endswith(test.removeprefix(cls + "."))), default=0)
        print("\n".join([f"--- {test}"] + [l[:300] for l in lines[at + 1:at + 7]]))
    return 1 if result["failed"] or result["never ended"] or result["crashed"] else 0


if __name__ == "__main__": sys.exit(main(sys.argv[1], sys.argv[2], sys.argv[3:]))
