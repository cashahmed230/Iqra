"""نشر اقراء على Hugging Face Space your-username/your-space.

التوكن من متغير البيئة HF_TOKEN فقط، لا يُكتب في ملف ولا يُطبع.
التشغيل: HF_TOKEN=... python3 tools/deploy_hf.py
يرفع الخادم/الموقع وAPK 1.0.23، ثم يختبر health ورابط APK بطلب جزئي.
"""
import os
import sys
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REPO = "your-username/your-space"
APK = ROOT / "iqra-v1.0.23-arm64.apk"


def main():
    token = os.environ.get("HF_TOKEN", "").strip()
    if not token:
        print("HF_TOKEN غير موجود في البيئة — النشر متوقف", file=sys.stderr)
        return 2
    if not APK.exists():
        print(f"APK غير موجود: {APK}", file=sys.stderr)
        return 2
    from huggingface_hub import HfApi

    api = HfApi(token=token)
    api.upload_folder(
        repo_id=REPO, repo_type="space", folder_path=str(ROOT / "backend"),
        commit_message="اقراء 1.0.23: إصلاحات تطبيق وموقع وخادم",
        ignore_patterns=["__pycache__/*", "scripts/__pycache__/*"],
    )
    api.upload_file(
        repo_id=REPO, repo_type="space", path_or_fileobj=str(APK),
        path_in_repo=APK.name, commit_message="اقراء 1.0.23 APK",
    )
    print("uploaded; waiting for space rebuild...")
    for _ in range(60):
        time.sleep(10)
        try:
            with urllib.request.urlopen(
                    "https://your-server.example.com/health", timeout=15) as r:
                body = r.read().decode()
            print("health:", body)
            if '"1.0.23"' in body:
                break
        except Exception as e:
            print("health not ready:", type(e).__name__)
    req = urllib.request.Request(
        f"https://huggingface.co/spaces/{REPO}/resolve/main/{APK.name}",
        headers={"Range": "bytes=0-1023"})
    with urllib.request.urlopen(req, timeout=30) as r:
        print("apk range status:", r.status, "bytes:", len(r.read()))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
