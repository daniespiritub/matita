"""Creates update.json for a release (the file the in-app updater reads).

usage: python tools/make_update_manifest.py <apk_dir> <versionCode> <versionName> <base_url> [notes.json]

  apk_dir   folder with the release APKs (app-<abi>-release.apk / app-universal-release.apk)
  base_url  where the APKs will be downloadable, e.g.
            https://github.com/OWNER/REPO/releases/download/v0.1.1
  notes.json optional {"es": "...", "en": "...", "it": "..."}

Upload update.json AND the APKs as assets of the GitHub release. The app reads
https://github.com/OWNER/REPO/releases/latest/download/update.json
"""
import hashlib, json, os, re, sys

apk_dir, code, name, base = sys.argv[1], int(sys.argv[2]), sys.argv[3], sys.argv[4].rstrip("/")
notes = json.load(open(sys.argv[5], encoding="utf-8")) if len(sys.argv) > 5 else {}
apks = {}
for f in sorted(os.listdir(apk_dir)):
    m = re.match(r".*?-(arm64-v8a|armeabi-v7a|x86_64|x86|universal)-.*\.apk$", f)
    if not m:
        continue
    data = open(os.path.join(apk_dir, f), "rb").read()
    apks[m.group(1)] = {"url": f"{base}/{f}", "sha256": hashlib.sha256(data).hexdigest(), "size": len(data)}
if not apks:
    sys.exit("no APKs found")
out = {"versionCode": code, "versionName": name, "notes": notes, "apks": apks}
open(os.path.join(apk_dir, "update.json"), "w", encoding="utf-8").write(json.dumps(out, indent=2, ensure_ascii=False))
print(json.dumps({k: v["size"] for k, v in apks.items()}), "-> update.json")
