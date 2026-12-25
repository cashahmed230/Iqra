#!/usr/bin/env python3
"""Restore binary assets (fonts/images/models/data) packed as base64 in binary-pack/.

Run once after cloning:  python3 tools/restore_binaries.py
Verifies every file against binary-pack/manifest.json (size + SHA-256).
Large files are split into numbered .b64 parts listed in the manifest.
"""
import base64, hashlib, json, pathlib, sys
root = pathlib.Path(__file__).resolve().parent.parent
manifest = json.loads((root / "binary-pack" / "manifest.json").read_text(encoding="utf-8"))
bad = 0
for entry in manifest:
    parts = entry.get("parts") or [entry["path"] + ".b64"]
    text = "".join((root / "binary-pack" / part).read_text() for part in parts)
    data = base64.b64decode("".join(text.split()))
    if len(data) != entry["size"] or hashlib.sha256(data).hexdigest() != entry["sha256"]:
        print("MISMATCH", entry["path"]); bad += 1; continue
    out = root / entry["path"]; out.parent.mkdir(parents=True, exist_ok=True); out.write_bytes(data)
print(f"restored {len(manifest)-bad}/{len(manifest)} binary files")
sys.exit(1 if bad else 0)
