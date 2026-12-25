import sys, zipfile, re, glob, os

# usage: dexgrep.py <dir> <regex>  -> prints jar, dex, matching strings from the dex string pool
folder, pattern = sys.argv[1], re.compile(sys.argv[2].encode(), re.I)
for jar in sorted(glob.glob(os.path.join(folder, "*.jar"))):
    with zipfile.ZipFile(jar) as z:
        for n in z.namelist():
            if not n.endswith(".dex"):
                continue
            data = z.read(n)
            hits = set(m.group(0) for m in re.finditer(rb"[\x20-\x7e]{4,200}", data) if pattern.search(m.group(0)))
            for h in sorted(hits)[:60]:
                print(f"{os.path.basename(jar)}:{n}: {h.decode(errors='replace')}")
