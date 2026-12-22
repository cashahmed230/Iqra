"""إقرأ v1.0 — الباك إند والموقع.

FastAPI + MongoDB (motor). العقد كما في SPEC.md حرفيًا، مع إضافات لا تكسره
(نص الآية في reading/next للموقع، ونقطة تغيير كلمة السر).
الأسرار من متغيرات البيئة فقط: MONGODB_URI, JWT_SECRET, ADMIN_USERNAME, ADMIN_PASSWORD.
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
from urllib.parse import urlparse
from zoneinfo import ZoneInfo

from bson import ObjectId
from fastapi import Depends, FastAPI, HTTPException, Query, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.responses import FileResponse, JSONResponse, Response
from fastapi.staticfiles import StaticFiles
from motor.motor_asyncio import AsyncIOMotorClient
from pymongo.errors import DuplicateKeyError
from pydantic import BaseModel, Field

BASE = Path(__file__).resolve().parent
CAIRO = ZoneInfo("Africa/Cairo")
VERSION = "1.0.34"

MONGODB_URI = os.environ.get("MONGODB_URI", "")
JWT_SECRET = os.environ.get("JWT_SECRET", "")
ADMIN_USERNAME = os.environ.get("ADMIN_USERNAME", "ahmedhassn5566").strip().lower()
ADMIN_PASSWORD = os.environ.get("ADMIN_PASSWORD", "")
# كابتشا Cloudflare Turnstile مخفية (أحمد 1.0.25): المفاتيح من
# أسرار الخادم فقط؛ بلا مفاتيح النظام نايم ولا يدعي حماية.
TURNSTILE_SITEKEY = os.environ.get("TURNSTILE_SITEKEY", "").strip()
TURNSTILE_SECRET = os.environ.get("TURNSTILE_SECRET", "").strip()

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
    "min_accuracy": 0.01,
    "daily_gem_cap": 0,  # صفر = بلا حد أقصى لجواهر اليوم
    "gems_per_egp": 5000,
    "min_withdraw_gems": 25000,
    "level_gems": 10000,
    "earning_enabled": True,
    "daily_withdraw_egp_limit": 50,  # حد سحب الشخص في اليوم بالجنيه، صفر = بلا حد
    "max_accounts_per_device": 1,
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

app = FastAPI(title="إقرأ", version=VERSION)
app.add_middleware(GZipMiddleware, minimum_size=400)

# ---- توقيع ريكوستات الجهاز (أحمد 1.0.25): EC P-256 + منع إعادة ----
_SIGN_EXEMPT = {"/api/health", "/api/config", "/health",
                "/api/auth/login", "/api/auth/register",
                "/api/me/device-key"}

_device_key_cache: dict = {}   # username -> (pub, expires_at)
_seen_nonces: dict = {}        # digest -> expires_at (منع إعادة، بلا رحلة قاعدة بيانات)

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
    cached = _device_key_cache.get(username)
    if cached and cached[1] > time.time():
        pub = cached[0]
    else:
        user = await db.users.find_one({"_id": username}, {"device_public_key": 1})
        pub = (user or {}).get("device_public_key")
        _device_key_cache[username] = (pub, time.time() + 300)
    if not pub:
        return await call_next(request)  # لسه ما سجلش مفتاحه
    ts = request.headers.get("x-device-timestamp", "")
    nonce = request.headers.get("x-device-nonce", "")
    signature = request.headers.get("x-device-signature", "")
    body = await request.body()
    # سبب فراغ الترتيب والمستخدمين في 1.0.25: التطبيق بيوقّع على المسار
    # كاملًا بعلامة الاستفهام (?period=daily) والخادم كان بيتحقق من
    # المسار بس، فكل طلب فيه استعلام اترفض 403 والشاشة فضلت فاضية.
    # التحقق دلوقتي على نفس اللي اتوقّع: المسار + الاستعلام كاملًا.
    full_path = path + (("?" + request.url.query) if request.url.query else "")
    ok = False
    try:
        if abs(time.time() - int(ts)) <= 300 and nonce and signature:
            from cryptography.hazmat.primitives.asymmetric import ec
            from cryptography.hazmat.primitives import hashes, serialization
            from cryptography.exceptions import InvalidSignature
            key = serialization.load_der_public_key(base64.b64decode(pub))
            canonical = "\n".join([
                request.method, full_path, ts, nonce,
                hashlib.sha256(body).hexdigest()]).encode()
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
            except InvalidSignature:
                ok = False
    except Exception:
        ok = False
    if not ok:
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني"})
    return await call_next(request)

# ---- حماية Turnstile: توكن مخفي جديد لكل ريكوست، لمرة واحدة ----
_TURNSTILE_EXEMPT = {"/api/health", "/api/config", "/health"}

def _siteverify(token: str, remoteip: str) -> bool:
    import urllib.parse, urllib.request
    data = urllib.parse.urlencode({
        "secret": TURNSTILE_SECRET, "response": token,
        "remoteip": remoteip or "",
    }).encode()
    req = urllib.request.Request(
        "https://challenges.cloudflare.com/turnstile/v0/siteverify",
        data=data, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=8) as r:
            return bool(json.load(r).get("success"))
    except Exception:
        return False

@app.middleware("http")
async def turnstile_guard(request: Request, call_next):
    path = request.url.path
    if (not TURNSTILE_SECRET or request.method == "OPTIONS"
            or path in _TURNSTILE_EXEMPT or not path.startswith("/api/")
            or (request.method == "GET" and "/avatar" in path)):
        return await call_next(request)
    token = (request.headers.get("x-turnstile-token") or "").strip()
    if not token or len(token) > 2048:
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني"})
    # إعادة نفس التوكن خطأ وما يكملش خالص: بصمته تتسجل قبل التحقق
    digest = hashlib.sha256(token.encode()).hexdigest()
    try:
        await db.turnstile_used.insert_one(
            {"_id": digest, "used_at": now()})
    except DuplicateKeyError:
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني"})
    except Exception:
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني"})
    ip = request.headers.get("x-forwarded-for", "").split(",")[0].strip() \
        or (request.client.host if request.client else "")
    if not await asyncio.to_thread(_siteverify, token, ip):
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني"})
    return await call_next(request)


app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["*"], allow_headers=["*"])


def now() -> datetime:
    return datetime.now(timezone.utc)


def cairo_day_start(dt: datetime | None = None) -> datetime:
    local = (dt or now()).astimezone(CAIRO)
    return local.replace(hour=0, minute=0, second=0, microsecond=0).astimezone(timezone.utc)


# ---------------- كلمات السر وJWT ----------------
def hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    dk = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 260_000)
    return f"pbkdf2${base64.b64encode(salt).decode()}${base64.b64encode(dk).decode()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        _, salt_b64, dk_b64 = stored.split("$")
        dk = hashlib.pbkdf2_hmac("sha256", password.encode(), base64.b64decode(salt_b64), 260_000)
        return hmac.compare_digest(dk, base64.b64decode(dk_b64))
    except Exception:
        return False


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def make_token(username: str, device_id: str = "") -> str:
    header = b64url(json.dumps({"alg": "HS256", "typ": "JWT"}).encode())
    payload = b64url(json.dumps(
        {"sub": username, "dev": device_id,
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
class AuthIn(BaseModel):
    username: str
    password: str
    device_id: str = ""


class AvatarIn(BaseModel):
    image_base64: str = Field(min_length=100, max_length=2_900_000)


class SettingsIn(BaseModel):
    theme: str | None = None
    shape: str | None = None
    reciter: str | None = None
    mushaf_dark: bool | None = None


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


class SyncPositionIn(BaseModel):
    surah: int
    ayah: int
    khatma: int = 1


class WithdrawIn(BaseModel):
    phone: str
    amount_gems: int


class ChangePasswordIn(BaseModel):
    current_password: str
    new_password: str


class BanIn(BaseModel):
    banned: bool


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
    target_username: str = Field(default="", max_length=30)


# ---------------- مساعدات ----------------
_settings_cache: dict | None = None
_settings_cache_at: float = 0.0
_SETTINGS_TTL_S = 30.0


async def get_settings() -> dict:
    """إعدادات مكاشة 30 ثانية؛ تعديل الأدمن يبطل الكاش فورًا."""
    global _settings_cache, _settings_cache_at
    if _settings_cache is not None and time.time() - _settings_cache_at < _SETTINGS_TTL_S:
        return dict(_settings_cache)
    doc = await db.settings.find_one({"_id": "app"})
    merged = dict(DEFAULT_SETTINGS)
    if doc:
        merged.update({k: v for k, v in doc.items() if k != "_id"})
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


def avatar_url(username: str, version) -> str | None:
    if not version:
        return None
    return f"/api/users/{username}/avatar?v={int(version)}"


def public_user(user: dict, settings: dict) -> dict:
    level, progress = level_of(user.get("total_gems", 0), settings, user.get("level_bonus", 0))
    return {
        "username": user["username"],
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
        "avatar_url": avatar_url(user["username"], user.get("avatar_updated_at")),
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
    except Exception:
        tok_dev = ""
    bound = user.get("bound_device") or ""
    if tok_dev and bound and tok_dev != bound:
        raise HTTPException(401, "الحساب اتفتح على جهاز تاني، سجّل دخولك من جديد")
    return user


MODERATOR_PERMISSIONS = [
    "stats", "users", "ban", "balance", "level", "log", "usage",
    "withdrawals", "broadcast", "words", "settings", "message",
]

def _perm_for_path(path: str, method: str) -> str:
    if "/moderator" in path: return "moderators"  # الأدمن بس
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
        # بصمات توكنات Turnstile المستعملة تتمسح بعد يوم (التوكن 5 دقائق)
        # لوج المستخدم أحدث شهر بس ويتحذف تلقائيًا (أحمد 1.0.25)
        (db.user_log, [("created_at", 1)],
         {"expireAfterSeconds": 2592000, "name": "user_log_ttl"}),
        (db.user_log, [("username", 1), ("created_at", -1)], {}),
        (db.request_nonces, [("used_at", 1)],
         {"expireAfterSeconds": 3600, "name": "nonce_ttl"}),
        (db.turnstile_used, [("used_at", 1)],
         {"expireAfterSeconds": 86400, "name": "turnstile_ttl"}),
    ]
    for coll, keys, opts in index_specs:
        try:
            await coll.create_index(keys, **opts)
        except Exception:
            pass
    if ADMIN_USERNAME and ADMIN_PASSWORD:
        existing = await db.users.find_one({"_id": ADMIN_USERNAME})
        if not existing:
            await db.users.insert_one({
                "_id": ADMIN_USERNAME, "username": ADMIN_USERNAME,
                "password_hash": hash_password(ADMIN_PASSWORD),
                "gems": 0, "total_gems": 0,
                "position": {"surah": 1, "ayah": 1, "khatma": 1},
                "settings": {"theme": "dark", "shape": "emerald", "reciter": "alafasy", "mushaf_dark": False},
                "banned": False, "is_admin": True, "device_ids": [],
                "created_at": now(), "last_seen": now(), "nonce": None,
            })
        elif not existing.get("is_admin"):
            await db.users.update_one({"_id": ADMIN_USERNAME}, {"$set": {"is_admin": True}})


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


# ---------------- المصادقة ----------------
@app.post("/api/auth/register")
async def register(body: AuthIn):
    settings = await get_settings()
    if not settings["registration_enabled"]:
        raise HTTPException(403, "التسجيل مقفول دلوقتي، جرّب بعدين")
    username = body.username.strip().lower()
    if not USERNAME_RE.match(username):
        raise HTTPException(422, "اسم المستخدم من 3 لـ30 حرف أو رقم أو _ بس")
    if len(body.password) < 6:
        raise HTTPException(422, "كلمة السر لازم تكون 6 حروف على الأقل")
    if username == ADMIN_USERNAME:
        raise HTTPException(409, "اسم المستخدم ده محجوز")
    if await db.users.find_one({"_id": username}):
        raise HTTPException(409, "اسم المستخدم ده متاخد، جرّب اسم تاني")
    device_id = (body.device_id or "").strip()[:128]
    if device_id:
        count = await db.users.count_documents({"device_ids": device_id})
        if count >= int(settings["max_accounts_per_device"]):
            raise HTTPException(429, "اتعمل حسابات كتير من الجهاز ده")
    user = {
        "_id": username, "username": username,
        "password_hash": hash_password(body.password),
        "gems": 0, "total_gems": 0,
        "position": {"surah": 1, "ayah": 1, "khatma": 1},
        "settings": {"theme": "dark", "shape": "emerald", "reciter": "alafasy", "mushaf_dark": False},
        "banned": False, "is_admin": False,
        "device_ids": [device_id] if device_id else [],
        "created_at": now(), "last_seen": now(), "nonce": None,
    }
    await db.users.insert_one(user)
    return {"token": make_token(username, device_id), "user": public_user(user, settings)}


@app.post("/api/auth/login")
async def login(body: AuthIn):
    username = body.username.strip().lower()
    user = await db.users.find_one({"_id": username})
    if not user or not verify_password(body.password, user.get("password_hash", "")):
        raise HTTPException(401, "اسم المستخدم أو كلمة السر غلط")
    ensure_not_banned(user)
    device_id = (body.device_id or "").strip()[:128]
    # حساب واحد على جهاز واحد (أحمد 1.0.25): الدخول من جهاز جديد
    # يربط الحساب بيه ويطرد القديم، فلا نسخ متعددة شغالة معًا.
    update = {"last_seen": now()}
    if device_id:
        update["device_ids"] = [device_id]
        update["bound_device"] = device_id
    await db.users.update_one({"_id": username}, {"$set": update})
    settings = await get_settings()
    return {"token": make_token(username, device_id), "user": public_user(user, settings)}


@app.get("/api/me")
async def me(user: dict = Depends(current_user)):
    settings = await get_settings()
    return {**public_user(user, settings),
            **await withdraw_availability(user, settings)}


class DeviceKeyIn(BaseModel):
    public_key: str = Field(min_length=40, max_length=2000)
    device_id: str = Field(default="", max_length=128)

@app.post("/api/me/device-key")
async def register_device_key(body: DeviceKeyIn,
                              user: dict = Depends(current_user)):
    try:
        from cryptography.hazmat.primitives import serialization
        serialization.load_der_public_key(base64.b64decode(body.public_key))
    except Exception:
        raise HTTPException(422, "مفتاح الجهاز مش سليم")
    await db.users.update_one(
        {"_id": user["_id"]},
        {"$set": {"device_public_key": body.public_key}})
    _device_key_cache[user["_id"]] = (body.public_key, time.time() + 300)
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
    await db.users.update_one(
        {"_id": user["_id"]},
        {"$set": {"avatar_jpeg": jpeg, "avatar_updated_at": version}})
    return {"ok": True, "avatar_url": avatar_url(user["username"], version)}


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


@app.post("/api/me/change-password")
async def change_password(body: ChangePasswordIn, user: dict = Depends(current_user)):
    ensure_not_banned(user)
    if not verify_password(body.current_password, user.get("password_hash", "")):
        raise HTTPException(401, "كلمة السر الحالية غلط")
    if len(body.new_password) < 6:
        raise HTTPException(422, "كلمة السر الجديدة لازم تكون 6 حروف على الأقل")
    await db.users.update_one({"_id": user["_id"]},
                              {"$set": {"password_hash": hash_password(body.new_password)}})
    return {"ok": True, "message": "اتغيرت كلمة السر، احفظها في مكان أمين"}


@app.get("/api/config")
async def config():
    settings = await get_settings()
    public_settings = {k: v for k, v in settings.items()
                       if k in DEFAULT_SETTINGS}
    return {
        "app": "إقرأ", "version": VERSION,
        "turnstile_sitekey": TURNSTILE_SITEKEY if TURNSTILE_SECRET else "",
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
                    "next_nonce": nonce_doc.get("value", "")}
    if gap > 20:
        raise HTTPException(409, "دي مش الآية الحالية بتاعتك، كمّل من مكانك")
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
        min_accuracy = float(settings.get("min_accuracy", 0.01))
    except (TypeError, ValueError):
        min_accuracy = 0.01
    if not (0 < min_accuracy <= 1):
        min_accuracy = 0.01
    if accuracy < min_accuracy:
        raise HTTPException(422, "القراءة دي مش واضحة كفاية، اقرأ الآية تاني على مهلك")
    impossible_ms = max(250, int(letters * 25))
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
    # لا جواهر أكثر مما تبرره الدقة المسجلة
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
        "device_id": device_id,
        "idempotency_key": body.idempotency_key, "created_at": now(),
        })
    except DuplicateKeyError:
        pass  # الجواهر والموضع اتطبقوا خلاص؛ لا 500 يضيّع الإتمام
    async def _after_complete():
        await log_event(user["_id"], "reading", gems=awarded,
                        surah=pos["surah"], ayah=pos["ayah"],
                        duration_ms=duration_ms,
                        started_at=now() - timedelta(milliseconds=duration_ms))
        # تحذير سرعة غير طبيعية للأدمن بالمستخدم نفسه (مرة في الساعة)
        try:
            since = now() - timedelta(hours=1)
            agg = await db.ledger.aggregate([
                {"$match": {"username": user["_id"], "type": "reading",
                            "created_at": {"$gte": since}}},
                {"$group": {"_id": None, "gems": {"$sum": "$delta"},
                            "duration_ms": {"$sum": "$duration_ms"}}},
            ]).to_list(1)
            if agg and (agg[0].get("gems") or 0) >= 3000:
                mins = max((agg[0].get("duration_ms") or 0) / 60000.0, 0.01)
                projected = KHATMA_LETTERS / ((agg[0]["gems"]) / mins)
                if projected < 15:
                    recent = await db.broadcasts.find_one({
                        "kind": "usage_warning", "about_username": user["_id"],
                        "created_at": {"$gte": since}})
                    if not recent and ADMIN_USERNAME:
                        await db.broadcasts.insert_one({
                            "title": "تحذير: سرعة قراءة غير طبيعية",
                            "body": (f"المستخدم {user['_id']} بيقرأ بسرعة غير "
                                     f"طبيعية، معدله يخلص الختمة في "
                                     f"{projected:.0f} دقيقة تقريبًا. راجع اللوج بتاعه."),
                            "image_url": "", "link_url": "",
                            "target_username": ADMIN_USERNAME,
                            "about_username": user["_id"],
                            "kind": "usage_warning",
                            "created_at": now(),
                            "expires_at": now() + timedelta(days=7)})
        except Exception:
            pass
    asyncio.create_task(_after_complete())
    fresh = await db.users.find_one({"_id": user["_id"]}, {"avatar_jpeg": 0})
    level, _ = level_of(fresh.get("total_gems", 0), settings, fresh.get("level_bonus", 0))
    return {"awarded": awarded, "gems": fresh.get("gems", 0),
            "total_gems": fresh.get("total_gems", 0), "level": level, "next": nxt,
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
    fresh = await db.users.find_one({"_id": user["_id"]})
    return {"withdrawal": withdrawal_view(doc, settings), "gems": fresh.get("gems", 0),
            "message": "طلب السحب اتبعت وبيتراجع، هيوصلك على فودافون كاش بعد الموافقة"}


@app.get("/api/me/withdrawals")
async def my_withdrawals(user: dict = Depends(current_user)):
    settings = await get_settings()
    rows = await db.withdrawals.find({"username": user["_id"]}).sort("created_at", -1).limit(50).to_list(50)
    return {"items": [withdrawal_view(w, settings) for w in rows]}


@app.get("/api/withdrawals/public")
async def public_withdrawals():
    settings = await get_settings()
    rows = await db.withdrawals.find({"status": "approved"}).sort("decided_at", -1).limit(50).to_list(50)
    return {"items": [withdrawal_view(w, settings) for w in rows]}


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
                         "banned": 1, "avatar_updated_at": 1,
                         "total_gems": 1, "level_bonus": 1}}]}},
        {"$match": {"_u.banned": {"$ne": True}}},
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
                          "total_gems": {"$first": "$_u.total_gems"},
                          "level_bonus": {"$first": "$_u.level_bonus"}}},
        ]).to_list(10000)
        _lb_cache[period] = (time.time() + 5, rows)
    top = rows[:50]
    me_rows = [r for r in rows if r["_id"] == user["_id"]]
    items = [{"rank": r["rank"], "username": r["_id"], "gems": r["gems"],
              "level": level_of(r.get("total_gems", 0) or 0, settings,
                                r.get("level_bonus", 0) or 0)[0],
              "avatar_url": avatar_url(r["_id"], r.get("avatar_updated_at"))} for r in top]
    my_gems = me_rows[0]["gems"] if me_rows else 0
    my_rank = me_rows[0]["rank"] if me_rows and my_gems > 0 else None
    return {"period": period, "items": items,
            "me": {"rank": my_rank, "gems": my_gems,
                   "level": level_of(user.get("total_gems", 0), settings,
                                     user.get("level_bonus", 0))[0],
                   "avatar_url": avatar_url(user["username"], user.get("avatar_updated_at"))}}


# ---------------- الإذاعة / الإشعارات ----------------
def broadcast_view(b: dict, read: bool = False) -> dict:
    return {
        "id": str(b["_id"]), "title": b.get("title", ""), "body": b.get("body", ""),
        "image_url": b.get("image_url", ""), "link_url": b.get("link_url", ""),
        "created_at": b["created_at"].isoformat() if b.get("created_at") else None,
        "expires_at": b["expires_at"].isoformat() if b.get("expires_at") else None,
        "target_username": b.get("target_username") or None,
        "read": read,
    }


@app.get("/api/broadcasts")
async def broadcasts(user: dict = Depends(current_user)):
    ensure_not_banned(user)
    settings = await get_settings()
    if not settings["broadcasts_enabled"]:
        return {"items": [], "unread": 0}
    rows = await db.broadcasts.find(
        {"$and": [
            {"$or": [{"expires_at": None}, {"expires_at": {"$gt": now()}}]},
            # إذاعة عامة أو رسالة خاصة ليّا أنا بس، لا تصل لأي مستخدم آخر
            {"$or": [{"target_username": None}, {"target_username": {"$exists": False}},
                     {"target_username": ""}, {"target_username": user["_id"]}]},
        ]}
    ).sort("created_at", -1).limit(50).to_list(50)
    read_ids = set()
    if rows:
        reads = await db.broadcast_reads.find(
            {"username": user["_id"],
             "broadcast_id": {"$in": [str(r["_id"]) for r in rows]}}).to_list(50)
        read_ids = {r["broadcast_id"] for r in reads}
    items = [broadcast_view(b, str(b["_id"]) in read_ids) for b in rows]
    return {"items": items, "unread": sum(1 for i in items if not i["read"])}


@app.post("/api/broadcasts/{broadcast_id}/read")
async def broadcast_read(broadcast_id: str, user: dict = Depends(current_user)):
    ensure_not_banned(user)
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
        {"$setOnInsert": {"username": user["_id"], "broadcast_id": broadcast_id, "read_at": now()}},
        upsert=True)
    return {"ok": True}


# ---------------- الأدمن ----------------
class ModeratorIn(BaseModel):
    is_moderator: bool
    permissions: list[str] = []

@app.post("/api/admin/users/{username}/moderator")
async def admin_set_moderator(username: str, body: ModeratorIn,
                              user: dict = Depends(admin_user)):
    # admin_user يرفض المشرف هنا لأن perm=moderators مش في صلاحياته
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
        query["_id"] = {"$regex": re.escape(q.strip().lower())}
    rows = await db.users.find(query, {"avatar_jpeg": 0, "password_hash": 0,
                                       "device_public_key": 0}).sort("created_at", -1).limit(50).to_list(50)
    return {"items": [public_user(u, settings) for u in rows]}


@app.get("/api/admin/users/{username}")
async def admin_user_detail(username: str, user: dict = Depends(admin_user)):
    settings = await get_settings()
    target = await db.users.find_one({"_id": username.lower()},
                                     {"avatar_jpeg": 0, "password_hash": 0,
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
    target_id = username.lower()
    if target_id == user["_id"]:
        raise HTTPException(422, "مش هتحظر نفسك يا أدمن")
    result = await db.users.update_one({"_id": target_id}, {"$set": {"banned": body.banned}})
    if result.matched_count == 0:
        raise HTTPException(404, "المستخدم ده مش موجود")
    return {"ok": True, "username": target_id, "banned": body.banned}


@app.post("/api/admin/users/{username}/gems")
async def admin_gems(username: str, body: GemsIn, user: dict = Depends(admin_user)):
    settings = await get_settings()
    target_id = username.lower()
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
    await db.broadcasts.insert_one({
        "title": transform_text(title, settings),
        "body": transform_text(body_text, settings),
        "image_url": "", "link_url": "",
        "target_username": target_id, "kind": "admin_gems",
        "created_at": now(), "expires_at": now() + timedelta(hours=24),
    })
    fresh = await db.users.find_one({"_id": target_id})
    return {"user": public_user(fresh, settings)}


@app.post("/api/admin/users/{username}/level")
async def admin_level(username: str, body: LevelIn, user: dict = Depends(admin_user)):
    """تزويد/ترجيع ليفل يدويًا، منفصل تمامًا عن الجواهر والرصيد."""
    settings = await get_settings()
    if body.delta not in (1, -1):
        raise HTTPException(422, "تعديل الليفل لازم يكون +1 أو -1")
    target = await db.users.find_one({"_id": username.lower()})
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
    return {"user": public_user(fresh, settings)}



@app.post("/api/admin/users/{username}/level/set")
async def admin_level_set(username: str, body: LevelSetIn,
                          user: dict = Depends(admin_user)):
    """تحديد ليفل المستخدم برقم مكتوب بالظبط، منفصل تمامًا عن
    الجواهر: level_bonus = الرقم المطلوب - الليفل الطبيعي من الكسب."""
    settings = await get_settings()
    target = await db.users.find_one({"_id": username.lower()})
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
    target = username.lower()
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
    return {
        "username": target,
        "withdraw_stats": withdraw_stats,
        "gems_today": sum(r.get("gems") or 0 for r in today
                          if r.get("kind") == "reading"),
        "ayahs_today": sum(1 for r in today if r.get("kind") == "reading"),
        "items": [_log_view(r) for r in rows],
    }

KHATMA_LETTERS = 325665

@app.get("/api/admin/usage-analysis")
async def admin_usage_analysis(user: dict = Depends(admin_user)):
    """تحليل استخدام المستخدمين: سرعة غير طبيعية = تحذير سكربت.
    مثال أحمد: الختمة الطبيعية ربع لنص ساعة كحد أقصى سرعة،
    فاللي معدله يخلصها في أقل من 15 دقيقة مشتبه فيه."""
    since = now() - timedelta(days=7)
    rows = await db.ledger.aggregate([
        {"$match": {"type": "reading", "created_at": {"$gte": since}}},
        {"$group": {"_id": "$username", "gems": {"$sum": "$delta"},
                    "ayahs": {"$sum": 1},
                    "duration_ms": {"$sum": "$duration_ms"},
                    "last_at": {"$max": "$created_at"}}},
        {"$sort": {"gems": -1}}, {"$limit": 100},
    ]).to_list(100)
    items = []
    for r in rows:
        minutes = max((r.get("duration_ms") or 0) / 60000.0, 0.01)
        rate = (r.get("gems") or 0) / minutes  # حرف/جوهرة في الدقيقة
        projected = KHATMA_LETTERS / rate if rate else 0
        suspicious = (r.get("gems") or 0) >= 3000 and projected < 15
        items.append({
            "username": r["_id"], "gems_week": r.get("gems") or 0,
            "ayahs_week": r.get("ayahs") or 0,
            "reading_minutes": round(minutes, 1),
            "letters_per_minute": round(rate),
            "projected_khatma_minutes": round(projected, 1),
            "suspicious": suspicious,
            "last_at": r["last_at"].isoformat() if r.get("last_at") else None,
        })
    return {"items": items,
            "warnings": [i for i in items if i["suspicious"]]}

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
        await db.broadcasts.insert_one({
            "title": transform_text("فلوسك وصلت يا بطل", settings),
            "body": transform_text(
                f"اتحولك {egp_str} جنيه على فودافون كاش "
                f"({updated['amount_gems']:,} جوهرة). ربنا يتقبل قراءتك.", settings),
            "image_url": "", "link_url": "",
            "target_username": updated["username"],
            "kind": "withdrawal_approved",
            "created_at": now(), "expires_at": now() + timedelta(hours=24),
        })
    if not approve:
        # إشعار موجه يعرف المستخدم إن الطلب اتلغى وجواهره رجعت، 24 ساعة
        egp_r = updated.get("amount_egp")
        if egp_r is None:
            egp_r = egp_of(updated["amount_gems"], settings)
        egp_r_str = ("%f" % float(egp_r)).rstrip("0").rstrip(".")
        await db.broadcasts.insert_one({
            "title": transform_text("طلب السحب اتلغى", settings),
            "body": transform_text(
                f"طلب سحب {egp_r_str} جنيه ({updated['amount_gems']:,} جوهرة) "
                "اتلغى من الإدارة، وجواهرك رجعت لحسابك زي ما هي.", settings),
            "image_url": "", "link_url": "",
            "target_username": updated["username"],
            "kind": "withdrawal_rejected",
            "created_at": now(), "expires_at": now() + timedelta(hours=24),
        })
        # إعادة الجواهر للمستخدم عند الرفض/الإلغاء
        await db.users.update_one({"_id": updated["username"]},
                                  {"$inc": {"gems": updated["amount_gems"]}})
        await db.ledger.insert_one({
            "username": updated["username"], "delta": updated["amount_gems"],
            "type": "withdraw_refund", "withdrawal_id": withdrawal_id,
            "by": admin["_id"], "created_at": now()})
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
    rows = await db.broadcasts.find({}).sort("created_at", -1).limit(50).to_list(50)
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
    target = body.target_username.strip().lower()
    if target and not await db.users.find_one({"_id": target}, {"_id": 1}):
        raise HTTPException(404, "المستخدم ده مش موجود")
    doc = {"title": body.title.strip(), "body": body.body.strip(),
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
    if body.scope == "all":
        query = {}
    elif body.scope == "older_day":
        query = {"created_at": {"$lt": now() - timedelta(days=1)}}
    else:
        query = {"created_at": {"$lt": now() - timedelta(days=30)}}
    result = await db.broadcasts.delete_many(query)
    return {"ok": True, "deleted": result.deleted_count, "scope": body.scope}


@app.delete("/api/admin/broadcasts/{broadcast_id}")
async def admin_delete_broadcast(broadcast_id: str, user: dict = Depends(admin_user)):
    try:
        oid = ObjectId(broadcast_id)
    except Exception:
        raise HTTPException(422, "رقم الإذاعة غلط")
    result = await db.broadcasts.delete_one({"_id": oid})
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
    settings = await get_settings()
    raw = settings.get("text_overrides")
    overrides = dict(raw) if isinstance(raw, dict) else {}
    if value == entry["default"]:
        overrides.pop(body.key, None)
    else:
        overrides[body.key] = value
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"text_overrides": overrides}}, upsert=True)
    invalidate_settings_cache()
    return {"ok": True, "key": body.key, "value": value,
            "edited": value != entry["default"]}


@app.post("/api/admin/texts/{key}/reset")
async def admin_reset_text(key: str, user: dict = Depends(admin_user)):
    entry = TEXT_CATALOG.get(key)
    if not entry:
        raise HTTPException(404, "النص ده مش موجود في كلمات البرنامج")
    settings = await get_settings()
    raw = settings.get("text_overrides")
    overrides = dict(raw) if isinstance(raw, dict) else {}
    overrides.pop(key, None)
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"text_overrides": overrides}}, upsert=True)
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
    }
    clean = {}
    for key, value in incoming.items():
        if key not in DEFAULT_SETTINGS:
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
            clean[key] = value[:300]
    if clean:
        await db.settings.update_one({"_id": "app"}, {"$set": clean}, upsert=True)
        invalidate_settings_cache()
    return {"settings": await get_settings()}


# ---------------- بنر Monetag الثابت في التطبيق ----------------
# منطقة In-Page Push (Banner) الوحيدة: 12548928.
# كود JS الحرفي من Monetag يتحط هنا بس عند وصوله؛ لا اختراع أكواد.
MONETAG_BANNER_SCRIPT = "<script>(function(s){s.dataset.zone='12548928',s.src='https://nap5k.com/tag.min.js'})([document.documentElement, document.body].filter(Boolean).pop().appendChild(document.createElement('script')))</script>"


@app.get("/ad/banner")
async def ad_banner():
    settings = await get_settings()
    script = MONETAG_BANNER_SCRIPT if settings.get("ads_enabled", True) else ""
    html = f"""<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>إعلان</title>{script}<style>
html,body{{margin:0;padding:0;width:100%;min-height:90px;background:transparent}}
</style></head><body></body></html>"""
    return Response(html, media_type="text/html", headers={
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "Referrer-Policy": "strict-origin-when-cross-origin",
    })


MONETAG_VIDEO_SCRIPT = "<script>(function(s){s.dataset.zone='12549487',s.src='https://n6wxm.com/vignette.min.js'})([document.documentElement, document.body].filter(Boolean).pop().appendChild(document.createElement('script')))</script>"


@app.get("/ad/video")
async def ad_video():
    settings = await get_settings()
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


# ---------------- الموقع ----------------
@app.get("/sources")
async def sources_page():
    # نسبة التراخيص في صفحة ويب خارجية فقط، لا تظهر داخل التطبيق
    return FileResponse(BASE / "static" / "sources.html")


@app.get("/")
async def index():
    return FileResponse(BASE / "static" / "index.html",
                        headers={"Cache-Control": "no-cache"})


class CachedStaticFiles(StaticFiles):
    """ملفات ثابتة مرقّمة بالإصدار (?v=) تُخزَّن سنة كاملة في المتصفح،
    وغير المرقّمة ساعة واحدة — الفتحة التانية لحظية من الكاش."""
    async def get_response(self, path, scope):
        response = await super().get_response(path, scope)
        query = scope.get("query_string", b"").decode()
        if "v=" in query:
            response.headers["Cache-Control"] = "public, max-age=31536000, immutable"
        else:
            response.headers["Cache-Control"] = "public, max-age=3600"
        return response


@app.get("/sw.js")
async def monetag_verification():
    # ملف تحقق Monetag فقط؛ لا يُسجَّل كعامل خدمة ولا يفعّل Push
    return FileResponse(BASE / "static" / "sw.js",
                        media_type="application/javascript",
                        headers={"Cache-Control": "no-cache"})


@app.get("/iqra-sw.js")
async def service_worker():
    return FileResponse(BASE / "static" / "iqra-sw.js",
                        media_type="application/javascript",
                        headers={"Cache-Control": "no-cache"})


app.mount("/static", CachedStaticFiles(directory=BASE / "static"), name="static")


@app.exception_handler(HTTPException)
async def http_error(request: Request, exc: HTTPException):
    detail = exc.detail
    try:
        detail = transform_text(detail, await get_settings())
    except Exception:
        pass
    return JSONResponse({"detail": detail}, status_code=exc.status_code)
