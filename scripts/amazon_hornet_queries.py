#!/usr/bin/env python3
"""Prints an operation of Amazon Music's other web player ("web-hornet", the one signed-in accounts
get since autumn 2026) as that player sends it, and its persisted-query hash, from its public
JavaScript (no account, no cookies). scripts/amazon_queries.py does the same for the "dragonfly" one.

music.amazon.com serves one player or the other at random to a signed-out visitor, so the page is
asked for a few times. Its operations are written with gql.tada: graphql(text, [fragments]), the
fragments' own documents appended once each; Apollo then adds __typename to every selection set but
the operation's, and the hash is the SHA-256 of graphql-js print() of that.
(Checked against setAlbumLikeState and toggleFollowArtist, whose hashes a capture had given.)

    pip install "graphql-core<3.3"
    python3 scripts/amazon_hornet_queries.py likeTrack            # downloads the current player
    python3 scripts/amazon_hornet_queries.py likeTrack DIR        # the player's .js files in DIR
    python3 scripts/amazon_hornet_queries.py --list [DIR]

The text goes in AmazonQueries.kt and the hash in AmazonClient.HASHES (docs/guide/amazon-music-capture.md).
"""
import ast, glob, gzip, hashlib, re, sys, urllib.request
from graphql import parse, print_ast
from graphql.language import ast as gql

PAGES = ["https://music.amazon.com/search/a", "https://music.amazon.com/my/playlists", "https://music.amazon.com/"]


def fetch(url):
    agent = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"}
    with urllib.request.urlopen(urllib.request.Request(url, headers=agent), timeout=60) as r:
        data = r.read()
    return (gzip.decompress(data) if data[:2] == b"\x1f\x8b" else data).decode("utf-8")


def player():
    """The player's page names its first files, and those name the others."""
    for i in range(12):
        page = fetch(PAGES[i % len(PAGES)])
        m = re.search(r'https://[^"]+/web-hornet/[^/"]+/', page)
        if m:
            break
    else:
        sys.exit("only the other player was served: try again")
    js, todo = {}, set(re.findall(r"_expo/static/js/web/[^\"'\\ ]+?\.js", page))
    while todo:
        for f in todo:
            js[f] = fetch(m.group(0) + f)
        todo = {f for s in js.values() for f in re.findall(r"_expo/static/js/web/[^\"'\\ ]+?\.js", s)} - set(js)
    return list(js.values())


def modules(files):
    """Metro's modules by id: (code, ids of what it requires)."""
    out = {}
    for s in files:
        starts = [m.start() for m in re.finditer(r"__d\(function\(", s)] + [len(s)]
        for a, b in zip(starts, starts[1:]):
            m = re.search(r",(\d+),\[([\d,]*)\](?:,\w+)?\);?\s*(?://.*(?:\n\s*|$))*$", s[a:b])
            if m:
                # The two parameters read here are r and d, or _r and _d where the module uses the short name.
                code = re.sub(r"(?<![\w$.])_?r\(_?d\[(\d+)\]\)", r"r(d[\1])", s[a:b])
                out[int(m.group(1))] = (code, [int(x) for x in m.group(2).split(",") if x])
    return out


CALL = re.compile(r'\(0,r\(d\[\d+\]\)\.graphql\)\(("(?:[^"\\]|\\.)*"|\'(?:[^\'\\]|\\.)*\'|`(?:[^`\\]|\\.)*`)(?:,\[((?:[^\[\]]|\[\d+\])*)\])?\)')


def text_of(literal):
    return literal[1:-1].replace("\\`", "`") if literal[0] == "`" else ast.literal_eval(literal)


def definitions(mods, mid, call):
    """gql.tada's graphql(): the text's definitions, then those of its fragments, each once."""
    out = list(parse(text_of(call.group(1)), no_location=True).definitions)
    code, deps = mods[mid]
    for ref in re.findall(r"r\(d\[\d+\]\)\.\w+|[\w$]+", call.group(2) or ""):
        other = re.fullmatch(r"r\(d\[(\d+)\]\)\.(\w+)", ref)
        where, name = mid, ref
        if other:
            where = deps[int(other.group(1))]
            get = re.search(r'"%s",\{enumerable:!0,get:function\(\)\{return ([\w$]+)\}' % re.escape(other.group(2)), mods[where][0])
            name = get.group(1)
        at = re.search(r"(?<![\w$.])%s=(?=\(0,r\(d\[\d+\]\)\.graphql\))" % re.escape(name), mods[where][0])
        for d in definitions(mods, where, CALL.match(mods[where][0], at.end())):
            if print_ast(d) not in [print_ast(x) for x in out]:
                out.append(d)
    return out


def typename(node, root=False):
    """Apollo's addTypenameToDocument."""
    sels = getattr(node, "selection_set", None)
    if not sels:
        return
    for s in sels.selections:
        typename(s)
    if not root and not any(isinstance(s, gql.FieldNode) and s.name.value.startswith("__") for s in sels.selections):
        sels.selections = [*sels.selections, gql.FieldNode(name=gql.NameNode(value="__typename"), arguments=[], directives=[])]


def main():
    args = sys.argv[1:]
    if not args:
        sys.exit(__doc__)
    files = [open(f, encoding="utf-8").read() for f in glob.glob(args[1] + "/*.js")] if len(args) > 1 else player()
    if args[0] == "--list":
        print("\n".join(sorted({f"{o} {n}" for s in files for o, n in re.findall(r"\\n\s*(query|mutation) (\w+)", s)})))
        return
    mods = modules(files)
    for mid, (code, _) in mods.items():
        for call in CALL.finditer(code):
            if re.search(r"(?:query|mutation)\s+%s\b" % re.escape(args[0]), text_of(call.group(1))):
                defs = definitions(mods, mid, call)
                for d in defs:
                    typename(d, isinstance(d, gql.OperationDefinitionNode))
                    if "@client" in print_ast(d) or "@connection" in print_ast(d) or "@unmask" in print_ast(d):
                        sys.exit("a client-side directive, not handled here: see amazon_queries.py")
                text = "\n\n".join(print_ast(d) for d in defs)
                print(text)
                print("\n# sha256:", hashlib.sha256(text.encode()).hexdigest())
                return
    sys.exit(f"{args[0]}: not in the player")


if __name__ == "__main__":
    main()
