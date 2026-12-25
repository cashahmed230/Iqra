"""إقرأ v1.0 — الباك إند والموقع.

FastAPI + MongoDB (motor). العقد كما في SPEC.md حرفيًا، مع إضافات لا تكسره
(نص الآية في reading/next).
الأسرار من متغيرات البيئة فقط: MONGODB_URI, JWT_SECRET. الدخول بجوجل بس.
"""
import asyncio
import base64
import gzip
import hashlib
import hmac
import json
import os
import re
import io
import secrets
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import quote, urlparse
from zoneinfo import ZoneInfo

from bson import ObjectId
from fastapi import Depends, FastAPI, HTTPException, Query, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.responses import FileResponse, JSONResponse, Response
from motor.motor_asyncio import AsyncIOMotorClient
from pymongo import DeleteOne, UpdateOne
from pymongo.errors import DuplicateKeyError
from pydantic import BaseModel, Field

BASE = Path(__file__).resolve().parent
CAIRO = ZoneInfo("Africa/Cairo")
VERSION = "1.0.72"
PUBLIC_DOWNLOAD_URL = os.environ.get(
    "PUBLIC_DOWNLOAD_URL", "https://your-server.example.com/").strip()

MONGODB_URI = os.environ.get("MONGODB_URI", "")
JWT_SECRET = os.environ.get("JWT_SECRET", "")
# كابتشا Cloudflare Turnstile مخفية (أحمد 1.0.25): المفاتيح من
# أسرار الخادم فقط؛ بلا مفاتيح النظام نايم ولا يدعي حماية.
TURNSTILE_SITEKEY = os.environ.get("TURNSTILE_SITE_KEY") or os.environ.get("TURNSTILE_SITEKEY", "").strip()
TURNSTILE_SECRET = os.environ.get("TURNSTILE_SECRET_KEY", "") or os.environ.get("TURNSTILE_SECRET", "").strip()
# كابتشا Google reCAPTCHA v3 مخفية (أحمد 1.0.47، تجربة بدل
# Cloudflare اللي فرّغت الترتيب والمستخدمين): المفاتيح من أسرار
# الخادم فقط. بلا مفاتيح النظام نايم تمامًا: مفيش توكن مطلوب
# ومفيش حجب، فالترتيب والأدمن يشتغلوا. Cloudflare تمويه غير
# مفعل: ما فيش حارسها ولا توكنها في أي ريكوست.
RECAPTCHA_SITEKEY = os.environ.get("RECAPTCHA_SITE_KEY", "").strip()
RECAPTCHA_SECRET = os.environ.get("RECAPTCHA_SECRET_KEY", "").strip()

# folder = النسخة الخفيفة الأسرع (64/40kbps حيث وُجدت وتُحقّق منها
# فعليًا بأول وآخر آية — دراسة 04)، hq نسخة أعلى على EveryAyah،
# mirror مسار مرآة verses.quran.com، islamic معرّف Islamic Network
# 64kbps برقم الآية العالمي. كلها بدائل لنفس الآية عند فشل المصدر.
RECITERS = [
    {"id": "alafasy", "name": "مشاري راشد العفاسي", "folder": "Alafasy_64kbps",
     "hq": "Alafasy_128kbps", "mirror": "Alafasy", "islamic": "ar.alafasy"},
    {"id": "husary", "name": "محمود خليل الحصري", "folder": "Husary_64kbps",
     "hq": "Husary_128kbps", "islamic": "ar.husary"},
    {"id": "minshawy", "name": "محمد صديق المنشاوي", "folder": "Minshawy_Murattal_128kbps"},
    {"id": "sudais", "name": "عبد الرحمن السديس", "folder": "Abdurrahmaan_As-Sudais_64kbps",
     "hq": "Abdurrahmaan_As-Sudais_192kbps", "mirror": "Sudais"},
    {"id": "shatri", "name": "أبو بكر الشاطري", "folder": "Abu_Bakr_Ash-Shaatree_64kbps",
     "hq": "Abu_Bakr_Ash-Shaatree_128kbps", "mirror": "Shatri", "islamic": "ar.shaatree"},
    {"id": "ghamdi", "name": "سعد الغامدي", "folder": "Ghamadi_40kbps"},
    {"id": "maher", "name": "ماهر المعيقلي", "folder": "Maher_AlMuaiqly_64kbps",
     "islamic": "ar.mahermuaiqly"},
    {"id": "dossary", "name": "ياسر الدوسري", "folder": "Yasser_Ad-Dussary_128kbps"},
    {"id": "qatami", "name": "ناصر القطامي", "folder": "Nasser_Alqatami_128kbps"},
    {"id": "rifai", "name": "هاني الرفاعي", "folder": "Hani_Rifai_192kbps"},
    {"id": "abdulbasit", "name": "عبد الباسط عبد الصمد", "folder": "Abdul_Basit_Murattal_192kbps",
     "islamic": "ar.abdulbasitmurattal"},
    {"id": "shuraym", "name": "سعود الشريم", "folder": "Saood_ash-Shuraym_128kbps",
     "mirror": "Shuraym", "islamic": "ar.saoodshuraym"},
    {"id": "ayyoub", "name": "محمد أيوب", "folder": "Muhammad_Ayyoub_128kbps"},
    {"id": "fares", "name": "فارس عباد", "folder": "Fares_Abbad_64kbps"},
]
SHAPES = ["emerald", "night", "blossom", "ruby", "peach", "mint", "lilac", "classic", "gold", "paper", "sky", "rose", "violet", "sand", "minimal", "scheherazade", "lateef"]

DEFAULT_SETTINGS = {
    "reading_enabled": True,
    "withdraw_enabled": True,
    "leaderboard_enabled": True,
    "broadcasts_enabled": True,
    "ads_enabled": True,
    "registration_enabled": True,
    "maintenance_mode": False,
    "maintenance_message": "بنعمل صيانة سريعة، ارجع لنا كمان شوية يا بطل",
    "min_accuracy": 0.9,
    "daily_gem_cap": 0,  # صفر/فاضي في الأدمن = بلا حد يومي، الناس تجمع براحتها (أحمد 1.0.46)
    "gems_per_egp": 5000,
    "min_withdraw_gems": 25000,
    "level_gems": 10000,
    "earning_enabled": True,
    "daily_withdraw_egp_limit": 50,  # حد سحب الشخص في اليوم بالجنيه، صفر = بلا حد
    "max_accounts_per_device": 1,
    "support_whatsapp": "01000000000",  # رقم واتساب الدعم، الأدمن يغيّره في أي وقت
    # مهمة مجدولة (أحمد 1.0.46): تذكير يومي عشوائي جوه مدى ساعات
    "scheduled_reminder_enabled": False,
    "scheduled_reminder_title": "قيام الليل",
    "scheduled_reminder_body": "قوم صلّي ركعتين واقرأ وردك، ربنا يتقبل منك",
    "scheduled_reminder_start_hour": 1,
    "scheduled_reminder_end_hour": 5,
    # مهام مجدولة متعددة (أحمد 1.0.48): الأدمن يضيف ويحذف ويكتب
    # براحته، وكل مهمة ليها مفتاحها ومدى ساعاتها صباحي/مسائي.
    # القائمة الفاضية هنا افتراضي بس؛ المهمة القديمة الواحدة بتتهاجر
    # لقائمة من عنصر واحد عند القراءة لو مفيش قائمة محفوظة.
    "scheduled_tasks": [],
}

# ---------------- بيانات القرآن ----------------
with gzip.open(BASE / "data" / "quran.json.gz", "rt", encoding="utf-8") as fh:
    QURAN = json.load(fh)
SURAHS = {s["n"]: s for s in QURAN["surahs"]}
AYAH_COUNTS = {s["n"]: len(s["ayahs"]) for s in QURAN["surahs"]}

# تجويد ملوّن + حدود صفحات المصحف (604) من AlQuran Cloud — ملف مبني مرة واحدة
# بسكربت scripts/build_tajweed_data.py. لو غاب، الموقع يشتغل بالنص العادي.
try:
    with gzip.open(BASE / "data" / "tajweed.json.gz", "rt", encoding="utf-8") as fh:
        _TAJWEED = json.load(fh)
    TAJWEED = _TAJWEED["surahs"]
    PAGE_REFS = [tuple(r) for r in _TAJWEED["page_refs"]]
except Exception:
    TAJWEED, PAGE_REFS = None, []



# ---------------- كلمات البرنامج القابلة للتعديل من الأدمن ----------------
# الكتالوج مولّد من نصوص الواجهة/الخادم الظاهرة فعليًا في الكود
# (tools/build_text_catalog.py). الافتراضي هنا دائمًا متاح: لو ملف
# الكتالوج أو تعديل محفوظ تالف، البرنامج يكمل بالنصوص الأصلية.
# نص القرآن وأسماء السور ومحتوى إذاعات/رسائل الأدمن ليست في الكتالوج.
try:
    with open(BASE / "data" / "texts_catalog.json", encoding="utf-8") as fh:
        _TEXT_CATALOG_RAW = json.load(fh)
    TEXT_CATALOG = {
        str(e["key"]): e for e in _TEXT_CATALOG_RAW.get("entries", [])
        if isinstance(e, dict) and e.get("key") and e.get("default")
    }
except Exception:
    TEXT_CATALOG = {}


DEFAULT_BOOT_PHRASES = [
    "تدبّر القرآن… ما تقراش وخلاص",
    "نيتك تقرأ لربنا، والمكافأة دعم وتحفيز ليك على الاستمرار",
    "كل حرف بتقراه بصدق له أجر، فخلي قلبك حاضر مع كل آية",
    "القرآن نور وهداية، اقرأ على مهلك وافهم المعنى",
    "آية واحدة بتدبر ممكن تغيّر يومك كله",
    "خلي نيتك رضا ربنا، وكل حاجة تانية تيجي بعده",
    "اقرأ وكأن الآيات بتكلمك أنت، لأنها فعلًا رسالة ليك",
    "الاستمرار القليل بصدق أحسن من الكتير من غير حضور قلب",
    "ربنا بيحب اللي يداوم على كتابه ولو بآيات قليلة كل يوم",
    "قبل ما تبدأ، جدد نيتك وخلي القراءة لربنا وحده",
]


def boot_phrases(settings: dict) -> list:
    raw = settings.get("boot_phrases") if isinstance(settings, dict) else None
    if isinstance(raw, list):
        phrases = [str(x).strip() for x in raw if isinstance(x, str) and str(x).strip()]
        if phrases:
            return phrases
    return list(DEFAULT_BOOT_PHRASES)


def text_overrides(settings: dict) -> dict:
    raw = settings.get("text_overrides") if isinstance(settings, dict) else None
    if not isinstance(raw, dict):
        return {}
    out = {}
    for key, value in raw.items():
        entry = TEXT_CATALOG.get(str(key))
        if entry and isinstance(value, str) and value.strip() and value != entry["default"]:
            out[str(key)] = {"default": entry["default"], "value": value}
    return out


def pruned_text_overrides(raw) -> dict:
    """تعديلات كلمات الأدمن الثابتة في Mongo (أحمد 1.0.56):
    اللي في الكتالوج الحالي ومختلف عن الافتراضي بس يفضل،
    والقديم والزائد (مفتاح اتشال من البرنامج أو رجع افتراضي)
    يتحذف من قاعدة البيانات نفسها فما يتراكمش ولا يرجع."""
    if not isinstance(raw, dict):
        return {}
    out = {}
    for key, value in raw.items():
        entry = TEXT_CATALOG.get(str(key))
        if entry and isinstance(value, str) and value.strip() \
                and value != entry["default"]:
            out[str(key)] = value
    return out


def transform_text(raw, settings: dict):
    """تطبيق تعديلات كلمات الأدمن على نص مولّد من الخادم نفسه."""
    if not isinstance(raw, str) or not raw:
        return raw
    overrides = text_overrides(settings)
    # الأطول أولًا حتى لا يسبق قالب قصير قالبًا أخص منه
    for item in sorted(overrides.values(), key=lambda x: -len(x["default"])):
        default, value = item["default"], item["value"]
        if raw == default:
            return value
        trimmed = raw.strip()
        if trimmed and trimmed == default:
            start = raw.index(trimmed)
            return raw[:start] + value + raw[start + len(trimmed):]
        if "{…}" not in default:
            continue
        pattern = "(.+?)".join(re.escape(part) for part in default.split("{…}"))
        match = re.fullmatch(pattern, raw, flags=re.S)
        if not match:
            continue
        result = value
        for i, captured in enumerate(match.groups(), 1):
            result = result.replace("{%d}" % i, captured)
        for captured in match.groups():
            result = result.replace("{…}", captured, 1)
        return result
    result = raw
    for item in sorted(overrides.values(), key=lambda x: -len(x["default"])):
        default, value = item["default"], item["value"]
        if "{…}" not in default and len(default) >= 4 and default in result:
            result = result.replace(default, value)
    return result


def ayah_info(surah: int, ayah: int) -> dict:
    s = SURAHS[surah]
    a = s["ayahs"][ayah - 1]
    info = {"surah": surah, "ayah": ayah, "surah_name": s["name"],
            "text": a["t"], "letters": a["l"], "ayahs_in_surah": len(s["ayahs"])}
    if TAJWEED:
        tj = TAJWEED[surah - 1][ayah - 1]
        hq = tj.get("hq")
        info.update({"tajweed": tj["tj"], "page": tj["p"], "juz": tj["j"],
                     "hizb_quarter": hq,
                     "hizb": (hq + 3) // 4 if hq else None})
    return info


def next_position(pos: dict) -> dict:
    surah, ayah, khatma = pos["surah"], pos["ayah"], pos.get("khatma", 1)
    if ayah < AYAH_COUNTS[surah]:
        return {"surah": surah, "ayah": ayah + 1, "khatma": khatma}
    if surah < 114:
        return {"surah": surah + 1, "ayah": 1, "khatma": khatma}
    return {"surah": 1, "ayah": 1, "khatma": khatma + 1}


TOTAL_AYAHS = sum(AYAH_COUNTS.values())
_AYAH_OFFSET = {}
_offset = 0
for _surah in range(1, 115):
    _AYAH_OFFSET[_surah] = _offset
    _offset += AYAH_COUNTS[_surah]


def valid_position(pos: dict) -> bool:
    try:
        surah, ayah, khatma = int(pos["surah"]), int(pos["ayah"]), int(pos.get("khatma", 1))
    except Exception:
        return False
    return 1 <= surah <= 114 and 1 <= ayah <= AYAH_COUNTS[surah] and khatma >= 1


def position_rank(pos: dict) -> int:
    """رتبة أحادية للموضع في ترتيب القراءة التسلسلي (للمقارنة للأمام فقط)"""
    return ((pos.get("khatma", 1) - 1) * TOTAL_AYAHS
            + _AYAH_OFFSET[pos["surah"]] + pos["ayah"] - 1)


# ---------------- قاعدة البيانات ----------------
client = AsyncIOMotorClient(MONGODB_URI) if MONGODB_URI else None
db = client.get_default_database() if client is not None else None
if db is None and client is not None:
    db = client["iqra"]
if client is not None and db is not None and db.name in ("admin", "test", ""):
    db = client["iqra"]

app = FastAPI(title="إقرأ", version=VERSION, docs_url=None, redoc_url=None, openapi_url=None)
app.add_middleware(GZipMiddleware, minimum_size=400)


class EncryptedEnvelopeMiddleware:
    """تشفير جسم الريكوست والرد AES-256-GCM (أحمد 1.0.48).

    طبقة فوق HTTPS: التطبيق يبعت {"enc": base64(iv+ciphertext)}
    بهيدر X-Enc: aesgcm1، والرد يرجع بنفس الشكل. المفتاح مشتق
    من توكن الجلسة نفسه فالخادم والتطبيق بس اللي يعرفوه، وIV
    عشوائي كل ريكوست فالجسم ما يتكررش شكله أبدًا، وAAD مربوط
    بالطريقة والمسار وnonce الجهاز فالجسم ما يتنقلش لريكوست
    تاني. بلا هيدر التشفير الريكوست يعدي عادي (صحة/إعدادات/
    دخول جوجل/صورة بروفايل)، فمفيش كسر لأي مسار قائم.
    """

    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope.get("type") != "http":
            await self.app(scope, receive, send)
            return
        headers = {k.decode("latin-1").lower(): v.decode("latin-1")
                   for k, v in scope.get("headers", [])}
        auth = headers.get("authorization", "")
        if auth.lower().startswith("bearer ") and scope.get("path", "").startswith("/api/") \
                and headers.get("x-enc") != "aesgcm1":
            # كل ريكوست مسجل لازم مشفر (إصلاح 1.0.49): مفيش سقوط
            # صامت لنص عادي لو التشفير فشل في التطبيق
            payload = json.dumps(
                {"detail": "طلبك ما اتأكدش، حاول تاني"},
                ensure_ascii=False).encode()
            await send({"type": "http.response.start", "status": 403,
                        "headers": [(b"content-type", b"application/json; charset=utf-8"),
                                    (b"content-length", str(len(payload)).encode())]})
            await send({"type": "http.response.body", "body": payload})
            return
        if (headers.get("x-enc") != "aesgcm1"
                or not auth.lower().startswith("bearer ")):
            await self.app(scope, receive, send)
            return
        token = auth[7:].strip()
        key = hashlib.sha256(
            f"iqra-enc-v1:{token}".encode()).digest()
        raw_path = scope.get("raw_path") or scope.get("path", "").encode()
        path = raw_path.decode("latin-1")
        if scope.get("query_string"):
            path += "?" + scope["query_string"].decode("latin-1")
        aad = (f"{scope.get('method', '')}\n{path}\n"
               f"{headers.get('x-device-nonce', '')}\n"
               f"{headers.get('x-app-version', '').strip()}\n"
               f"{headers.get('x-app-cert-sha256', '').strip().lower()}").encode()
        # قراءة الجسم المشفر وفكه قبل الراوتر
        body = b""
        while True:
            message = await receive()
            if message["type"] == "http.request":
                body += message.get("body", b"")
                if not message.get("more_body"):
                    break
            elif message["type"] == "http.disconnect":
                break
        if body:
            try:
                from cryptography.hazmat.primitives.ciphers.aead import AESGCM
                blob = base64.b64decode(json.loads(body)["enc"])
                plain = AESGCM(key).decrypt(blob[:12], blob[12:], aad)
            except Exception:
                payload = json.dumps(
                    {"detail": "طلبك ما اتأكدش، حاول تاني"},
                    ensure_ascii=False).encode()
                await send({"type": "http.response.start", "status": 403,
                            "headers": [
                                (b"content-type",
                                 b"application/json; charset=utf-8"),
                                (b"content-length",
                                 str(len(payload)).encode())]})
                await send({"type": "http.response.body", "body": payload})
                return
        else:
            plain = b""
        sent = False

        async def replay():
            nonlocal sent
            if not sent:
                sent = True
                return {"type": "http.request", "body": plain,
                        "more_body": False}
            return {"type": "http.disconnect"}

        # بلا gzip على JSON المشفر: ضغط النص المشفر ما بيكسبش حاجة
        scope = dict(scope)
        scope["headers"] = [
            (k, v) for k, v in scope.get("headers", [])
            if k.lower() not in (b"accept-encoding", b"content-length")]
        scope["headers"].append(
            (b"content-length", str(len(plain)).encode()))
        # التقاط الرد وتشفيره قبل ما يطلع
        start = None
        chunks = []

        async def capture(message):
            nonlocal start
            if message["type"] == "http.response.start":
                start = message
            elif message["type"] == "http.response.body":
                chunks.append(message.get("body", b""))

        await self.app(scope, replay, capture)
        resp_body = b"".join(chunks)
        resp_headers = [(k, v) for k, v in start.get("headers", [])
                        if k.lower() not in (b"content-length",
                                             b"content-encoding")]
        ctype = dict((k.lower(), v) for k, v in resp_headers).get(
            b"content-type", b"")
        if b"application/json" in ctype or not resp_body:
            from cryptography.hazmat.primitives.ciphers.aead import AESGCM
            iv = os.urandom(12)
            blob = iv + AESGCM(key).encrypt(
                iv, resp_body or b"{}", aad + b"\nresponse")
            payload = json.dumps(
                {"enc": base64.b64encode(blob).decode()}).encode()
            resp_headers = [(k, v) for k, v in resp_headers
                            if k.lower() != b"content-type"]
            resp_headers += [
                (b"content-type", b"application/json; charset=utf-8"),
                (b"x-enc-response", b"aesgcm1"),
                (b"content-length", str(len(payload)).encode())]
            await send({"type": "http.response.start",
                        "status": start["status"],
                        "headers": resp_headers})
            await send({"type": "http.response.body", "body": payload})
        else:
            resp_headers.append(
                (b"content-length", str(len(resp_body)).encode()))
            await send({"type": "http.response.start",
                        "status": start["status"],
                        "headers": resp_headers})
            await send({"type": "http.response.body", "body": resp_body})


app.add_middleware(EncryptedEnvelopeMiddleware)

# ---- توقيع ريكوستات الجهاز (أحمد 1.0.25): EC P-256 + منع إعادة ----
_SIGN_EXEMPT = {"/api/health", "/api/config", "/health",
                "/api/auth/google",
                "/api/me/device-key"}

_device_key_cache: dict = {}   # username -> (pub, bound_device, expires_at)
_seen_nonces: dict = {}
_login_hits: dict = {}   # حد محاولات دخول جوجل لكل IP        # digest -> expires_at (منع إعادة، بلا رحلة قاعدة بيانات)
_account_mutation_lock = asyncio.Lock()  # تسجيل/حذف حساب بلا سباق على ربط الجهاز


@app.middleware("http")
async def mutation_serialization_guard(request: Request, call_next):
    """كل كتابة API تتسلسل مع حذف مستخدم وتسجيل حساب (1.0.70).

    من غير ده طلب قراءة/سحب/إشعار كان شغال لحظة الحذف ممكن يكتب
    بعد آخر مسحة ويترك بيانات يتيمة بنفس البريد. طلبات القراءة
    والاستطلاع بره القفل فالسلاسة تفضل، والدخول والحذف بياخدوا
    القفل بنفسهم حوالين جزء قاعدة البيانات بس.
    """
    path = request.url.path
    if (request.method in ("POST", "PUT", "PATCH", "DELETE")
            and path.startswith("/api/")
            and path != "/api/auth/google"
            and not path.endswith("/delete-user")):
        async with _account_mutation_lock:
            return await call_next(request)
    return await call_next(request)


@app.middleware("http")
async def app_integrity_guard(request: Request, call_next):
    # حماية كسر التوقيع (أحمد 1.0.37): بصمة شهادة مش أصلية تترفض.
    # حد صريح: البصمة بتتبعت من التطبيق، فنسخة معدلة على جهاز
    # مروت ممكن تزورها؛ دي طبقة فوق توقيع الجهاز والكابتشا،
    # ومفيش حماية مطلقة.
    path = request.url.path
    # صورة البروفايل المرفوعة عامة أصلًا وبتتجاب بـ<img>/NetImage
    # من غير هيدرز تطبيق؛ إعفاؤها زي حارسَي التوقيع والكابتشا
    # (سبب إن الصورة المرفوعة ما ظهرتش وفضلت الافتراضية 1.0.47)
    if (path.startswith("/api/") and path not in ("/api/health", "/api/config")
            and not (request.method == "GET" and "/avatar" in path)):
        cert = request.headers.get("x-app-cert-sha256", "").strip().lower()
        version = request.headers.get("x-app-version", "").strip()
        def parts(x):
            try: return tuple(int(i) for i in x.split("."))
            except Exception: return (0,)
        original = ""
        if cert != original:
            return JSONResponse(status_code=403, content={
                "detail": "انت عملت حاجة غلط، حمّل النسخة الأصلية",
                "tampered": True})
    return await call_next(request)

@app.middleware("http")
async def forced_update_guard(request: Request, call_next):
    # تحديث إجباري: نسخة أقدم من المنشورة تتقفل (البيانات محفوظة)
    v = request.headers.get("x-app-version", "").strip()
    if (request.url.path.startswith("/api/")
            and request.url.path not in ("/api/health", "/api/config")
            and not (request.method == "GET" and "/avatar" in request.url.path)):
        def parts(x):
            try:
                t = tuple(int(i) for i in x.split("."))
                return t + (0,) * (3 - len(t))
            except Exception: return (0, 0, 0)
        # نفس الإصدار الحالي بس يدخل، أي قديم أو مختلف يقف إجباري
        if parts(v) != parts(VERSION):
            return JSONResponse({"detail": "تم تحديث التطبيق، حدّث التطبيق",
                                 "update_required": True, "version": VERSION},
                                status_code=426)
    return await call_next(request)


@app.middleware("http")
async def device_signature_guard(request: Request, call_next):
    path = request.url.path
    if (request.method == "OPTIONS" or path in _SIGN_EXEMPT
            or not path.startswith("/api/")
            or (request.method == "GET" and "/avatar" in path)):
        return await call_next(request)
    auth = request.headers.get("authorization", "")
    username = parse_token(auth[7:].strip()) if auth.lower().startswith("bearer ") else None
    if not username or db is None:
        return await call_next(request)  # المصادقة نفسها هترفض
    # ربط الجهاز يتحقق قبل التوقيع (أحمد 1.0.52): الجهاز القديم
    # كان بياخد 403 توقيع لأن مفتاح الجديد كتب فوق مفتاحه، فالتطبيق
    # ما بيطردهوش لشاشة الدخول ويفضل معلّق شكليًا. دلوقتي 401
    # صريحة في الاستطلاع فبيعمل تسجيل خروج ويرجع للدخول.
    try:
        _tok = auth[7:].strip()
        tok_dev = json.loads(base64.urlsafe_b64decode(
            _tok.split(".")[1] + "=" * (-len(_tok.split(".")[1]) % 4))).get("dev") or ""
    except Exception:
        tok_dev = ""
    cached = _device_key_cache.get(username)
    if cached and len(cached) == 3 and cached[2] > time.time():
        pub, bound = cached[0], cached[1]
    else:
        user = await db.users.find_one(
            {"_id": username}, {"device_public_key": 1, "bound_device": 1})
        pub = (user or {}).get("device_public_key")
        bound = (user or {}).get("bound_device") or ""
        _device_key_cache[username] = (pub, bound, time.time() + 300)
    if not bound or tok_dev != bound:
        return JSONResponse(status_code=401, content={
            "detail": "الحساب اتفتح على جهاز تاني، سجّل دخولك من جديد",
            "device_mismatch": True})
    if not pub:
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، سجّل دخولك تاني", "device_key_required": True})
    ts = request.headers.get("x-device-timestamp", "")
    nonce = request.headers.get("x-device-nonce", "")
    signature = request.headers.get("x-device-signature", "")
    body = await request.body()
    # سبب فراغ الترتيب والمستخدمين في 1.0.25: التطبيق بيوقّع على المسار
    # كاملًا بعلامة الاستفهام (?period=daily) والخادم كان بيتحقق من
    # المسار بس، فكل طلب فيه استعلام اترفض 403 والشاشة فضلت فاضية.
    # التحقق دلوقتي على نفس اللي اتوقّع: المسار + الاستعلام كاملًا.
    # التطبيق بيوقّع المسار المشفّر زي ما هو (%40 في البريد)؛ التحقق
    # على raw_path الخام مش path المفكوك، وإلا طلبات الأدمن على
    # مستخدم ببريده بتترفض 403 بصمت (سبب 1.0.40)
    raw = request.scope.get("raw_path") or path.encode()
    full_path = raw.decode("latin-1") + (("?" + request.url.query) if request.url.query else "")
    ok = False
    try:
        if abs(time.time() - int(ts)) <= 300 and nonce and signature:
            from cryptography.hazmat.primitives.asymmetric import ec
            from cryptography.hazmat.primitives import hashes, serialization
            from cryptography.exceptions import InvalidSignature
            key = serialization.load_der_public_key(base64.b64decode(pub))
            # رقم الإصدار وبصمة الشهادة جوه توقيع الجهاز (أحمد
            # 1.0.56): تغيير هيدر الإصدار لوحده يكسر التوقيع
            canonical = "\n".join([
                request.method, full_path, ts, nonce,
                hashlib.sha256(body).hexdigest(),
                request.headers.get("x-app-version", "").strip(),
                request.headers.get("x-app-cert-sha256", "").strip().lower(),
            ]).encode()
            try:
                key.verify(base64.b64decode(signature), canonical,
                           ec.ECDSA(hashes.SHA256()))
                # منع إعادة نفس الريكوست: النونس يستهلك بعد نجاح
                # التوقيع بس، في الذاكرة فلا رحلة قاعدة بيانات تبطئ
                digest = hashlib.sha256(nonce.encode()).hexdigest()
                now_ts = time.time()
                if len(_seen_nonces) > 20000:
                    for k in [k for k, exp in _seen_nonces.items() if exp < now_ts]:
                        del _seen_nonces[k]
                if _seen_nonces.get(digest, 0) > now_ts:
                    ok = False
                else:
                    _seen_nonces[digest] = now_ts + 360
                    ok = True
                    # نفس الريكوست ما يتعادش حتى بعد إعادة تشغيل
                    # الخادم: بصمة النونس محفوظة بفهرس فريد؛ خطأ
                    # قاعدة عابر ما يقفلش الاستخدام (الذاكرة شغالة)
                    # الحفظ في القاعدة للإجراءات المغيّرة بس؛ طلبات
                    # القراءة (استطلاع/ترتيب) منع إعادتها في الذاكرة
                    # فلا رحلة قاعدة بيانات تبطئ كل فحص (أحمد 1.0.49)
                    if request.method not in ("GET", "HEAD", "OPTIONS"):
                        try:
                            await db.request_nonces.insert_one(
                                {"_id": digest, "used_at": now()})
                        except DuplicateKeyError:
                            ok = False
                        except Exception:
                            pass
            except InvalidSignature:
                ok = False
    except Exception:
        ok = False
    if not ok:
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني"})
    return await call_next(request)

# ---- حماية reCAPTCHA: توكن ساعي لكل مستخدم في كل ريكوست ----
# Cloudflare Turnstile اتشالت خالص في 1.0.47 (تمويه غير مفعل،
# مفيش حارس ولا توكن) لأنها رجّعت فراغ الترتيب والمستخدمين.
# التجربة دلوقتي Google reCAPTCHA v3 مخفية: توكن واحد لكل
# مستخدم يتجدد كل ساعة وبيتبعت في كل ريكوست، والخادم يتحقق
# منه عند Google أول مرة بس (التوكن أصلًا لمرة واحدة ودقيقتين)
# ويربط بصمته بالمستخدم ساعة كاملة، فطلبات الفتح المتوازية ما
# تفرّغش الشاشات وكوتا Google ما تخلصش (تحقق واحد/مستخدم/ساعة).
# بلا مفاتيح Google على الخادم: مفيش حجب خالص. المعفي بوابات
# الإقلاع بس: صحة/إعدادات/دخول جوجل/تسجيل مفتاح الجهاز.
_RECAPTCHA_EXEMPT_PATHS = {"/api/health", "/api/config",
                           "/api/auth/google", "/api/me/device-key"}
_recaptcha_locks: dict = {}
_recaptcha_locks_guard = asyncio.Lock()


async def _recaptcha_lock(digest: str):
    async with _recaptcha_locks_guard:
        lock = _recaptcha_locks.get(digest)
        if lock is None:
            if len(_recaptcha_locks) > 5000:
                _recaptcha_locks.clear()
            lock = asyncio.Lock()
            _recaptcha_locks[digest] = lock
        return lock


def _recaptcha_siteverify(token: str, remoteip: str) -> bool:
    import urllib.parse, urllib.request
    data = urllib.parse.urlencode({
        "secret": RECAPTCHA_SECRET, "response": token,
        "remoteip": remoteip or "",
    }).encode()
    req = urllib.request.Request(
        "https://www.google.com/recaptcha/api/siteverify",
        data=data, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=8) as r:
            data = json.load(r)
            ok = bool(data.get("success"))
            score = data.get("score")
            if ok and isinstance(score, (int, float)) and score < 0.5:
                ok = False
            if ok and data.get("action") not in (None, "iqra_app"):
                ok = False
            if not ok:
                print("recaptcha reject:", data.get("error-codes"),
                      data.get("score"), data.get("action"), flush=True)
            return ok
    except Exception as e:
        print("recaptcha verify error:", type(e).__name__, flush=True)
        return False


@app.middleware("http")
async def recaptcha_guard(request: Request, call_next):
    path = request.url.path
    if (not (RECAPTCHA_SECRET and RECAPTCHA_SITEKEY)
            or request.method == "OPTIONS" or not path.startswith("/api/")
            or path in _RECAPTCHA_EXEMPT_PATHS
            or (request.method == "GET" and "/avatar" in path)):
        return await call_next(request)
    token = request.headers.get("x-recaptcha-token", "").strip()
    if not token or len(token) > 4096:
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني", "captcha_required": True})
    digest = hashlib.sha256(token.encode()).hexdigest()
    auth = request.headers.get("authorization", "")
    owner = parse_token(auth[7:].strip()) if auth.lower().startswith("bearer ") else None
    try:
        existing = await db.recaptcha_sessions.find_one({"_id": digest})
    except Exception:
        existing = None
    if existing and existing.get("expires_at") and existing["expires_at"] > now():
        bound = existing.get("owner")
        if bound and owner and bound != owner:
            return JSONResponse(status_code=403, content={
                "detail": "طلبك ما اتأكدش، حاول تاني", "captcha_required": True})
        if owner and not bound:
            try:
                await db.recaptcha_sessions.update_one(
                    {"_id": digest}, {"$set": {"owner": owner}})
            except Exception:
                pass
        return await call_next(request)
    async with await _recaptcha_lock(digest):
        try:
            existing = await db.recaptcha_sessions.find_one({"_id": digest})
        except Exception:
            existing = None
        if existing and existing.get("expires_at") and existing["expires_at"] > now():
            bound = existing.get("owner")
            if bound and owner and bound != owner:
                return JSONResponse(status_code=403, content={
                    "detail": "طلبك ما اتأكدش، حاول تاني", "captcha_required": True})
            return await call_next(request)
        ip = request.headers.get("x-forwarded-for", "").split(",")[0].strip() \
            or (request.client.host if request.client else "")
        if not await asyncio.to_thread(_recaptcha_siteverify, token, ip):
            return JSONResponse(status_code=403, content={
                "detail": "طلبك ما اتأكدش، حاول تاني", "captcha_required": True})
        try:
            await db.recaptcha_sessions.update_one(
                {"_id": digest},
                {"$set": {"owner": owner, "expires_at": now() + timedelta(hours=1)}},
                upsert=True)
        except Exception:
            pass
    return await call_next(request)


@app.middleware("http")
async def security_headers(request: Request, call_next):
    # هيدرز أمان (مراجعة صاحب أحمد 1.0.54): HSTS ومنع التأطير
    # والتخمين، وCSP على قد ما ينفع من غير كسر Monetag وصفحة
    # التحميل: صفحات الإعلان سكربتاتها من شبكة الإعلانات نفسها
    # فقيودها أخف، والـAPI JSON فقيوده أشد
    response = await call_next(request)
    path = request.url.path
    response.headers.setdefault(
        "Strict-Transport-Security", "max-age=31536000; includeSubDomains")
    response.headers.setdefault("X-Frame-Options", "DENY")
    response.headers.setdefault("X-Content-Type-Options", "nosniff")
    response.headers.setdefault(
        "Referrer-Policy", "strict-origin-when-cross-origin")
    response.headers.setdefault(
        "Permissions-Policy", "camera=(), microphone=(), geolocation=()")
    if path in ("/sw.js", "/iqra-sw.js"):
        csp = None  # ملف تحقق Monetag: CSP عليه يقيّد استيراداته
    elif path.startswith("/api/"):
        csp = "default-src 'none'; frame-ancestors 'none'; base-uri 'none'"
    elif path.startswith("/ad/"):
        csp = "frame-ancestors 'none'; object-src 'none'; base-uri 'self'"
    elif path in ("/captcha", "/recaptcha"):
        # صفحات كابتشا نايمة: فرعها يسمح بنطاقات Cloudflare وGoogle
        # عشان أي إعادة تشغيل ما تتكسرش بالـCSP العام
        csp = ("default-src 'self'; "
               "script-src 'self' 'unsafe-inline' https://challenges.cloudflare.com https://www.google.com https://www.gstatic.com; "
               "style-src 'unsafe-inline'; img-src 'self' data: https:; "
               "connect-src 'self' https:; frame-src https:; "
               "object-src 'none'; base-uri 'self'; frame-ancestors 'none'")
    else:
        # صفحة التحميل فيها سكربت Monetag بيحمّل من شبكته المتغيرة،
        # فالـCSP هنا حماية خفيفة (تأطير/object/base/مختلط) من غير
        # ما يموت ملء الإعلانات
        csp = ("default-src 'self'; "
               "script-src 'self' 'unsafe-inline' https:; "
               "style-src 'unsafe-inline' https:; img-src 'self' data: https:; "
               "font-src 'self' data: https:; media-src https: blob:; "
               "connect-src 'self' https: wss:; frame-src https:; "
               "worker-src 'self' blob: https:; "
               "object-src 'none'; base-uri 'self'; form-action 'self'; "
               "frame-ancestors 'none'")
    if csp:
        response.headers.setdefault("Content-Security-Policy", csp)
    return response


app.add_middleware(CORSMiddleware, allow_origins=["https://your-server.example.com"], allow_methods=["GET","POST","PUT","DELETE"], allow_headers=["Authorization","Content-Type","X-App-Version","X-App-Cert-Sha256","X-Turnstile-Token","X-Recaptcha-Token","X-Device-Timestamp","X-Device-Nonce","X-Device-Signature","X-Enc"])


def now() -> datetime:
    return datetime.now(timezone.utc)


def cairo_day_start(dt: datetime | None = None) -> datetime:
    local = (dt or now()).astimezone(CAIRO)
    return local.replace(hour=0, minute=0, second=0, microsecond=0).astimezone(timezone.utc)


# ---------------- JWT (الدخول بجوجل بس، أحمد 1.0.53) ----------------
def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def make_token(username: str, device_id: str = "", epoch: str = "") -> str:
    header = b64url(json.dumps({"alg": "HS256", "typ": "JWT"}).encode())
    payload = b64url(json.dumps(
        {"sub": username, "dev": device_id, "epoch": epoch,
         "iat": int(time.time()), "exp": int(time.time()) + 30 * 86400}).encode())
    sig = b64url(hmac.new(JWT_SECRET.encode(), f"{header}.{payload}".encode(), hashlib.sha256).digest())
    return f"{header}.{payload}.{sig}"


def parse_token(token: str) -> str | None:
    try:
        header, payload, sig = token.split(".")
        expected = b64url(hmac.new(JWT_SECRET.encode(), f"{header}.{payload}".encode(), hashlib.sha256).digest())
        if not hmac.compare_digest(sig, expected):
            return None
        data = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
        if data.get("exp", 0) < time.time():
            return None
        return data.get("sub")
    except Exception:
        return None


# ---------------- نماذج الطلبات ----------------
class AvatarIn(BaseModel):
    image_base64: str = Field(min_length=100, max_length=2_900_000)


class SettingsIn(BaseModel):
    theme: str | None = None
    shape: str | None = None
    reciter: str | None = None
    mushaf_dark: bool | None = None
    font: str | None = None
    mushaf_zoom: int | None = None


class CompleteIn(BaseModel):
    nonce: str | None = Field(default=None, max_length=256)
    khatma: int | None = Field(default=None, ge=1, le=100000)
    surah: int = Field(ge=1, le=114)
    ayah: int = Field(ge=1, le=300)
    accuracy: float = Field(ge=0, le=100)
    duration_ms: int = Field(ge=0, le=86_400_000)
    correct_letters: int | None = Field(default=None, ge=0, le=100_000)
    # حد طول مفتاح idempotency: UUID التطبيق ومفتاح الموقع أقصر من كده بكتير
    idempotency_key: str = Field(min_length=8, max_length=128)
    device_id: str = Field(default="", max_length=128)
    # محرك القراءة وتقرير التجويد (1.0.66): التقرير ملاحظات
    # بس، وما يأثرش في قبول الإتمام ولا الجواهر ولا الموضع.
    engine: str = Field(default="lite", max_length=16)
    tajweed: dict | None = None


class SyncPositionIn(BaseModel):
    surah: int
    ayah: int
    khatma: int = 1


class WithdrawIn(BaseModel):
    phone: str
    amount_gems: int


class BanIn(BaseModel):
    banned: bool


class DeleteUserIn(BaseModel):
    confirm_email: str = Field(min_length=3, max_length=254)
    expected_user_id: int = Field(ge=1)


class GemsIn(BaseModel):
    delta: int
    reason: str = ""


class LevelIn(BaseModel):
    delta: int


class LevelSetIn(BaseModel):
    level: int = Field(ge=0, le=100_000)


class BroadcastDeleteIn(BaseModel):
    scope: str = Field(pattern="^(all|older_day|older_month)$")


class BroadcastIn(BaseModel):
    title: str = Field(default="", max_length=200)
    body: str = Field(max_length=2000)
    image_url: str = Field(default="", max_length=500)
    link_url: str = Field(default="", max_length=500)
    duration: str = "forever"  # hour | day | month | forever
    target_username: str = Field(default="", max_length=254)


# ---------------- مساعدات ----------------
_settings_cache: dict | None = None
_settings_cache_at: float = 0.0
_SETTINGS_TTL_S = 30.0


def sanitize_scheduled_tasks(raw) -> list:
    """مهام مجدولة متعددة (أحمد 1.0.48): قائمة نظيفة بحد أقصى 50،
    كل مهمة عنوان ونص ومدى ساعات 0-23 ومفتاح تشغيل خاص بيها."""
    tasks = []
    if not isinstance(raw, list):
        return tasks
    seen_ids = set()
    for item in raw[:50]:
        if not isinstance(item, dict):
            continue
        task_id = str(item.get("id") or "").strip()[:64]
        if not task_id or task_id in seen_ids:
            task_id = secrets.token_urlsafe(9)
        seen_ids.add(task_id)
        def _hour(key, default):
            try:
                return max(0, min(23, int(item.get(key, default))))
            except Exception:
                return default
        tasks.append({
            "id": task_id,
            "title": str(item.get("title") or "").strip()[:80],
            "body": str(item.get("body") or "").strip()[:300],
            "start_hour": _hour("start_hour", 1),
            "end_hour": _hour("end_hour", 5),
            "enabled": bool(item.get("enabled", True)),
        })
    return tasks


async def get_settings() -> dict:
    """إعدادات مكاشة 30 ثانية؛ تعديل الأدمن يبطل الكاش فورًا."""
    global _settings_cache, _settings_cache_at
    if _settings_cache is not None and time.time() - _settings_cache_at < _SETTINGS_TTL_S:
        return dict(_settings_cache)
    doc = await db.settings.find_one({"_id": "app"})
    merged = dict(DEFAULT_SETTINGS)
    if doc:
        merged.update({k: v for k, v in doc.items() if k != "_id"})
    # أرضيات حماية لا تنزل عنها الإعدادات المحفوظة القديمة
    try: merged["min_accuracy"] = max(0.8, min(1.0, float(merged.get("min_accuracy") or 0.9)))
    except Exception: merged["min_accuracy"] = 0.9
    # حد جواهر اليوم: صفر محفوظ = بلا حد فعليًا وما يرجعش 50000
    # (كان ده سبب إن الخانة الفاضية ترجع 50,000 بعد الحفظ)
    try: merged["daily_gem_cap"] = max(0, int(merged.get("daily_gem_cap") or 0))
    except Exception: merged["daily_gem_cap"] = 0
    # مهام مجدولة متعددة: لو مفيش قائمة محفوظة أصلًا، المهمة
    # القديمة الواحدة (1.0.46) تتهاجر عنصرًا واحدًا بنفس قيمها؛
    # قائمة محفوظة فاضية = الأدمن حذف الكل، ما ترجعش القديمة.
    if doc is None or "scheduled_tasks" not in doc:
        merged["scheduled_tasks"] = sanitize_scheduled_tasks([{
            "id": "legacy-1",
            "title": merged.get("scheduled_reminder_title") or "قيام الليل",
            "body": merged.get("scheduled_reminder_body") or "",
            "start_hour": merged.get("scheduled_reminder_start_hour", 1),
            "end_hour": merged.get("scheduled_reminder_end_hour", 5),
            "enabled": bool(merged.get("scheduled_reminder_enabled", False)),
        }])
    else:
        merged["scheduled_tasks"] = sanitize_scheduled_tasks(
            merged.get("scheduled_tasks"))
    _settings_cache, _settings_cache_at = merged, time.time()
    return dict(merged)


def invalidate_settings_cache():
    global _settings_cache
    _settings_cache = None


def level_of(total_gems: int, settings: dict, level_bonus: int = 0) -> tuple[int, int]:
    per = int(settings.get("level_gems", 10000)) or 10000
    # الليفل الطبيعي من جواهر القراءة، وتعديل الأدمن اليدوي (level_bonus)
    # منفصل تمامًا عن الرصيد: يزوّد/يرجّع ليفل من غير ما يمس الجواهر.
    return max(0, total_gems // per + int(level_bonus or 0)), total_gems % per


def egp_of(gems: int, settings: dict) -> float:
    per = float(settings.get("gems_per_egp", 5000) or 5000)
    if per <= 0:
        per = 5000.0
    return round(gems / per, 2)


def avatar_url(username: str, version, google_picture: str = "") -> str | None:
    # صورة رفعها المستخدم بنفسه الأول، وبعدها صورة حساب جوجل
    # الافتراضية تلقائيًا (أحمد 1.0.46)، ولو مفيش الاتنين يظهر
    # أول حرف من الاسم في التطبيق.
    try:
        version_int = int(version) if version else 0
    except Exception:
        version_int = 0
    if version_int:
        return f"/api/users/{quote(username, safe='')}/avatar?v={version_int}"
    pic = (google_picture or "").strip()
    return pic if pic.startswith("https://") else None


def display_name_of(user: dict) -> str:
    name = str(user.get("display_name") or user.get("name") or "").strip()
    if name and name != user.get("username"):
        return name[:40]
    return str(user.get("username") or "").split("@")[0][:40]




TAJWEED_CATEGORY_LABELS = {
    "ghunna": "الغنة",
    "madd": "المدود",
    "qalqalah": "القلقلة",
    "tafkheem": "التفخيم",
    "short_vowel": "الحركات القصيرة",
    "shadda": "الشدة",
    "vowel_length": "طول الحركة",
}


def _bounded_int(value, default=0, lo=0, hi=100000):
    try:
        return max(lo, min(hi, int(value)))
    except Exception:
        return default


def _bounded_score(value):
    if value is None:
        return None
    try:
        return max(0, min(100, int(round(float(value)))))
    except Exception:
        return None


def clean_tajweed_ayah(raw, surah: int, ayah: int, engine: str):
    """تنظيف تقرير آية واحد. أي تقرير تالف يترمي وحده،
    وإتمام القراءة والجواهر يكملوا عادي من غير ما يتأثروا."""
    if not isinstance(raw, dict):
        return None
    if _bounded_int(raw.get("surah"), 0, 0, 114) != surah:
        return None
    if _bounded_int(raw.get("ayah"), 0, 0, 300) != ayah:
        return None
    categories = {}
    raw_categories = raw.get("categories") if isinstance(raw.get("categories"), dict) else {}
    for key, label in TAJWEED_CATEGORY_LABELS.items():
        item = raw_categories.get(key) if isinstance(raw_categories.get(key), dict) else {}
        categories[key] = {
            "label": label,
            "notes": _bounded_int(item.get("notes"), 0, 0, 500),
            "opportunities": _bounded_int(item.get("opportunities"), 0, 0, 5000),
            "score": _bounded_score(item.get("score")),
        }
    words = []
    raw_words = raw.get("words") if isinstance(raw.get("words"), list) else []
    for item in raw_words[:3]:
        if not isinstance(item, dict):
            continue
        word = str(item.get("word") or "").strip()[:80]
        if not word:
            continue
        cats = item.get("categories") if isinstance(item.get("categories"), list) else []
        words.append({
            "word_index": _bounded_int(item.get("word_index"), 0, 0, 300),
            "word": word,
            "score": _bounded_score(item.get("score")) or 0,
            "categories": [c for c in cats if c in TAJWEED_CATEGORY_LABELS][:4],
        })
    surah_name = str(raw.get("surah_name") or "").strip()[:60]
    if not surah_name:
        try:
            surah_name = SURAHS[surah].get("name", "")
        except Exception:
            surah_name = ""
    return {
        "surah": surah,
        "ayah": ayah,
        "surah_name": surah_name,
        "score": _bounded_score(raw.get("score")),
        "word_count": _bounded_int(raw.get("word_count"), 0, 0, 300),
        "notes_count": _bounded_int(raw.get("notes_count"), 0, 0, 500),
        "engine": engine,
        "finished_at_ms": int(now().timestamp() * 1000),
        "categories": categories,
        "words": words,
    }


def empty_tajweed_report() -> dict:
    return {
        "score": None,
        "ayahs": 0,
        "words": 0,
        "scored_words": 0,
        "notes": 0,
        "categories": {
            key: {"label": label, "notes": 0, "opportunities": 0, "score": None}
            for key, label in TAJWEED_CATEGORY_LABELS.items()
        },
        "recent": [],
        "updated_at_ms": 0,
    }


def tajweed_report_view(user: dict) -> dict:
    raw = user.get("tajweed_report") if isinstance(user, dict) else None
    if not isinstance(raw, dict):
        return empty_tajweed_report()
    report = {**empty_tajweed_report(), **raw}
    categories = report.get("categories") if isinstance(report.get("categories"), dict) else {}
    report["categories"] = {
        key: {
            "label": label,
            "notes": _bounded_int((categories.get(key) or {}).get("notes"), 0, 0, 1000000),
            "opportunities": _bounded_int((categories.get(key) or {}).get("opportunities"), 0, 0, 10000000),
            "score": _bounded_score((categories.get(key) or {}).get("score")),
        }
        for key, label in TAJWEED_CATEGORY_LABELS.items()
    }
    recent = report.get("recent") if isinstance(report.get("recent"), list) else []
    report["recent"] = [r for r in recent if isinstance(r, dict)][:10]
    report["score"] = _bounded_score(report.get("score"))
    report["ayahs"] = _bounded_int(report.get("ayahs"), 0, 0, 10000000)
    report["words"] = _bounded_int(report.get("words"), 0, 0, 100000000)
    report["scored_words"] = _bounded_int(report.get("scored_words"), 0, 0, 100000000)
    report["notes"] = _bounded_int(report.get("notes"), 0, 0, 10000000)
    return report


def merge_tajweed_report(old_raw, ayah_report: dict) -> dict:
    old = tajweed_report_view({"tajweed_report": old_raw})
    categories = {}
    for key, label in TAJWEED_CATEGORY_LABELS.items():
        old_item = old["categories"][key]
        add_item = ayah_report["categories"][key]
        old_opp = old_item["opportunities"]
        add_opp = add_item["opportunities"]
        if add_item["score"] is None:
            score = old_item["score"]
        elif old_item["score"] is None or old_opp + add_opp <= 0:
            score = add_item["score"]
        else:
            score = int(round(
                (old_item["score"] * old_opp + add_item["score"] * add_opp)
                / (old_opp + add_opp)
            ))
        categories[key] = {
            "label": label,
            "notes": old_item["notes"] + add_item["notes"],
            "opportunities": old_opp + add_opp,
            "score": score,
        }
    scored_words = old["scored_words"]
    if scored_words <= 0 and old["score"] is not None:
        scored_words = old["words"]
    score = old["score"]
    if ayah_report["score"] is not None and ayah_report["word_count"] > 0:
        if score is None or scored_words <= 0:
            score = ayah_report["score"]
        else:
            score = int(round(
                (score * scored_words
                 + ayah_report["score"] * ayah_report["word_count"])
                / (scored_words + ayah_report["word_count"])
            ))
        scored_words += ayah_report["word_count"]
    recent = [ayah_report] + [
        r for r in (old_raw.get("recent") if isinstance(old_raw, dict) else [])
        if isinstance(r, dict)
    ]
    return {
        "score": score,
        "ayahs": old["ayahs"] + 1,
        "words": old["words"] + ayah_report["word_count"],
        "scored_words": scored_words,
        "notes": old["notes"] + ayah_report["notes_count"],
        "categories": categories,
        "recent": recent[:50],
        "updated_at_ms": int(now().timestamp() * 1000),
    }


def public_user(user: dict, settings: dict) -> dict:
    level, progress = level_of(user.get("total_gems", 0), settings, user.get("level_bonus", 0))
    return {
        "username": user["username"],
        "user_id": int(user.get("user_id") or 0),
        "email": user.get("email") or user["username"],
        "display_name": display_name_of(user),
        "name": display_name_of(user),
        "gems": user.get("gems", 0),
        "total_gems": user.get("total_gems", 0),
        "level": level,
        "level_progress_gems": progress,
        "level_bonus": int(user.get("level_bonus", 0) or 0),
        "level_gems": int(settings.get("level_gems", 10000)),
        "egp": egp_of(user.get("gems", 0), settings),
        "position": user.get("position", {"surah": 1, "ayah": 1, "khatma": 1}),
        "settings": {"mushaf_dark": False, **user.get("settings", {"theme": "light", "shape": "classic", "reciter": "alafasy"})},
        "banned": bool(user.get("banned")),
        "is_admin": bool(user.get("is_admin")),
        "is_moderator": bool(user.get("is_moderator")),
        "permissions": list(user.get("permissions") or []),
        "avatar_url": avatar_url(user["username"], user.get("avatar_updated_at"), user.get("google_picture", "")),
        "created_at": user.get("created_at").isoformat() if user.get("created_at") else None,
    }


async def withdraw_availability(user: dict, settings: dict) -> dict:
    """أكبر مبلغ سحب متاح فعليًا الآن، عشان منزلق السحب يفتح على
    الكل المتاح دائمًا: رصيد بجنيهات كاملة، مقصوص بباقي حد اليوم،
    وصفر لو فيه طلب مستني أصلًا (طلب واحد معلق بس)."""
    per_egp = int(settings.get("gems_per_egp", 5000) or 5000)
    if per_egp <= 0:
        per_egp = 5000
    balance_max = (int(user.get("gems", 0) or 0) // per_egp) * per_egp
    pending = await db.withdrawals.count_documents(
        {"username": user["_id"], "status": "pending"})
    daily_limit = float(settings.get("daily_withdraw_egp_limit", 50) or 0)
    remaining_egp = None
    max_gems = balance_max
    if daily_limit > 0:
        rows = await db.withdrawals.find(
            {"username": user["_id"], "status": {"$in": ["pending", "approved"]},
             "created_at": {"$gte": cairo_day_start()}},
            {"amount_egp": 1, "amount_gems": 1}).to_list(100)
        used_egp = sum(
            float(r.get("amount_egp") if r.get("amount_egp") is not None
                  else egp_of(r.get("amount_gems", 0), settings))
            for r in rows)
        remaining_egp = max(0.0, daily_limit - used_egp)
        max_gems = min(max_gems, int(remaining_egp) * per_egp)
    if pending:
        max_gems = 0
    return {
        "withdraw_max_gems": max(0, max_gems),
        "withdraw_pending": bool(pending),
        "withdraw_daily_remaining_egp": remaining_egp,
    }


async def current_user(request: Request) -> dict:
    auth = request.headers.get("authorization", "")
    token = auth[7:] if auth.lower().startswith("bearer ") else ""
    username = parse_token(token) if token else None
    if not username:
        raise HTTPException(401, "سجّل دخولك الأول يا بطل")
    user = await db.users.find_one({"_id": username}, {"avatar_jpeg": 0})
    if not user:
        raise HTTPException(401, "الحساب مش موجود، سجّل دخولك تاني")
    # توكن جهاز قديم بعد ربط جهاز جديد ما يكملش (نسخ متعددة ممنوعة)
    try:
        payload = json.loads(base64.urlsafe_b64decode(
            token.split(".")[1] + "=" * (-len(token.split(".")[1]) % 4)))
        tok_dev = payload.get("dev") or ""
        tok_epoch = payload.get("epoch") or ""
    except Exception:
        tok_dev = ""
        tok_epoch = ""
    bound = user.get("bound_device") or ""
    if user.get("deleting") or not bound or tok_dev != bound:
        raise HTTPException(401, "الحساب اتفتح على جهاز تاني، سجّل دخولك من جديد")
    # حساب اتحذف واتسجل من جديد بنفس البريد: توكن الحساب القديم
    # ما يرجعش يشتغل على الحساب الجديد حتى لو نفس الجهاز.
    account_epoch = user.get("account_epoch") or ""
    if account_epoch and tok_epoch != account_epoch:
        raise HTTPException(401, "سجّل دخولك من جديد يا بطل")
    return user


MODERATOR_PERMISSIONS = [
    "stats", "users", "ban", "balance", "level", "log", "usage",
    "withdrawals", "broadcast", "words", "settings", "message",
]

def _perm_for_path(path: str, method: str) -> str:
    if "/moderator" in path: return "moderators"  # الأدمن بس
    if path.endswith("/delete-user"): return "delete_user"  # الأدمن الحقيقي بس
    if path.endswith("/stats"): return "stats"
    if "/usage-analysis" in path: return "usage"
    if path.endswith("/log"): return "log"
    if "/withdrawals" in path: return "withdrawals"
    if "/broadcasts" in path: return "broadcast"
    if "/texts" in path or "/boot-phrases" in path: return "words"
    if "/settings" in path: return "settings"
    if path.endswith("/ban"): return "ban"
    if path.endswith("/gems"): return "balance"
    if "/level" in path: return "level"
    if "/message" in path: return "message"
    return "users"

async def admin_user(request: Request) -> dict:
    user = await current_user(request)
    if user.get("is_admin"):
        return user
    # مشرف بصلاحيات محددة من الأدمن بس (أحمد 1.0.25)، والخادم يفرضها
    if user.get("is_moderator"):
        perm = _perm_for_path(request.url.path, request.method)
        if perm in (user.get("permissions") or []):
            return user
        raise HTTPException(403, "الصلاحية دي مش معاك، كلّم الأدمن")
    raise HTTPException(403, "دي منطقة الأدمن بس")


def ensure_not_banned(user: dict):
    if user.get("banned"):
        raise HTTPException(403, "حسابك موقوف، كلّم الإدارة لو شايف إن ده غلط")


USERNAME_RE = re.compile(r"^[A-Za-z0-9_.\-]{3,30}$")
PHONE_RE = re.compile(r"^010\d{8}$")



# ---------------- تنظيف البيانات المؤقتة (أحمد 1.0.51) ----------------
# المؤقت بس بيتمسح تلقائيًا عشان قاعدة البيانات تفضل نضيفة وخفيفة:
# نونس الريكوستات بعد ساعة (نافذة التوقيع 5 دقائق أصلًا)، لوج
# المستخدم بعد شهر، بصمات/جلسات الكابتشا عند انتهائها، والإذاعة/
# الإشعار وعلامة قراءته عند انتهاء مدته (الإشعارات 30 يومًا).
# الأساسي لا يُمس نهائيًا هنا: users (الرصيد الإجمالي والبيانات)،
# ledger (سجل الجواهر والترتيب والتحليل)، withdrawals (السحب
# وإثباتاته)، settings وcounters.
_cleanup_task = None


async def _ensure_ttl_index(coll, field: str, seconds: int, name: str):
    """يضمن فهرس TTL فعليًا حتى لو كان فيه فهرس قديم بنفس الاسم
    ومدة مختلفة؛ create_index وحده كان يفشل بصمت في الحالة دي."""
    try:
        await coll.create_index([(field, 1)],
                                expireAfterSeconds=seconds, name=name)
        return
    except Exception:
        pass
    try:
        info = await coll.index_information()
        existing = info.get(name)
        if existing and existing.get("expireAfterSeconds") == seconds:
            return
        if existing:
            try:
                await db.command(
                    "collMod", coll.name,
                    index={"name": name, "expireAfterSeconds": seconds})
                return
            except Exception:
                await coll.drop_index(name)
        await coll.create_index([(field, 1)],
                                expireAfterSeconds=seconds, name=name)
    except Exception as e:
        print(f"ttl index {name} failed: {type(e).__name__}", flush=True)


async def _cleanup_temporary_data() -> dict:
    """حذف المؤقت المنتهي فقط، على دفعات خفيفة لعلامات القراءة
    القديمة. لا يقرب من users/ledger/withdrawals/settings/counters."""
    if db is None:
        return {}
    current = now()
    specs = [
        ("request_nonces", db.request_nonces,
         {"used_at": {"$lt": current - timedelta(hours=1)}}),
        ("user_log", db.user_log,
         {"created_at": {"$lt": current - timedelta(days=30)}}),
        ("turnstile_used", db.turnstile_used,
         {"used_at": {"$lt": current - timedelta(days=1)}}),
        ("turnstile_sessions", db.turnstile_sessions,
         {"expires_at": {"$lt": current}}),
        ("recaptcha_sessions", db.recaptcha_sessions,
         {"expires_at": {"$lt": current}}),
        # إشعار مستخدم جديد للأدمن يتحذف بعد 24 ساعة (أحمد 1.0.53)
        # حتى القديم اللي اتعمل بمدة 30 يوم قبل التعديل
        ("new_user_notifications", db.broadcasts,
         {"kind": "new_user",
          "created_at": {"$lt": current - timedelta(days=1)}}),
        # expires_at=None (إذاعة دائمة) لا يطابق $lt فيفضل زي ما هو
        ("broadcasts", db.broadcasts, {"expires_at": {"$lt": current}}),
        ("broadcast_reads", db.broadcast_reads,
         {"expires_at": {"$lt": current}}),
    ]
    counts = {}
    # كلمات الأدمن: التعديلات ثابتة في Mongo وتفضل بعد التحديث
    # وإعادة التشغيل، والقديم والزائد بس يتحذف (أحمد 1.0.56)
    try:
        doc = await db.settings.find_one(
            {"_id": "app"}, {"text_overrides": 1})
        raw_words = (doc or {}).get("text_overrides")
        if isinstance(raw_words, dict) and len(TEXT_CATALOG) > 100:
            pruned = pruned_text_overrides(raw_words)
            counts["text_overrides_pruned"] = len(raw_words) - len(pruned)
            if pruned != raw_words:
                await db.settings.update_one(
                    {"_id": "app"},
                    {"$set": {"text_overrides": pruned}}, upsert=True)
                invalidate_settings_cache()
        else:
            counts["text_overrides_pruned"] = 0
    except Exception as e:
        counts["text_overrides_pruned"] = 0
        print(f"cleanup text_overrides failed: {type(e).__name__}",
              flush=True)
    # بقايا يوزر/باسورد قديمة تتشال من قاعدة البيانات نفسها
    # (أحمد 1.0.53): الدخول بجوجل بس ومفيش كلمة سر أصلًا
    try:
        counts["password_hash_removed"] = (await db.users.update_many(
            {"password_hash": {"$exists": True}},
            {"$unset": {"password_hash": ""}})).modified_count
    except Exception as e:
        counts["password_hash_removed"] = 0
        print(f"cleanup password_hash failed: {type(e).__name__}",
              flush=True)
    for label, coll, query in specs:
        try:
            counts[label] = (await coll.delete_many(query)).deleted_count
        except Exception as e:
            counts[label] = 0
            print(f"cleanup {label} failed: {type(e).__name__}", flush=True)
    # علامات قراءة قديمة بلا expires_at: نربطها بمدة إذاعتها،
    # واليتيمة (إذاعتها اتحذفت) تتمسح، والدائمة تفضل عشان ما
    # ترجعش «غير مقروءة». دفعات محدودة فلا تقل على الخادم.
    orphaned = linked = 0
    try:
        for _ in range(20):
            legacy = await db.broadcast_reads.find(
                {"expires_at": {"$exists": False}}).limit(1000).to_list(1000)
            if not legacy:
                break
            ids = []
            for row in legacy:
                try:
                    ids.append(ObjectId(row.get("broadcast_id", "")))
                except Exception:
                    pass
            found = {}
            if ids:
                async for b in db.broadcasts.find(
                        {"_id": {"$in": ids}}, {"expires_at": 1}):
                    found[str(b["_id"])] = b.get("expires_at")
            ops = []
            for row in legacy:
                bid = str(row.get("broadcast_id", ""))
                if bid not in found:
                    ops.append(DeleteOne({"_id": row["_id"]}))
                    orphaned += 1
                else:
                    ops.append(UpdateOne(
                        {"_id": row["_id"]},
                        {"$set": {"expires_at": found[bid]}}))
                    linked += 1
            if ops:
                await db.broadcast_reads.bulk_write(ops, ordered=False)
            if len(legacy) < 1000:
                break
    except Exception as e:
        print(f"cleanup broadcast_reads legacy failed: {type(e).__name__}",
              flush=True)
    counts["broadcast_reads_orphaned"] = orphaned
    counts["broadcast_reads_linked"] = linked
    return counts


async def _temporary_cleanup_loop():
    while True:
        try:
            await _cleanup_temporary_data()
        except Exception as e:
            print(f"temporary cleanup failed: {type(e).__name__}", flush=True)
        await asyncio.sleep(24 * 3600)


@app.on_event("startup")
async def startup():
    if db is None:
        return
    # كل فهرس لوحده: فشل فهرس (تكرار قديم مثلًا) لا يمنع باقي الفهارس ولا بدء الخادم
    index_specs = [
        (db.users, "device_ids", {}),
        (db.ledger, [("username", 1), ("created_at", -1)], {}),
        (db.ledger, [("username", 1), ("idempotency_key", 1)],
         {"unique": True, "sparse": True, "name": "username_idempotency"}),
        (db.ledger, [("type", 1), ("created_at", -1)], {}),
        (db.ledger, [("username", 1), ("type", 1), ("created_at", -1)], {}),
        (db.withdrawals, [("status", 1), ("created_at", -1)], {}),
        (db.withdrawals, [("username", 1), ("status", 1), ("created_at", -1)], {}),
        (db.withdrawals, [("status", 1), ("decided_at", -1)], {}),
        # طلب سحب معلق واحد لكل مستخدم على مستوى قاعدة البيانات نفسها
        (db.withdrawals, [("username", 1)],
         {"unique": True, "partialFilterExpression": {"status": "pending"},
          "name": "one_pending_withdrawal"}),
        (db.broadcasts, [("expires_at", 1), ("created_at", -1)], {}),
        (db.broadcast_reads, [("username", 1), ("broadcast_id", 1)], {"unique": True}),
        # فهارس سرعة 1.0.10: الترتيب/الجواهر الصادرة تجميع مغطى بالفهرس
        # (نوع+تاريخ ثم مستخدم+دلتا بلا جلب مستندات)، وعدّادات الأدمن
        # وفرز القوائم الأحدث بلا مسح مجموعة
        (db.ledger, [("type", 1), ("created_at", -1), ("username", 1), ("delta", 1)],
         {"name": "type_created_user_delta"}),
        (db.users, [("created_at", -1)], {}),
        (db.users, [("banned", 1)], {}),
        (db.withdrawals, [("status", 1), ("decided_at", -1), ("amount_gems", 1)],
         {"name": "status_decided_amount"}),
        (db.withdrawals, [("created_at", -1)], {}),
        (db.broadcasts, [("created_at", -1)], {}),
        (db.user_log, [("username", 1), ("created_at", -1)], {}),
    ]
    for coll, keys, opts in index_specs:
        try:
            await coll.create_index(keys, **opts)
        except Exception:
            pass
    # حذف تلقائي للمؤقت فقط (أحمد 1.0.51): نونس ساعة، لوج شهر،
    # كابتشا عند الانتهاء، إذاعة/إشعار وعلامة قراءته عند الانتهاء.
    for coll, field, seconds, name in [
            (db.request_nonces, "used_at", 3600, "nonce_ttl"),
            (db.user_log, "created_at", 2592000, "user_log_ttl"),
            (db.turnstile_used, "used_at", 86400, "turnstile_ttl"),
            (db.turnstile_sessions, "expires_at", 0,
             "turnstile_session_ttl"),
            (db.recaptcha_sessions, "expires_at", 0,
             "recaptcha_session_ttl"),
            (db.broadcasts, "expires_at", 0, "broadcast_expiry_ttl"),
            (db.broadcast_reads, "expires_at", 0,
             "broadcast_read_expiry_ttl")]:
        await _ensure_ttl_index(coll, field, seconds, name)
    # تنظيف فوري في الخلفية ثم يوميًا، بلا تأخير إقلاع الخادم
    global _cleanup_task
    if _cleanup_task is None or _cleanup_task.done():
        _cleanup_task = asyncio.create_task(_temporary_cleanup_loop())
    # بداية من الصفر بجوجل (أحمد 1.0.36): حذف مرة واحدة موثق لكل
    # الحسابات وبياناتها والأدمن القديم، مع حفظ إعدادات البرنامج
    # والكلمات والإعلانات (مجموعة settings وإذاعات عامة بلا مستخدم).
    try:
        _wipe = await db.settings.find_one({"_id": "google_reset_1_0_36"})
        if not _wipe:
            for _coll in (db.users, db.ledger, db.withdrawals, db.user_log,
                          db.broadcast_reads, db.request_nonces):
                await _coll.delete_many({})
            await db.broadcasts.delete_many({"target_username": {"$ne": ""}})
            await db.settings.update_one(
                {"_id": "google_reset_1_0_36"},
                {"$set": {"done_at": now()}}, upsert=True)
    except Exception:
        pass
    # ID تسلسلي ثابت (أحمد 1.0.39): حساب أحمد 1، والموجود التاني 2،
    # وأي جديد بعد كده 3 وطالع بالترتيب، ويتحفظ وما يتغيرش.
    try:
        rows = await db.users.find({}, {"_id": 1, "user_id": 1, "created_at": 1}).to_list(100000)
        used = {int(r["user_id"]) for r in rows if r.get("user_id")}
        nxt = (max(used) + 1) if used else 1
        missing = [r for r in rows if not r.get("user_id")]
        missing.sort(key=lambda r: (0 if r["_id"] == ADMIN_EMAIL else 1,
                                    r.get("created_at") or now()))
        for r in missing:
            while nxt in used:
                nxt += 1
            await db.users.update_one({"_id": r["_id"]}, {"$set": {"user_id": nxt}})
            used.add(nxt); nxt += 1
        top = max(used) if used else 0
        await db.counters.update_one(
            {"_id": "user_seq"}, {"$max": {"seq": top}}, upsert=True)
        await db.users.create_index("user_id", unique=True, sparse=True)
    except Exception:
        pass

@app.get("/health")
@app.get("/api/health")
async def health():
    ok = False
    if db is not None:
        try:
            await db.command("ping")
            ok = True
        except Exception:
            ok = False
    return {"ok": ok, "app": "إقرأ", "version": VERSION}


@app.get("/captcha")
async def captcha_page():
    """صفحة كابتشا مخفية للتطبيق: أصل حقيقي على نطاقنا بدل HTML محلي،
    عشان Turnstile يولّد توكنات بثبات جوه WebView التطبيق."""
    html = f"""<!DOCTYPE html><html><head><meta charset="utf-8">
<script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit" async defer></script>
</head><body><div id="t"></div><script>
var wid=null;
function make(){{
  if(!window.turnstile){{setTimeout(make,300);return;}}
  wid=turnstile.render('#t',{{sitekey:'{TURNSTILE_SITEKEY}',size:'invisible',
    callback:function(tok){{Android.onToken(tok);}},
    'error-callback':function(){{Android.onError();setTimeout(reset,1500);}},
    'expired-callback':function(){{reset();}}}});
  turnstile.execute(wid);
}}
function reset(){{ if(wid!==null){{turnstile.reset(wid);turnstile.execute(wid);}} }}
window.nextToken=function(){{ reset(); }};
make();
</script></body></html>"""
    return Response(content=html, media_type="text/html",
                    headers={"Cache-Control": "no-store"})


@app.get("/recaptcha")
async def recaptcha_page():
    """صفحة reCAPTCHA v3 مخفية للتطبيق على نطاقنا (1.0.47)."""
    html = f"""<!DOCTYPE html><html><head><meta charset="utf-8">
<script src="https://www.google.com/recaptcha/api.js?render={RECAPTCHA_SITEKEY}"></script>
</head><body><script>
function make(){{
  if(!window.grecaptcha){{setTimeout(make,300);return;}}
  grecaptcha.ready(function(){{ window.nextToken(); }});
}}
window.nextToken=function(){{
  if(!window.grecaptcha){{setTimeout(make,300);return;}}
  grecaptcha.execute('{RECAPTCHA_SITEKEY}',{{action:'iqra_app'}})
    .then(function(tok){{Android.onToken(tok);}})
    .catch(function(){{Android.onError();}});
}};
make();
</script></body></html>"""
    return Response(content=html, media_type="text/html",
                    headers={"Cache-Control": "no-store"})


# ---------------- المصادقة ----------------
class GoogleAuthIn(BaseModel):
    id_token: str = Field(min_length=20, max_length=4096)
    device_id: str = Field(default="", max_length=128)


# بريد الأدمن من متغير البيئة أولًا (مراجعة 1.0.54)؛ القيمة الاحتياطية
# موجودة عشان الدخول ما يتكسرش لو المتغير مش مضبوط على الاستضافة،
# ومعرفة البريد لوحدها ما تدّيش صلاحية: الدخول بتوكن جوجل موثّق
ADMIN_EMAIL = (os.environ.get("ADMIN_EMAIL") or "admin@example.com").strip().lower()
# معرف OAuth عام (مش سر)؛ متغير البيئة يقدر يبدّله عند الحاجة.
GOOGLE_WEB_CLIENT_ID = os.environ.get(
    "GOOGLE_WEB_CLIENT_ID",
    "YOUR_WEB_CLIENT_ID.apps.googleusercontent.com",
).strip()


@app.post("/api/auth/google")
async def google_login(body: GoogleAuthIn, request: Request):
    """دخول جوجل بس: تحقق ID token عند جوجل، أدمن بالبريد الثابت."""
    ip = request.headers.get("x-forwarded-for", "").split(",")[0].strip() \
        or (request.client.host if request.client else "")
    now_ts = time.time()
    hits = [t for t in _login_hits.get(ip, []) if now_ts - t < 600]
    if len(hits) >= 30:
        raise HTTPException(429, "حاولت كتير بسرعة، استنى شوية وحاول تاني")
    hits.append(now_ts)
    _login_hits[ip] = hits
    if not GOOGLE_WEB_CLIENT_ID:
        raise HTTPException(503, "دخول جوجل لسه محتاج إعداد من حساب جوجل")
    import urllib.parse, urllib.request
    url = "https://oauth2.googleapis.com/tokeninfo?id_token=" + urllib.parse.quote(body.id_token)
    try:
        def _fetch():
            with urllib.request.urlopen(url, timeout=8) as r:
                return json.loads(r.read().decode())
        info = await asyncio.to_thread(_fetch)
    except Exception:
        raise HTTPException(401, "معرفناش نتحقق من حساب جوجل، حاول تاني")
    if info.get("aud") != GOOGLE_WEB_CLIENT_ID or info.get("email_verified") not in ("true", True):
        raise HTTPException(401, "حساب جوجل ده مش موثق للتطبيق")
    email = (info.get("email") or "").strip().lower()
    sub = (info.get("sub") or "").strip()
    if not email or not sub:
        raise HTTPException(401, "حساب جوجل ناقص بيانات")
    username = email
    device_id = (body.device_id or "").strip()[:128]
    # ربط الجهاز إجباري (أحمد 1.0.52): دخول من غير device_id كان
    # بيخلي bound_device فاضي والفحص يتلغي، فحساب واحد يشتغل على
    # جهازين من عميل معدل. التطبيق الأصلي بيبعته دايمًا.
    if not device_id:
        raise HTTPException(403, "سجّل دخولك من التطبيق")
    # قفل قصير على جزء قاعدة البيانات بس: حسابين ما يتسجلوش
    # على نفس الجهاز في نفس اللحظة، وحذف الأدمن ما يتصادمش مع تسجيل جديد.
    async with _account_mutation_lock:
        if email != ADMIN_EMAIL:
            max_acc = int((await get_settings()).get("max_accounts_per_device", 1) or 1)
            others = await db.users.count_documents(
                {"bound_device": device_id, "_id": {"$ne": username}})
            if others >= max_acc:
                raise HTTPException(403, "الجهاز ده مربوط بحساب تاني")
        user = await db.users.find_one({"_id": username})
        is_admin = email == ADMIN_EMAIL
        if not user:
            if not is_admin and not (await get_settings()).get("registration_enabled", True):
                raise HTTPException(403, "إنشاء حسابات جديدة مقفول دلوقتي من الإدارة")
            from pymongo import ReturnDocument
            counter = await db.counters.find_one_and_update(
                {"_id": "user_seq"}, {"$inc": {"seq": 1}},
                upsert=True, return_document=ReturnDocument.AFTER)
            new_user_id = int(counter.get("seq") or 1)
            user = {
                "_id": username, "username": username, "email": email,
                "user_id": new_user_id,
                "google_sub": sub, "google_picture": (info.get("picture") or "").strip(),
                "name": info.get("name") or email.split("@")[0],
                "display_name": (info.get("name") or email.split("@")[0])[:40],
                "gems": 0, "total_gems": 0,
                "position": {"surah": 1, "ayah": 1, "khatma": 1},
                "settings": {"theme": "dark", "shape": "emerald",
                             "reciter": "alafasy", "mushaf_dark": False,
                             "font": "uthmanic"},
                "banned": False, "is_admin": is_admin,
                "account_epoch": secrets.token_hex(16),
                "device_ids": [device_id] if device_id else [],
                "bound_device": device_id,
                "created_at": now(), "last_seen": now(), "nonce": None,
            }
            await db.users.insert_one(user)
            # إشعار للأدمن عند تسجيل مستخدم جديد (يوصله في الجرس)
            if not is_admin:
                await _notify_admins(
                    "مستخدم جديد سجل في إقرأ",
                    f"{user['display_name']} ({email}) — الـID بتاعه {new_user_id}.",
                    "new_user", days=1, about=username, perm="users")
        else:
            ensure_not_banned(user)
            update = {"last_seen": now(), "is_admin": is_admin, "google_sub": sub,
                      "google_picture": (info.get("picture") or "").strip(),
                      "account_epoch": user.get("account_epoch") or secrets.token_hex(16)}
            if not user.get("display_name"):
                update["display_name"] = (user.get("name") if user.get("name") not in (None, "", email) else (info.get("name") or email.split("@")[0]))[:40]
            if device_id:
                update["device_ids"] = [device_id]
                update["bound_device"] = device_id
            await db.users.update_one({"_id": username}, {"$set": update})
            user = {**user, **update}
        _device_key_cache.pop(username, None)
        settings = await get_settings()
        return {"token": make_token(username, device_id,
                                        user.get("account_epoch") or ""),
                "user": public_user(user, settings)}


@app.get("/api/me")
async def me(user: dict = Depends(current_user)):
    settings = await get_settings()
    return {**public_user(user, settings),
            **await withdraw_availability(user, settings),
            "tajweed_report": tajweed_report_view(user)}


class DisplayNameIn(BaseModel):
    name: str = Field(default="", max_length=120)


_BAD_NAME_WORDS = {
    "fuck", "shit", "bitch", "porn", "sex", "admin", "administrator",
    "official", "support", "iqraadmin", "ادمن", "الأدمن", "الادمن",
    "مشرف", "إدارة", "ادارة", "رسمي", "دعم", "كس", "طيز", "شرموط",
    "شرموطة", "قحبة", "منيوك", "زبي", "نيك", "عرص", "خول",
}


def clean_display_name(raw: str) -> str:
    import unicodedata
    name = unicodedata.normalize("NFC", raw or "")
    # شيل تحكم واتجاهات خفية بس؛ عربي وإنجليزي ومسافات وإيموجي مسموحين
    name = "".join(ch for ch in name if unicodedata.category(ch) not in ("Cc", "Cf"))
    name = " ".join(name.split()).strip()
    if not (2 <= len(name) <= 40):
        raise HTTPException(422, "الاسم لازم يكون من حرفين لـ40 حرف")
    if "@" in name or "http" in name.lower() or "www." in name.lower():
        raise HTTPException(422, "الاسم ما ينفعش يكون بريد أو رابط")
    folded = unicodedata.normalize("NFKD", name.lower())
    folded = "".join(ch for ch in folded if not unicodedata.combining(ch))
    folded = folded.replace("ـ", "").replace("إ", "ا").replace("أ", "ا").replace("آ", "ا")
    compact = "".join(ch for ch in folded if ch.isalnum())
    if any(word in compact for word in _BAD_NAME_WORDS):
        raise HTTPException(422, "اختار اسم تاني مناسب")
    return name


@app.put("/api/me/name")
async def update_my_name(body: DisplayNameIn, user: dict = Depends(current_user)):
    """اسم اختياري يظهر للناس؛ تغييره في أي وقت ويتحفظ في الحساب."""
    ensure_not_banned(user)
    name = clean_display_name(body.name)
    await db.users.update_one(
        {"_id": user["_id"]}, {"$set": {"display_name": name}})
    _lb_cache.clear()
    return {"ok": True, "display_name": name, "name": name}


class DeviceKeyIn(BaseModel):
    public_key: str = Field(min_length=40, max_length=2000)
    device_id: str = Field(default="", max_length=128)

@app.post("/api/me/device-key")
async def register_device_key(body: DeviceKeyIn,
                              user: dict = Depends(current_user)):
    # المفتاح مربوط بجهاز الحساب الحالي بس (أحمد 1.0.52)
    if (body.device_id or "").strip() != (user.get("bound_device") or ""):
        raise HTTPException(403, "طلبك ما اتأكدش، سجّل دخولك تاني")
    try:
        from cryptography.hazmat.primitives import serialization
        serialization.load_der_public_key(base64.b64decode(body.public_key))
    except Exception:
        raise HTTPException(422, "مفتاح الجهاز مش سليم")
    await db.users.update_one(
        {"_id": user["_id"]},
        {"$set": {"device_public_key": body.public_key}})
    _device_key_cache[user["_id"]] = (body.public_key, user.get("bound_device") or "", time.time() + 300)
    await log_event(user["_id"], "device_key_registered")
    return {"ok": True}

@app.put("/api/me/settings")
async def update_my_settings(body: SettingsIn, user: dict = Depends(current_user)):
    ensure_not_banned(user)
    current = {"mushaf_dark": False, **dict(user.get("settings", {"theme": "light", "shape": "classic", "reciter": "alafasy"}))}
    if body.theme is not None:
        if body.theme not in ("light", "dark"):
            raise HTTPException(422, "الثيم لازم فاتح أو داكن")
        current["theme"] = body.theme
    if body.shape is not None:
        if body.shape not in SHAPES:
            raise HTTPException(422, "شكل الصفحة ده مش موجود")
        current["shape"] = body.shape
    if body.reciter is not None:
        # التطبيق يبعت اسم المجلد والموقع يبعت المعرّف؛ نقبل الاتنين
        # ونخزّن المعرّف دائمًا حتى لا تتكسر إعدادات قديمة
        match = next((r for r in RECITERS
                      if body.reciter in (r["id"], r["folder"], r.get("hq"))), None)
        if match is None:
            raise HTTPException(422, "القارئ ده مش موجود")
        current["reciter"] = match["id"]
    if body.mushaf_dark is not None:
        current["mushaf_dark"] = bool(body.mushaf_dark)
    if body.mushaf_zoom is not None:
        # زوم المصحف بالمئة (أحمد 1.0.53): يقيّد ولا يرفض، عشان رفضه
        # ما يبوّظش حفظ باقي الإعدادات اللي في نفس الطلب
        current["mushaf_zoom"] = max(100, min(250, int(body.mushaf_zoom)))
    if body.font is not None:
        if body.font not in ("naskh_medium","naskh_bold","naskh_regular","uthmanic","amiri","scheherazade","lateef","harmattan","ruqaa"):
            raise HTTPException(422, "الخط ده مش موجود")
        current["font"] = body.font
    await db.users.update_one({"_id": user["_id"]}, {"$set": {"settings": current}})
    return {"settings": current}


@app.post("/api/me/avatar")
async def upload_avatar(body: AvatarIn, user: dict = Depends(current_user)):
    """صورة بروفايل مجانية قابلة للتغيير في أي وقت.

    أمان: حد حجم، فحص نوع الصورة الحقيقي، حد أبعاد/بكسلات، ثم إعادة
    ترميز كاملة JPEG 256x256 (يشيل أي بيانات/ملفات مخفية والميتاداتا)
    وحفظها في حساب المستخدم في MongoDB ضمن الاستضافة الحالية.
    """
    ensure_not_banned(user)
    raw_b64 = body.image_base64.split(",", 1)[-1].strip()
    try:
        raw = base64.b64decode(raw_b64, validate=True)
    except Exception:
        raise HTTPException(422, "الصورة مش سليمة، جرّب صورة تانية")
    if len(raw) > 2_000_000:
        raise HTTPException(422, "الصورة كبيرة، اختار صورة أصغر من 2 ميجا")
    try:
        from PIL import Image, ImageOps
        Image.MAX_IMAGE_PIXELS = 12_000_000
        with Image.open(io.BytesIO(raw)) as probe:
            if probe.format not in ("JPEG", "PNG", "WEBP"):
                raise HTTPException(422, "اختار صورة JPG أو PNG أو WebP")
            probe.verify()
        with Image.open(io.BytesIO(raw)) as img:
            img = ImageOps.exif_transpose(img).convert("RGB")
            img = ImageOps.fit(img, (256, 256), method=Image.LANCZOS)
            out = io.BytesIO()
            img.save(out, format="JPEG", quality=84, optimize=True)
            jpeg = out.getvalue()
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(422, "الصورة مش سليمة، جرّب صورة تانية")
    version = int(time.time() * 1000)
    result = await db.users.update_one(
        {"_id": user["_id"]},
        {"$set": {"avatar_jpeg": jpeg, "avatar_updated_at": version}})
    if not getattr(result, "matched_count", 1):
        raise HTTPException(404, "الحساب مش موجود، سجّل دخولك تاني")
    # الصورة الجديدة تظهر في الترتيب لحظيًا، مش بعد كاش 5 ثواني
    _lb_cache.clear()
    return {"ok": True, "avatar_url": avatar_url(user["_id"], version)}


@app.get("/api/users/{username}/avatar")
async def get_avatar(username: str):
    user = await db.users.find_one(
        {"_id": username.strip().lower()},
        {"avatar_jpeg": 1, "avatar_updated_at": 1, "banned": 1})
    if not user or not user.get("avatar_jpeg") or user.get("banned"):
        raise HTTPException(404, "مفيش صورة")
    return Response(
        content=bytes(user["avatar_jpeg"]), media_type="image/jpeg",
        headers={"Cache-Control": "public, max-age=31536000, immutable",
                 "X-Content-Type-Options": "nosniff"})


@app.get("/api/config")
async def config():
    settings = await get_settings()
    public_settings = {k: v for k, v in settings.items()
                       if k in DEFAULT_SETTINGS}
    return {
        "app": "إقرأ", "version": VERSION, "min_version": VERSION,
        "turnstile_sitekey": "",  # تمويه غير مفعل (1.0.47)
        "recaptcha_sitekey": RECAPTCHA_SITEKEY if RECAPTCHA_SECRET else "",
        "settings": public_settings,
        "texts": text_overrides(settings),
        "boot_phrases": boot_phrases(settings),
        "reciters": RECITERS,
        "shapes": SHAPES,
        "everyayah_base": "https://everyayah.com/data/",
        "ayah_counts": [AYAH_COUNTS[i] for i in range(1, 115)],
        "message": transform_text("الفلوس دي تشجيع ليك على قراءة القرآن بس، وربنا يتقبل منك", settings),
    }


# ---------------- القراءة ----------------
@app.get("/api/reading/next")
async def reading_next(user: dict = Depends(current_user)):
    ensure_not_banned(user)
    settings = await get_settings()
    if settings["maintenance_mode"] and not user.get("is_admin"):
        raise HTTPException(503, settings["maintenance_message"])
    if not settings["reading_enabled"]:
        raise HTTPException(403, "القراءة مقفولة دلوقتي من الإدارة")
    pos = user.get("position", {"surah": 1, "ayah": 1, "khatma": 1})
    info = ayah_info(pos["surah"], pos["ayah"])
    # سبب ضياع آخر آية (أحمد 1.0.26): كل reading/next كان بيبدّل
    # الـnonce، وتجهيز الآية التالية في التطبيق قبل إرسال إتمام
    # الحالية كان يبطل nonce الإتمام فيترفض 409 ولا جواهر فورية.
    # الـnonce الصالح لنفس الموضع يفضل كما هو مهما اتطلب تاني.
    existing = user.get("nonce") or {}
    issued_at = existing.get("issued_at")
    if issued_at is not None and issued_at.tzinfo is None:
        issued_at = issued_at.replace(tzinfo=timezone.utc)
    if (existing.get("value") and existing.get("surah") == pos["surah"]
            and existing.get("ayah") == pos["ayah"]
            and (issued_at is None or now() - issued_at <= timedelta(hours=6))):
        nonce = existing["value"]
    else:
        nonce = secrets.token_urlsafe(24)
        await db.users.update_one({"_id": user["_id"]}, {"$set": {
            "nonce": {"value": nonce, "surah": pos["surah"], "ayah": pos["ayah"],
                      "khatma": pos.get("khatma", 1), "issued_at": now()},
            "last_seen": now(),
        }})
    return {"surah": pos["surah"], "ayah": pos["ayah"], "khatma": pos.get("khatma", 1),
            "nonce": nonce, "letters": info["letters"],
            "surah_name": info["surah_name"], "text": info["text"],
            "ayahs_in_surah": info["ayahs_in_surah"]}


@app.get("/api/reading/passage")
async def reading_passage(count: int = Query(15, ge=1, le=40),
                          surah: int | None = Query(None, ge=1, le=114),
                          ayah: int | None = Query(None, ge=1),
                          khatma: int | None = Query(None, ge=1),
                          user: dict = Depends(current_user)):
    """صفحة المصحف الحقيقية (من 604) التي فيها موضع المستخدم، كاملة من أولها
    لآخرها، مع start_index = موضع الآية الحالية داخل الصفحة (عرض فقط،
    الإتمام يظل آية آية عبر reading/next + reading/complete).
    surah/ayah/khatma اختيارية لتجهيز الصفحة التالية بالخلفية في الموقع
    (عرض نص فقط، لا تغيّر موضع المستخدم ولا تمنح جواهر).
    لو بيانات الصفحات غير متاحة: مقطع آيات متتالية من الموضع كبديل."""
    ensure_not_banned(user)
    pos = user.get("position", {"surah": 1, "ayah": 1, "khatma": 1})
    if surah is not None or ayah is not None:
        requested = {"surah": surah or pos["surah"], "ayah": ayah or 1,
                     "khatma": khatma or pos.get("khatma", 1)}
        if not valid_position(requested):
            raise HTTPException(422, "موضع الصفحة مش صحيح")
        pos = requested
    khatma = pos.get("khatma", 1)
    if PAGE_REFS:
        page = ayah_info(pos["surah"], pos["ayah"]).get("page", 1)
        start = PAGE_REFS[page - 1]
        end = PAGE_REFS[page] if page < len(PAGE_REFS) else None  # بداية الصفحة التالية
        items, cur = [], {"surah": start[0], "ayah": start[1], "khatma": khatma}
        start_index = 0
        while True:
            if (cur["surah"], cur["ayah"]) == (pos["surah"], pos["ayah"]):
                start_index = len(items)
            items.append({**ayah_info(cur["surah"], cur["ayah"]), "khatma": khatma})
            nxt = next_position(cur)
            if end and (nxt["surah"], nxt["ayah"]) == end:
                break
            if (cur["surah"], cur["ayah"]) == (114, AYAH_COUNTS[114]):
                break
            cur = nxt
        return {"position": pos, "page": page, "start_index": start_index, "items": items}
    items, cur, letters = [], dict(pos), 0
    while len(items) < count:
        info = ayah_info(cur["surah"], cur["ayah"])
        items.append({**info, "khatma": khatma})
        letters += info["letters"]
        if letters >= 1400 and len(items) >= 3:
            break
        cur = next_position(cur)
    return {"position": pos, "page": None, "start_index": 0, "items": items}


@app.post("/api/reading/sync-position")
async def reading_sync_position(body: SyncPositionIn, user: dict = Depends(current_user)):
    """مزامنة موضع محلي أبعد من الخادم (قراءة بلا نت أو إتمامات ضاعت):
    الموضع يتقدم للأمام فقط ولا يرجع للخلف أبدًا، وبلا أي جواهر عن
    الفجوة — الجواهر من reading/complete وحده. قفزة أبعد من 100 آية في الطلب
    الواحد تُرفض ويبقى موضع الخادم كما هو."""
    ensure_not_banned(user)
    target = {"surah": body.surah, "ayah": body.ayah, "khatma": body.khatma}
    if not valid_position(target):
        raise HTTPException(422, "الموضع مش صحيح")
    pos = user.get("position", {"surah": 1, "ayah": 1, "khatma": 1})
    if position_rank(target) <= position_rank(pos):
        return {"position": pos, "advanced": False}
    # قفزة صغيرة بس في الطلب الواحد (100 آية): المزامنة الشرعية الطويلة
    # تتم على دفعات متتالية من العميل، وقفزة واحدة عملاقة تُرفض.
    if position_rank(target) - position_rank(pos) > 100:
        raise HTTPException(409, "الموضع بعيد قوي عن مكانك، كمّل من مكانك")
    claimed = await db.users.update_one(
        {"_id": user["_id"], "position.surah": pos["surah"],
         "position.ayah": pos["ayah"],
         "$or": [{"position.khatma": pos.get("khatma", 1)},
                 {"position.khatma": {"$exists": False}}]},
        {"$set": {"position": target, "nonce": None, "last_seen": now(),
                  "position_synced_at": now()}},
    )
    if claimed.modified_count != 1:
        fresh = await db.users.find_one({"_id": user["_id"]})
        fresh_pos = (fresh or {}).get("position", pos)
        return {"position": fresh_pos,
                "advanced": position_rank(fresh_pos) > position_rank(pos)}
    return {"position": target, "advanced": True}


@app.post("/api/reading/complete")
async def reading_complete(body: CompleteIn, user: dict = Depends(current_user)):
    ensure_not_banned(user)
    settings = await get_settings()
    if settings["maintenance_mode"] and not user.get("is_admin"):
        raise HTTPException(503, settings["maintenance_message"])
    if not settings["reading_enabled"]:
        raise HTTPException(403, "القراءة مقفولة دلوقتي من الإدارة")

    # idempotency: نفس الطلب اتبعت قبل كده؟ رجّع نفس النتيجة من غير خصم/إضافة تانية
    prev = await db.ledger.find_one({"username": user["_id"],
                                     "idempotency_key": body.idempotency_key})
    if prev:
        if prev["username"] != user["_id"]:
            raise HTTPException(409, "طلب مكرر")
        fresh = await db.users.find_one({"_id": user["_id"]})
        level, _ = level_of(fresh.get("total_gems", 0), settings, fresh.get("level_bonus", 0))
        nonce_doc = fresh.get("nonce") or {}
        return {"awarded": prev["delta"], "gems": fresh.get("gems", 0),
                "total_gems": fresh.get("total_gems", 0), "level": level,
                "next": fresh.get("position"), "duplicate": True,
                "tajweed_report": tajweed_report_view(fresh),
                "next_nonce": nonce_doc.get("value", "")}

    # الحل النهائي لضياع الجواهر المتكرر (أحمد 1.0.30): إتمام وصل
    # الخادم من حساب موثّق وموقّع لا يترفض أبدًا بسبب nonce قديم/
    # متبدل أو جهاز اتغير مع تحديث، ولا بسبب إن موضع الخادم سبق
    # الإتمام أو اتأخر عنه بآيات قليلة ضاعت مزامنتها. الحماية الفعلية
    # باقية: توكن + توقيع جهاز + idempotency لمرة واحدة + مطالبة ذرية
    # بالموضع + مدة/دقة منطقية + لوج وتحليل سرعة ومراجعة سحب.
    server_pos = user.get("position", {"surah": 1, "ayah": 1, "khatma": 1})
    target = {"surah": body.surah, "ayah": body.ayah,
              "khatma": getattr(body, "khatma", None) or server_pos.get("khatma", 1)}
    if not valid_position(target):
        raise HTTPException(422, "الموضع مش صحيح")
    gap = position_rank(target) - position_rank(server_pos)
    if gap < -20:
        raise HTTPException(409, "دي مش الآية الحالية بتاعتك، كمّل من مكانك")
    if gap < 0:
        # الخادم عدّى الآية: لو اتحسبت قبل كده نجاح بلا إضافة تانية،
        # ولو الموضع اتقدم بمزامنة من غير جواهرها تتحسب دلوقتي مرة
        # واحدة والموضع ما يرجعش للخلف أبدًا.
        already = await db.ledger.find_one({
            "username": user["_id"], "type": "reading",
            "surah": target["surah"], "ayah": target["ayah"],
            "khatma": target.get("khatma", 1)})
        if already:
            fresh = await db.users.find_one({"_id": user["_id"]}, {"avatar_jpeg": 0})
            level, _ = level_of(fresh.get("total_gems", 0), settings, fresh.get("level_bonus", 0))
            nonce_doc = fresh.get("nonce") or {}
            return {"awarded": 0, "gems": fresh.get("gems", 0),
                    "total_gems": fresh.get("total_gems", 0), "level": level,
                    "next": fresh.get("position"), "duplicate": True,
                    "tajweed_report": tajweed_report_view(fresh),
                    "next_nonce": nonce_doc.get("value", "")}
    if gap > 20:
        raise HTTPException(409, "دي مش الآية الحالية بتاعتك، كمّل من مكانك")
    # nonce لمرة واحدة: لازم يطابق nonce الموضع الحالي الصادر من الخادم
    nonce_doc = user.get("nonce") or {}
    if gap == 0 and (not body.nonce or body.nonce != nonce_doc.get("value")):
        raise HTTPException(409, "الآية دي اتحسبت خلاص، كمّل من مكانك")
    pos = target
    device_id = (body.device_id or "").strip()[:128] or "unknown"

    info = ayah_info(pos["surah"], pos["ayah"])
    letters = info["letters"]
    accuracy = body.accuracy / 100.0 if body.accuracy > 1 else body.accuracy
    accuracy = max(0.0, min(1.0, accuracy))
    # بوابة إتمام: دقة أقل من الحد الأدنى أو مدة مستحيلة فيزيائيًا =
    # رفض كامل بلا تقدم وبلا جواهر وبلا استهلاك nonce. العميل الشرعي
    # يرسل دقة كاملة ومدة لا تقل عن 46ms/حرف، فلا ينكسر قارئ حقيقي.
    try:
        min_accuracy = float(settings.get("min_accuracy", 0.9))
    except (TypeError, ValueError):
        min_accuracy = 0.9
    if not (0 < min_accuracy <= 1):
        min_accuracy = 0.9
    engine = str(getattr(body, "engine", "lite") or "lite").lower()
    if engine not in ("lite", "full", "asr"):
        engine = "lite"
    # البديل الاحتياطي بيبعت دقة بوابة تقريبية 0.95، ووسمه
    # بيروح للوج/تحليل الاستخدام للمراجعة. التجويد نفسه عمره
    # ما يرفض إتمام ولا يقلل جواهر آية حروفها اتقالت صح.
    effective_min_accuracy = min(min_accuracy, 0.9) if engine == "asr" else min_accuracy
    if accuracy < effective_min_accuracy:
        raise HTTPException(422, "القراءة دي مش واضحة كفاية، اقرأ الآية تاني على مهلك")
    impossible_ms = max(400, int(letters * 40))
    # مدة من إصدار النونس بحد 20ms/حرف (أحمد 1.0.56): مضاعفتها
    # لـ40 كانت بترفض دفعات آيات اتقرت فعلًا قبل وصول إتمام اللي
    # قبلها، فالجواهر والموضع يبانوا معلّقين. مدة الجسم نفسها
    # لسه بحد الاستحالة الكامل تحت.
    issued_ms = max(400, int(letters * 20))
    issued = (user.get("nonce") or {}).get("issued_at")
    if gap == 0 and issued is not None:
        try:
            elapsed_ms = (now() - issued).total_seconds() * 1000
            if elapsed_ms < issued_ms:
                raise HTTPException(422, "المدة دي أسرع من قراءة حقيقية، اقرأ الآية على مهلك")
        except HTTPException: raise
        except Exception: pass
    if int(body.duration_ms or 0) < impossible_ms:
        raise HTTPException(422, "المدة دي أسرع من قراءة حقيقية، اقرأ الآية على مهلك")
    min_ms = max(700, int(letters * 45))
    max_ms = int(letters * 4000) + 120_000
    duration_ms = max(min_ms, min(max_ms, int(body.duration_ms or min_ms)))
    correct = body.correct_letters
    if correct is None:
        correct = round(letters * accuracy)
    correct = max(0, min(letters, int(correct)))
    if correct <= 0:
        raise HTTPException(422, "مفيش حروف صحيحة في المحاولة دي، اقرأ الآية تاني")
    # لا جواهر أكثر مما تبرره الدقة المسجلة. في البديل
    # الاحتياطي القبول كلمة كلمة بالترتيب، فالجواهر على
    # الحروف المقبولة نفسها والدقة للمراجعة بس.
    if engine == "asr":
        awarded = int(min(correct, letters))
    else:
        awarded = int(min(correct, round(letters * accuracy) if accuracy > 0 else 0))

    if not settings.get("earning_enabled", True):
        awarded = 0
    # سقف يومي (صفر = بلا حد)
    cap = int(settings["daily_gem_cap"])
    if cap > 0:
        today = await db.ledger.aggregate([
            {"$match": {"username": user["_id"], "type": "reading",
                        "created_at": {"$gte": cairo_day_start()}}},
            {"$group": {"_id": None, "sum": {"$sum": "$delta"}}},
        ]).to_list(1)
        earned_today = today[0]["sum"] if today else 0
        remaining = cap - earned_today
        # السقف يصفّر الجائزة ولا يوقف القراءة ولا التقدم
        awarded = min(awarded, max(0, remaining))

    # سقف معدل كسب بالساعة ضد القراءة الآلية، القراءة والتقدم يكملوا
    hour_rows = await db.ledger.aggregate([
        {"$match": {"username": user["_id"], "type": "reading",
                    "created_at": {"$gte": now() - timedelta(hours=1)}}},
        {"$group": {"_id": None, "sum": {"$sum": "$delta"}}},
    ]).to_list(1)
    earned_hour = hour_rows[0]["sum"] if hour_rows else 0
    awarded = min(awarded, max(0, 40000 - earned_hour))
    nxt = next_position(pos)
    if position_rank(server_pos) > position_rank(nxt):
        nxt = server_pos  # إتمام متأخر: جواهره تتحسب والموضع ما يرجعش
    # nonce الآية التالية يتصدر مع الإتمام نفسه: العميل يبعت إتمام
    # اللي بعدها فورًا من غير رحلة reading/next ولا سباق تبديل.
    next_nonce = secrets.token_urlsafe(24)
    claimed = await db.users.update_one(
        {"_id": user["_id"],
         "position.surah": server_pos["surah"], "position.ayah": server_pos["ayah"],
         "position.khatma": server_pos.get("khatma", 1)},
        {"$set": {"nonce": {"value": next_nonce, "surah": nxt["surah"],
                            "ayah": nxt["ayah"], "khatma": nxt.get("khatma", 1),
                            "issued_at": now()},
                  "position": nxt, "last_seen": now()},
         "$inc": {"gems": awarded, "total_gems": awarded}},
    )
    if claimed.modified_count != 1:
        raise HTTPException(409, "الآية دي اتحسبت خلاص")
    try:
        await db.ledger.insert_one({
        "username": user["_id"], "delta": awarded, "type": "reading",
        "surah": pos["surah"], "ayah": pos["ayah"], "khatma": pos.get("khatma", 1),
        "accuracy": accuracy, "duration_ms": duration_ms,
        "engine": engine,
        "device_id": device_id,
        "idempotency_key": body.idempotency_key, "created_at": now(),
        })
    except DuplicateKeyError:
        pass  # الجواهر والموضع اتطبقوا خلاص؛ لا 500 يضيّع الإتمام
    tajweed_ayah = clean_tajweed_ayah(
        getattr(body, "tajweed", None), pos["surah"], pos["ayah"], engine)
    tajweed_report = None
    if tajweed_ayah is not None:
        try:
            fresh_for_report = await db.users.find_one(
                {"_id": user["_id"]}, {"tajweed_report": 1})
            merged_report = merge_tajweed_report(
                (fresh_for_report or {}).get("tajweed_report"), tajweed_ayah)
            await db.users.update_one(
                {"_id": user["_id"]},
                {"$set": {"tajweed_report": merged_report}})
            tajweed_report = tajweed_report_view(
                {"tajweed_report": merged_report})
        except Exception:
            tajweed_report = None
    async def _after_complete():
        # لو الحساب اتحذف أو اتسجل من جديد بعد الإتمام، اللوج
        # والإشعار ما يتكتبوش على الحساب الجديد بنفس البريد.
        still = await db.users.find_one(
            {"_id": user["_id"]}, {"user_id": 1, "deleting": 1})
        if (not still or still.get("deleting")
                or int(still.get("user_id") or 0) != int(user.get("user_id") or 0)):
            return
        await log_event(user["_id"], "reading", gems=awarded,
                        surah=pos["surah"], ayah=pos["ayah"],
                        duration_ms=duration_ms, engine=engine,
                        tajweed_score=(tajweed_ayah or {}).get("score"),
                        started_at=now() - timedelta(milliseconds=duration_ms))
        # قاعدة أحمد: جزء كامل (10,000 حرف/جوهرة) في أقل من ربع ساعة
        # = سكربت. إشعار للأدمن بس، مرة كل ربع ساعة لكل مستخدم.
        try:
            window_start = now() - timedelta(minutes=15)
            rows = await db.ledger.find(
                {"username": user["_id"], "type": "reading",
                 "created_at": {"$gte": window_start}},
                {"delta": 1, "created_at": 1, "duration_ms": 1}).sort("created_at", 1).to_list(10000)
            gems_15 = sum(int(r.get("delta") or 0) for r in rows)
            if gems_15 >= 10000 and rows:
                first_started = rows[0]["created_at"] - timedelta(
                    milliseconds=rows[0].get("duration_ms") or 0)
                span_s = max(1.0, (rows[-1]["created_at"]
                                   - first_started).total_seconds())
                recent = await db.broadcasts.find_one({
                    "kind": "script_alert", "about_username": user["_id"],
                    "created_at": {"$gte": window_start}})
                if not recent:
                    await _notify_admins(
                        "تحذير سكربت: جزء في أقل من ربع ساعة",
                        f"المستخدم {display_name_of(user)} ({user['_id']}) "
                        f"جمع {gems_15:,} جوهرة في {span_s / 60:.1f} دقيقة بس، "
                        f"يعني ختم جزء كامل (20 صفحة) في أقل من ربع ساعة. "
                        f"ده سكربت حسب قاعدتك. افتح تحليل الاستخدام "
                        f"وابحث ببريده عشان تراجعه وتحذره وتتعامل معاه.",
                        kind="script_alert", about=user["_id"], days=30, perm="usage")
        except Exception:
            pass
    asyncio.create_task(_after_complete())
    fresh = await db.users.find_one({"_id": user["_id"]}, {"avatar_jpeg": 0})
    level, _ = level_of(fresh.get("total_gems", 0), settings, fresh.get("level_bonus", 0))
    return {"awarded": awarded, "gems": fresh.get("gems", 0),
            "total_gems": fresh.get("total_gems", 0), "level": level, "next": nxt,
            "engine": engine,
            "tajweed_report": tajweed_report or tajweed_report_view(fresh),
            "next_nonce": next_nonce,
            "next_letters": ayah_info(nxt["surah"], nxt["ayah"])["letters"]}


# ---------------- السحب ----------------
def withdrawal_view(w: dict, settings: dict, admin: bool = False) -> dict:
    # مبلغ الجنيه محفوظ لحظة الطلب؛ تغيير السعر بعدها لا يغيّر طلبًا قائمًا
    egp = w["amount_egp"] if w.get("amount_egp") is not None else egp_of(w["amount_gems"], settings)
    egp_str = ("%f" % egp).rstrip("0").rstrip(".")
    view = {
        "id": str(w["_id"]), "username": w["username"],
        "amount_gems": w["amount_gems"], "egp": egp, "status": w["status"],
        "created_at": w["created_at"].isoformat() if w.get("created_at") else None,
        "decided_at": w["decided_at"].isoformat() if w.get("decided_at") else None,
    }
    if admin:
        view["phone"] = w["phone"]
        view["dial_code"] = f"*9*7*{w['phone']}*{egp_str}#"
    return view


@app.post("/api/withdraw")
async def withdraw(body: WithdrawIn, user: dict = Depends(current_user)):
    ensure_not_banned(user)
    settings = await get_settings()
    if not settings["withdraw_enabled"]:
        raise HTTPException(403, "السحب مقفول دلوقتي من الإدارة")
    phone = re.sub(r"\D", "", body.phone or "")
    if not PHONE_RE.match(phone):
        raise HTTPException(422, "رقم فودافون كاش لازم يكون 11 رقم ويبدأ بـ010")
    minimum = int(settings["min_withdraw_gems"])
    if body.amount_gems < minimum:
        raise HTTPException(422, f"أقل سحب {minimum:,} جوهرة")
    per_egp = int(settings.get("gems_per_egp", 5000) or 5000)
    if per_egp <= 0:
        per_egp = 5000
    if body.amount_gems % per_egp != 0:
        raise HTTPException(
            422, f"مبلغ السحب لازم يكون مضاعف {per_egp:,} جوهرة (جنيهات كاملة)")
    # حد سحب الشخص في اليوم بالجنيه (افتراضي 50، صفر = بلا حد)
    daily_limit = float(settings.get("daily_withdraw_egp_limit", 50) or 0)
    if daily_limit > 0:
        today_rows = await db.withdrawals.find(
            {"username": user["_id"], "status": {"$in": ["pending", "approved"]},
             "created_at": {"$gte": cairo_day_start()}},
            {"amount_egp": 1, "amount_gems": 1}).to_list(100)
        used_egp = sum(
            float(r.get("amount_egp") if r.get("amount_egp") is not None
                  else egp_of(r.get("amount_gems", 0), settings))
            for r in today_rows)
        new_egp = body.amount_gems / per_egp
        if used_egp + new_egp > daily_limit:
            raise HTTPException(
                422,
                f"حد السحب اليومي {daily_limit:g} جنيه، "
                f"انت طلبت النهاردة {used_egp:g} جنيه، جرّب بكرة أو قلّل المبلغ")
    pending = await db.withdrawals.count_documents({"username": user["_id"], "status": "pending"})
    if pending >= 1:
        raise HTTPException(409, "عندك طلب سحب لسه بيتراجع، استنى لما يخلص")
    # خصم فوري ذري عند الطلب
    deducted = await db.users.update_one(
        {"_id": user["_id"], "gems": {"$gte": body.amount_gems}},
        {"$inc": {"gems": -body.amount_gems}})
    if deducted.modified_count != 1:
        raise HTTPException(422, "جواهرك مش مكفية مبلغ السحب ده")
    doc = {"username": user["_id"], "phone": phone, "amount_gems": body.amount_gems,
           "amount_egp": body.amount_gems // per_egp, "gems_per_egp": per_egp,
           "status": "pending", "created_at": now(), "decided_at": None, "decided_by": None}
    try:
        result = await db.withdrawals.insert_one(doc)
    except DuplicateKeyError:
        # فهرس الطلب المعلق الواحد مسك سباق طلبين: رجّع الخصم وارفض التاني
        await db.users.update_one({"_id": user["_id"]},
                                  {"$inc": {"gems": body.amount_gems}})
        raise HTTPException(409, "عندك طلب سحب لسه بيتراجع، استنى لما يخلص")
    doc["_id"] = result.inserted_id
    await db.ledger.insert_one({
        "username": user["_id"], "delta": -body.amount_gems, "type": "withdraw_hold",
        "withdrawal_id": str(result.inserted_id), "created_at": now()})
    # إشعار للأدمن بطلب سحب جديد كوثيقة موجهة، فيطلع إشعار نظام
    # حتى لو الطلب جه والتطبيق مقفول (أحمد 1.0.40)
    await _notify_admins("طلب سحب جديد في إقرأ",
                  f"{display_name_of(user)} طلب سحب {body.amount_gems:,} "
                  f"جوهرة ({body.amount_gems // per_egp} جنيه) على فودافون كاش.",
                  "withdraw_request", about=user["_id"], perm="withdrawals")
    fresh = await db.users.find_one({"_id": user["_id"]})
    return {"withdrawal": withdrawal_view(doc, settings), "gems": fresh.get("gems", 0),
            "message": "طلب السحب اتبعت وبيتراجع، هيوصلك على فودافون كاش بعد الموافقة"}


@app.get("/api/me/withdrawals")
async def my_withdrawals(user: dict = Depends(current_user)):
    settings = await get_settings()
    rows = await db.withdrawals.find({"username": user["_id"]}).sort("created_at", -1).limit(50).to_list(50)
    return {"items": [withdrawal_view(w, settings) for w in rows]}


@app.get("/api/withdrawals/public")
async def public_withdrawals(user: dict = Depends(current_user)):
    # إثباتات السحب للمستخدمين المسجلين بس (مراجعة 1.0.54)،
    # ومن غير بريد/يوزر صاحب السحب: الاسم والمبلغ ووقته بس
    settings = await get_settings()
    rows = await db.withdrawals.find({"status": "approved"}).sort("decided_at", -1).limit(50).to_list(50)
    users = {u["_id"]: u for u in await db.users.find(
        {"_id": {"$in": list({w["username"] for w in rows})}},
        {"display_name": 1, "name": 1, "username": 1}).to_list(50)}
    items = []
    for w in rows:
        if w["username"] not in users:
            continue  # سحب يتيم لحساب محذوف لا يظهر
        item = withdrawal_view(w, settings)
        item.pop("username", None)
        item["display_name"] = display_name_of(users.get(w["username"], {"username": w["username"]}))
        items.append(item)
    return {"items": items}


# ---------------- الترتيب ----------------
_lb_cache: dict = {}  # period -> (expires_at, rows) كاش 5 ثواني للسرعة

@app.get("/api/leaderboard")
async def leaderboard(period: str = Query("daily"), user: dict = Depends(current_user)):
    settings = await get_settings()
    if not settings["leaderboard_enabled"]:
        raise HTTPException(403, "الترتيب مقفول دلوقتي من الإدارة")
    local = now().astimezone(CAIRO)
    if period == "daily":
        start_local = local.replace(hour=0, minute=0, second=0, microsecond=0)
    elif period == "weekly":
        start_local = (local - timedelta(days=local.weekday())).replace(
            hour=0, minute=0, second=0, microsecond=0)
    elif period == "monthly":
        start_local = local.replace(day=1, hour=0, minute=0, second=0, microsecond=0)
    else:
        raise HTTPException(422, "الفترة لازم daily أو weekly أو monthly")
    start = start_local.astimezone(timezone.utc)
    ensure_not_banned(user)
    match = {"type": "reading", "delta": {"$gt": 0}, "created_at": {"$gte": start}}
    # استبعاد المحظورين من الترتيب بربط مجموعة المستخدمين، وفرز ثانوي
    # ثابت باسم المستخدم عشان التعادل ترتيبه لا يتغير بين طلب وطلب
    not_banned = [
        {"$lookup": {"from": "users", "localField": "_id",
                     "foreignField": "_id", "as": "_u",
                     "pipeline": [{"$project": {
                         "banned": 1, "deleting": 1, "avatar_updated_at": 1, "google_picture": 1, "display_name": 1, "name": 1, "username": 1,
                         "total_gems": 1, "level_bonus": 1}}]}},
        {"$match": {"_u.0": {"$exists": True},
                    "_u.banned": {"$ne": True},
                    "_u.deleting": {"$ne": True}}},
    ]
    # تجميع واحد فقط (1.0.10): كان طلبين متوازيين ثم ثالثًا متسلسلًا
    # لرتبتي، وكل رحلة لقاعدة البيانات ~240ms فالمجموع ~700ms.
    # $rank على الجواهر وحدها رتبة تنافسية (المتعادلون نفس الرتبة)،
    # و$facet يرجع أعلى 50 وصفّي في نفس الرحلة. الفرز الثانوي باسم
    # المستخدم داخل facet فقط لثبات حد الخمسين عند التعادل، ولا يدخل
    # في حساب الرتبة حتى لا يكسر تعادلها.
    cached = _lb_cache.get(period)
    if cached and cached[0] > time.time():
        rows = cached[1]
    else:
        rows = await db.ledger.aggregate([
            {"$match": match},
            {"$group": {"_id": "$username", "gems": {"$sum": "$delta"}}},
            *not_banned,
            {"$setWindowFields": {"sortBy": {"gems": -1},
                                  "output": {"rank": {"$rank": {}}}}},
            {"$sort": {"gems": -1, "_id": 1}},
            {"$project": {"_id": 1, "gems": 1, "rank": 1,
                          "avatar_updated_at": {"$first": "$_u.avatar_updated_at"},
                          "google_picture": {"$first": "$_u.google_picture"},
                          "display_name": {"$first": "$_u.display_name"},
                          "google_name": {"$first": "$_u.name"},
                          "total_gems": {"$first": "$_u.total_gems"},
                          "level_bonus": {"$first": "$_u.level_bonus"}}},
        ]).to_list(10000)
        _lb_cache[period] = (time.time() + 5, rows)
    top = rows[:50]
    me_rows = [r for r in rows if r["_id"] == user["_id"]]
    items = [{"rank": r["rank"], "username": r["_id"],
              "display_name": (r.get("display_name") or (r.get("google_name") if r.get("google_name") != r["_id"] else None) or str(r["_id"]).split("@")[0])[:40],
              "gems": r["gems"],
              "level": level_of(r.get("total_gems", 0) or 0, settings,
                                r.get("level_bonus", 0) or 0)[0],
              "avatar_url": avatar_url(r["_id"], r.get("avatar_updated_at"), r.get("google_picture", ""))} for r in top]
    my_gems = me_rows[0]["gems"] if me_rows else 0
    my_rank = me_rows[0]["rank"] if me_rows and my_gems > 0 else None
    return {"period": period, "items": items,
            "me": {"rank": my_rank, "gems": my_gems, "username": user["_id"],
                   "display_name": display_name_of(user),
                   "level": level_of(user.get("total_gems", 0), settings,
                                     user.get("level_bonus", 0))[0],
                   "avatar_url": avatar_url(user["username"], user.get("avatar_updated_at"), user.get("google_picture", ""))}}


# ---------------- الإذاعة / الإشعارات ----------------

async def _notify(target: str, title: str, body: str, kind: str,
                  days: int = 30, about: str = ""):
    """وثيقة إشعار موجهة؛ محاولتين وفشلها يتلوج وما يبوّظش العملية."""
    doc = {"title": title, "body": body, "image_url": "", "link_url": "",
           "target_username": target, "about_username": about,
           "kind": kind, "created_at": now(),
           "expires_at": now() + timedelta(days=days)}
    for attempt in range(2):
        try:
            await db.broadcasts.insert_one(dict(doc))
            return True
        except Exception as e:
            print(f"notify failed kind={kind} attempt={attempt}: {e}")
    return False

async def _notify_admins(title: str, body: str, kind: str,
                         days: int = 30, about: str = "", perm: str = ""):
    """إشعار للأدمن + المشرفين أصحاب الصلاحية (إصلاح 1.0.49:
    الدالة كانت مستدعاة وغير معرّفة فإشعار السكربت ما اتعملش أبدًا)."""
    targets = [ADMIN_EMAIL]
    try:
        query = {"is_moderator": True}
        if perm:
            query["permissions"] = perm
        mods = await db.users.find(query, {"_id": 1}).to_list(50)
        targets += [m["_id"] for m in mods if m["_id"] != ADMIN_EMAIL]
    except Exception as e:
        print(f"notify_admins lookup failed: {e}")
    for t in targets:
        await _notify(t, title, body, kind, days=days, about=about)

def broadcast_view(b: dict, read: bool = False) -> dict:
    return {
        "id": str(b["_id"]), "title": b.get("title", ""), "body": b.get("body", ""),
        "image_url": b.get("image_url", ""), "link_url": b.get("link_url", ""),
        "created_at": b["created_at"].isoformat() if b.get("created_at") else None,
        "expires_at": b["expires_at"].isoformat() if b.get("expires_at") else None,
        "target_username": b.get("target_username") or None,
        "kind": b.get("kind") or "",
        "about_username": b.get("about_username") or "",
        "read": read,
    }


async def _visible_broadcast_rows(user: dict, settings: dict,
                                  limit: int = 100,
                                  exclude_ids: list | None = None) -> list:
    general = ([{"target_username": None},
                {"target_username": {"$exists": False}},
                {"target_username": ""}]
               if settings.get("broadcasts_enabled", True)
               and not user.get("banned") else [])
    query = {"$and": [
        {"$or": [{"expires_at": None}, {"expires_at": {"$gt": now()}}]},
        {"$or": general + [{"target_username": user["_id"]}]},
    ]}
    if exclude_ids:
        query["$and"].append({"_id": {"$nin": exclude_ids}})
    return await db.broadcasts.find(query).sort(
        "created_at", -1).limit(limit).to_list(limit)


async def _mark_broadcasts_for_user(user: dict, rows: list,
                                    hidden: bool = False):
    """علامة قراءة/حذف عند المستخدم ده بس (أحمد 1.0.53):
    الرسالة نفسها تفضل عند الناس كلها، وهو بس اللي ما يشوفهاش."""
    if not rows:
        return
    ops = []
    for b in rows:
        fields = {"expires_at": b.get("expires_at"), "read_at": now()}
        if hidden:
            fields["hidden"] = True
        ops.append(UpdateOne(
            {"username": user["_id"], "broadcast_id": str(b["_id"])},
            {"$set": fields,
             "$setOnInsert": {"username": user["_id"],
                              "broadcast_id": str(b["_id"])}},
            upsert=True))
    await db.broadcast_reads.bulk_write(ops, ordered=False)


async def _broadcast_items(user: dict, settings: dict) -> dict:
    # الإشعارات الموجهة (رصيد/سحب/تسجيل) توصل دائمًا حتى لو الإذاعة
    # العامة مقفولة من التحكمات أو المستخدم محظور (أحمد 1.0.49:
    # إضافة الرصيد ما وصلتش). العامة بس هي اللي يحكمها المفتاح.
    # المحذوف عند المستخدم يتشال من الاستعلام نفسه قبل الحد،
    # فاللي بعده يظهر مكانه بدل قائمة ناقصة
    hidden_rows = await db.broadcast_reads.find(
        {"username": user["_id"], "hidden": True}).limit(1000).to_list(1000)
    hidden_oids = []
    for r in hidden_rows:
        try:
            hidden_oids.append(ObjectId(r.get("broadcast_id", "")))
        except Exception:
            pass
    rows = await _visible_broadcast_rows(
        user, settings, limit=50, exclude_ids=hidden_oids)
    read_ids = set()
    if rows:
        reads = await db.broadcast_reads.find(
            {"username": user["_id"],
             "broadcast_id": {"$in": [str(r["_id"]) for r in rows]}}).to_list(50)
        read_ids = {r["broadcast_id"] for r in reads}
    items = [broadcast_view(b, str(b["_id"]) in read_ids) for b in rows]
    return {"items": items, "unread": sum(1 for i in items if not i["read"])}


@app.get("/api/broadcasts")
async def broadcasts(user: dict = Depends(current_user)):
    return await _broadcast_items(user, await get_settings())


@app.get("/api/poll")
async def poll(user: dict = Depends(current_user)):
    """استطلاع واحد خفيف بدل ستة طلبات كل 15 ثانية (أحمد 1.0.49):
    حسابي + الإشعارات + شارة طلبات السحب للأدمن في رد واحد مشفر،
    فيوصل الرصيد والإشعار في ثواني ومن غير تقل على التطبيق."""
    settings = await get_settings()
    # آخر نشاط حقيقي: يتحدث من الاستطلاع بس لو عدى دقيقة (خفيف)
    try:
        seen = user.get("last_seen")
        if seen is not None and seen.tzinfo is None:
            seen = seen.replace(tzinfo=timezone.utc)
        if seen is None or (now() - seen).total_seconds() > 60:
            await db.users.update_one({"_id": user["_id"]},
                                      {"$set": {"last_seen": now()}})
    except Exception:
        pass
    async def pending_count():
        perms = user.get("permissions") or []
        if user.get("is_admin") or "withdrawals" in perms:
            return await db.withdrawals.count_documents({"status": "pending"})
        return 0
    avail, inbox, pending = await asyncio.gather(
        withdraw_availability(user, settings),
        _broadcast_items(user, settings),
        pending_count())
    # التقرير ما يسافرش مع poll كل كام ثانية؛ رد إتمام الآية
    # و/api/me بيحدثوه، والحساب مربوط بجهاز واحد.
    return {"me": {**public_user(user, settings), **avail},
            "broadcasts": inbox, "admin_pending_withdrawals": pending}


@app.post("/api/broadcasts/{broadcast_id}/read")
async def broadcast_read(broadcast_id: str, user: dict = Depends(current_user)):
    try:
        oid = ObjectId(broadcast_id)
    except Exception:
        raise HTTPException(404, "الإذاعة دي مش موجودة")
    existing = await db.broadcasts.find_one(
        {"_id": oid,
         "$or": [{"expires_at": None}, {"expires_at": {"$gt": now()}}]})
    if not existing:
        raise HTTPException(404, "الإذاعة دي مش موجودة أو خلصت")
    await db.broadcast_reads.update_one(
        {"username": user["_id"], "broadcast_id": broadcast_id},
        {"$set": {"expires_at": existing.get("expires_at")},
         "$setOnInsert": {"username": user["_id"],
                          "broadcast_id": broadcast_id, "read_at": now()}},
        upsert=True)
    return {"ok": True}


@app.post("/api/broadcasts/read-all")
async def broadcasts_read_all(user: dict = Depends(current_user)):
    """فتح الجرس = قرأ كل حاجة (أحمد 1.0.53): الأرقام تتلغي على
    طول من غير ما يضغط على كل رسالة نفسها."""
    rows = await _visible_broadcast_rows(user, await get_settings(),
                                         limit=1000)
    await _mark_broadcasts_for_user(user, rows)
    return {"ok": True, "read": len(rows)}


@app.delete("/api/broadcasts/{broadcast_id}/mine")
async def broadcast_delete_mine(broadcast_id: str,
                                user: dict = Depends(current_user)):
    """حذف الرسالة من عند المستخدم ده بس، مش عند الناس كلها."""
    try:
        oid = ObjectId(broadcast_id)
    except Exception:
        raise HTTPException(404, "الإشعار ده مش موجود")
    existing = await db.broadcasts.find_one(
        {"_id": oid,
         "$or": [{"expires_at": None}, {"expires_at": {"$gt": now()}}]})
    target = (existing or {}).get("target_username") or ""
    if not existing or target not in ("", user["_id"]):
        raise HTTPException(404, "الإشعار ده مش موجود أو خلص")
    await _mark_broadcasts_for_user(user, [existing], hidden=True)
    return {"ok": True}


@app.post("/api/broadcasts/delete-mine-all")
async def broadcasts_delete_mine_all(user: dict = Depends(current_user)):
    """حذف كل الإشعارات من عند المستخدم ده بس براحته."""
    rows = await _visible_broadcast_rows(user, await get_settings(),
                                         limit=1000)
    await _mark_broadcasts_for_user(user, rows, hidden=True)
    return {"ok": True, "deleted": len(rows)}


# ---------------- الأدمن ----------------
class ModeratorIn(BaseModel):
    is_moderator: bool
    permissions: list[str] = []


async def _resolve_user_id(username: str) -> str:
    """يقبل البريد أو الـID التسلسلي في كل إجراءات الأدمن."""
    u = username.strip().lower()
    if u.isdigit():
        doc = await db.users.find_one({"user_id": int(u)}, {"_id": 1})
        if doc: return doc["_id"]
    return u

@app.post("/api/admin/users/{username}/moderator")
async def admin_set_moderator(username: str, body: ModeratorIn,
                              user: dict = Depends(admin_user)):
    # admin_user يرفض المشرف هنا لأن perm=moderators مش في صلاحياته
    username = await _resolve_user_id(username)
    target = await db.users.find_one({"_id": username})
    if not target:
        raise HTTPException(404, "المستخدم مش موجود")
    if target.get("is_admin"):
        raise HTTPException(400, "الأدمن صلاحياته كاملة أصلًا")
    perms = [x for x in body.permissions if x in MODERATOR_PERMISSIONS]
    await db.users.update_one({"_id": username}, {"$set": {
        "is_moderator": bool(body.is_moderator),
        "permissions": perms if body.is_moderator else [],
    }})
    await _notify(username, "صلاحية مشرف في إقرأ",
                  "بقيت مشرف في إقرأ بصلاحيات من الإدارة."
                  if body.is_moderator else
                  "اتشالت صلاحية المشرف من حسابك.",
                  "moderator_set")
    await log_event(username, "moderator_set",
                    by=user["_id"], is_moderator=bool(body.is_moderator),
                    permissions=perms)
    return {"ok": True, "is_moderator": bool(body.is_moderator),
            "permissions": perms if body.is_moderator else []}

@app.get("/api/admin/stats")
async def admin_stats(user: dict = Depends(admin_user)):
    settings = await get_settings()
    local = now().astimezone(CAIRO)
    today_start = cairo_day_start()
    month_start = local.replace(day=1, hour=0, minute=0, second=0, microsecond=0).astimezone(timezone.utc)
    week_start = (local - timedelta(days=local.weekday())).replace(
        hour=0, minute=0, second=0, microsecond=0).astimezone(timezone.utc)

    async def approved_sum(since=None):
        match = {"status": "approved"}
        if since:
            match["decided_at"] = {"$gte": since}
        rows = await db.withdrawals.aggregate([
            {"$match": match},
            {"$group": {"_id": None, "gems": {"$sum": "$amount_gems"}, "count": {"$sum": 1}}},
        ]).to_list(1)
        gems = rows[0]["gems"] if rows else 0
        return {"gems": gems, "egp": egp_of(gems, settings), "count": rows[0]["count"] if rows else 0}

    async def issued_sum(since=None):
        match = {"type": "reading", "delta": {"$gt": 0}}
        if since:
            match["created_at"] = {"$gte": since}
        rows = await db.ledger.aggregate([
            {"$match": match}, {"$group": {"_id": None, "gems": {"$sum": "$delta"}}}]).to_list(1)
        return rows[0]["gems"] if rows else 0

    # كل الاستعلامات التسعة متوازية (1.0.10): كانت متسلسلة فتتكلف
    # تسع رحلات لقاعدة البيانات (~2.2 ثانية)، ودلوقتي رحلة واحدة تقريبًا
    (users_total, users_banned, users_new_today, pending_withdrawals,
     transferred_today, transferred_month, transferred_total,
     gems_issued_today, gems_issued_week, gems_issued_month,
     gems_issued_total) = await asyncio.gather(
        db.users.count_documents({}),
        db.users.count_documents({"banned": True}),
        db.users.count_documents({"created_at": {"$gte": today_start}}),
        db.withdrawals.count_documents({"status": "pending"}),
        approved_sum(today_start),
        approved_sum(month_start),
        approved_sum(),
        issued_sum(today_start),
        issued_sum(week_start),
        issued_sum(month_start),
        issued_sum(),
    )
    return {
        "users_total": users_total,
        "users_banned": users_banned,
        "users_new_today": users_new_today,
        "pending_withdrawals": pending_withdrawals,
        "transferred_today": transferred_today,
        "transferred_month": transferred_month,
        "transferred_total": transferred_total,
        "gems_issued_today": gems_issued_today,
        "gems_issued_week": gems_issued_week,
        "gems_issued_month": gems_issued_month,
        "gems_issued_total": gems_issued_total,
    }


@app.get("/api/admin/users")
async def admin_users(q: str = Query(""), banned: bool = Query(False), user: dict = Depends(admin_user)):
    settings = await get_settings()
    query = {}
    if banned:
        query["banned"] = True
    if q.strip():
        term = q.strip().lower()
        ors = [{"_id": {"$regex": re.escape(term)}},
               {"email": {"$regex": re.escape(term)}},
               {"display_name": {"$regex": re.escape(term), "$options": "i"}}]
        if term.isdigit():
            ors.append({"user_id": int(term)})
        query["$or"] = ors
    rows = await db.users.find(query, {"avatar_jpeg": 0,
                                       "device_public_key": 0}).sort("created_at", -1).limit(50).to_list(50)
    return {"items": [public_user(u, settings) for u in rows]}


@app.get("/api/admin/users/{username}")
async def admin_user_detail(username: str, user: dict = Depends(admin_user)):
    settings = await get_settings()
    lookup = ({"user_id": int(username)} if username.strip().isdigit()
              else {"_id": username.lower()})
    target = await db.users.find_one(lookup,
                                     {"avatar_jpeg": 0,
                                      "device_public_key": 0})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    ledger, withdrawals = await asyncio.gather(
        db.ledger.find({"username": target["_id"]}).sort("created_at", -1).limit(30).to_list(30),
        db.withdrawals.find({"username": target["_id"]}).sort("created_at", -1).limit(20).to_list(20),
    )
    detail = public_user(target, settings)
    detail["device_ids"] = target.get("device_ids", [])
    detail["is_moderator"] = bool(target.get("is_moderator"))
    detail["permissions"] = list(target.get("permissions") or [])
    detail["last_seen"] = target["last_seen"].isoformat() if target.get("last_seen") else None
    detail["ledger"] = [{
        "delta": r["delta"], "type": r["type"], "surah": r.get("surah"), "ayah": r.get("ayah"),
        "reason": r.get("reason", ""),
        "created_at": r["created_at"].isoformat() if r.get("created_at") else None,
    } for r in ledger]
    detail["withdrawals"] = [withdrawal_view(w, settings, admin=True) for w in withdrawals]
    return detail


@app.post("/api/admin/users/{username}/ban")
async def admin_ban(username: str, body: BanIn, user: dict = Depends(admin_user)):
    target_id = await _resolve_user_id(username)
    if target_id == user["_id"]:
        raise HTTPException(422, "مش هتحظر نفسك يا أدمن")
    target = await db.users.find_one(
        {"_id": target_id}, {"is_admin": 1, "email": 1, "deleting": 1})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    if target.get("is_admin") or target.get("email") == ADMIN_EMAIL:
        raise HTTPException(422, "حساب الأدمن ما يتحظرش")
    if target.get("deleting"):
        raise HTTPException(
            409, "الحساب ده في نص حذف، كمّل الحذف من تفاصيل المستخدم")
    result = await db.users.update_one(
        {"_id": target_id, "is_admin": {"$ne": True},
         "deleting": {"$ne": True}},
        {"$set": {"banned": body.banned}})
    if result.matched_count == 0:
        raise HTTPException(404, "المستخدم ده مش موجود")
    await _notify(target_id,
                  "حسابك اتوقف" if body.banned else "حسابك رجع يشتغل",
                  "حسابك موقوف من الإدارة، كلّم الدعم لو شايف إن ده غلط."
                  if body.banned else
                  "تم فك الحظر عن حسابك، تقدر تكمل قراءتك دلوقتي.",
                  "admin_ban")
    return {"ok": True, "username": target_id, "banned": body.banned}


async def _delete_user_related_data(target_id: str) -> dict:
    """يمسح كل بيانات مستخدم من المجموعات المرتبطة ويرجع أعدادها.

    الترتيب والإثباتات مش مخزنين لوحدهم: الترتيب من ledger وusers،
    وإثباتات السحب من withdrawals وusers، فحذف المصدر يشيلهم.
    الإذاعة العامة اللي عملها مشرف محذوف تفضل للناس بس من غير
    بريده؛ الرسائل الخاصة والإشعارات الموجهة أو اللي عنه تتمسح.
    """
    counts = {}

    async def delete_many(name, coll, query):
        result = await coll.delete_many(query)
        counts[name] = counts.get(name, 0) + int(result.deleted_count or 0)

    async def update_many(name, coll, query, update):
        result = await coll.update_many(query, update)
        counts[name] = counts.get(name, 0) + int(result.modified_count or 0)

    broadcast_query = {"$or": [
        {"target_username": target_id},
        {"about_username": target_id},
        {"created_by": target_id, "kind": "private_message"},
    ]}
    broadcast_ids = []
    async for row in db.broadcasts.find(broadcast_query, {"_id": 1}):
        broadcast_ids.append(str(row["_id"]))
    read_query = {"$or": [{"username": target_id}]}
    if broadcast_ids:
        read_query["$or"].append({"broadcast_id": {"$in": broadcast_ids}})
    await delete_many("broadcast_reads", db.broadcast_reads, read_query)
    await delete_many("broadcasts", db.broadcasts, broadcast_query)
    await update_many(
        "broadcasts_anonymized", db.broadcasts,
        {"created_by": target_id}, {"$set": {"created_by": ""}})
    await delete_many("ledger", db.ledger, {"username": target_id})
    await update_many(
        "ledger_anonymized", db.ledger,
        {"by": target_id}, {"$set": {"by": ""}})
    withdrawal_ids = []
    async for row in db.withdrawals.find(
            {"username": target_id}, {"_id": 1}):
        withdrawal_ids.append(str(row["_id"]))
    counts["_withdrawal_ids"] = withdrawal_ids
    await delete_many(
        "withdrawals", db.withdrawals, {"username": target_id})
    await update_many(
        "withdrawals_anonymized", db.withdrawals,
        {"decided_by": target_id}, {"$set": {"decided_by": None}})
    await delete_many("user_log", db.user_log, {"username": target_id})
    await update_many(
        "user_log_anonymized", db.user_log,
        {"by": target_id}, {"$set": {"by": ""}})
    await delete_many(
        "recaptcha_sessions", db.recaptcha_sessions,
        {"owner": target_id})
    await delete_many(
        "turnstile_sessions", db.turnstile_sessions,
        {"owner": target_id})
    return counts


@app.post("/api/admin/users/{username}/delete-user")
async def admin_delete_user(username: str, body: DeleteUserIn,
                            user: dict = Depends(admin_user)):
    """حذف مستخدم نهائيًا من الأدمن الحقيقي بس (أحمد 1.0.70).

    البحث بالبريد موجود في قائمة المستخدمين؛ هنا تأكيد البريد وID
    المتوقعين يمنعوا حذف حساب اتغير أو اتسجل من جديد بالغلط.
    الحذف يشيل الحساب والجواهر والسحب واللوج والإشعارات وربط
    الجهاز، فيقدر يسجل حسابًا جديدًا على نفس الجهاز. المستخدم
    نفسه ما عندوش حذف ذاتي، فما يقدرش يعمل حسابات متعددة.
    رقم ID المحذوف ما يتعادش استخدامه: العداد يكمل ويسيب فجوة.
    """
    if not user.get("is_admin"):
        raise HTTPException(403, "حذف المستخدم للأدمن بس")
    confirm_email = body.confirm_email.strip().lower()
    target_id = await _resolve_user_id(username)
    if target_id != confirm_email or "@" not in target_id:
        raise HTTPException(422, "تأكيد البريد مش مطابق للمستخدم")
    if target_id == user["_id"] or target_id == ADMIN_EMAIL:
        raise HTTPException(422, "مش هتحذف حساب الأدمن")

    async with _account_mutation_lock:
        target = await db.users.find_one({"_id": target_id})
        if target:
            if target.get("is_admin") or target.get("email") == ADMIN_EMAIL:
                raise HTTPException(422, "مش هتحذف حساب الأدمن")
            if int(target.get("user_id") or 0) != body.expected_user_id:
                raise HTTPException(
                    409, "الحساب ده اتغير، حدّث القائمة وحاول تاني")
            # العداد ما يرجعش لورا حتى لو المحذوف كان آخر ID.
            await db.counters.update_one(
                {"_id": "user_seq"},
                {"$max": {"seq": body.expected_user_id}}, upsert=True)
            # حجز الحذف أولًا: الحساب يتحظر ويتفك ربط جهازه ومفتاحه
            # فورًا، فأي طلب جديد منه يقف قبل مسح باقي البيانات.
            claimed = await db.users.update_one(
                {"_id": target_id, "user_id": body.expected_user_id,
                 "is_admin": {"$ne": True}},
                {"$set": {"banned": True, "deleting": True,
                          "bound_device": "", "device_ids": []},
                 "$unset": {"device_public_key": ""}})
            if claimed.matched_count == 0:
                raise HTTPException(
                    409, "الحساب ده اتغير، حدّث القائمة وحاول تاني")
        counts = await _delete_user_related_data(target_id)
        deleted_user = 0
        if target:
            result = await db.users.delete_one(
                {"_id": target_id, "user_id": body.expected_user_id,
                 "deleting": True})
            deleted_user = int(result.deleted_count or 0)
            if deleted_user == 0:
                raise HTTPException(
                    409, "الحذف ما كملش، حدّث القائمة وحاول تاني")
            # مسحة أخيرة لأي كتابة كانت شغالة لحظة الحذف. قفل
            # التسجيل يمنع حسابًا جديدًا بنفس البريد أثناء المسحة.
            final_counts = await _delete_user_related_data(target_id)
            for key, value in final_counts.items():
                if key == "_withdrawal_ids":
                    counts[key] = list(dict.fromkeys(
                        counts.get(key, []) + value))
                else:
                    counts[key] = counts.get(key, 0) + value
        deleted_withdrawal_ids = counts.pop("_withdrawal_ids", [])
        _device_key_cache.pop(target_id, None)
        _lb_cache.clear()
        return {
            "ok": True,
            "deleted_email": target_id,
            "deleted_user_id": body.expected_user_id,
            "already_deleted": target is None,
            "device_released": True,
            "id_reused": False,
            "deleted_withdrawal_ids": deleted_withdrawal_ids,
            "deleted_counts": {**counts, "users": deleted_user},
        }


@app.post("/api/admin/users/{username}/gems")
async def admin_gems(username: str, body: GemsIn, user: dict = Depends(admin_user)):
    settings = await get_settings()
    target_id = await _resolve_user_id(username)
    if body.delta == 0:
        raise HTTPException(422, "العدد لازم يكون غير الصفر")
    query = {"_id": target_id}
    if body.delta < 0:
        query["gems"] = {"$gte": -body.delta}
    # جواهر الأدمن رصيد بس، ملهاش دعوة بالليفل: total_gems (أساس
    # الليفل الطبيعي) لا يتغير إلا بجواهر القراءة.
    inc = {"gems": body.delta}
    result = await db.users.update_one(query, {"$inc": inc})
    if result.matched_count == 0:
        exists = await db.users.find_one({"_id": target_id})
        if not exists:
            raise HTTPException(404, "المستخدم ده مش موجود")
        raise HTTPException(422, "جواهر المستخدم أقل من اللي عايز تخصمه")
    await db.ledger.insert_one({
        "username": target_id, "delta": body.delta, "type": "admin",
        "reason": body.reason, "by": user["_id"], "created_at": now()})
    # إشعار موجه بالمبلغ يظهر في الجرس وإشعار نظام، يختفي بعد 24 ساعة
    egp_delta = egp_of(abs(body.delta), settings)
    egp_str = ("%f" % float(egp_delta)).rstrip("0").rstrip(".")
    if body.delta > 0:
        title, body_text = "تم إضافة جواهر ليك", (
            f"تم إضافة {body.delta:,} جوهرة ({egp_str} جنيه) لرصيدك من الإدارة.")
    else:
        title, body_text = "اتخصم من رصيدك", (
            f"اتخصم {abs(body.delta):,} جوهرة ({egp_str} جنيه) من رصيدك من الإدارة.")
    await _notify(target_id, transform_text(title, settings),
                  transform_text(body_text, settings), "admin_gems")
    fresh = await db.users.find_one({"_id": target_id})
    return {"user": public_user(fresh, settings)}


@app.post("/api/admin/users/{username}/level")
async def admin_level(username: str, body: LevelIn, user: dict = Depends(admin_user)):
    """تزويد/ترجيع ليفل يدويًا، منفصل تمامًا عن الجواهر والرصيد."""
    settings = await get_settings()
    if body.delta not in (1, -1):
        raise HTTPException(422, "تعديل الليفل لازم يكون +1 أو -1")
    target = await db.users.find_one({"_id": await _resolve_user_id(username)})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    level, _ = level_of(target.get("total_gems", 0), settings,
                        target.get("level_bonus", 0))
    if body.delta < 0 and level <= 0:
        raise HTTPException(422, "المستخدم أصلًا في ليفل صفر")
    await db.users.update_one(
        {"_id": target["_id"]}, {"$inc": {"level_bonus": body.delta}})
    await db.ledger.insert_one({
        "username": target["_id"], "delta": 0, "type": "admin_level",
        "level_delta": body.delta, "by": user["_id"], "created_at": now()})
    fresh = await db.users.find_one({"_id": target["_id"]})
    new_level = level_of(fresh.get("total_gems", 0), settings,
                         fresh.get("level_bonus", 0))[0]
    await _notify(target["_id"], "ليفلك اتعدل من الإدارة",
                  f"بقيت ليفل {new_level} دلوقتي. كمل قراءتك يا بطل.",
                  "admin_level")
    return {"user": public_user(fresh, settings)}



@app.post("/api/admin/users/{username}/level/set")
async def admin_level_set(username: str, body: LevelSetIn,
                          user: dict = Depends(admin_user)):
    """تحديد ليفل المستخدم برقم مكتوب بالظبط، منفصل تمامًا عن
    الجواهر: level_bonus = الرقم المطلوب - الليفل الطبيعي من الكسب."""
    settings = await get_settings()
    target = await db.users.find_one({"_id": await _resolve_user_id(username)})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    natural, _ = level_of(target.get("total_gems", 0), settings, 0)
    bonus = body.level - natural
    await db.users.update_one(
        {"_id": target["_id"]}, {"$set": {"level_bonus": bonus}})
    await db.ledger.insert_one({
        "username": target["_id"], "delta": 0, "type": "admin_level_set",
        "level": body.level, "level_bonus": bonus,
        "by": user["_id"], "created_at": now()})
    fresh = await db.users.find_one({"_id": target["_id"]})
    await _notify(target["_id"], "ليفلك اتعدل من الإدارة",
                  f"بقيت ليفل {body.level} دلوقتي. كمل قراءتك يا بطل.",
                  "admin_level")
    return {"user": public_user(fresh, settings), "level": body.level}



async def log_event(username: str, kind: str, **kw):
    """لوج مستخدم لا يُعدَّل: يُكتب من الخادم بس ويعيش شهرًا واحدًا."""
    try:
        await db.user_log.insert_one(
            {"username": username, "kind": kind, "created_at": now(), **kw})
    except Exception:
        pass

def _log_view(r: dict) -> dict:
    return {
        "kind": r.get("kind"), "gems": r.get("gems", r.get("delta")),
        "surah": r.get("surah"), "ayah": r.get("ayah"),
        "duration_ms": r.get("duration_ms"),
        "started_at": r["started_at"].isoformat() if r.get("started_at") else None,
        "created_at": r["created_at"].isoformat() if r.get("created_at") else None,
    }

@app.get("/api/admin/users/{username}/log")
async def admin_user_log(username: str, user: dict = Depends(admin_user)):
    target = await _resolve_user_id(username)
    month_ago = now() - timedelta(days=30)
    # اللي فات عليه شهر يتحذف عند الكل (أحمد 1.0.32)، فوق TTL التلقائي
    await db.user_log.delete_many({"created_at": {"$lt": month_ago}})
    rows = await db.user_log.find(
        {"username": target, "created_at": {"$gte": month_ago}}
    ).sort("created_at", -1).to_list(None)
    if not rows:  # لوج قديم من دفتر الجواهر قبل مجموعة اللوج
        old = await db.ledger.find(
            {"username": target, "type": "reading",
             "created_at": {"$gte": month_ago}}
        ).sort("created_at", -1).to_list(None)
        rows = [{"kind": "reading", "gems": r.get("delta"),
                 "surah": r.get("surah"), "ayah": r.get("ayah"),
                 "duration_ms": r.get("duration_ms"),
                 "started_at": (r["created_at"] - timedelta(
                     milliseconds=r.get("duration_ms") or 0))
                 if r.get("created_at") else None,
                 "created_at": r.get("created_at")} for r in old]
    today = [r for r in rows if r.get("created_at")
             and r["created_at"].replace(tzinfo=timezone.utc)
             >= cairo_day_start().replace(tzinfo=timezone.utc)]
    # سحب المستخدم ده بالتحديد: النهاردة/الأسبوع/الشهر/الإجمالي
    wrows = await db.withdrawals.find(
        {"username": target, "status": "approved"}).to_list(1000)
    def wsum(since):
        sel = [w for w in wrows if w.get("created_at")
               and w["created_at"].replace(tzinfo=timezone.utc) >= since]
        return {"egp": round(sum(float(w.get("amount_egp") or 0) for w in sel), 2),
                "gems": sum(int(w.get("amount_gems") or 0) for w in sel),
                "count": len(sel)}
    day = cairo_day_start().replace(tzinfo=timezone.utc)
    withdraw_stats = {
        "today": wsum(day),
        "week": wsum(now() - timedelta(days=7)),
        "month": wsum(now() - timedelta(days=30)),
        "total": wsum(datetime.min.replace(tzinfo=timezone.utc)),
    }
    reading_rows = [r for r in rows if r.get("kind") == "reading"]
    def period_stats(since):
        sel = [r for r in reading_rows if r.get("created_at")
               and r["created_at"].replace(tzinfo=timezone.utc) >= since]
        return {"gems": sum(r.get("gems") or 0 for r in sel),
                "ayahs": len(sel),
                "seconds": round(sum((r.get("duration_ms") or 0)
                                     for r in sel) / 1000)}
    target_doc = await db.users.find_one({"_id": target}, {"last_seen": 1})
    last_seen = (target_doc or {}).get("last_seen")
    if last_seen and last_seen.tzinfo is None:
        last_seen = last_seen.replace(tzinfo=timezone.utc)
    last_read = max([r["created_at"].replace(tzinfo=timezone.utc)
                     for r in reading_rows if r.get("created_at")],
                    default=None)
    last_activity = max([x for x in (last_read, last_seen) if x],
                        default=None)
    return {
        "username": target,
        "last_activity": last_activity.isoformat() if last_activity else None,
        "periods": {
            "today": period_stats(cairo_day_start()),
            "week": period_stats(now() - timedelta(days=7)),
            "month": period_stats(month_ago),
        },
        "withdraw_stats": withdraw_stats,
        "gems_today": sum(r.get("gems") or 0 for r in today
                          if r.get("kind") == "reading"),
        "ayahs_today": sum(1 for r in today if r.get("kind") == "reading"),
        "items": [_log_view(r) for r in rows],
    }

KHATMA_LETTERS = 325665

@app.get("/api/admin/usage-analysis")
async def admin_usage_analysis(q: str = Query(""),
                               user: dict = Depends(admin_user)):
    """تحليل استخدام دقيق لحظيًا (أحمد 1.0.49): بحث بالبريد/الاسم/ID،
    بدأ إمتى وخلص إمتى وآخر نشاط، وجمع كام النهاردة/الأسبوع/الشهر
    ومدة قراءة كل فترة بالثانية. سرعة غير طبيعية = تحذير سكربت:
    معدل يخلص الختمة في أقل من 15 دقيقة."""
    month_ago = now() - timedelta(days=30)
    match = {"type": "reading", "created_at": {"$gte": month_ago}}
    term = q.strip().lower()
    if term:
        ors = [{"_id": {"$regex": re.escape(term)}},
               {"email": {"$regex": re.escape(term)}},
               {"display_name": {"$regex": re.escape(term), "$options": "i"}}]
        if term.isdigit():
            ors.append({"user_id": int(term)})
        found = await db.users.find({"$or": ors}, {"_id": 1}).to_list(100)
        match["username"] = {"$in": [u["_id"] for u in found]}
    rows = await db.ledger.find(match).sort("created_at", -1).to_list(100000)
    day_start = cairo_day_start()
    week_start = now() - timedelta(days=7)
    by_user: dict = {}
    for r in rows:
        u = by_user.setdefault(r["username"], {
            "username": r["username"], "gems_today": 0, "ayahs_today": 0,
            "seconds_today": 0.0, "gems_week": 0, "ayahs_week": 0,
            "seconds_week": 0.0, "gems_month": 0, "ayahs_month": 0,
            "seconds_month": 0.0, "first_at": None, "last_at": None})
        created = r.get("created_at")
        if created and created.tzinfo is None:
            created = created.replace(tzinfo=timezone.utc)
        dur_s = max(0.0, (r.get("duration_ms") or 0) / 1000.0)
        started = created - timedelta(seconds=dur_s) if created else None
        gems = int(r.get("delta") or 0)
        u["gems_month"] += gems; u["ayahs_month"] += 1
        u["seconds_month"] += dur_s
        if created and created >= week_start:
            u["gems_week"] += gems; u["ayahs_week"] += 1
            u["seconds_week"] += dur_s
        if created and created >= day_start:
            u["gems_today"] += gems; u["ayahs_today"] += 1
            u["seconds_today"] += dur_s
        if started and (u["first_at"] is None or started < u["first_at"]):
            u["first_at"] = started
        if created and (u["last_at"] is None or created > u["last_at"]):
            u["last_at"] = created
    # بحث بلا قراءة في آخر شهر: المستخدم يظهر بصفر وآخر نشاطه الحقيقي
    if term:
        ors = [{"_id": {"$regex": re.escape(term)}},
               {"email": {"$regex": re.escape(term)}},
               {"display_name": {"$regex": re.escape(term), "$options": "i"}}]
        if term.isdigit():
            ors.append({"user_id": int(term)})
        for doc in await db.users.find({"$or": ors}).to_list(100):
            by_user[doc["_id"]] = {
                "username": doc["_id"], "gems_today": 0, "ayahs_today": 0,
                "seconds_today": 0.0, "gems_week": 0, "ayahs_week": 0,
                "seconds_week": 0.0, "gems_month": 0, "ayahs_month": 0,
                "seconds_month": 0.0, "first_at": None, "last_at": None}
    # أسرع ربع ساعة لكل مستخدم: جزء 10,000 في أقل من 15 دقيقة = سكربت
    from collections import deque as _dq
    windows: dict = {}
    for r in sorted(rows, key=lambda x: x.get("created_at") or now()):
        created = r.get("created_at")
        if not created:
            continue
        if created.tzinfo is None:
            created = created.replace(tzinfo=timezone.utc)
        dq, total, best = windows.setdefault(r["username"], (_dq(), 0, None))
        started_w = created - timedelta(
            milliseconds=r.get("duration_ms") or 0)
        dq.append((started_w, int(r.get("delta") or 0)))
        total += int(r.get("delta") or 0)
        while dq and (created - dq[0][0]).total_seconds() >= 900:
            total -= dq.popleft()[1]
        if best is None or total > best[0]:
            best = (total, dq[0][0], created)
        windows[r["username"]] = (dq, total, best)
    docs = {u["_id"]: u for u in await db.users.find(
        {"_id": {"$in": list(by_user)}}, {"avatar_jpeg": 0}).to_list(1000)}
    # مركز تحليل المستخدم: جلسات متواصلة ومؤشرات غش/صب قرآن
    # بحذر عشان ما نظلمش حد: مؤشرات للمراجعة، والحسم لقاعدة الجزء بس.
    per_user_rows: dict = {}
    for r in rows:
        per_user_rows.setdefault(r["username"], []).append(r)
    def analyze_user(username):
        urows = sorted(
            [r for r in per_user_rows.get(username, [])
             if r.get("created_at")],
            key=lambda r: r["created_at"])
        sessions = []
        cur = None
        for r in urows:
            created = r["created_at"]
            if created.tzinfo is None:
                created = created.replace(tzinfo=timezone.utc)
            dur_s = max(0.0, (r.get("duration_ms") or 0) / 1000.0)
            started = created - timedelta(seconds=dur_s)
            # فجوة أكتر من 3 دقائق بين آية وآية = جلسة جديدة
            if cur is None or (started - cur["ended_at"]).total_seconds() > 180:
                cur = {"started_at": started, "ended_at": created,
                       "gems": 0, "ayahs": 0, "reading_seconds": 0.0}
                sessions.append(cur)
            cur["ended_at"] = max(cur["ended_at"], created)
            cur["gems"] += int(r.get("delta") or 0)
            cur["ayahs"] += 1
            cur["reading_seconds"] += dur_s
        for sess in sessions:
            sess["span_seconds"] = round(
                (sess["ended_at"] - sess["started_at"]).total_seconds())
            sess["reading_seconds"] = round(sess["reading_seconds"])
        # آية طويلة (100 حرف فأكثر) تخلص في 5 ثواني أو أقل، متكررة
        fast_long = [r for r in urows
                     if int(r.get("delta") or 0) >= 100
                     and 0 < (r.get("duration_ms") or 0)
                     < int(r.get("delta") or 0) * 70]
        # معدل ثابت مريب: مدة كل آية متناسبة تمامًا مع حروفها
        rates = [((r.get("duration_ms") or 0) / 1000.0) / int(r["delta"])
                 for r in urows if int(r.get("delta") or 0) >= 50
                 and (r.get("duration_ms") or 0) > 0]
        uniform = False
        if len(rates) >= 20:
            mean = sum(rates) / len(rates)
            var = sum((x - mean) ** 2 for x in rates) / len(rates)
            uniform = mean > 0 and (var ** 0.5) / mean < 0.08
        accs = [float(r["accuracy"]) for r in urows
                if r.get("accuracy") is not None]
        flags = []
        if len(fast_long) >= 3:
            flags.append(
                f"{len(fast_long)} آيات طويلة (100 حرف فأكثر) خلصت كل "
                f"واحدة بمعدل أسرع من 70ms للحرف — ده أسرع من قراءة "
                f"بشرية طبيعية ويستاهل مراجعة")
        if uniform:
            flags.append(
                f"معدل قراءة ثابت جدًا في {len(rates)} آية "
                f"(حوالي {mean*1000:.0f}ms للحرف بتفاوت أقل من 8%) "
                f"من غير تفاوت بشري طبيعي — مؤشر صب/تشغيل صوت أو "
                f"سكربت، راجع قبل أي قرار")
        return {
            "sessions": [{
                "started_at": x["started_at"].isoformat(),
                "ended_at": x["ended_at"].isoformat(),
                "span_seconds": x["span_seconds"],
                "reading_seconds": x["reading_seconds"],
                "gems": x["gems"], "ayahs": x["ayahs"],
            } for x in sessions[-5:]][::-1],
            "sessions_count_month": len(sessions),
            "longest_session_seconds": max(
                [x["span_seconds"] for x in sessions], default=0),
            "fast_long_ayahs": len(fast_long),
            "uniform_rate": uniform,
            "avg_accuracy": round(sum(accs) / len(accs), 3) if accs else None,
            "flags": flags,
        }
    items = []
    for u in by_user.values():
        doc = docs.get(u["username"], {})
        minutes = max(u["seconds_week"] / 60.0, 0.01)
        rate = u["gems_week"] / minutes
        projected = KHATMA_LETTERS / rate if rate else 0
        last_seen = doc.get("last_seen")
        if last_seen and last_seen.tzinfo is None:
            last_seen = last_seen.replace(tzinfo=timezone.utc)
        last_activity = max([x for x in (u["last_at"], last_seen) if x],
                            default=None)
        items.append({
            **{k: (round(v) if k.startswith("seconds_") else v)
               for k, v in u.items() if k not in ("first_at", "last_at")},
            "email": doc.get("email") or u["username"],
            "display_name": display_name_of(doc) if doc else u["username"],
            "user_id": int(doc.get("user_id") or 0),
            "avatar_url": avatar_url(u["username"],
                                     doc.get("avatar_updated_at"),
                                     doc.get("google_picture", "")) if doc else None,
            "reading_seconds": round(u["seconds_week"]),
            "letters_per_minute": round(rate),
            "projected_khatma_seconds": round(projected * 60),
            "script_gems_15min": (windows.get(u["username"], (None, 0, None))[2][0]
                                  if windows.get(u["username"], (None, 0, None))[2] else 0),
            "script_window_start": (windows[u["username"]][2][1].isoformat()
                                    if windows.get(u["username"], (None, 0, None))[2] else None),
            "script_window_end": (windows[u["username"]][2][2].isoformat()
                                  if windows.get(u["username"], (None, 0, None))[2] else None),
            "script_suspect": bool(windows.get(u["username"], (None, 0, None))[2]
                                   and windows[u["username"]][2][0] >= 10000),
            "suspicious": bool((windows.get(u["username"], (None, 0, None))[2]
                                and windows[u["username"]][2][0] >= 10000)
                               or (u["gems_week"] >= 3000 and projected < 15)),
            "first_at": u["first_at"].isoformat() if u["first_at"] else None,
            "last_at": u["last_at"].isoformat() if u["last_at"] else None,
            "last_activity": last_activity.isoformat() if last_activity else None,
            **analyze_user(u["username"]),
        })
    for i in items:
        i["suspicious"] = bool(i["suspicious"] or i.get("flags"))
    items.sort(key=lambda x: (x["script_suspect"], x["suspicious"],
                              x["gems_week"]), reverse=True)
    warnings = [i for i in items if i["suspicious"]]
    items = items[:100]
    return {"items": items, "warnings": warnings[:100]}


@app.get("/api/admin/withdrawals")
async def admin_withdrawals(status: str = Query("all"), user: dict = Depends(admin_user)):
    settings = await get_settings()
    query = {} if status == "all" else {"status": status}
    # أحدث 50 طلب بس إجمالًا مهما كانت حالتها لسهولة التصفح
    rows = await db.withdrawals.find(query).sort("created_at", -1).limit(50).to_list(50)
    return {"items": [withdrawal_view(w, settings, admin=True) for w in rows]}


async def decide_withdrawal(withdrawal_id: str, approve: bool, admin: dict):
    settings = await get_settings()
    try:
        oid = ObjectId(withdrawal_id)
    except Exception:
        raise HTTPException(422, "رقم الطلب غلط")
    # قرار ذري: طلب pending بس هو اللي يتحسم، مرة واحدة
    updated = await db.withdrawals.find_one_and_update(
        {"_id": oid, "status": "pending"},
        {"$set": {"status": "approved" if approve else "rejected",
                  "decided_at": now(), "decided_by": admin["_id"]}},
        return_document=True)
    if not updated:
        raise HTTPException(409, "الطلب ده اتحسم قبل كده أو مش موجود")
    if approve:
        # إشعار موجه للمستخدم بالمبلغ يظهر في الجرس ويختفي لوحده بعد
        # 24 ساعة (expires_at)، والفحص الدوري في التطبيق يطلعه إشعار نظام
        egp = updated.get("amount_egp")
        if egp is None:
            egp = egp_of(updated["amount_gems"], settings)
        egp_str = ("%f" % float(egp)).rstrip("0").rstrip(".")
        await _notify(updated["username"],
                      transform_text("فلوسك وصلت يا بطل", settings),
                      transform_text(
                          f"اتحولك {egp_str} جنيه على فودافون كاش "
                          f"({updated['amount_gems']:,} جوهرة). ربنا يتقبل قراءتك.",
                          settings),
                      "withdrawal_approved")
    if not approve:
        # إشعار موجه يعرف المستخدم إن الطلب اتلغى وجواهره رجعت، 24 ساعة
        egp_r = updated.get("amount_egp")
        if egp_r is None:
            egp_r = egp_of(updated["amount_gems"], settings)
        egp_r_str = ("%f" % float(egp_r)).rstrip("0").rstrip(".")
        # إعادة الجواهر الأول، وبعدها الإشعار: فشل الإشعار ما
        # يضيّعش فلوس حد ولا يقفل إعادة المحاولة (أحمد 1.0.49)
        await db.users.update_one({"_id": updated["username"]},
                                  {"$inc": {"gems": updated["amount_gems"]}})
        await db.ledger.insert_one({
            "username": updated["username"], "delta": updated["amount_gems"],
            "type": "withdraw_refund", "withdrawal_id": withdrawal_id,
            "by": admin["_id"], "created_at": now()})
        await _notify(updated["username"],
                      transform_text("طلب السحب اتلغى", settings),
                      transform_text(
                          f"طلب سحب {egp_r_str} جنيه "
                          f"({updated['amount_gems']:,} جوهرة) اتلغى من "
                          "الإدارة، وجواهرك رجعت لحسابك زي ما هي.", settings),
                      "withdrawal_rejected")
    return {"withdrawal": withdrawal_view(updated, settings, admin=True)}



@app.post("/api/admin/withdrawals/delete-all")
async def admin_delete_all_withdrawals(user: dict = Depends(admin_user)):
    """حذف كل طلبات السحب. الطلب المستني جواهره محجوزة، فترجع
    لصاحبها الأول قبل الحذف حتى لا تضيع فلوس حد بالحذف."""
    rows = await db.withdrawals.find({}).to_list(100_000)
    refunded = 0
    for w in rows:
        if w.get("status") == "pending":
            amount = int(w.get("amount_gems", 0) or 0)
            if amount > 0:
                await db.users.update_one(
                    {"_id": w["username"]}, {"$inc": {"gems": amount}})
                await db.ledger.insert_one({
                    "username": w["username"], "delta": amount,
                    "type": "withdraw_refund",
                    "withdrawal_id": str(w["_id"]),
                    "reason": "admin_delete_all",
                    "by": user["_id"], "created_at": now()})
                refunded += 1
                await _notify(w["username"], "طلب السحب اتلغى وجواهرك رجعت",
                              f"طلب سحب {amount:,} جوهرة اتلغى من الإدارة "
                              "وجواهرك رجعت لحسابك زي ما هي.",
                              "withdrawal_rejected")
    result = await db.withdrawals.delete_many({})
    return {"ok": True, "deleted": result.deleted_count,
            "refunded_pending": refunded}


@app.post("/api/admin/withdrawals/{withdrawal_id}/approve")
async def admin_approve(withdrawal_id: str, user: dict = Depends(admin_user)):
    return await decide_withdrawal(withdrawal_id, True, user)


@app.post("/api/admin/withdrawals/{withdrawal_id}/reject")
async def admin_reject(withdrawal_id: str, user: dict = Depends(admin_user)):
    return await decide_withdrawal(withdrawal_id, False, user)


@app.get("/api/admin/broadcasts")
async def admin_broadcasts(user: dict = Depends(admin_user)):
    rows = await db.broadcasts.find(
        {"$or": [{"kind": {"$exists": False}}, {"kind": None},
                 {"kind": ""}, {"kind": "private_message"}]}
    ).sort("created_at", -1).limit(50).to_list(50)
    return {"items": [broadcast_view(b) for b in rows]}


@app.post("/api/admin/broadcasts")
async def admin_create_broadcast(body: BroadcastIn, user: dict = Depends(admin_user)):
    if not body.body.strip():
        raise HTTPException(422, "اكتب نص الإذاعة الأول")
    for url in (body.image_url.strip(), body.link_url.strip()):
        if url:
            parsed = urlparse(url)
            if parsed.scheme not in ("http", "https") or not parsed.netloc:
                raise HTTPException(422, "الروابط لازم تبدأ بـhttp أو https")
    durations = {"hour": timedelta(hours=1), "day": timedelta(days=1),
                 "month": timedelta(days=30), "forever": None}
    if body.duration not in durations:
        raise HTTPException(422, "المدة لازم ساعة أو يوم أو شهر أو دائمًا")
    delta = durations[body.duration]
    target = await _resolve_user_id(body.target_username)
    if target and not user.get("is_admin") and "message" not in (user.get("permissions") or []):
        raise HTTPException(403, "صلاحية الرسالة الخاصة مش معاك، كلّم الأدمن")
    if target and not await db.users.find_one({"_id": target}, {"_id": 1}):
        raise HTTPException(404, "المستخدم ده مش موجود")
    doc = {"title": body.title.strip(), "body": body.body.strip(),
           "kind": "private_message" if target else "",
           "target_username": target or None,
           "image_url": body.image_url.strip(), "link_url": body.link_url.strip(),
           "created_at": now(), "expires_at": (now() + delta) if delta else None,
           "created_by": user["_id"]}
    result = await db.broadcasts.insert_one(doc)
    doc["_id"] = result.inserted_id
    return {"broadcast": broadcast_view(doc)}



@app.post("/api/admin/broadcasts/delete")
async def admin_delete_broadcasts(body: BroadcastDeleteIn,
                                  user: dict = Depends(admin_user)):
    """حذف رسائل الإذاعة: الكل، أو اللي فات عليها أكتر من يوم،
    أو أكتر من شهر (30 يوم)."""
    # حذف الإذاعة ما يمسش إشعارات موجهة غير مقروءة (رصيد/سحب/تسجيل)
    query = {"$and": [
        {"$or": [{"kind": {"$exists": False}}, {"kind": None}, {"kind": ""}]},
        {"$or": [{"target_username": None},
                 {"target_username": {"$exists": False}},
                 {"target_username": ""}]}]}
    if body.scope == "older_day":
        query["created_at"] = {"$lt": now() - timedelta(days=1)}
    elif body.scope != "all":
        query["created_at"] = {"$lt": now() - timedelta(days=30)}
    result = await db.broadcasts.delete_many(query)
    return {"ok": True, "deleted": result.deleted_count, "scope": body.scope}


@app.delete("/api/admin/broadcasts/{broadcast_id}")
async def admin_delete_broadcast(broadcast_id: str, user: dict = Depends(admin_user)):
    try:
        oid = ObjectId(broadcast_id)
    except Exception:
        raise HTTPException(422, "رقم الإذاعة غلط")
    result = await db.broadcasts.delete_one(
        {"_id": oid, "$or": [{"kind": {"$exists": False}}, {"kind": None},
                             {"kind": ""}, {"kind": "private_message"}]})
    if result.deleted_count == 0:
        raise HTTPException(404, "الإذاعة دي مش موجودة")
    return {"ok": True}



class TextIn(BaseModel):
    key: str = Field(min_length=1, max_length=120)
    value: str = Field(min_length=1, max_length=2000)


@app.get("/api/admin/texts")
async def admin_get_texts(user: dict = Depends(admin_user)):
    settings = await get_settings()
    overrides = text_overrides(settings)
    entries = []
    for key, entry in TEXT_CATALOG.items():
        entries.append({
            "key": key,
            "group": entry.get("group", "عام"),
            "groups": entry.get("groups", [entry.get("group", "عام")]),
            "default": entry["default"],
            "value": overrides.get(key, {}).get("value", entry["default"]),
            "edited": key in overrides,
        })
    entries.sort(key=lambda e: (e["group"], e["default"]))
    return {"entries": entries, "count": len(entries),
            "edited": len(overrides)}


@app.put("/api/admin/texts")
async def admin_put_text(body: TextIn, user: dict = Depends(admin_user)):
    entry = TEXT_CATALOG.get(body.key)
    if not entry:
        raise HTTPException(404, "النص ده مش موجود في كلمات البرنامج")
    value = body.value.strip()
    if not value:
        raise HTTPException(422, "اكتب النص الأول")
    # حد طول يمنع كسر التخطيط بنص ضخم، مع مساحة كافية لإعادة الصياغة
    max_len = min(2000, max(320, len(entry["default"]) * 3))
    if len(value) > max_len:
        raise HTTPException(422, f"النص طويل قوي، أقصى حاجة {max_len} حرف عشان الشكل ما يتكسرش")
    placeholders = entry["default"].count("{…}")
    if placeholders:
        numbered = all(("{%d}" % i) in value for i in range(1, placeholders + 1))
        if value.count("{…}") != placeholders and not numbered:
            raise HTTPException(
                422, "خلي {…} مكان كل رقم أو اسم زي النص الافتراضي بالظبط")
    # حفظ ذري لكل مفتاح لوحده (أحمد 1.0.56): قراءة القاموس كله
    # وكتابته كانت بتضيّع تعديلًا متزامنًا أو من كاش قديم
    if value == entry["default"]:
        await db.settings.update_one(
            {"_id": "app"},
            {"$unset": {f"text_overrides.{body.key}": ""}}, upsert=True)
    else:
        await db.settings.update_one(
            {"_id": "app"},
            {"$set": {f"text_overrides.{body.key}": value}}, upsert=True)
    invalidate_settings_cache()
    return {"ok": True, "key": body.key, "value": value,
            "edited": value != entry["default"]}


@app.post("/api/admin/texts/{key}/reset")
async def admin_reset_text(key: str, user: dict = Depends(admin_user)):
    entry = TEXT_CATALOG.get(key)
    if not entry:
        raise HTTPException(404, "النص ده مش موجود في كلمات البرنامج")
    await db.settings.update_one(
        {"_id": "app"},
        {"$unset": {f"text_overrides.{key}": ""}}, upsert=True)
    invalidate_settings_cache()
    return {"ok": True, "key": key, "value": entry["default"], "edited": False}


class BootPhraseIn(BaseModel):
    text: str = Field(min_length=1, max_length=300)


@app.get("/api/admin/boot-phrases")
async def admin_get_boot_phrases(user: dict = Depends(admin_user)):
    settings = await get_settings()
    return {"items": boot_phrases(settings),
            "custom": isinstance(settings.get("boot_phrases"), list)
            and bool(settings.get("boot_phrases"))}


@app.post("/api/admin/boot-phrases")
async def admin_add_boot_phrase(body: BootPhraseIn,
                                user: dict = Depends(admin_user)):
    settings = await get_settings()
    phrases = boot_phrases(settings)
    text = body.text.strip()
    if not text:
        raise HTTPException(422, "اكتب الجملة الأول")
    phrases.append(text)
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"boot_phrases": phrases}}, upsert=True)
    invalidate_settings_cache()
    return {"ok": True, "items": phrases}


@app.delete("/api/admin/boot-phrases/{index}")
async def admin_delete_boot_phrase(index: int,
                                   user: dict = Depends(admin_user)):
    settings = await get_settings()
    phrases = boot_phrases(settings)
    if index < 0 or index >= len(phrases):
        raise HTTPException(404, "الجملة دي مش موجودة")
    if len(phrases) <= 1:
        raise HTTPException(422, "لازم تفضل جملة واحدة على الأقل في صفحة التحميل")
    phrases.pop(index)
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"boot_phrases": phrases}}, upsert=True)
    invalidate_settings_cache()
    return {"ok": True, "items": phrases}


@app.get("/api/admin/settings")
async def admin_get_settings(user: dict = Depends(admin_user)):
    return {"settings": await get_settings()}


@app.put("/api/admin/settings")
async def admin_put_settings(body: dict, user: dict = Depends(admin_user)):
    incoming = body.get("settings", body)
    if not isinstance(incoming, dict):
        raise HTTPException(422, "الإعدادات لازم تكون كائن")
    # حدود لكل رقم: صفر/سالب/ضخم يُرفض بـ422 واضح بدل ما يبوّظ الحسابات أو يعمل 500
    bounds = {
        "min_accuracy": (0, 1, False),          # أكبر من صفر حتى 1
        "daily_gem_cap": (0, 10_000_000, True),  # صفر = بلا سقف (المعنى القائم)
        "gems_per_egp": (1, 1_000_000, True),
        "min_withdraw_gems": (1, 100_000_000, True),
        "level_gems": (1, 100_000_000, True),
        "max_accounts_per_device": (1, 100, True),
        "daily_withdraw_egp_limit": (0, 1_000_000, True),  # صفر = بلا حد
        "scheduled_reminder_start_hour": (0, 23, True),
        "scheduled_reminder_end_hour": (0, 23, True),
    }
    clean = {}
    for key, value in incoming.items():
        if key not in DEFAULT_SETTINGS:
            continue
        if key == "max_accounts_per_device" and not user.get("is_admin"):
            raise HTTPException(
                403, "حد الحسابات على الجهاز للأدمن بس")
        if key == "scheduled_tasks":
            if not isinstance(value, list) or len(value) > 50:
                raise HTTPException(
                    422, "المهام المجدولة لازم تكون قائمة بحد أقصى 50 مهمة")
            tasks = sanitize_scheduled_tasks(value)
            for task in tasks:
                if task["enabled"] and not task["title"]:
                    raise HTTPException(
                        422, "اكتب عنوان لكل مهمة مجدولة شغالة الأول")
            clean[key] = tasks
            # مراية للمهمة الأولى في الحقول القديمة عشان أي قارئ
            # قديم يشوف نفس الحالة، والقائمة هي المرجع الأساسي
            first = tasks[0] if tasks else None
            clean["scheduled_reminder_enabled"] = bool(
                first and first["enabled"])
            if first:
                clean["scheduled_reminder_title"] = first["title"]
                clean["scheduled_reminder_body"] = first["body"]
                clean["scheduled_reminder_start_hour"] = first["start_hour"]
                clean["scheduled_reminder_end_hour"] = first["end_hour"]
            continue
        default = DEFAULT_SETTINGS[key]
        if isinstance(default, bool):
            if not isinstance(value, bool):
                raise HTTPException(422, f"إعداد {key} لازم يكون صح أو غلط")
            clean[key] = value
        elif isinstance(default, (int, float)):
            if isinstance(value, bool) or not isinstance(value, (int, float)):
                raise HTTPException(422, f"إعداد {key} لازم يكون رقم")
            lo, hi, lo_ok = bounds[key]
            if value < lo or (value == lo and not lo_ok) or value > hi:
                raise HTTPException(422, f"إعداد {key} لازم يكون بين {lo} و{hi}")
            clean[key] = float(value) if isinstance(default, float) else int(value)
        else:
            if not isinstance(value, str):
                raise HTTPException(422, f"إعداد {key} لازم يكون نص")
            if key == "support_whatsapp":
                arabic = str.maketrans("٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹", "01234567890123456789")
                digits = "".join(c for c in value.translate(arabic) if c.isdigit())
                if digits.startswith("0020"):
                    digits = digits[4:]
                elif digits.startswith("20") and len(digits) >= 12:
                    digits = digits[2:]
                if digits.startswith("0"):
                    digits = digits[1:]
                if not (len(digits) == 10 and digits[0] == "1" and digits[1] in "0125"):
                    raise HTTPException(422, "رقم واتساب الدعم لازم يكون رقم موبايل مصري صحيح")
                clean[key] = "0" + digits
            else:
                clean[key] = value[:300]
    if clean:
        await db.settings.update_one({"_id": "app"}, {"$set": clean}, upsert=True)
        invalidate_settings_cache()
    return {"settings": await get_settings()}


# ---------------- بنر Monetag الثابت في التطبيق ----------------
# منطقة In-Page Push (Banner) الوحيدة: 12548928.
# كود JS الحرفي من Monetag يتحط هنا بس عند وصوله؛ لا اختراع أكواد.
MONETAG_BANNER_ZONE = os.environ.get("MONETAG_BANNER_ZONE", "").strip()
MONETAG_BANNER_SCRIPT = (
    f"<script>(function(s){{s.dataset.zone='{MONETAG_BANNER_ZONE}',s.src='https://nap5k.com/tag.min.js'}})([document.documentElement, document.body].filter(Boolean).pop().appendChild(document.createElement('script')))</script>"
    if MONETAG_BANNER_ZONE else "")


@app.get("/ad/banner")
async def ad_banner():
    # عطل قاعدة لحظي ما يفرّغش خانة الإعلان للأبد: الافتراضي شغال
    try:
        settings = await get_settings()
    except Exception:
        settings = {}
    script = MONETAG_BANNER_SCRIPT if settings.get("ads_enabled", True) else ""
    html = f"""<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>إعلان</title>{script}<style>
html,body{{margin:0;padding:0;width:100%;height:100%;min-height:110px;background:transparent;overflow:hidden}}
</style></head><body></body></html>"""
    return Response(html, media_type="text/html", headers={
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "Referrer-Policy": "strict-origin-when-cross-origin",
    })


MONETAG_VIDEO_ZONE = os.environ.get("MONETAG_VIDEO_ZONE", "").strip()
MONETAG_VIDEO_SCRIPT = (
    f"<script>(function(s){{s.dataset.zone='{MONETAG_VIDEO_ZONE}',s.src='https://n6wxm.com/vignette.min.js'}})([document.documentElement, document.body].filter(Boolean).pop().appendChild(document.createElement('script')))</script>"
    if MONETAG_VIDEO_ZONE else "")


@app.get("/ad/video")
async def ad_video():
    # عطل قاعدة لحظي ما يفرّغش خانة الإعلان للأبد: الافتراضي شغال
    try:
        settings = await get_settings()
    except Exception:
        settings = {}
    script = MONETAG_VIDEO_SCRIPT if settings.get("ads_enabled", True) else ""
    html = f"""<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>إعلان</title>{script}<style>
html,body{{margin:0;padding:0;width:100%;height:100%;background:#000}}
</style></head><body></body></html>"""
    return Response(html, media_type="text/html", headers={
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "Referrer-Policy": "strict-origin-when-cross-origin",
    })


# ---------------- الموقع مقفول إجباريًا: التطبيق بس ----------------
async def download_count() -> int:
    try:
        doc = await db.settings.find_one({"_id": "downloads_counter"})
        return int((doc or {}).get("count", 0))
    except Exception:
        return 0


_QR_CACHE: dict[str, str] = {}


def download_qr_svg() -> str:
    """بار كود QR لصفحة التحميل يتولد محليًا في الخادم بمكتبة segno
    من غير أي خدمة خارجية، ويتخزن في الذاكرة. الرابط ثابت والصفحة
    نفسها بتعرض أحدث إصدار، فالبار كود محدّث تلقائيًا مع كل نسخة."""
    key = f"{PUBLIC_DOWNLOAD_URL}|{VERSION}"
    if key in _QR_CACHE:
        return _QR_CACHE[key]
    try:
        import segno
        buf = io.BytesIO()
        segno.make(PUBLIC_DOWNLOAD_URL, error="m").save(
            buf, kind="svg", scale=6, border=2,
            dark="#04120e", light="#ffffff", xmldecl=False, svgns=True)
        svg = buf.getvalue().decode("utf-8")
    except Exception:
        svg = ""
    _QR_CACHE.clear()
    _QR_CACHE[key] = svg
    return svg


async def closed_response(status_code: int = 200):
    count = await download_count()
    try:
        settings = await get_settings()
    except Exception:
        settings = {}
    gems_per_egp = int(settings.get("gems_per_egp", 5000) or 5000)
    min_gems = int(settings.get("min_withdraw_gems", 25000) or 25000)
    min_egp = min_gems / gems_per_egp if gems_per_egp else 5
    min_egp_txt = f"{min_egp:,.0f}" if min_egp == int(min_egp) else f"{min_egp:,.2f}"
    qr_svg = download_qr_svg()
    # أيقونة واتساب الدعم على الشمال في صفحة التحميل (أحمد 1.0.55):
    # نفس رقم الدعم من تحكمات الأدمن، يتحول لصيغة دولية لرابط wa.me
    _wa = "".join(c for c in str(settings.get("support_whatsapp", ""))
                  .translate(str.maketrans("٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹",
                                           "01234567890123456789"))
                  if c.isdigit())
    if _wa.startswith("0020"):
        _wa = _wa[4:]
    elif _wa.startswith("20") and len(_wa) >= 12:
        _wa = _wa[2:]
    if _wa.startswith("0"):
        _wa = _wa[1:]
    wa_intl = "20" + (_wa if len(_wa) == 10 and _wa[0] == "1"
                      and _wa[1] in "0125" else "1030523807")
    # سكربتا Monetag الحرفيان في head صفحة التحميل عشان فحص التركيب
    # يلاقي المنطقتين على الصفحة الرئيسية. In-Page Push + Vignette بس؛
    # مفيش Popunder ولا SmartLink ولا توجيه تلقائي.
    try:
        ads_on = bool((await get_settings()).get("ads_enabled", True))
    except Exception:
        ads_on = True
    # 1.0.50: الفيجنیت اتشال من صفحة التحميل لأنه Overlay بيغطي الصفحة
    # وياخد ضغطة زر التحميل (أحمد: النسخة مش بتتحمل من الموقع).
    # In-Page Push بس هنا، والفيجنیت شغال جوه التطبيق من /ad/video.
    monetag_scripts = MONETAG_BANNER_SCRIPT if ads_on else ""
    page = f"""<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>إقرأ — تحميل التطبيق</title>{monetag_scripts}
<style>
*{{box-sizing:border-box}}body{{margin:0;min-height:100vh;background:linear-gradient(125deg,#04120e,#073b2e,#0a2a3a,#2a1a05,#04120e);background-size:300% 300%;animation:bgmove 18s ease infinite;color:#fff;font-family:system-ui,sans-serif;padding:28px 20px 110px}}
.card{{max-width:520px;margin:auto;position:relative;z-index:1}}
@keyframes bgmove{{0%{{background-position:0% 50%}}50%{{background-position:100% 50%}}100%{{background-position:0% 50%}}}}
@keyframes floaty{{0%{{transform:translateY(0) rotate(0deg);opacity:.25}}50%{{opacity:.9}}100%{{transform:translateY(-110vh) rotate(320deg);opacity:0}}}}
.spark{{position:fixed;bottom:-20px;border-radius:50%;background:radial-gradient(circle,#ffe9a8,#c9a22700 70%);animation:floaty linear infinite;pointer-events:none}}img{{width:112px;height:112px;object-fit:cover;border-radius:24px;box-shadow:0 14px 40px #0009}}
.head{{display:flex;gap:18px;align-items:center}}h1{{font-size:34px;margin:0 0 6px}}
.sub{{color:#9fd8c9;font-size:17px}}.meta{{display:flex;gap:12px;margin:24px 0}}
.meta div{{flex:1;background:#13241e;border:1px solid #1f3a30;border-radius:16px;padding:14px;text-align:center}}
.meta span{{display:block;color:#9fd8c9;font-size:13px;margin-bottom:6px}}.meta b{{display:block;font-size:22px;line-height:1.3}}
p{{font-size:18px;line-height:1.9;color:#dff5ee}}
a{{display:block;background:#00a86b;color:#fff;text-decoration:none;font-weight:800;font-size:21px;padding:17px;border-radius:16px;text-align:center;margin:24px 0}}
.small{{color:#8fb8ab;font-size:14px;text-align:center}}
.facts{{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin:22px 0}}
.fact{{background:linear-gradient(150deg,#123128,#0b2019);border:1px solid #2a5a48;border-radius:18px;padding:16px 14px;text-align:center;box-shadow:0 10px 28px #0006}}
.fact .ic{{font-size:26px;line-height:1}}
.fact .lbl{{display:block;color:#9fd8c9;font-size:13px;margin:8px 0 2px}}
.fact b{{display:block;font-size:20px;margin:2px 0 4px;color:#ffd76a;line-height:1.4}}
.fact span{{color:#c9ecdf;font-size:14px;line-height:1.7}}
.qr{{background:#0b2019;border:1px solid #2a5a48;border-radius:22px;padding:20px;text-align:center;margin:22px 0;box-shadow:0 10px 28px #0006}}
.qr .box{{background:#fff;border-radius:16px;padding:12px;width:196px;height:196px;margin:0 auto 12px;display:flex;align-items:center;justify-content:center}}
.qr svg{{width:172px;height:172px}}
.qr b{{display:block;font-size:19px;color:#ffd76a;margin-bottom:14px}}
.qr span{{color:#c9ecdf;font-size:14px;line-height:1.8}}
.wa{{position:fixed;left:18px;bottom:calc(18px + env(safe-area-inset-bottom));width:58px;height:58px;border-radius:50%;background:#25d366;display:flex;align-items:center;justify-content:center;z-index:50;margin:0;padding:0;box-shadow:0 10px 28px #000a;border:2px solid #ffffff55;transition:transform .15s}}.wa:active{{transform:scale(.93)}}.wa svg{{width:32px;height:32px;fill:#fff}}
@media(max-width:380px){{.facts{{grid-template-columns:1fr}}}}
</style></head><body>
<script>for(let i=0;i<26;i++){{let s=document.createElement('div');s.className='spark';let z=4+Math.random()*14;s.style.width=z+'px';s.style.height=z+'px';s.style.left=Math.random()*100+'vw';s.style.animationDuration=(7+Math.random()*10)+'s';s.style.animationDelay=(-Math.random()*12)+'s';document.body.appendChild(s)}}</script>
<main class="card">
<div class="head"><img src="/closed-image.webp" alt="إقرأ">
<div><h1>إقرأ</h1><div class="sub">القرآن الكريم • اقرأ واكسب جواهر</div></div></div>
<div class="meta"><div><span>عدد التحميلات</span><b>{count:,}</b></div>
<div><span>الإصدار</span><b>{VERSION}</b></div>
<div><span>نظام التشغيل</span><b>أندرويد</b></div></div>
<a href="/download" download>تحميل التطبيق</a>
<p>اقرأ القرآن كلمة كلمة بصوتك، وكل حرف صحيح بجوهرة، وكمل ختمتك بالترتيب من الفاتحة للناس. الجواهر تشجيع على القراءة وتقدر تسحبها فودافون كاش.</p>
<div class="facts">
<div class="fact"><div class="ic">💎</div><span class="lbl">سعر الجواهر</span><b>{gems_per_egp:,} جوهرة = 1 جنيه</b><span>كل حرف صحيح تقراه بجوهرة، والجواهر هي الفلوس</span></div>
<div class="fact"><div class="ic">🏆</div><span class="lbl">الحد الأدنى للسحب</span><b>{min_gems:,} جوهرة = {min_egp_txt} جنيه</b><span>أول ما توصل للحد ده تقدر تسحب</span></div>
<div class="fact"><div class="ic">💰</div><span class="lbl">مبلغ السحب</span><b>اسحب براحتك</b><span>أي مبلغ جمعته فوق الحد الأدنى تقدر تسحبه عادي</span></div>
<div class="fact"><div class="ic">📱</div><span class="lbl">وسيلة السحب</span><b>فودافون كاش</b><span>الفلوس بتوصل فوريًا إلى حد أقصى 72 ساعة</span></div>
</div>
<div class="qr"><b>بار كود التحميل</b>
<div class="box">{qr_svg}</div>
<span>صوّره بالتليفون وهيوصلك لصفحة التحميل على طول عشان تحمّل أحدث إصدار {VERSION} من التطبيق</span></div>
</main><a class="wa" href="https://wa.me/{wa_intl}" target="_blank" rel="noopener" aria-label="التواصل مع الدعم الفني واتساب" title="التواصل مع الدعم الفني"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M17.472,14.382c-0.297,-0.149 -1.758,-0.867 -2.03,-0.967c-0.273,-0.099 -0.471,-0.148 -0.67,0.15c-0.197,0.297 -0.767,0.966 -0.94,1.164c-0.173,0.199 -0.347,0.223 -0.644,0.075c-0.297,-0.15 -1.255,-0.463 -2.39,-1.475c-0.883,-0.788 -1.48,-1.761 -1.653,-2.059c-0.173,-0.297 -0.018,-0.458 0.13,-0.606c0.134,-0.133 0.298,-0.347 0.446,-0.52c0.149,-0.174 0.198,-0.298 0.298,-0.497c0.099,-0.198 0.05,-0.371 -0.025,-0.52c-0.075,-0.149 -0.669,-1.612 -0.916,-2.207c-0.242,-0.579 -0.487,-0.5 -0.669,-0.51c-0.173,-0.008 -0.371,-0.01 -0.57,-0.01c-0.198,0 -0.52,0.074 -0.792,0.372c-0.272,0.297 -1.04,1.016 -1.04,2.479c0,1.462 1.065,2.875 1.213,3.074c0.149,0.198 2.096,3.2 5.077,4.487c0.709,0.306 1.262,0.489 1.694,0.625c0.712,0.227 1.36,0.195 1.871,0.118c0.571,-0.085 1.758,-0.719 2.006,-1.413c0.248,-0.694 0.248,-1.289 0.173,-1.413c-0.074,-0.124 -0.272,-0.198 -0.57,-0.347m-5.421,7.403h-0.004a9.87,9.87 0,0 1,-5.031 -1.378l-0.361,-0.214l-3.741,0.982l0.998,-3.648l-0.235,-0.374a9.86,9.86 0,0 1,-1.51 -5.26c0.001,-5.45 4.436,-9.884 9.888,-9.884c2.64,0 5.122,1.03 6.988,2.898a9.825,9.825 0,0 1,2.893 6.994c-0.003,5.45 -4.437,9.884 -9.885,9.884m8.413,-18.297A11.815,11.815 0,0 0,12.05 0C5.495,0 0.16,5.335 0.157,11.892c0,2.096 0.547,4.142 1.588,5.945L0.057,24l6.305,-1.654a11.882,11.882 0,0 0,5.683 1.448h0.005c6.554,0 11.89,-5.335 11.893,-11.893a11.821,11.821 0,0 0,-3.48 -8.413Z"/></svg></a></body></html>"""
    return Response(page, media_type="text/html", status_code=status_code,
                    headers={"Cache-Control": "no-store",
                             "X-Content-Type-Options": "nosniff"})


_download_hits: dict = {}  # ip -> [timestamps] ضد تضخيم العدّاد بسكربت


@app.get("/download")
async def download_app(request: Request):
    # عدّاد دائم في قاعدة البيانات: يزيد واحد مع كل ضغطة وما يتصفرش
    # أبدًا، بس نفس الـIP ما يزوّدش أكتر من 20 مرة في الساعة
    # (مراجعة 1.0.54) فسكربت ما يضخمش الرقم، والتحميل نفسه شغال دائمًا
    ip = request.headers.get("x-forwarded-for", "").split(",")[0].strip() \
        or (request.client.host if request.client else "")
    now_ts = time.time()
    hits = [t for t in _download_hits.get(ip, []) if now_ts - t < 3600]
    if len(hits) < 20:
        hits.append(now_ts)
        try:
            await db.settings.update_one(
                {"_id": "downloads_counter"}, {"$inc": {"count": 1}}, upsert=True)
        except Exception:
            pass
    _download_hits[ip] = hits
    if len(_download_hits) > 10000:
        for k in [k for k, v in _download_hits.items()
                  if not v or now_ts - v[-1] >= 3600]:
            del _download_hits[k]
    from fastapi.responses import RedirectResponse
    return RedirectResponse(
        f"https://your-server.example.com/download",
        status_code=302, headers={"Cache-Control": "no-store"})


@app.get("/privacy")
async def privacy_page():
    # سياسة خصوصية رسمية لنشر OAuth عند جوجل وللمستخدمين.
    page = """<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>سياسة خصوصية إقرأ</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#04120e;color:#eafff7;font-family:system-ui,sans-serif;padding:28px 18px;line-height:1.9}
main{max-width:760px;margin:auto;background:#0a2119;border:1px solid #1f4a3a;border-radius:22px;padding:26px}
h1{margin:0 0 8px;font-size:32px}h2{margin:26px 0 6px;color:#8fe3c5;font-size:21px}
p,li{font-size:17px;color:#dff5ee}.date{color:#9fd8c9}a{color:#ffd76a}
</style></head><body><main>
<h1>سياسة خصوصية تطبيق إقرأ</h1>
<p class="date">آخر تحديث: 23 ديسمبر 2026</p>
<p>إقرأ تطبيق قرآن بيشجعك تقرأ كلمة كلمة وتكسب جواهر تشجيعية. الصفحة دي بتشرح ببساطة إحنا بنجمع إيه وليه وازاي تقدر تحذف حسابك.</p>

<h2>بيانات حساب جوجل</h2>
<p>لما تدخل بجوجل، بنستلم البيانات الأساسية بس: الاسم، والبريد الإلكتروني، وصورة الحساب لو موجودة، ومعرّف حساب جوجل. بنستخدمها عشان نعمل حسابك ونعرفك كل مرة تدخل ونحفظ تقدمك وجواهرك. مش بنطلب كلمة سر جوجل ومش بنشوفها، ومش بندخل على بريدك أو ملفاتك.</p>

<h2>بيانات الاستخدام والجواهر</h2>
<p>بنحفظ موضع القراءة، والجواهر اللي كسبتها، والليفل، والإعدادات اللي اخترتها، وصورة البروفايل لو رفعتها، ومعرّف جهازك عشان الحساب يفضل مرتبط بجهاز واحد ونمنع الغش وتكرار الحسابات. صوت قراءتك بيتحلل على موبايلك نفسه بمحرك التلاوة عشان نعرف الكلمة اللي قلتها، ومش بنبعت تسجيل صوتك للخادم ولا بنخزنه.</p>

<h2>السحب</h2>
<p>لو طلبت سحب، بنحفظ رقم فودافون كاش اللي كتبته وعدد الجواهر والمبلغ وحالة الطلب، عشان ننفذ التحويل ونراجع الطلبات ونمنع التلاعب. إثباتات السحب العامة ممكن يظهر فيها الاسم والمبلغ من غير رقم المحفظة كامل.</p>

<h2>الإعلانات</h2>
<p>التطبيق فيه إعلانات من Monetag بره جلسة القراءة. شركة الإعلانات ممكن تجمع بيانات تقنية لازمة لعرض الإعلان وقياسه ومنع الاحتيال، زي عنوان IP ونوع الجهاز والمتصفح ومعرّفات إعلانية. إحنا مش بنبعت لها بريدك ولا جواهرك ولا رقم محفظتك.</p>

<h2>بيع البيانات والمشاركة</h2>
<p><strong>مش بنبيع بياناتك لأي حد.</strong> مش بنشارك بياناتك إلا بالقدر اللازم لتشغيل الخدمة، زي استضافة الخادم وقاعدة البيانات، والتحقق من دخول جوجل، وعرض الإعلانات، وتنفيذ السحب، أو لو القانون طلب ده.</p>

<h2>حذف الحساب</h2>
<p>لو عايز تحذف حسابك وبياناتك، ابعت طلب من نفس بريد جوجل اللي دخلت بيه إلى <a href="mailto:admin@example.com">admin@example.com</a> واكتب في العنوان: حذف حساب إقرأ. بعد ما نتأكد إن الحساب بتاعك، هنحذف حسابك وتقدمك وجواهرك وبيانات البروفايل. ممكن نحتفظ بسجل محدود لطلبات سحب اتنفذت فعلًا لو ده لازم للمحاسبة أو منع الاحتيال أو القانون.</p>

<h2>الأمان والتغييرات</h2>
<p>الاتصال بالخادم مشفر، وبنستخدم طبقات حماية لمنع تعديل الطلبات والغش. لو غيّرنا السياسة دي هنحدّث الصفحة دي وتاريخها.</p>
<p><a href="/">رجوع لصفحة تحميل إقرأ</a></p>
</main></body></html>"""
    return Response(page, media_type="text/html", headers={
        "Cache-Control": "public, max-age=3600",
        "X-Content-Type-Options": "nosniff"})


@app.get("/sources")
async def sources_page():
    # نسبة التراخيص في صفحة ويب خارجية فقط، لا تظهر داخل التطبيق
    return FileResponse(BASE / "static" / "sources.html")


@app.get("/closed-image.webp")
async def closed_image():
    return FileResponse(BASE / "static" / "login-hero.webp",
                        media_type="image/webp",
                        headers={"Cache-Control": "public, max-age=86400"})


@app.get("/sw.js")
async def monetag_verification():
    # ملف تحقق Monetag فقط؛ لا يُسجَّل كعامل خدمة ولا يفعّل Push
    return FileResponse(BASE / "static" / "sw.js",
                        media_type="application/javascript",
                        headers={"Cache-Control": "no-cache"})


@app.get("/iqra-sw.js")
async def service_worker():
    # إلغاء عامل خدمة الموقع القديم ومسح كاشه عند أي زيارة
    js = ("self.addEventListener('install',e=>self.skipWaiting());"
          "self.addEventListener('activate',e=>e.waitUntil((async()=>{"
          "for(const k of await caches.keys())await caches.delete(k);"
          "await self.registration.unregister();})()));")
    return Response(js, media_type="application/javascript",
                    headers={"Cache-Control": "no-store"})


@app.get("/")
async def index():
    return await closed_response()


@app.get("/docs")
@app.get("/redoc")
@app.get("/openapi.json")
async def _docs_closed():
    return JSONResponse(status_code=404, content={"detail": "مش موجود"})


@app.get("/{path:path}")
async def closed_site(path: str):
    # مسار مش موجود = 404 حقيقي (مراجعة 1.0.54) مش 200: الـAPI
    # والإعلان JSON، وباقي المسارات صفحة التحميل بحالة 404 عشان
    # الإنسان يوصل والسكربت يعرف إن المسار مش موجود
    if path.startswith(("api/", "ad/")):
        return JSONResponse(status_code=404, content={"detail": "مش موجود"})
    return await closed_response(status_code=404)


@app.exception_handler(HTTPException)
async def http_error(request: Request, exc: HTTPException):
    detail = exc.detail
    try:
        detail = transform_text(detail, await get_settings())
    except Exception:
        pass
    return JSONResponse({"detail": detail}, status_code=exc.status_code)
