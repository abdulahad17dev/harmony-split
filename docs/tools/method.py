import sys

# usage: method.py <dexdump.txt> <class descriptor> <method name> [maxlines]
path, cls, name = sys.argv[1], sys.argv[2], sys.argv[3]
maxlines = int(sys.argv[4]) if len(sys.argv) > 4 else 200
lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
for i, l in enumerate(lines):
    if f"(in {cls})" in l and i + 1 < len(lines) and f"name          : '{name}'" in lines[i + 1]:
        out = []
        for l2 in lines[i: i + 2000]:
            if l2.strip().startswith("catches") or l2.strip().startswith("positions"):
                break
            if "|" in l2 and ": " in l2:
                out.append(l2.split("|", 1)[1].strip())
            elif "type          :" in l2:
                out.append(l2.strip())
        print(f"=== {cls}.{name}")
        print("\n".join(out[:maxlines]))
