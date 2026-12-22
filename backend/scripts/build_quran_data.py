#!/usr/bin/env python3
"""يبني ملف بيانات الآيات المضغوط من نص عثماني موثوق.

المصدر: AlQuran Cloud edition `quran-uthmani` (نص Tanzil العثماني).
طريقة عدّ الحروف (نفس الطريقة الموثقة للتطبيق):
  - إزالة التشكيل وعلامات الوقف القرآنية والتطويل.
  - عدّ الحروف العربية فقط (بدون مسافات أو علامات ترقيم).
  - البسملة في أول كل سورة (ما عدا الفاتحة والتوبة) ليست جزءًا من الآية الأولى
    في العدّ، لأنها تُعرض كعنوان منفصل؛ في الفاتحة هي الآية الأولى نفسها.
الناتج: data/quran.json.gz فيه أسماء السور ونص كل آية وعدد حروفها.
"""
import gzip
import json
import re
import urllib.request
from pathlib import Path

SRC = "https://api.alquran.cloud/v1/quran/quran-uthmani"
OUT = Path(__file__).resolve().parent.parent / "data" / "quran.json.gz"

DIACRITICS = re.compile(r"[ً-ٰٟۖ-ۭـ]")
ARABIC_LETTER = re.compile(r"[ء-يٱ-ۓ]")


def normalize(text: str) -> str:
    text = DIACRITICS.sub("", text)
    text = text.replace("ٱ", "ا").replace("ٰ", "")
    return text


def count_letters(text: str) -> int:
    return len(ARABIC_LETTER.findall(normalize(text)))


def strip_bismillah(surah_no: int, text: str) -> str:
    if surah_no == 1:
        return text.strip().lstrip("﻿")
    words = text.strip().lstrip("﻿").split()
    if len(words) > 4:
        head = [normalize(w) for w in words[:4]]
        if head == ["بسم", "الله", "الرحمن", "الرحيم"]:
            return " ".join(words[4:])
    return text.strip().lstrip("﻿")


def main() -> None:
    req = urllib.request.Request(SRC, headers={"User-Agent": "IqraApp/1.0"})
    with urllib.request.urlopen(req, timeout=120) as resp:
        payload = json.loads(resp.read().decode("utf-8"))
    surahs = []
    total_ayahs = 0
    total_letters = 0
    for surah in payload["data"]["surahs"]:
        ayahs = []
        for ayah in surah["ayahs"]:
            text = ayah["text"]
            if ayah["numberInSurah"] == 1:
                text = strip_bismillah(surah["number"], text)
            letters = count_letters(text)
            ayahs.append({"t": text, "l": letters})
            total_letters += letters
        total_ayahs += len(ayahs)
        name = surah["name"].replace("سُورَةُ ", "").strip()
        surahs.append({"n": surah["number"], "name": name, "ayahs": ayahs})
    assert len(surahs) == 114, len(surahs)
    assert total_ayahs == 6236, total_ayahs
    data = {
        "source": "AlQuran Cloud quran-uthmani (Tanzil Uthmani text)",
        "total_ayahs": total_ayahs,
        "total_letters": total_letters,
        "surahs": surahs,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with gzip.open(OUT, "wt", encoding="utf-8") as fh:
        json.dump(data, fh, ensure_ascii=False, separators=(",", ":"))
    print(f"surahs=114 ayahs={total_ayahs} letters={total_letters} -> {OUT} ({OUT.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
