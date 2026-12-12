"""Checks remotes before they are sent: folder, format, signals and personal data.

Usage:  python -I tools/check_remote.py [file.ir ...]     (no file: checks everything in remotes/)
"""
import os, re, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from build_irdb import FOLDERS, parse_ir

ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "remotes")
# what Ir.java can send; anything else must be recorded as raw
PROTOCOLS = {"NEC", "NECext", "NEC42", "NEC42ext", "Samsung32", "RC5", "RC5X", "RC6", "SIRC", "SIRC15", "SIRC20",
             "Kaseikyo", "RCA", "Pioneer"}


def check(path):
    bad, warn = [], []
    parts = os.path.relpath(os.path.abspath(path), ROOT).replace("\\", "/").split("/")
    if len(parts) != 3 or parts[0] not in FOLDERS:
        bad.append("put the file in remotes/<Category>/<Brand>/<Model>.ir (categories: %s)" % ", ".join(sorted(FOLDERS)))
    if any(ord(ch) > 127 for p in parts for ch in p): bad.append("use only unaccented letters in folder and file names")
    with open(path, encoding="utf-8", errors="replace") as f: text = f.read()
    if not re.match(r"\ufeff?Filetype: IR signals file", text): bad.append("the first line must be 'Filetype: IR signals file'")
    if re.search(r"[\w.+-]+@[\w-]+\.[\w.]+", text): bad.append("remove the e-mail address from the file")
    names = len(re.findall(r"(?mi)^\s*name\s*:", text))
    try: buttons, notes = parse_ir(path)
    except Exception as e: return bad + ["could not read the signals: %s" % e], warn, 0
    if not buttons: bad.append("no complete button found")
    elif len(buttons) < names: bad.append("%d of %d buttons are incomplete" % (names - len(buttons), names))
    for key, label, sig, original in buttons:
        if sig[0] == "P" and sig[1] not in PROTOCOLS: bad.append("%s: the app cannot send %s, record it as raw" % (original, sig[1]))
        if sig[0] == "R" and not 20000 <= sig[1] <= 60000: bad.append("%s: strange frequency, %d Hz" % (original, sig[1]))
    if not notes: warn.append("add a comment with the device model and where it is sold")
    if buttons and not any(b[0] == "power" for b in buttons): warn.append("no Power button: the pairing test works best with one")
    return bad, warn, len(buttons)


def main(files):
    if not files:
        files = sorted(os.path.join(d, f) for d, _, fs in os.walk(ROOT) for f in fs if f.lower().endswith(".ir"))
    failed = 0
    for path in files:
        bad, warn, n = check(path)
        failed += bool(bad)
        print("%s %s (%d buttons)" % ("FIX " if bad else "OK  ", os.path.relpath(path), n))
        for x in bad: print("     - " + x)
        for x in warn: print("     . tip: " + x)
    print("%d file(s), %d to fix" % (len(files), failed))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
