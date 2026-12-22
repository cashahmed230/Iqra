#!/usr/bin/env python3
"""Build the editable-text catalog from the actual app/web/server code.

The catalog contains full UI strings/templates plus their visible text
segments. Segments make DOM text nodes and concatenated Android labels
editable too. Quran text, surah names, user/admin-authored content and
technical identifiers are intentionally not extracted.
"""
from __future__ import annotations

import hashlib
import json
import re
from pathlib import Path

ROOT = Path.home() / "workspace" / "iqra"
OUT = ROOT / "backend" / "data" / "texts_catalog.json"
ARABIC = re.compile(r"[\u0600-\u06ff]")
PLACEHOLDER = "{…}"

SOURCES = [
    ("android/app/src/main/java/com/iqra/app/MainActivity.kt", "التحميل والدخول والشرح"),
    ("android/app/src/main/java/com/iqra/app/ui/Screens.kt", "حسابي والسحب والترتيب والإعدادات"),
    ("android/app/src/main/java/com/iqra/app/ui/AdminScreen.kt", "لوحة الأدمن"),
    ("android/app/src/main/java/com/iqra/app/ui/ReadingScreen.kt", "القراءة والمصحف"),
    ("android/app/src/main/java/com/iqra/app/ui/Components.kt", "الشريط العلوي والمكونات"),
    ("android/app/src/main/java/com/iqra/app/AppState.kt", "رسائل عامة"),
    ("android/app/src/main/java/com/iqra/app/Notifier.kt", "الإشعارات"),
    ("android/app/src/main/java/com/iqra/app/Models.kt", "الوقت والحالة"),
    ("android/app/src/main/java/com/iqra/app/Api.kt", "رسائل عامة"),
    ("android/app/src/main/java/com/iqra/app/Theme.kt", "الإعدادات والأشكال"),
    ("backend/static/index.html", "التحميل والدخول"),
    ("backend/static/app.js", "الموقع"),
    ("backend/app.py", "رسائل الخادم والإشعارات"),
]

WEB_FUNCTION_GROUPS = [
    ("viewAuth", "الدخول وإنشاء الحساب"),
    ("maybeOnboarding", "الشرح"),
    ("viewReading", "القراءة والمصحف"),
    ("paintWords", "القراءة والمصحف"),
    ("toggleListen", "القراءة والمصحف"),
    ("viewWallet", "حسابي والسحب"),
    ("myWdHtml", "حسابي والسحب"),
    ("proofsHtml", "حسابي والسحب"),
    ("viewLeaderboard", "الترتيب"),
    ("lbRender", "الترتيب"),
    ("viewSettings", "الإعدادات"),
    ("viewBroadcasts", "الإشعارات"),
    ("bcRender", "الإشعارات"),
    ("admin", "لوحة الأدمن"),
    ("userDetailHtml", "لوحة الأدمن"),
    ("loadUserDetail", "لوحة الأدمن"),
    ("renderHeader", "الشريط العلوي والمكونات"),
    ("renderTabs", "الشريط العلوي والمكونات"),
]


def strip_comments(text: str, hash_comments: bool = False) -> str:
    """Remove comments while preserving strings and line positions."""
    out: list[str] = []
    i = 0
    state = None  # ', ", `, triple
    while i < len(text):
        ch = text[i]
        nxt = text[i + 1] if i + 1 < len(text) else ""
        if state:
            out.append(ch)
            if ch == "\\" and state != "`" and i + 1 < len(text):
                out.append(text[i + 1])
                i += 2
                continue
            if state == '"""' and text.startswith('"""', i):
                out.extend('""')
                i += 3
                state = None
                continue
            if ch == state:
                state = None
            i += 1
            continue
        if text.startswith('"""', i):
            state = '"""'
            out.append('"""')
            i += 3
            continue
        if ch in ("'", '"', "`"):
            state = ch
            out.append(ch)
            i += 1
            continue
        if ch == "/" and nxt == "/":
            while i < len(text) and text[i] != "\n":
                out.append(" ")
                i += 1
            continue
        if ch == "/" and nxt == "*":
            out.extend("  ")
            i += 2
            while i < len(text) and not text.startswith("*/", i):
                out.append("\n" if text[i] == "\n" else " ")
                i += 1
            if i < len(text):
                out.extend("  ")
                i += 2
            continue
        if hash_comments and ch == "#":
            while i < len(text) and text[i] != "\n":
                out.append(" ")
                i += 1
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def decode_escapes(value: str) -> str:
    replacements = {
        r"\n": "\n", r"\t": "\t", r"\r": "\r", r'\"': '"', r"\'": "'",
        r"\\": "\\", r"\$": "$",
    }
    for old, new in replacements.items():
        value = value.replace(old, new)
    value = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m.group(1), 16)), value)
    return value


def template_to_pattern(value: str, language: str) -> str:
    value = decode_escapes(value)
    if language in ("js", "python"):
        # ${...} / f-string {...}; nested braces are rare in UI strings.
        value = re.sub(r"\$\{[^{}]*\}", PLACEHOLDER, value)
        if language == "python":
            value = re.sub(r"\{[a-zA-Z_][^{}]*\}", PLACEHOLDER, value)
    if language == "kotlin":
        value = re.sub(r"\$\{[^{}]*\}", PLACEHOLDER, value)
        value = re.sub(r"\$[a-zA-Z_][a-zA-Z0-9_]*", PLACEHOLDER, value)
    return value


def extract_literals(text: str, language: str):
    """Yield (start, pattern) for string/template literals."""
    i = 0
    while i < len(text):
        if text.startswith('"""', i) or text.startswith("'''", i):
            quote = text[i:i + 3]
            end = text.find(quote, i + 3)
            if end < 0:
                break
            if language != "python":
                yield i, template_to_pattern(text[i + 3:end], language)
            i = end + 3
            continue
        ch = text[i]
        if ch in ("'", '"', "`"):
            start = i
            i += 1
            buf: list[str] = []
            depth = 0
            while i < len(text):
                c = text[i]
                if c == "\\" and i + 1 < len(text):
                    buf.append(text[i:i + 2])
                    i += 2
                    continue
                if ch == "`" and text.startswith("${", i):
                    depth += 1
                    buf.append("${")
                    i += 2
                    continue
                if ch == "`" and depth and c == "}":
                    depth -= 1
                    buf.append(c)
                    i += 1
                    continue
                if c == ch and depth == 0:
                    i += 1
                    break
                if c == "\n" and ch != "`":
                    break
                buf.append(c)
                i += 1
            yield start, template_to_pattern("".join(buf), language)
            continue
        i += 1


def clean_candidate(value: str) -> str | None:
    value = value.replace("\r\n", "\n")
    # HTML entities that become visible text.
    value = (value.replace("&nbsp;", " ").replace("&amp;", "&")
             .replace("&quot;", '"').replace("&#39;", "'"))
    value = re.sub(r"[ \t]+", " ", value)
    value = re.sub(r"\n{3,}", "\n\n", value).strip()
    if len(value) < 2 or len(value) > 1200:
        return None
    if not ARABIC.search(value):
        allowed = {"LV", "Vodafone Cash", "01xxxxxxxxx", "010xxxxxxxx"}
        if value not in allowed:
            return None
    lowered = value.lower()
    technical = [
        "http://", "https://", "/api/", "content-type", "application/json",
        "localstorage", "queryselector", "classname", "addEventListener".lower(),
        ".kt", ".js", ".css", ".html", ".png", ".webp", "mongodb", "bearer ",
        "select ", "insert ", "update ", "delete from", "create table",
    ]
    if any(token in lowered for token in technical):
        return None
    if re.fullmatch(r"[a-z0-9_./:#?=&%+-]+", value):
        return None
    if "<" in value or ">" in value:
        return None
    if re.search(r"[a-z]+_[a-z]+", value):
        return None
    if "ٱ" in value or "بِسْمِ" in value:
        return None
    if value in {"الله", "لله", "بالله", "والله", "فالله", "تالله", "اللهم", "فلله", "ولله"}:
        return None
    if value.count("{") or value.count("}"):
        # Only our placeholder braces may remain.
        rest = value.replace(PLACEHOLDER, "")
        if "{" in rest or "}" in rest:
            return None
    if any(token in value for token in ("=>", "===", "!==", "&&", "||", "function ", "return ")):
        return None
    if value.startswith((".", "#", "--")) and " " not in value:
        return None
    # Pure format / punctuation / numbers are values, not editable words.
    if not re.search(r"[A-Za-z\u0600-\u06ff]", value):
        return None
    return value


def segments_of(value: str):
    # Split templates and HTML into the exact visible text pieces.
    pieces = re.split(r"\{…\}|<[^>]+>", value)
    for piece in pieces:
        piece = clean_candidate(piece)
        if piece and len(piece) >= 3 and ARABIC.search(piece):
            yield piece


def web_group_at(text: str, pos: int) -> str:
    before = text[:pos]
    matches = list(re.finditer(r"(?:async\s+)?function\s+([A-Za-z0-9_]+)", before))
    if not matches:
        return "الموقع"
    name = matches[-1].group(1)
    for prefix, group in WEB_FUNCTION_GROUPS:
        if name.startswith(prefix):
            return group
    return "الموقع"


def main() -> None:
    entries: dict[str, dict] = {}

    def add(raw: str, group: str, source: str) -> None:
        value = clean_candidate(raw)
        if not value:
            for segment in segments_of(raw):
                seg = entries.setdefault(segment, {"default": segment, "groups": set(), "sources": set()})
                seg["groups"].add(group)
                seg["sources"].add(source)
            return
        item = entries.setdefault(value, {"default": value, "groups": set(), "sources": set()})
        item["groups"].add(group)
        item["sources"].add(source)
        for segment in segments_of(value):
            seg = entries.setdefault(segment, {"default": segment, "groups": set(), "sources": set()})
            seg["groups"].add(group)
            seg["sources"].add(source)

    for relative, group in SOURCES:
        path = ROOT / relative
        if not path.exists():
            continue
        text = path.read_text(encoding="utf-8", errors="ignore")
        if relative.endswith(".html"):
            # Visible text nodes and accessibility/placeholder attributes.
            for match in re.finditer(r">([^<]+)<", text):
                add(match.group(1), group, relative)
            for match in re.finditer(r'(?:title|placeholder|aria-label|alt)="([^"]+)"', text):
                add(match.group(1), group, relative)
            continue
        language = "kotlin" if relative.endswith(".kt") else "js" if relative.endswith(".js") else "python"
        clean = strip_comments(text, hash_comments=language == "python")
        literals = list(extract_literals(clean, language))
        # Merge adjacent literal concatenations: "a" + "b".
        merged: list[tuple[int, str]] = []
        for pos, value in literals:
            if merged:
                prev_pos, prev_value = merged[-1]
                between = clean[prev_pos:pos]
                # The previous literal itself is in `between`; only merge
                # when the tail after its closing quote is whitespace/+.
                tail = re.search(r'["\'`]\s*\+\s*$', between)
                if tail and ARABIC.search(prev_value + value):
                    merged[-1] = (prev_pos, prev_value + value)
                    continue
            merged.append((pos, value))
        for pos, value in merged:
            actual_group = web_group_at(clean, pos) if relative.endswith("app.js") else group
            add(value, actual_group, relative)

    # A few visible labels are assembled in code or come from config defaults.
    extras = [
        ("إقرأ", "الشريط العلوي والمكونات"),
        ("LV", "الشريط العلوي والمكونات"),
        ("Vodafone Cash", "حسابي والسحب"),
        ("فودافون كاش", "حسابي والسحب"),
        ("تدبّر القرآن… ما تقراش وخلاص", "التحميل والدخول والشرح"),
        ("نيتك تقرأ لربنا، والمكافأة دعم وتحفيز ليك على الاستمرار", "التحميل والدخول والشرح"),
        ("بنجهّز المصحف…", "التحميل والدخول والشرح"),
        ("بنجهّز محرك التلاوة…", "التحميل والدخول والشرح"),
        ("جاهز", "التحميل والدخول والشرح"),
        ("الكلمات", "لوحة الأدمن"),
        ("حذف الكل", "لوحة الأدمن"),
        ("أكتر من يوم", "لوحة الأدمن"),
        ("أكتر من شهر", "لوحة الأدمن"),
        ("الليفل بالظبط", "لوحة الأدمن"),
        ("خليه ليفل كده", "لوحة الأدمن"),
    ]
    for value, group in extras:
        add(value, group, "extras")

    catalog_entries = []
    for value in sorted(entries, key=lambda v: (sorted(entries[v]["groups"])[0], v)):
        digest = hashlib.sha1(value.encode("utf-8")).hexdigest()[:12]
        groups = sorted(entries[value]["groups"])
        catalog_entries.append({
            "key": f"t_{digest}",
            "default": value,
            "group": groups[0],
            "groups": groups,
            "sources": sorted(entries[value]["sources"]),
        })
    catalog = {"entries": catalog_entries}

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(catalog, ensure_ascii=False, indent=1), encoding="utf-8")
    groups: dict[str, int] = {}
    for item in catalog_entries:
        groups[item["group"]] = groups.get(item["group"], 0) + 1
    print(f"catalog: {len(catalog_entries)} texts -> {OUT}")
    for group, count in sorted(groups.items()):
        print(f"  {group}: {count}")


if __name__ == "__main__":
    main()
