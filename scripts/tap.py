"""Prints the centre "x y" of the first node in a uiautomator dump whose text or content-desc matches
(a trailing * matches the start, a leading * matches the end)."""
import re, sys
xml, want = open(sys.argv[1], encoding="utf-8", errors="replace").read(), sys.argv[2]
for node in re.findall(r"<node [^>]*>", xml):
    text = re.search(r' text="([^"]*)"', node)
    desc = re.search(r' content-desc="([^"]*)"', node)
    vals = [v.group(1) for v in (text, desc) if v]
    if any(v == want or (want.endswith("*") and v.startswith(want[:-1])) or (want.startswith("*") and v.endswith(want[1:])) for v in vals):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)
