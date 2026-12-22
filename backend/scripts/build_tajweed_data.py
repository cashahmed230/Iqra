"""بناء بيانات التجويد الملوّن + حدود صفحات المصحف (604) والأجزاء.

المصدر: AlQuran Cloud API — edition «quran-tajweed» (نص عثماني بعلامات تجويد
بصيغة [h:..[..]) وmeta (مراجع بداية كل صفحة وجزء). يُجلب مرة واحدة وقت البناء
ويُحفظ مضغوطًا في data/tajweed.json.gz، والخادم يخدمه من عنده بعد كده.
"""
import gzip
import json
import urllib.request
from pathlib import Path

BASE = Path(__file__).resolve().parent.parent


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "iqra-build/1.0"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.load(r)


def main():
    edition = get("https://api.alquran.cloud/v1/quran/quran-tajweed")["data"]
    meta = get("https://api.alquran.cloud/v1/meta")["data"]
    page_refs = [(r["surah"], r["ayah"]) for r in meta["pages"]["references"]]
    juz_refs = [(r["surah"], r["ayah"]) for r in meta["juzs"]["references"]]
    hizb_q_refs = [(r["surah"], r["ayah"]) for r in meta["hizbQuarters"]["references"]]
    assert len(page_refs) == 604, len(page_refs)
    assert len(juz_refs) == 30, len(juz_refs)
    assert len(hizb_q_refs) == 240, len(hizb_q_refs)

    with gzip.open(BASE / "data" / "quran.json.gz", "rt", encoding="utf-8") as fh:
        quran = json.load(fh)
    counts = {s["n"]: len(s["ayahs"]) for s in quran["surahs"]}

    def locate(refs, surah, ayah):
        # أكبر مرجع <= (surah, ayah) — بحث خطي بسيط وقت البناء فقط
        n = 1
        for i, (s, a) in enumerate(refs, 1):
            if (s, a) <= (surah, ayah):
                n = i
            else:
                break
        return n

    surahs = []
    total = 0
    for s in edition["surahs"]:
        assert len(s["ayahs"]) == counts[s["number"]], (s["number"], len(s["ayahs"]))
        ayahs = []
        for a in s["ayahs"]:
            ayahs.append({
                "tj": a["text"],
                "p": locate(page_refs, s["number"], a["numberInSurah"]),
                "j": locate(juz_refs, s["number"], a["numberInSurah"]),
                "hq": locate(hizb_q_refs, s["number"], a["numberInSurah"]),
            })
            total += 1
        surahs.append(ayahs)
    assert total == 6236, total

    out = {
        "source": "AlQuran Cloud quran-tajweed edition + meta (pages/juzs/hizbQuarters)",
        "page_refs": page_refs,
        "surahs": surahs,
    }
    path = BASE / "data" / "tajweed.json.gz"
    with gzip.open(path, "wt", encoding="utf-8") as fh:
        json.dump(out, fh, ensure_ascii=False, separators=(",", ":"))
    print("ayahs:", total, "file:", path, path.stat().st_size, "bytes")
    print("sample 2:2:", surahs[1][1])
    print("last ayah page/juz:", surahs[113][-1]["p"], surahs[113][-1]["j"])


if __name__ == "__main__":
    main()
