"""Tiny on-device UI driver for manual/acceptance testing over adb (no extra deps).

usage: python tools/ui.py tap "Texto visible" | text "algo" | shot nombre | key BACK | dump
"""
import re, subprocess, sys, time, os
ADB = os.environ.get("ADB", r"C:\Users\D\AppData\Local\Android\Sdk\platform-tools\adb.exe")
SERIAL = os.environ.get("ANDROID_SERIAL", "")
def adb(*a, binary=False):
    cmd = [ADB] + (["-s", SERIAL] if SERIAL else []) + list(a)
    r = subprocess.run(cmd, capture_output=True)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")
def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    return adb("exec-out", "cat", "/sdcard/ui.xml")
def find(label, xml, last=False):
    hits = []
    for m in re.finditer(r'<node [^>]*>', xml):
        n = m.group(0)
        t = re.search(r' text="([^"]*)"', n).group(1); d = re.search(r'content-desc="([^"]*)"', n).group(1)
        if label == t or label == d or (label.endswith("*") and (t.startswith(label[:-1]) or d.startswith(label[:-1]))):
            b = list(map(int, re.findall(r"\d+", re.search(r'bounds="([^"]*)"', n).group(1))))
            hits.append(((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
            if not last: return hits[0]
    return hits[-1] if hits else None
if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd in ("tap", "taplast"):
        for i in range(6):
            p = find(sys.argv[2], dump(), last=(cmd == "taplast"))
            if p: adb("shell", "input", "tap", str(p[0]), str(p[1])); print("tapped", sys.argv[2], p); break
            # not visible: scroll the screen up a bit (works in both orientations)
            size = re.findall(r"\d+", adb("shell", "wm", "size").split(":")[-1]); w, h = int(size[0]), int(size[1])
            if "user_rotation" and adb("shell", "settings", "get", "system", "user_rotation").strip() in ("1", "3"): w, h = h, w
            adb("shell", "input", "swipe", str(w // 2), str(h * 3 // 4), str(w // 2), str(h // 3), "300"); time.sleep(0.7)
        else: print("NOT FOUND", sys.argv[2]); sys.exit(1)
    elif cmd == "text": adb("shell", "input", "text", sys.argv[2].replace(" ", "%s"))
    elif cmd == "key": adb("shell", "input", "keyevent", sys.argv[2])
    elif cmd == "swipe": adb("shell", "input", "swipe", *sys.argv[2:6], "400")
    elif cmd == "shot":
        open(os.path.join(os.path.dirname(__file__), "..", "testdata", "screens", sys.argv[2] + ".png"), "wb").write(adb("exec-out", "screencap", "-p", binary=True))
    elif cmd == "dump":
        xml = dump(); print("\n".join(sorted(set(x for x in re.findall(r' text="([^"]+)"', xml) + re.findall(r'content-desc="([^"]+)"', xml)))))
