#!/usr/bin/env python3
"""The engine's tests on Kotlin/Native, one class at a time, each in a program of its own.

    motore.py <test.kexe> <folder for the logs> [command in front, as: xcrun simctl spawn --standalone "iPhone 17e"]

Run all together by Gradle, one test that never ends takes the whole result with it (run 51575412621: 60 minutes and no
number). Here it costs its own time limit: it is named, left out, and the rest of its class goes on.
"""
import concurrent.futures, json, os, re, shutil, subprocess, sys, time

LIMIT = int(os.environ.get("LIMIT", "120"))
# They cannot pass here, and why: ios/STATO.md, chapter 6.
KNOWN = ("SignInFixesContractTest.aFirstSignInIsKeptWhenOnlyTheNameCouldNotBeRead", "SchedulesTest.savedSchedulesTravelInTheConfigurationFileAndTheEncryptedBackup")


def main(program, out, front):
    program = os.path.abspath(program); out = os.path.abspath(out); os.makedirs(out, exist_ok=True)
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
        while True:
            tmp = os.path.join(out, "tmp", f"{number}"); shutil.rmtree(tmp, ignore_errors=True); os.makedirs(tmp)
            # Only what is not yet known: after a stop the class goes on from there.
            left = "-" + ":".join(skip) if skip else ""
            command = front + [program, "--ktest_logger=GTEST", f"--ktest_filter={cls}.*{left}"]
            env = dict(os.environ, TMPDIR=tmp, SIMCTL_CHILD_TMPDIR=tmp)
            process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env, cwd=os.getcwd())
            try: said, late = process.communicate(timeout=LIMIT)[0], False
            except subprocess.TimeoutExpired: process.kill(); said, late = process.communicate()[0], True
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
        for cls, done, hung, crashed, took in pool.map(one, enumerate(classes)):
            result["passed"] += [t for t, ok in done.items() if ok]; result["failed"] += [t for t, ok in done.items() if not ok]
            result["never ended"] += hung; result["crashed"] += crashed
            if took > 20: result["slow"][cls] = took
            if hung or crashed or not all(done.values()): print(f"  {cls}: {sum(done.values())} passed, failed {[t for t, ok in done.items() if not ok]}, never ended {hung}, crashed {crashed}", flush=True)
    seen = sum(len(result[k]) for k in ("passed", "failed", "never ended", "crashed", "left out"))
    result["not run"] = sum(map(len, classes.values())) - seen   # @Ignore
    json.dump(result, open(os.path.join(out, "result.json"), "w"), indent=1)
    shutil.rmtree(os.path.join(out, "tmp"), ignore_errors=True)
    print({k: v if isinstance(v, (int, dict)) else len(v) for k, v in result.items()})
    for test in result["failed"] + result["crashed"]:
        cls = next(c for c in classes if test.startswith(c + ".")); lines = open(os.path.join(out, f"{cls}.log")).read().splitlines()
        at = max((i for i, l in enumerate(lines) if l.startswith("[ RUN") and l.endswith(test.removeprefix(cls + "."))), default=0)
        print("\n".join([f"--- {test}"] + [l[:300] for l in lines[at + 1:at + 7]]))
    return 1 if result["failed"] or result["never ended"] or result["crashed"] else 0


if __name__ == "__main__": sys.exit(main(sys.argv[1], sys.argv[2], sys.argv[3:]))
