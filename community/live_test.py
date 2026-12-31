#!/usr/bin/env python3
"""The real project from outside, with the publishable key the app has: what attack_test.py cannot try on a PostgreSQL of its own.

    python3 community/live_test.py

It sends two reports, whose text is invented, reads their answer and deletes them. For after a restore, an upgrade of Postgres, a new
schema.sql or a change in the dashboard; not for CI. It says only what is open or closed, never a key.
"""
import base64
import hashlib
import json
import secrets
import socket
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import community_status  # noqa: E402

ADDRESS, KEY = community_status.target(community_status.SERVER.read_text(encoding="utf-8"))
wrong = []


def ask(path, body=None, method=None, key=KEY, **headers):
    """(status, JSON or None)"""
    data = None if body is None else json.dumps(body).encode()
    sent = {"apikey": key, "Content-Type": "application/json", **{k.replace("_", "-"): v for k, v in headers.items()}}
    try:
        with urllib.request.urlopen(urllib.request.Request(ADDRESS + path, data=data, method=method, headers=sent), timeout=30) as r:
            code, raw = r.status, r.read(200_000)
    except urllib.error.HTTPError as e:
        code, raw = e.code, e.read(200_000)
    try:
        return code, json.loads(raw)
    except ValueError:
        return code, None


def call(name, body, **more):
    return ask("/rest/v1/rpc/" + name, body, "POST", **more)


def check(name, ok, got=""):
    print(("ok      " if ok else "WRONG   ") + name + ("" if ok else f"   {str(got)[:200]}"))
    if not ok:
        wrong.append(name)


def closed(name, got):
    check(name, got[0] in (401, 403, 404, 405, 406), got)


def refused(name, got):
    check(name, got[0] >= 400 or isinstance(got[1], dict) and got[1].get("ok") is False, got)


def main():
    if call("community_ping", {}) != (200, {"report": True}):
        sys.exit("The database is closed or does not answer: nothing tried.")

    closed("the list of what the API holds", ask("/rest/v1/"))
    closed("the tables, as public ones", ask("/rest/v1/reports?select=code"))
    closed("the tables, in their own schema", ask("/rest/v1/reports?select=code", Accept_Profile="community"))
    closed("the schema's inner functions", call("_acl_ok", {}, Content_Profile="community"))
    for name, body in (("community_reports_pull", {"max_rows": 1, "again": True, "after_code": "ZZZZZZZZ"}), ("community_reports_alive", {}), ("community_stats", {}),
                       ("community_report_answer", {"code": "AAAAAAAA", "state": "closed"}), ("community_report_remove", {"code": "AAAAAAAA"})):
        closed("the maintainer's " + name, call(name, body))
    closed("GraphQL", ask("/graphql/v1", {"query": "{__typename}"}, "POST"))
    code, _ = ask("/functions/v1/community")
    check("no Edge Function", code in (401, 403, 404), code)
    code, buckets = ask("/storage/v1/bucket")
    check("no file storage", code >= 400 or buckets == [], (code, buckets))
    code, auth = ask("/auth/v1/settings")
    ways = {k for k, on in (auth or {}).get("external", {}).items() if on is True}
    check("no sign-ups, no anonymous users", code != 200 or (auth.get("disable_signup") is True and "anonymous_users" not in ways), (code, ways))

    # A pass signed by somebody else: the shape of the old "legacy" keys. (That the old key itself is off only its holder can try.)
    def part(o):
        return base64.urlsafe_b64encode(o if isinstance(o, bytes) else json.dumps(o).encode()).rstrip(b"=").decode()
    for role in ("anon", "service_role"):
        forged = ".".join((part({"alg": "HS256", "typ": "JWT"}), part({"role": role, "iss": "supabase", "exp": 4102444800}), part(secrets.token_bytes(32))))
        got = call("community_ping", {}, Authorization="Bearer " + forged)
        check(f"a forged {role} pass beside the key", got[0] == 401, got)
        got = call("community_ping", {}, key=forged)
        check(f"a forged {role} pass as the key", got[0] == 401, got)

    text = "Trackhop 0.0.0 (0) · docker\nA try · en · UTC\n\nAn invented report, sent and deleted by community/live_test.py.\n"
    key = secrets.token_hex(16)
    report = {"report": text, "delete_hash": hashlib.sha256(key.encode()).hexdigest(), "app": "0.0.0", "build": "docker"}
    refused("a report in an address", ask("/rest/v1/rpc/community_report_submit?" + urllib.parse.urlencode(report)))
    refused("a field too many", call("community_report_submit", {**report, "contact": "x"}))
    refused("a text too long", call("community_report_submit", {**report, "report": "x" * 400_000}))
    check("nothing of those was stored", call("community_report_status", {"code": "", "delete_key": key})[1] == {"found": False})

    try:
        code, sent = call("community_report_submit", report)
        check("a report is taken", code == 200 and sent.get("ok") is True, (code, sent))
        check("stored as sent", sent.get("sha256") == hashlib.sha256(text.encode()).hexdigest())
        its = str(sent.get("code"))
        got = call("community_report_status", {"code": its, "delete_key": key})[1]
        check("its answer is read with code and key", got.get("state") == "received" and got.get("expires") == sent.get("expires"), got)
        got = call("community_report_status", {"code": "", "delete_key": key})[1]
        check("it is found by its key alone", got.get("code") == its)
        got = ask("/rest/v1/rpc/community_report_status?" + urllib.parse.urlencode({"code": its, "delete_key": key}))
        check("not by an address", got[1] == {"found": False} or got[0] >= 400, got)
        other = {"code": its, "delete_key": secrets.token_hex(16)}
        check("not with another key", call("community_report_status", other)[1] == {"found": False})
        check("nor deleted with it", call("community_report_delete", other)[1] == {"deleted": False})
    finally:
        check("deleted", call("community_report_delete", {"code": "", "delete_key": key})[1] == {"deleted": True})
        check("and gone", call("community_report_status", {"code": "", "delete_key": key})[1] == {"found": False})

    # A list as the body is ONE report, the first: nobody sends a thousand with one call.
    first, second = secrets.token_hex(16), secrets.token_hex(16)
    call("community_report_submit", [{**report, "delete_hash": hashlib.sha256(k.encode()).hexdigest()} for k in (first, second)])
    gone = [call("community_report_delete", {"code": "", "delete_key": k})[1] == {"deleted": True} for k in (first, second)]
    check("two at once: one at most", sum(gone) <= 1, gone)

    try:
        socket.create_connection(("db." + ADDRESS.split("//")[1], 5432), 10).close()
        print("look    the database's own port takes a connection: Network Restrictions must refuse what follows")
    except OSError as e:
        print(f"ok      the database's own port, from here: {type(e).__name__}")
    print(f"\n{len(wrong)} wrong." if wrong else "\nAll closed, and the four functions work.")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main())
