import json, pathlib, sys
for f in sorted(pathlib.Path(sys.argv[1]).rglob("*")):
    if ".damaged-" in f.name: print("damaged copy kept:", f.name)
    elif f.suffix == ".json" and f.is_file():
        try: json.loads(f.read_text("utf-8"))
        except Exception as e: print(f"{f.name}: {type(e).__name__}")
