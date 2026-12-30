#!/usr/bin/env python3
"""Checks plugin manifests the way Trackhop reads them.

    python3 tools/validate.py                 # every plugins/*.json
    python3 tools/validate.py plugins/x.json  # some files

The JSON Schema (schema/manifest.schema.json) says most of it; this adds what a schema cannot:
repeated keys, characters nobody sees in a text, the host of every address (a domain, never an IP or a home-network name), the
wildcards of urlPatterns, the file name, ids used twice. The app runs the same rules
(android/core/.../plugins/PluginManifest.kt) and both run tests/fixtures. One rule is this list's alone: the words
that a plugin for the store versions does not use (store_words).

Exit code 0: every file is valid; 1: at least one problem (each printed as "file: problem").
"""
import ipaddress
import json
import os
import re
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SCHEMA = os.path.join(ROOT, 'schema', 'manifest.schema.json')

MAX_CHARS = 64 * 1024
MAX_STARS = 4
PUBLIC_SECOND_LEVEL = {"co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gob", "nic", "mil",
                       "info", "biz", "web", "ltd", "plc", "nom", "sch"}
LABEL = re.compile(r'^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$')
TLD = re.compile(r'^([a-z]{2,63}|xn--[a-z0-9-]{1,59})$')


class Duplicate(ValueError):
    pass


def _no_duplicates(pairs):
    seen = {}
    for k, v in pairs:
        if k in seen:
            raise Duplicate('the key "%s" appears twice in one object' % k[:40])
        seen[k] = v
    return seen


def _reject_constant(name):
    raise ValueError('not valid JSON: %s' % name)


MAX_DEPTH = 32  # Trackhop refuses a whole file nested deeper than 64 (StrictJson.MAX_DEPTH), the index around a manifest included


def _depth(value):
    deepest, todo = 0, [(value, 1)]
    while todo:
        v, d = todo.pop()
        if isinstance(v, (dict, list)):
            deepest = max(deepest, d)
            todo += [(x, d + 1) for x in (v.values() if isinstance(v, dict) else v)]
    return deepest


def load_strict(text):
    """Strict JSON: no NaN/Infinity, no repeated key in one object (json.loads already refuses comments and trailing commas), not nested without end."""
    try:
        value = json.loads(text, object_pairs_hook=_no_duplicates, parse_constant=_reject_constant)
    except RecursionError:
        raise ValueError('nested too deep') from None
    if _depth(value) > MAX_DEPTH:
        raise ValueError('nested more than %d levels deep' % MAX_DEPTH)
    return value


# Controls, format (direction marks, zero widths, tags), surrogates, line and paragraph separators.
UNSAFE = {'Cc', 'Cf', 'Cs', 'Zl', 'Zp'}


def unsafe_texts(value, where=''):
    """The fields of [value] with a character of UNSAFE: the same rule as PluginManifests.unsafe in the app."""
    if isinstance(value, dict):
        return [p for k, v in value.items() for p in unsafe_texts(v, where + ('.' if where else '') + k)]
    if isinstance(value, list):
        return [p for i, v in enumerate(value) for p in unsafe_texts(v, '%s[%d]' % (where, i))]
    if isinstance(value, str) and any(unicodedata.category(c) in UNSAFE for c in value):
        return ['%s: control, invisible or direction characters are not allowed' % where]
    return []


def is_local(host):
    """Same as ServerAddresses.isLocal in the app: names and addresses of a home network or a VPN."""
    h = host.strip().lower().strip('[]').rstrip('.')
    if not h:
        return False
    if h == 'localhost' or h.endswith(('.localhost', '.local', '.lan', '.home.arpa')):
        return True
    try:
        ip = ipaddress.ip_address(h)
    except ValueError:
        return False
    if ip.version == 4:
        a, b = ip.packed[0], ip.packed[1]
        return a == 10 or a == 127 or (a == 172 and 16 <= b <= 31) or (a == 192 and b == 168) or (a == 100 and 64 <= b <= 127)
    return h == '::1' or h.startswith(('fc', 'fd', 'fe8', 'fe9', 'fea', 'feb'))


def is_public_name(host):
    h = host.lower()
    if is_local(h) or ':' in h:
        return False
    labels = h.split('.')
    return len(labels) >= 2 and len(labels[-1]) >= 2 and all('a' <= c <= 'z' for c in labels[-1])


def https_problem(field, value):
    if not isinstance(value, str):
        return None  # the schema says it
    if not value.startswith('https://') or any(c.isspace() for c in value):
        return '%s: an https:// address' % field
    authority = re.split(r'[/?#]', value[len('https://'):], maxsplit=1)[0]
    if '@' in authority:
        return '%s: no user or password in the address' % field
    if ':' in authority:
        return '%s: the default port only (no :port)' % field
    if '?' in value or '#' in value:
        return '%s: no query (?) and no fragment (#)' % field
    if not is_public_name(authority):
        return '%s: a domain name, not an IP address or a home-network name' % field
    return None


def pattern_problem(pattern):
    """Same as UrlPatterns.check in the app."""
    if len(pattern) > 200:
        return 'longer than 200 characters'
    if not pattern.startswith('https://'):
        return 'must start with https://'
    rest = pattern[len('https://'):]
    slash = rest.find('/')
    if slash <= 0:
        return 'needs a host and a path (https://host/path)'
    host, path = rest[:slash], rest[slash:]
    if any(c in host for c in ':@['):
        return 'no port, user or IP address in the host'
    wild = host.startswith('*.')
    name = host[2:] if wild else host
    if '*' in name:
        return 'a wildcard only as the whole first label (*.example.org)'
    labels = name.split('.')
    if len(labels) < 2:
        return 'the host needs a domain (example.org)'
    if not all(LABEL.match(l) for l in labels):
        return 'the host is not a domain name in lower case'
    if all(l.isdigit() for l in labels) or labels[-1].isdigit():
        return 'no IP address in the host'
    if not TLD.match(labels[-1]):
        return 'the host does not end in a domain'
    if wild and len(labels) == 2 and labels[0] in PUBLIC_SECOND_LEVEL and len(labels[1]) == 2:
        return "a wildcard over a whole country's domain"
    if not re.match(r"^/[A-Za-z0-9._~!$&'()*+,;=:@%/-]*$", path):
        return 'the path has characters a link path cannot have (no query, no fragment)'
    if path.count('*') > MAX_STARS:
        return 'more than %d wildcards in the path' % MAX_STARS
    return None


def _schema_validator():
    try:
        import jsonschema
    except ImportError:
        sys.exit('jsonschema is needed: pip install "jsonschema>=4.18"')
    with open(SCHEMA, encoding='utf-8') as f:
        schema = json.load(f)
    return jsonschema.Draft202012Validator(schema)


_VALIDATOR = None


def problems(text, file_name=None):
    """Every problem of one manifest text (empty: valid)."""
    global _VALIDATOR
    if len(text) > MAX_CHARS:
        return ['the manifest is longer than %d characters' % MAX_CHARS]
    try:
        m = load_strict(text)
    except (ValueError, Duplicate) as e:
        return [str(e) if isinstance(e, Duplicate) else 'not valid JSON: %s' % e]
    if _VALIDATOR is None:
        _VALIDATOR = _schema_validator()
    out = []
    for err in sorted(_VALIDATOR.iter_errors(m), key=lambda e: list(e.path)):
        where = '.'.join(str(p) for p in err.path) or '(manifest)'
        out.append('%s: %s' % (where, err.message[:200]))
    if not isinstance(m, dict):
        return out or ['the manifest must be a JSON object']
    out += unsafe_texts(m)
    for field in ('source', 'homepage'):
        p = https_problem(field, m.get(field))
        if p:
            out.append(p)
    auth = m.get('auth') if isinstance(m.get('auth'), dict) else {}
    p = https_problem('auth.help', auth.get('help')) if 'help' in auth else None
    if p:
        out.append(p)
    web = m.get('web') if isinstance(m.get('web'), dict) else {}
    if 'base' in web:
        p = https_problem('web.base', web.get('base'))
        if p:
            out.append(p)
    for i, pat in enumerate(m.get('urlPatterns') or []):
        if isinstance(pat, str):
            p = pattern_problem(pat)
            if p:
                out.append('urlPatterns[%d]: %s' % (i, p))
    if not str(m.get('id')).startswith('org.trackhop.'):
        for field in ('name', 'author'):
            if 'trackhop' in str(m.get(field)).lower():
                out.append('%s: "Trackhop" is for Trackhop\'s own plugins' % field)
    if file_name is not None and isinstance(m.get('id'), str) and file_name != m['id'] + '.json':
        out.append('the file must be named %s.json' % m['id'])
    return out


# What the texts of the store versions never say (StoreTextsTest in the app): another way to get Trackhop, an app to
# install, a service they do not have. Those versions show a "play": true plugin's texts as they are.
STORE_WORDS = re.compile(r'\b(bridge|apk|sideload\w*|github|f-?droid|obtainium|unofficial(ly)?|amazon|anghami|audiomack|gaana|liveone|netease|qobuz|soundcloud|youtube)\b', re.I)


def store_words(m):
    """The words of STORE_WORDS in a manifest that asks for a place in the store versions. This list's rule, not the app's."""
    if m.get('play') is not True:
        return []
    return ['%s: the store versions of Trackhop do not say "%s" ("play": true)' % (field, found.group(0))
            for field in ('name', 'description', 'notice', 'author') for found in [STORE_WORDS.search(str(m.get(field) or ''))] if found]


def main(argv):
    files = argv[1:] or sorted(os.path.join(ROOT, 'plugins', f) for f in os.listdir(os.path.join(ROOT, 'plugins')) if f.endswith('.json'))
    bad = 0
    ids = {}
    for path in files:
        with open(path, encoding='utf-8') as f:
            text = f.read()
        # A manifest somewhere else, a plugin.json being written, may have any name.
        listed = os.path.dirname(os.path.abspath(path)) == os.path.join(ROOT, 'plugins')
        found = problems(text, os.path.basename(path) if listed else None)
        try:
            m = load_strict(text)
            pid = m.get('id')
            found += store_words(m)
        except Exception:
            pid = None
        if isinstance(pid, str):
            if pid in ids:
                found.append('the id is also used by %s' % ids[pid])
            ids[pid] = os.path.basename(path)
        for p in found:
            print('%s: %s' % (os.path.relpath(path, ROOT), p))
        bad += bool(found)
    print('%d file(s) checked, %d with problems' % (len(files), bad), file=sys.stderr)
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
