#!/usr/bin/env python3
"""بناء بيانات القرآن لتطبيق «اقراء» من مصدر Tanzil الرسمي.

- النص: Tanzil Quran Text (Uthmani, Version 1.1) — CC BY 3.0، نسخ حرفي دون تغيير.
- أسماء السور: risan/quran-json (chapters.json) — CC BY-SA 4.0.
- عدّ الحروف: حروف عربية فقط U+0621..U+064A (بدون التطويل U+0640)
  + ألف الوصل U+0671. لا يُحسب التشكيل ولا الألف الخنجرية U+0670
  ولا علامات الوقف/السجدة/الربع ولا المسافات.
  ملحوظة: البسملة في نص Tanzil ملحقة بأول آية في كل سورة عدا الفاتحة (هي آيتها
  الأولى) والتوبة (لا بسملة)، وتُحسب حروفها لأن المستخدم يقرأها فعلًا.
"""
import hashlib
import json
import os
import sys

try:
    from curl_cffi import requests

    def get(url, params=None):
        r = requests.get(url, params=params, impersonate="chrome", timeout=60)
        r.raise_for_status()
        return r.content

    FETCHER = "curl_cffi"
except ImportError:  # بديل عند غياب curl_cffi
    import urllib.parse
    import urllib.request

    def get(url, params=None):
        if params:
            url = url + "?" + urllib.parse.urlencode(params)
        with urllib.request.urlopen(url, timeout=60) as r:
            return r.read()

    FETCHER = "urllib"

ROOT = os.path.expanduser("~/workspace/iqra")
TANZIL_URL = "https://tanzil.net/pub/download/index.php"
TANZIL_PARAMS = {
    "quranType": "uthmani",
    "outType": "txt-2",
    "marks": "true",
    "sajdah": "true",
    "rub": "true",
    "agree": "true",
}
CHAPTERS_URL = "https://quran-json.risanb.com/chapters.json"


def count_letters(text: str) -> int:
    n = 0
    for ch in text:
        o = ord(ch)
        if (0x0621 <= o <= 0x064A and o != 0x0640) or o == 0x0671:
            n += 1
    return n


def main() -> int:
    print(f"أداة الجلب: {FETCHER}")
    raw = get(TANZIL_URL, TANZIL_PARAMS)
    print(f"Tanzil: {len(raw)} بايت، sha256={hashlib.sha256(raw).hexdigest()}")
    chapters_raw = get(CHAPTERS_URL)
    chapters = json.loads(chapters_raw.decode("utf-8"))
    assert len(chapters) == 114, f"عدد السور في chapters.json = {len(chapters)}"

    surahs = {i: [] for i in range(1, 115)}
    for line in raw.decode("utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        s, a, text = line.split("|", 2)
        s, a = int(s), int(a)
        assert a == len(surahs[s]) + 1, f"ترقيم غير متسلسل عند {s}:{a}"
        surahs[s].append(text)

    total_ayahs = sum(len(v) for v in surahs.values())
    assert total_ayahs == 6236, f"عدد الآيات = {total_ayahs}"
    for ch in chapters:
        got = len(surahs[ch["id"]])
        assert got == ch["total_verses"], (
            f"سورة {ch['id']} ({ch['name']}): {got} != {ch['total_verses']}"
        )

    quran = {
        "surahs": [
            {"n": ch["id"], "name": ch["name"], "ayahs": surahs[ch["id"]]}
            for ch in chapters
        ]
    }
    letters = {
        "total_letters": 0,
        "method": "Arabic letters U+0621-U+064A excl. tatweel U+0640, plus U+0671; "
                  "diacritics/marks/spaces excluded; bismillah prefixes included",
        "surahs": [],
    }
    for ch in chapters:
        counts = [count_letters(t) for t in surahs[ch["id"]]]
        letters["surahs"].append({"n": ch["id"], "letters": counts})
        letters["total_letters"] += sum(counts)

    out_quran = os.path.join(ROOT, "android/app/src/main/assets/quran.json")
    out_letters = os.path.join(ROOT, "assets/ayah-letters.json")
    with open(out_quran, "w", encoding="utf-8") as f:
        json.dump(quran, f, ensure_ascii=False, separators=(",", ":"))
    with open(out_letters, "w", encoding="utf-8") as f:
        json.dump(letters, f, ensure_ascii=False, separators=(",", ":"))

    print("=== تقرير التحقق ===")
    print(f"السور: 114 | الآيات: {total_ayahs} | مطابقة total_verses لكل سورة: نعم")
    print(f"أول آية 1:1 = {surahs[1][0]}")
    print(f"آخر آية 114:6 = {surahs[114][-1]}")
    print(f"حروف الفاتحة: {sum(letters['surahs'][0]['letters'])} "
          f"({letters['surahs'][0]['letters']})")
    print(f"مجموع حروف المصحف (بطريقة العدّ الموثقة): {letters['total_letters']:,}")
    for p in (out_quran, out_letters):
        print(f"{p}: {os.path.getsize(p):,} بايت")
    return 0


if __name__ == "__main__":
    sys.exit(main())
