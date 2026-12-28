"""إقرأ v1.0 — الباك إند والموقع.

FastAPI + MongoDB (motor). العقد كما في SPEC.md حرفيًا، مع إضافات لا تكسره
(نص الآية في reading/next).
الأسرار من متغيرات البيئة فقط: MONGODB_URI, JWT_SECRET. الدخول بجوجل بس.
"""
import asyncio
import base64
import bisect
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
from decimal import Decimal, InvalidOperation, ROUND_FLOOR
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
VERSION = "1.0.74"
# تحديث إجباري بقرار أحمد: 1.0.74 بس اللي تشتغل، وأي أقدم يترفض.
MIN_VERSION = "1.0.74"
SUPPORTED_VERSIONS = ("1.0.74",)
PUBLIC_DOWNLOAD_URL = os.environ.get(
    "PUBLIC_DOWNLOAD_URL", "https://your-server.example.com/").strip()

MONGODB_URI = os.environ.get("MONGODB_URI", "")
JWT_SECRET = os.environ.get("JWT_SECRET", "")
# كابتشا Cloudflare Turnstile مخفية (أحمد 1.0.25): المفاتيح من
# أسرار الخادم فقط؛ بلا مفاتيح النظام نايم ولا يدعي حماية.
TURNSTILE_SITEKEY = os.environ.get("TURNSTILE_SITE_KEY") or os.environ.get("TURNSTILE_SITEKEY", "YOUR_TURNSTILE_SITE_KEY").strip()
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
    {"id": "ajamy", "name": "أحمد العجمي",
     "folder": "ahmed_ibn_ali_al_ajamy_128kbps",
     "islamic": "ar.ahmedajamy"},
    {"id": "khalidaljalil", "name": "خالد الجليل",
     "folder": "ar.khalidaljalil", "islamic": "ar.khalidaljalil",
     "surah_islamic": "ar.khalidaljalil"},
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
    "support_whatsapp": "01xxxxxxxxx",  # رقم واتساب الدعم، الأدمن يغيّره في أي وقت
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
    # ---- أنظمة 1.0.73 (خادم النشر، قبول مزدوج مع 1.0.72) ----
    "boot_phrase_notifications_enabled": True,
    "boot_phrase_notification_interval_hours": 6.0,
    "daily_tasks_enabled": True,
    "daily_tasks_reset_hour_cairo": 0,
    "leaderboard_daily_reset_hour_cairo": 0,
    "daily_task_rewards": {"daily_login": 1000, "read_1_page": 1000,
                            "read_10_pages": 2000, "read_50_pages": 3000,
                            "read_100_pages": 5000},
    "daily_tasks_definitions": [
        {"id": "daily_login", "title": "تسجيل يومي", "kind": "login",
         "required_pages": 0, "reward_gems": 1000, "enabled": True,
         "sort_order": 0, "sequence_enabled": False, "sequence_days": 7,
         "sequence_rewards": [], "sequence_reset_on_miss": True,
         "sequence_repeat": True},
        {"id": "read_1_page", "title": "قراءة صفحة واحدة", "kind": "pages",
         "required_pages": 1, "reward_gems": 1000, "enabled": True,
         "sort_order": 1, "sequence_enabled": False, "sequence_days": 7,
         "sequence_rewards": [], "sequence_reset_on_miss": True,
         "sequence_repeat": True},
        {"id": "read_10_pages", "title": "قراءة 10 صفحات", "kind": "pages",
         "required_pages": 10, "reward_gems": 2000, "enabled": True,
         "sort_order": 2, "sequence_enabled": False, "sequence_days": 7,
         "sequence_rewards": [], "sequence_reset_on_miss": True,
         "sequence_repeat": True},
        {"id": "read_50_pages", "title": "قراءة 50 صفحة", "kind": "pages",
         "required_pages": 50, "reward_gems": 3000, "enabled": True,
         "sort_order": 3, "sequence_enabled": False, "sequence_days": 7,
         "sequence_rewards": [], "sequence_reset_on_miss": True,
         "sequence_repeat": True},
        {"id": "read_100_pages", "title": "قراءة 100 صفحة", "kind": "pages",
         "required_pages": 100, "reward_gems": 5000, "enabled": True,
         "sort_order": 4, "sequence_enabled": False, "sequence_days": 7,
         "sequence_rewards": [], "sequence_reset_on_miss": True,
         "sequence_repeat": True},
    ],
    "leaderboard_rewards_enabled": True,
    "leaderboard_reward_total_percent": 0.10,
    "leaderboard_reward_winner_count": 3,
    "leaderboard_reward_shares": [50, 30, 20],
    "leaderboard_config_freeze": True,
    "memorization_leaderboard_enabled": True,
    "memorization_leaderboard_rewards_enabled": True,
    "memorization_leaderboard_reward_total_percent": 0.10,
    "memorization_leaderboard_reward_winner_count": 3,
    "memorization_leaderboard_reward_shares": [50, 30, 20],
    "memorization_apple_same_ayah_cap": 0,
    "memorization_apple_hourly_cap": 0,
    "leaderboard_support_enabled": True,
    "leaderboard_support_min_account_days": 0,
    "donations_enabled": True,
    "program_donations_enabled": True,
    "person_donations_enabled": True,
    "donation_min_gems": 5000,
    "donation_max_duration_days": 30,
    "person_donation_max_duration_days": 30,
    "memorization_enabled": True,
    "memorization_review_enabled": True,
    "memorization_encourage_enabled": True,
    "memorization_encourage_min_gems": 5000,
    "memorization_encourage_max_days": 30,
    "encourage_child_max_days": 30,
    "memorization_tasks_enabled": True,
    "memorization_task_rewards": {"memorize_1_page": 1000,
                                   "memorize_10_pages": 2000,
                                   "memorize_50_pages": 3000,
                                   "memorize_100_pages": 5000},
    "follows_enabled": True,
    "follows_max_per_user": 200,
    "follow_session_idle_minutes": 10,
    "follow_session_min_ayahs": 1,
    "follow_notify_group_minutes": 60,
    "gem_distribution_enabled": True,
    "expenses_enabled": True,
    # توفير مساحة دفتر القيود (أحمد 1.0.74): القيود الأقدم من
    # عدد الشهور دي تتلخص شهريًا لكل مستخدم وتتمسح تفاصيلها،
    # والرصيد وحق كل واحد يفضل زي ما هو من الملخص.
    "ledger_compaction_enabled": True,
    "ledger_detail_months": 3,
    "wirdi_enabled": True,
    "wirdi_notifications_enabled": True,
    "wirdi_renew_after_isha": True,
    "wirdi_items": [
        {"id": "isha", "title": "صلاة العشاء", "enabled": True, "sort_order": 0},
        {"id": "sunnah_isha", "title": "ركعتين بعد العشاء", "enabled": True, "sort_order": 1},
        {"id": "qiyam", "title": "قيام الليل", "enabled": True, "sort_order": 2},
        {"id": "shaf_witr", "title": "الشفع والوتر", "enabled": True, "sort_order": 3},
        {"id": "sunnah_fajr", "title": "ركعتين قبل الفجر", "enabled": True, "sort_order": 4},
        {"id": "fajr", "title": "صلاة الفجر", "enabled": True, "sort_order": 5},
        {"id": "adhkar_sabah", "title": "أذكار الصباح", "enabled": True, "sort_order": 6},
        {"id": "duha", "title": "صلاة الضحى", "enabled": True, "sort_order": 7},
        {"id": "sunnah_dhuhr_before", "title": "أربع ركعات قبل الظهر", "enabled": True, "sort_order": 8},
        {"id": "dhuhr", "title": "صلاة الظهر", "enabled": True, "sort_order": 9},
        {"id": "sunnah_dhuhr_after", "title": "سنة بعد الظهر", "enabled": True, "sort_order": 10},
        {"id": "asr", "title": "صلاة العصر", "enabled": True, "sort_order": 11},
        {"id": "adhkar_masaa", "title": "أذكار المساء", "enabled": True, "sort_order": 12},
        {"id": "maghrib", "title": "صلاة المغرب", "enabled": True, "sort_order": 13},
        {"id": "sunnah_maghrib", "title": "ركعتين بعد المغرب", "enabled": True, "sort_order": 14},
    ],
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

# حدود صفحات المصحف المديني (604) مضمّنة احتياطيًا: لو ملف
# tajweed.json.gz ما وصلش الاستضافة أو اتلف، نسب صفحات المهام
# ما تبقاش صفرًا عند كل الناس والاستلام يترفض «ما خلصتهاش»
# رغم إن التطبيق عارض تقدمه المحلي صح. البيانات دي حدود صفحات
# بس، لا تجويد ولا نص قرآن.
_FALLBACK_PAGE_REFS = (
    "1:1,2:1,2:6,2:17,2:25,2:30,2:38,2:49,2:58,2:62,2:70,2:77,2:84,2:89,2:94,"
    "2:102,2:106,2:113,2:120,2:127,2:135,2:142,2:146,2:154,2:164,2:170,2:177,"
    "2:182,2:187,2:191,2:197,2:203,2:211,2:216,2:220,2:225,2:231,2:234,2:238,"
    "2:246,2:249,2:253,2:257,2:260,2:265,2:270,2:275,2:282,2:283,3:1,3:10,3:1"
    "6,3:23,3:30,3:38,3:46,3:53,3:62,3:71,3:78,3:84,3:92,3:101,3:109,3:116,3:"
    "122,3:133,3:141,3:149,3:154,3:158,3:166,3:174,3:181,3:187,3:195,4:1,4:7,"
    "4:12,4:15,4:20,4:24,4:27,4:34,4:38,4:45,4:52,4:60,4:66,4:75,4:80,4:87,4:"
    "92,4:95,4:102,4:106,4:114,4:122,4:128,4:135,4:141,4:148,4:155,4:163,4:17"
    "1,4:176,5:3,5:6,5:10,5:14,5:18,5:24,5:32,5:37,5:42,5:46,5:51,5:58,5:65,5"
    ":71,5:77,5:83,5:90,5:96,5:104,5:109,5:114,6:1,6:9,6:19,6:28,6:36,6:45,6:"
    "53,6:60,6:69,6:74,6:82,6:91,6:95,6:102,6:111,6:119,6:125,6:132,6:138,6:1"
    "43,6:147,6:152,6:158,7:1,7:12,7:23,7:31,7:38,7:44,7:52,7:58,7:68,7:74,7:"
    "82,7:88,7:96,7:105,7:121,7:131,7:138,7:144,7:150,7:156,7:160,7:164,7:171"
    ",7:179,7:188,7:196,8:1,8:9,8:17,8:26,8:34,8:41,8:46,8:53,8:62,8:70,9:1,9"
    ":7,9:14,9:21,9:27,9:32,9:37,9:41,9:48,9:55,9:62,9:69,9:73,9:80,9:87,9:94"
    ",9:100,9:107,9:112,9:118,9:123,10:1,10:7,10:15,10:21,10:26,10:34,10:43,1"
    "0:54,10:62,10:71,10:79,10:89,10:98,10:107,11:6,11:13,11:20,11:29,11:38,1"
    "1:46,11:54,11:63,11:72,11:82,11:89,11:98,11:109,11:118,12:5,12:15,12:23,"
    "12:31,12:38,12:44,12:53,12:64,12:70,12:79,12:87,12:96,12:104,13:1,13:6,1"
    "3:14,13:19,13:29,13:35,13:43,14:6,14:11,14:19,14:25,14:34,14:43,15:1,15:"
    "16,15:32,15:52,15:71,15:91,16:7,16:15,16:27,16:35,16:43,16:55,16:65,16:7"
    "3,16:80,16:88,16:94,16:103,16:111,16:119,17:1,17:8,17:18,17:28,17:39,17:"
    "50,17:59,17:67,17:76,17:87,17:97,17:105,18:5,18:16,18:21,18:28,18:35,18:"
    "46,18:54,18:62,18:75,18:84,18:98,19:1,19:12,19:26,19:39,19:52,19:65,19:7"
    "7,19:96,20:13,20:38,20:52,20:65,20:77,20:88,20:99,20:114,20:126,21:1,21:"
    "11,21:25,21:36,21:45,21:58,21:73,21:82,21:91,21:102,22:1,22:6,22:16,22:2"
    "4,22:31,22:39,22:47,22:56,22:65,22:73,23:1,23:18,23:28,23:43,23:60,23:75"
    ",23:90,23:105,24:1,24:11,24:21,24:28,24:32,24:37,24:44,24:54,24:59,24:62"
    ",25:3,25:12,25:21,25:33,25:44,25:56,25:68,26:1,26:20,26:40,26:61,26:84,2"
    "6:112,26:137,26:160,26:184,26:207,27:1,27:14,27:23,27:36,27:45,27:56,27:"
    "64,27:77,27:89,28:6,28:14,28:22,28:29,28:36,28:44,28:51,28:60,28:71,28:7"
    "8,28:85,29:7,29:15,29:24,29:31,29:39,29:46,29:53,29:64,30:6,30:16,30:25,"
    "30:33,30:42,30:51,31:1,31:12,31:20,31:29,32:1,32:12,32:21,33:1,33:7,33:1"
    "6,33:23,33:31,33:36,33:44,33:51,33:55,33:63,34:1,34:8,34:15,34:23,34:32,"
    "34:40,34:49,35:4,35:12,35:19,35:31,35:39,35:45,36:13,36:28,36:41,36:55,3"
    "6:71,37:1,37:25,37:52,37:77,37:103,37:127,37:154,38:1,38:17,38:27,38:43,"
    "38:62,38:84,39:6,39:11,39:22,39:32,39:41,39:48,39:57,39:68,39:75,40:8,40"
    ":17,40:26,40:34,40:41,40:50,40:59,40:67,40:78,41:1,41:12,41:21,41:30,41:"
    "39,41:47,42:1,42:11,42:16,42:23,42:32,42:45,42:52,43:11,43:23,43:34,43:4"
    "8,43:61,43:74,44:1,44:19,44:40,45:1,45:14,45:23,45:33,46:6,46:15,46:21,4"
    "6:29,47:1,47:12,47:20,47:30,48:1,48:10,48:16,48:24,48:29,49:5,49:12,50:1"
    ",50:16,50:36,51:7,51:31,51:52,52:15,52:32,53:1,53:27,53:45,54:7,54:28,54"
    ":50,55:17,55:41,55:68,56:17,56:51,56:77,57:4,57:12,57:19,57:25,58:1,58:7"
    ",58:12,58:22,59:4,59:10,59:17,60:1,60:6,60:12,61:6,62:1,62:9,63:5,64:1,6"
    "4:10,65:1,65:6,66:1,66:8,67:1,67:13,67:27,68:16,68:43,69:9,69:35,70:11,7"
    "0:40,71:11,72:1,72:14,73:1,73:20,74:18,74:48,75:20,76:6,76:26,77:20,78:1"
    ",78:31,79:16,80:1,81:1,82:1,83:7,83:35,85:1,86:1,87:16,89:1,89:24,91:1,9"
    "2:15,95:1,97:1,98:8,100:10,103:1,106:1,109:1,112:1"
)


def _fallback_page_refs() -> list:
    refs = []
    for part in _FALLBACK_PAGE_REFS.split(","):
        surah, ayah = part.split(":")
        refs.append((int(surah), int(ayah)))
    return refs


if len(PAGE_REFS) != 604 or PAGE_REFS[0] != (1, 1):
    PAGE_REFS = _fallback_page_refs()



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


def _ayah_word_count(surah: int, ayah: int) -> int:
    try:
        return max(1, len(SURAHS[surah]["ayahs"][ayah - 1]["t"].split()))
    except Exception:
        return 1


# كلمات كل صفحة مدينية (604) لحساب نسبة الآية من صفحتها في
# تقدم المهام والتبرعات: صفحة كاملة = 1.0 مهما كان عدد آياتها.
PAGE_WORD_TOTALS = []
AYAH_PAGE_FRACTION = {}
if PAGE_REFS:
    _refs = list(PAGE_REFS) + [(114, AYAH_COUNTS[114] + 1)]
    for _pi in range(len(PAGE_REFS)):
        _cur = {"surah": _refs[_pi][0], "ayah": _refs[_pi][1], "khatma": 1}
        _end = _refs[_pi + 1]
        _total = 0
        _members = []
        while (_cur["surah"], _cur["ayah"]) != _end:
            _w = _ayah_word_count(_cur["surah"], _cur["ayah"])
            _total += _w
            _members.append((_cur["surah"], _cur["ayah"], _w))
            if (_cur["surah"], _cur["ayah"]) == (114, AYAH_COUNTS[114]):
                break
            _cur = next_position(_cur)
        PAGE_WORD_TOTALS.append(max(1, _total))
        for _su, _ay, _w in _members:
            AYAH_PAGE_FRACTION[(_su, _ay)] = _w / max(1, _total)


def ayah_page_fraction(surah: int, ayah: int) -> float:
    return float(AYAH_PAGE_FRACTION.get((surah, ayah), 0.0))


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
_account_mutation_lock = asyncio.Lock()
_login_queue = asyncio.Semaphore(24)  # طابور دخول: الزحمة تستنى ما تترفضش  # تسجيل/حذف حساب بلا سباق على ربط الجهاز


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
        original = "0000000000000000000000000000000000000000000000000000000000000000"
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
        # قبول مزدوج فترة الانتقال: 1.0.72 و1.0.73 بس يدخلوا،
        # وأي أقدم أو مختلف يقف إجباري. رفع الحد الأدنى بعدين
        # قرار صريح لما نسبة التحديث تعلى.
        if v not in SUPPORTED_VERSIONS:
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
        _payload = json.loads(base64.urlsafe_b64decode(
            _tok.split(".")[1] + "=" * (-len(_tok.split(".")[1]) % 4)))
        tok_dev = _payload.get("dev") or ""
        tok_epoch = _payload.get("epoch") or ""
    except Exception:
        tok_dev = ""
        tok_epoch = ""
    # بلا كاش مفتاح جهاز (1.0.74): الكاش كان بيرجع حالة قديمة
    # لحد 5 دقايق بعد دخول/تسجيل مفتاح فيطرد المستخدم حلقة
    # خروج متكررة، وقاعدة البيانات بتتقرأ في كل طلب أصلًا.
    user = await db.users.find_one(
        {"_id": username},
        {"device_public_key": 1, "bound_device": 1,
         "account_epoch": 1})
    pub = (user or {}).get("device_public_key")
    bound = (user or {}).get("bound_device") or ""
    account_epoch = (user or {}).get("account_epoch") or ""
    if not bound or tok_dev != bound:
        return JSONResponse(status_code=401, content={
            "detail": "الحساب اتفتح على جهاز تاني، سجّل دخولك من جديد",
            "device_mismatch": True, "session_reset_required": True})
    # إصلاح اللي حدّثوا من 1.0.72 (1.0.74): جلسة/مفتاح جهاز قديم
    # كان بياخد 403 في كل طلب، والتطبيق ما بيعملش تسجيل خروج على
    # 403 ولا بيعيد تسجيل مفتاح الجهاز إلا بعد دخول جوجل، ففضل
    # معلّق على كاش قديم وما بيحسبش أي قراءة لحد ما يمسح التطبيق
    # وينزّله من جديد. أي حالة جلسة قديمة هنا ترجع 401 صريحة قبل
    # فحص التوقيع: التطبيق الحالي بيفهم 401 في الاستطلاع وبيعمل
    # تسجيل خروج، والمستخدم يدخل بجوجل مرة واحدة فيتربط جهازه
    # الحالي ويتسجل مفتاحه الجديد وتتزامن إتماماته المعلقة،
    # من غير حذف ولا إعادة تثبيت ولا ضياع جواهر/موضع.
    if account_epoch and tok_epoch != account_epoch:
        return JSONResponse(status_code=401, content={
            "detail": "سجّل دخولك من جديد يا بطل",
            "session_reset_required": True})
    if not pub:
        # قابل للإصلاح بلا خروج: التطبيق يعيد تسجيل مفتاح جهازه
        # بالتوكن نفسه ويعيد الطلب، فما يطردش المستخدم حلقة.
        return JSONResponse(status_code=409, content={
            "detail": "بنجهز جهازك، حاول تاني",
            "device_key_required": True,
            "session_reset_required": True, "retryable": True})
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
    # سبب الرفض بيحدد الرد: توقيع ناقص/غير مطابق لمفتاح الخادم
    # = جلسة جهاز قديمة بعد تحديث، علاجها دخول جوجل مرة واحدة
    # (401). إعادة تشغيل نفس الطلب أو ساعة جهاز بره النافذة مش
    # جلسة قديمة، فتفضل 403 وما تطردش المستخدم على الفاضي.
    failure = "signature"
    try:
        if not nonce or not signature:
            failure = "signature"
        elif abs(time.time() - int(ts)) > 300:
            failure = "clock"
        else:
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
                    failure = "replay"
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
                            failure = "replay"
                        except Exception:
                            pass
            except InvalidSignature:
                ok = False
                failure = "signature"
    except Exception:
        # ts مش رقم = ساعة/هيدر تالف، مش دليل جلسة قديمة لوحده
        if failure != "replay":
            failure = "clock" if nonce and signature else "signature"
        ok = False
    if not ok:
        if failure == "signature":
            # توقيع بمفتاح قديم مع توكن سليم وجهاز مطابق قابل
            # للإصلاح بإعادة تسجيل المفتاح، مش طرد لشاشة الدخول.
            return JSONResponse(status_code=409, content={
                "detail": "بنجهز جهازك، حاول تاني",
                "session_reset_required": True, "retryable": True})
        return JSONResponse(status_code=403, content={
            "detail": "طلبك ما اتأكدش، حاول تاني",
            "error_code": failure})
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
    ban_reason: str = Field(default="", max_length=2000)
    reason: str = Field(default="", max_length=2000)


class DeleteUserIn(BaseModel):
    confirm_email: str = Field(min_length=3, max_length=254)
    expected_user_id: int = Field(ge=1)


class GemsIn(BaseModel):
    delta: int
    reason: str = ""
    idempotency_key: str = Field(default="", max_length=128)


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
    kind: str = Field(default="", max_length=64)
    ttl_hours: float | None = None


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


def _clean_id(raw, fallback):
    v = re.sub(r"[^a-z0-9_-]", "_", str(raw or "").strip().lower())[:64]
    return v or fallback


def sanitize_daily_task_definitions(raw) -> list:
    """تعريفات مهام ديناميكية نظيفة (حد أقصى 200)؛ أي تعريف تالف
    يترمي وحده، والمعرّفات فريدة، وقيم التسلسل مقصوصة لطوله."""
    if not isinstance(raw, list):
        return [dict(x) for x in DEFAULT_SETTINGS["daily_tasks_definitions"]]
    out, seen = [], set()
    for i, item in enumerate(raw[:200]):
        if not isinstance(item, dict):
            continue
        tid = _clean_id(item.get("id") or item.get("task_id"), f"task_{i+1}")
        if tid in seen:
            tid = f"{tid}_{i+1}"[:64]
        seen.add(tid)
        kind = str(item.get("kind") or item.get("type") or "").lower()
        try:
            pages = int(item.get("required_pages", item.get("pages", 0)) or 0)
        except Exception:
            pages = 0
        if kind not in ("login", "pages"):
            kind = "login" if pages == 0 else "pages"
        pages = 0 if kind == "login" else max(1, min(100000, pages))
        try:
            reward = max(0, min(1_000_000_000_000,
                                 int(item.get("reward_gems", 0) or 0)))
        except Exception:
            reward = 0
        try:
            seq_days = max(1, min(3650, int(item.get("sequence_days", 7) or 7)))
        except Exception:
            seq_days = 7
        seq_raw = item.get("sequence_rewards")
        seq = []
        if isinstance(seq_raw, list):
            for v in seq_raw[:seq_days]:
                try:
                    seq.append(max(0, min(1_000_000_000_000, int(v))))
                except Exception:
                    seq.append(reward)
        out.append({
            "id": tid,
            "title": str(item.get("title") or item.get("name") or "مهمة جديدة").strip()[:120] or "مهمة جديدة",
            "kind": kind, "required_pages": pages, "reward_gems": reward,
            "enabled": bool(item.get("enabled", True)), "sort_order": i,
            "sequence_enabled": bool(item.get("sequence_enabled", False)),
            "sequence_days": seq_days, "sequence_rewards": seq,
            "sequence_reset_on_miss": bool(item.get("sequence_reset_on_miss", True)),
            "sequence_repeat": bool(item.get("sequence_repeat", True)),
        })
    return out


def sanitize_wirdi_items(raw) -> list:
    if not isinstance(raw, list):
        return [dict(x) for x in DEFAULT_SETTINGS["wirdi_items"]]
    out, seen = [], set()
    for i, item in enumerate(raw[:100]):
        if not isinstance(item, dict):
            continue
        title = str(item.get("title") or item.get("name") or "").strip()[:120]
        if not title:
            continue
        wid = _clean_id(item.get("id"), f"wirdi_{i+1}")
        if wid in seen:
            wid = f"{wid}_{i+1}"[:64]
        seen.add(wid)
        out.append({"id": wid, "title": title,
                    "enabled": bool(item.get("enabled", True)),
                    "sort_order": i})
    return out or [dict(x) for x in DEFAULT_SETTINGS["wirdi_items"]]


def _valid_shares(shares, count) -> bool:
    if not isinstance(shares, list) or len(shares) != count:
        return False
    total = Decimal(0)
    for v in shares:
        if isinstance(v, bool) or not isinstance(v, (int, float)):
            return False
        try:
            d = Decimal(str(v))
        except InvalidOperation:
            return False
        if d < 0 or d > 100:
            return False
        total += d
    return abs(total - Decimal(100)) <= Decimal("0.001")


_SETTINGS_ALIASES = {
    "boot_phrase_notification_enabled": "boot_phrase_notifications_enabled",
    "boot_phrase_notifications_interval_hours":
        "boot_phrase_notification_interval_hours",
    "donation_enabled": "donations_enabled",
    "donations_min_gems": "donation_min_gems",
    "donations_max_duration_days": "donation_max_duration_days",
    "leaderboard_reward_enabled": "leaderboard_rewards_enabled",
    "hifz_enabled": "memorization_enabled",
    "child_encouragement_enabled": "memorization_encourage_enabled",
    "memorization_child_encouragement_enabled":
        "memorization_encourage_enabled",
    "encourage_child_enabled": "memorization_encourage_enabled",
    "child_encouragement_min_gems": "memorization_encourage_min_gems",
    "encourage_child_min_gems": "memorization_encourage_min_gems",
    "child_encouragement_max_days": "encourage_child_max_days",
    "daily_task_reset_hour_cairo": "daily_tasks_reset_hour_cairo",
    "daily_leaderboard_reset_hour_cairo":
        "leaderboard_daily_reset_hour_cairo",
}


def sanitize_tasks_reset_epoch(raw) -> dict:
    """حالة تصفير مهام النهاردة المحفوظة في settings (مش في
    DEFAULT_SETTINGS عشان ما تظهرش في config العام ولا تتزوّر
    من حفظ إعدادات الأدمن). seq بيزيد ذريًا مع كل تصفير، و
    reset_at لحظة التصفير، وقاعدتا الفترة اللي التصفير ساري
    عليهم بس؛ بكرة القاعدة بتتغير فالتصفير يقف لوحده."""
    out = {"seq": 0, "reset_at": None,
           "daily_base_period_key": None,
           "memorization_base_period_key": None,
           "idempotency_key": "", "reset_by": ""}
    if not isinstance(raw, dict):
        return out
    try:
        out["seq"] = max(0, min(1_000_000_000, int(raw.get("seq") or 0)))
    except Exception:
        out["seq"] = 0
    reset_at = raw.get("reset_at")
    if isinstance(reset_at, datetime):
        out["reset_at"] = _aware(reset_at).isoformat()
    elif isinstance(reset_at, str) and reset_at:
        try:
            out["reset_at"] = _aware(datetime.fromisoformat(
                reset_at.replace("Z", "+00:00"))).isoformat()
        except Exception:
            out["reset_at"] = None
    for k in ("daily_base_period_key", "memorization_base_period_key"):
        v = str(raw.get(k) or "")[:10]
        try:
            datetime.fromisoformat(v)
            out[k] = v
        except Exception:
            out[k] = None
    out["idempotency_key"] = str(raw.get("idempotency_key") or "")[:128]
    out["reset_by"] = str(raw.get("reset_by") or "")[:200]
    if not out["seq"] or not out["reset_at"]:
        out["seq"] = out["seq"] if out["reset_at"] else 0
        if not out["reset_at"]:
            out["daily_base_period_key"] = None
            out["memorization_base_period_key"] = None
    return out


def normalize_settings(merged: dict) -> dict:
    """توحيد أسماء بديلة ومزامنة مفاتيح مشتركة وقص قيم فاسدة
    محفوظة قديمة لافتراضيات آمنة، من غير ما يمسح مفاتيح جديدة."""
    # أسماء بديلة من التطبيق التجريبي -> الاسم الرسمي
    aliases = dict(_SETTINGS_ALIASES)
    for alias, official in aliases.items():
        if alias in merged and official not in merged:
            merged[official] = merged[alias]
    # حد أقصى مشترك 30 يومًا: قيمة واحدة متزامنة في الأربع مفاتيح
    try:
        max_days = int(merged.get("donation_max_duration_days", 30) or 30)
    except Exception:
        max_days = 30
    max_days = max(1, min(30, max_days))
    for k in ("donation_max_duration_days", "person_donation_max_duration_days",
              "memorization_encourage_max_days", "encourage_child_max_days"):
        merged[k] = max_days
    # الحفظ والمراجعة مفتاحان لنفس الخانة يتحدثا معًا
    mem = bool(merged.get("memorization_enabled", True))
    merged["memorization_enabled"] = mem
    merged["memorization_review_enabled"] = mem
    try:
        interval = float(merged.get("boot_phrase_notification_interval_hours", 6))
    except Exception:
        interval = 6.0
    merged["boot_phrase_notification_interval_hours"] = (
        interval if 1 <= interval <= 720 else 6)
    merged["boot_phrase_notifications_enabled"] = bool(
        merged.get("boot_phrase_notifications_enabled", True))
    for k in ("daily_tasks_reset_hour_cairo", "leaderboard_daily_reset_hour_cairo"):
        try:
            merged[k] = max(0, min(23, int(merged.get(k, 0) or 0)))
        except Exception:
            merged[k] = 0
        pending = merged.get(f"{k}_pending")
        if isinstance(pending, dict):
            try:
                ph = max(0, min(23, int(pending.get("hour"))))
                eff = str(pending.get("effective_from") or "")[:10]
                datetime.fromisoformat(eff)
                merged[f"{k}_pending"] = {"hour": ph,
                                          "effective_from": eff}
            except Exception:
                merged[f"{k}_pending"] = None
        else:
            merged[f"{k}_pending"] = None
    merged["daily_tasks_definitions"] = sanitize_daily_task_definitions(
        merged.get("daily_tasks_definitions"))
    rewards = merged.get("daily_task_rewards")
    rewards = dict(rewards) if isinstance(rewards, dict) else {}
    for d in merged["daily_tasks_definitions"]:
        v = rewards.get(d["id"], d["reward_gems"])
        try:
            v = max(0, min(1_000_000_000_000, int(v)))
        except Exception:
            v = d["reward_gems"]
        d["reward_gems"] = v
        rewards[d["id"]] = v
    merged["daily_task_rewards"] = rewards
    for prefix in ("leaderboard", "memorization_leaderboard"):
        ck = f"{prefix}_reward_winner_count"
        sk = f"{prefix}_reward_shares"
        pk = f"{prefix}_reward_total_percent"
        try:
            count = int(merged.get(ck, 3) or 3)
        except Exception:
            count = 3
        count = max(1, min(100000, count))
        merged[ck] = count
        if not _valid_shares(merged.get(sk), count):
            merged[sk] = [50, 30, 20] if count == 3 else (
                [100] if count == 1 else
                [round(100.0 / count, 6)] * (count - 1) +
                [round(100 - round(100.0 / count, 6) * (count - 1), 6)])
        try:
            pct = float(merged.get(pk, 0.10))
        except Exception:
            pct = 0.10
        merged[pk] = pct if 0 <= pct <= 100 else 0.10
    try:
        merged["donation_min_gems"] = max(
            1, min(1_000_000_000, int(merged.get("donation_min_gems", 5000) or 5000)))
    except Exception:
        merged["donation_min_gems"] = 5000
    try:
        merged["memorization_encourage_min_gems"] = max(
            1, min(1_000_000_000,
                   int(merged.get("memorization_encourage_min_gems", 5000) or 5000)))
    except Exception:
        merged["memorization_encourage_min_gems"] = 5000
    merged["wirdi_items"] = sanitize_wirdi_items(merged.get("wirdi_items"))
    merged["daily_tasks_reset_epoch"] = sanitize_tasks_reset_epoch(
        merged.get("daily_tasks_reset_epoch"))
    return merged


async def get_settings(fresh: bool = False) -> dict:
    """إعدادات مكاشة 30 ثانية؛ تعديل الأدمن يبطل الكاش فورًا.
    fresh=True لعمليات الفلوس/المهام: تصفير الأدمن لازم يتشاف
    فورًا حتى لو الكاش لسه سخن من قبل التصفير."""
    global _settings_cache, _settings_cache_at
    if not fresh and _settings_cache is not None and time.time() - _settings_cache_at < _SETTINGS_TTL_S:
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
    merged = normalize_settings(merged)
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
    if report["recent"]:
        # أحدث 10 آيات بس: المجاميع تتعاد حسابها منها، وأي مجموع
        # عمر كامل قديم (مية ألف/مليون) ما يظهرش تاني (1.0.73)
        rec = report["recent"]
        report["ayahs"] = len(rec)
        report["words"] = sum(_bounded_int(r.get("word_count"), 0, 0, 300)
                              for r in rec)
        report["notes"] = sum(_bounded_int(r.get("notes_count"), 0, 0, 500)
                              for r in rec)
        scored = [(r.get("score"), _bounded_int(r.get("word_count"), 0, 0, 300))
                  for r in rec if _bounded_score(r.get("score")) is not None]
        tot_w = sum(w for _, w in scored)
        report["scored_words"] = tot_w
        report["score"] = (int(round(sum(sc * w for sc, w in scored) / tot_w))
                           if tot_w > 0 else None)
        for key, label in TAJWEED_CATEGORY_LABELS.items():
            notes = opps = 0
            wsum = wtot = 0
            for r in rec:
                item = ((r.get("categories") or {}).get(key) or {})
                n = _bounded_int(item.get("notes"), 0, 0, 500)
                o = _bounded_int(item.get("opportunities"), 0, 0, 5000)
                notes += n; opps += o
                sc = _bounded_score(item.get("score"))
                if sc is not None and o > 0:
                    wsum += sc * o; wtot += o
            report["categories"][key] = {
                "label": label, "notes": notes, "opportunities": opps,
                "score": int(round(wsum / wtot)) if wtot > 0 else None}
    report["score"] = _bounded_score(report.get("score"))
    report["ayahs"] = _bounded_int(report.get("ayahs"), 0, 0, 10000000)
    report["words"] = _bounded_int(report.get("words"), 0, 0, 100000000)
    report["scored_words"] = _bounded_int(report.get("scored_words"), 0, 0, 100000000)
    report["notes"] = _bounded_int(report.get("notes"), 0, 0, 10000000)
    return report


def merge_tajweed_report(old_raw, ayah_report: dict) -> dict:
    """دمج آية جديدة وحفظ أحدث 10 بس؛ المجاميع من العشرة دول."""
    old_recent = []
    if isinstance(old_raw, dict) and isinstance(old_raw.get("recent"), list):
        old_recent = [r for r in old_raw["recent"] if isinstance(r, dict)]
    recent = ([ayah_report] + old_recent)[:10]
    merged = {**empty_tajweed_report(), "recent": recent,
              "updated_at_ms": int(now().timestamp() * 1000)}
    view = tajweed_report_view({"tajweed_report": merged})
    view["updated_at_ms"] = merged["updated_at_ms"]
    return view

def reading_xp_of(user: dict) -> int:
    """خبرة القراءة فقط: total_gems تاريخيًا لا يزيد إلا بالقراءة،
    وreading_xp_gems مرايته الصريحة من 1.0.73. أي جواهر تانية
    (أدمن/مكافأة/تبرع/مهمة/توزيع/شحن) رصيد بس ولا تلمس الخبرة."""
    xp = user.get("reading_xp_gems")
    if xp is None:
        xp = user.get("total_gems", 0)
    try:
        return max(0, int(xp or 0))
    except Exception:
        return 0


def public_user(user: dict, settings: dict) -> dict:
    level, progress = level_of(reading_xp_of(user), settings, user.get("level_bonus", 0))
    return {
        "username": user["username"],
        "user_id": int(user.get("user_id") or 0),
        "email": user.get("email") or user["username"],
        "display_name": display_name_of(user),
        "name": display_name_of(user),
        "gems": user.get("gems", 0),
        # أسماء صريحة بلا لبس: الرصيد الحالي القابل للسحب غير
        # كل اللي جمعه من القراءة طول عمره. الخلط بينهم هو اللي
        # خلّى 84 ألف رصيد تبان 71 ألف «كل اللي جمعه» في الأدمن.
        "balance_gems": user.get("gems", 0),
        "total_gems": user.get("total_gems", 0),
        "collected_reading_gems": user.get("total_gems", 0),
        "level": level,
        "level_progress_gems": progress,
        "level_bonus": int(user.get("level_bonus", 0) or 0),
        "level_gems": int(settings.get("level_gems", 10000)),
        "egp": egp_of(user.get("gems", 0), settings),
        "position": user.get("position", {"surah": 1, "ayah": 1, "khatma": 1}),
        "settings": {"mushaf_dark": False, **user.get("settings", {"theme": "light", "shape": "classic", "reciter": "alafasy"})},
        "banned": bool(user.get("banned")),
        "ban_reason": str(user.get("ban_reason") or "")[:500],
        "reading_xp_gems": reading_xp_of(user),
        "multi_account_enabled": bool(user.get("multi_account_enabled")),
        "multi_account_limit": user.get("multi_account_limit", 1),
        "device_accounts_count": int(user.get("device_accounts_count") or 0),
        # حسابات عائلية بنفس الجيميل ونفس التليفون (1.0.74): المنحة
        # على الرئيسي بس؛ القيم على الإضافي مراية عرض من الرئيسي
        # عشان واجهة التبديل تظهر، والخادم ما يصدّقهاش أبدًا في
        # الإذن (بيقرأ الرئيسي نفسه في كل إنشاء/تبديل/طلب إضافي).
        "family_profile_enabled": bool(user.get("family_profile_enabled")),
        "family_profile_limit": int(user.get("family_profile_limit") or 1),
        "is_family_profile": bool(user.get("is_family_profile")),
        "family_is_main": not bool(user.get("is_family_profile")),
        "family_slot": int(user.get("family_slot") or 1),
        "family_owner_email": (user.get("family_owner")
                               or user.get("email") or user["username"]),
        # الإضافي ما يبقاش أدمن ولا مشرف أبدًا حتى لو اتكتبت
        # العلامة في مستنده بأي طريق
        "is_admin": bool(user.get("is_admin"))
        and not bool(user.get("is_family_profile")),
        "is_moderator": bool(user.get("is_moderator"))
        and not bool(user.get("is_family_profile")),
        "permissions": ([] if user.get("is_family_profile")
                        else list(user.get("permissions") or [])),
        "avatar_url": avatar_url(user["username"], user.get("avatar_updated_at"), user.get("google_picture", "")),
        "created_at": user.get("created_at").isoformat() if user.get("created_at") else None,
    }


# ---------------- حسابات عائلية بنفس الجيميل (1.0.74) ----------------
# الرئيسي _id=email زي ما هو، والإضافي مستند مستقل تمامًا في users
# (_id="<email>~family<slot>"، خانة 2..الحد) بجواهره وموضعه واسمه
# وصورته وID تسلسلي خاص بيه، فيدخل الترتيب والمهام والسحب كأي
# حساب. المنحة (family_profile_enabled/limit) على الرئيسي بس
# وبقرار الأدمن الحقيقي لشخص محدد، والحد إجمالي شامل الرئيسي
# من 2 لرقم يكتبه الأدمن براحته (سقف تقني 100,000). الخانة الثابتة في _id هي قفل الحد على مستوى قاعدة
# البيانات: طلبات إنشاء متوازية تتصادم على نفس الخانة فما فيش
# تجاوز حتى لو أكتر من نسخة خادم شغالة، فوق قفل تسلسل الكتابات.

FAMILY_PROFILE_MIN_LIMIT = 2
FAMILY_PROFILE_MAX_LIMIT = 100000  # سقف تقني بس؛ الرقم نفسه يكتبه الأدمن براحته


def _is_family_profile(user: dict) -> bool:
    return bool((user or {}).get("is_family_profile"))


def _family_owner_id(user: dict) -> str:
    if _is_family_profile(user):
        return str(user.get("family_owner") or "")
    return str(user.get("_id") or "")


def _family_slot_of(user: dict) -> int:
    try:
        slot = int(user.get("family_slot") or 1)
    except Exception:
        slot = 1
    return slot if _is_family_profile(user) else 1


def _family_limit_of(owner: dict) -> int:
    try:
        limit = int((owner or {}).get("family_profile_limit") or 1)
    except Exception:
        limit = 1
    return max(1, min(FAMILY_PROFILE_MAX_LIMIT, limit))


def _family_grant_active(owner: dict) -> bool:
    return bool(owner and not _is_family_profile(owner)
                and owner.get("family_profile_enabled")
                and FAMILY_PROFILE_MIN_LIMIT <= _family_limit_of(owner)
                <= FAMILY_PROFILE_MAX_LIMIT
                and not owner.get("deleting"))


async def _family_owner_doc(user: dict) -> dict | None:
    owner_id = _family_owner_id(user)
    if not owner_id:
        return None
    if owner_id == user.get("_id"):
        return user
    return await db.users.find_one({"_id": owner_id},
                                   {"avatar_jpeg": 0})


async def _family_member_docs(owner_id: str) -> list:
    """الرئيسي أولًا ثم الإضافيين بترتيب الخانة."""
    main = await db.users.find_one({"_id": owner_id},
                                   {"avatar_jpeg": 0})
    extras = await db.users.find(
        {"family_owner": owner_id, "is_family_profile": True},
        {"avatar_jpeg": 0}).sort("family_slot", 1).to_list(FAMILY_PROFILE_MAX_LIMIT)
    return ([main] if main else []) + extras


def _family_account_view(member: dict, settings: dict,
                         current_id: str = "") -> dict:
    level, progress = level_of(reading_xp_of(member), settings,
                               member.get("level_bonus", 0))
    return {
        "user_id": int(member.get("user_id") or 0),
        "username": member["_id"],
        "email": member.get("email") or _family_owner_id(member),
        "display_name": display_name_of(member),
        "name": display_name_of(member),
        "avatar_url": avatar_url(member["_id"],
                                 member.get("avatar_updated_at"),
                                 member.get("google_picture", "")),
        "gems": int(member.get("gems", 0) or 0),
        "balance_gems": int(member.get("gems", 0) or 0),
        "level": level,
        "level_progress_gems": progress,
        "position": member.get("position",
                               {"surah": 1, "ayah": 1, "khatma": 1}),
        "is_main": not _is_family_profile(member),
        "is_family_profile": _is_family_profile(member),
        "family_slot": _family_slot_of(member),
        "is_current": member["_id"] == current_id,
        "banned": bool(member.get("banned")),
        "created_at": (member.get("created_at").isoformat()
                       if member.get("created_at") else None),
    }


async def _family_state_view(caller: dict, settings: dict) -> dict:
    owner_id = _family_owner_id(caller)
    members = await _family_member_docs(owner_id)
    owner = members[0] if members and not _is_family_profile(members[0]) \
        else await _family_owner_doc(caller)
    enabled = _family_grant_active(owner or {})
    limit = _family_limit_of(owner or {})
    return {
        "family_profile_enabled": enabled,
        "family_profile_limit": limit,
        "is_family_profile": _is_family_profile(caller),
        "family_is_main": not _is_family_profile(caller),
        "family_owner_email": owner_id,
        "current_user_id": int(caller.get("user_id") or 0),
        "current_username": caller["_id"],
        # الإنشاء من الرئيسي بس وبمنحة سارية وتحت الحد
        "can_create": bool(enabled and not _is_family_profile(caller)
                           and not caller.get("banned")
                           and len(members) < limit),
        "accounts": [_family_account_view(m, settings, caller["_id"])
                     for m in members],
    }


async def _sync_family_device_binding(owner_id: str, device_id: str,
                                      public_key_marker) -> None:
    """الإضافيين على نفس تليفون الرئيسي دائمًا: ربط الجهاز ومفتاح
    توقيعه يمشوا مع الرئيسي، وإلا حارس التوقيع يطرد الإضافي
    بحلقة خروج. public_key_marker: نص مفتاح جديد، أو None لمسح
    القديم، أو "" لترك المفتاح زي ما هو."""
    if not owner_id or not device_id:
        return
    update = {"bound_device": device_id, "device_ids": [device_id]}
    if public_key_marker is None or public_key_marker:
        update["device_public_key"] = public_key_marker
    await db.users.update_many(
        {"family_owner": owner_id, "is_family_profile": True},
        {"$set": update})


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
    if _is_family_profile(user):
        # الإضافي ما يبقاش أدمن ولا مشرف أبدًا، وجلسه مربوطة بمنحة
        # الرئيسي لحظة بلحظة: تعطيل المنحة أو تقليل الحد تحت خانته
        # أو حظر/حذف الرئيسي أو نقل جهازه يجمّد الإضافي فورًا
        # (401 ترجّع التطبيق لدخول جوجل على الرئيسي)، فما فيش
        # حساب إضافي يكمل يكسب بعد سحب الصلاحية منه.
        user["is_admin"] = False
        user["is_moderator"] = False
        user["permissions"] = []
        owner = await _family_owner_doc(user)
        if (not _family_grant_active(owner or {})
                or (owner or {}).get("banned")
                or _family_slot_of(user) > _family_limit_of(owner or {})
                or ((owner or {}).get("bound_device") or "") != bound):
            raise HTTPException(401, detail={
                "detail": "الحساب الإضافي ده موقوف دلوقتي، "
                          "سجّل دخولك بحسابك الرئيسي",
                "family_profile_revoked": True,
                "session_reset_required": True})
    return user


MODERATOR_PERMISSIONS = [
    "stats", "users", "ban", "balance", "level", "log", "usage",
    "withdrawals", "broadcast", "words", "settings", "message",
    "leaderboard", "donations", "memorization", "distribution",
    "multi_accounts", "expenses", "daily_tasks",
]

def _perm_for_path(path: str, method: str) -> str:
    if "/moderator" in path: return "moderators"  # الأدمن بس
    if "/child-lock" in path: return "child_lock_admin"  # الأدمن الحقيقي بس
    if path.endswith("/delete-user"): return "delete_user"  # الأدمن الحقيقي بس
    if path.endswith(("/name", "/avatar")) and "/admin/users/" in path:
        return "admin_profile"  # الأدمن الحقيقي بس
    if "/admin/tasks/reset-today" in path: return "daily_tasks"
    if "/gem-distributions" in path: return "distribution"
    if "/admin/donations" in path: return "donations"
    if "/admin/memorization" in path or "/admin/encouragements" in path: return "memorization"
    if "/admin/expenses" in path: return "expenses"
    if path.endswith("/multi-account"): return "multi_accounts"
    if path.endswith("/family-profiles") and "/admin/users/" in path:
        return "family_profiles_admin"  # الأدمن الحقيقي بس، مش مشرف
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
    if user.get("banned"):
        ensure_not_banned(user)
    # مشرف بصلاحيات محددة من الأدمن بس (أحمد 1.0.25)، والخادم يفرضها
    if user.get("is_moderator"):
        perm = _perm_for_path(request.url.path, request.method)
        perms = user.get("permissions") or []
        if perm in perms:
            return user
        # حفظ إعدادات قسم معين بصلاحية القسم نفسه؛ نقطة الحفظ
        # نفسها تتحقق إن كل مفتاح داخل صلاحية صاحبه
        if request.url.path.endswith("/admin/settings") and request.method == "PUT" \
                and any(x in perms for x in ("memorization", "leaderboard",
                                             "donations", "daily_tasks")):
            return user
        raise HTTPException(403, "الصلاحية دي مش معاك، كلّم الأدمن")
    raise HTTPException(403, "دي منطقة الأدمن بس")


def ensure_not_banned(user: dict):
    if user.get("banned"):
        raise HTTPException(403, detail={
            "detail": "أنت محظور",
            "error_code": "banned", "banned": True,
            "ban_reason": str(user.get("ban_reason") or "")[:500],
            "support_whatsapp": str(
                (_settings_cache or {}).get("support_whatsapp")
                or DEFAULT_SETTINGS["support_whatsapp"]),
            "message": "أنت محظور"})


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
_periodic_73_task = None
_INDEX_FAILURES: list = []

# فهارس فريدة تحمي الفلوس ومنع التكرار: لو أي واحد فشل إنشاؤه
# (بيانات مكررة قديمة مثلًا) الصرف يقف بـ503 واضح بدل ما يصرف
# بصمت بلا حماية تكرار. /health بيبين indexes_ok=False في الحالة دي.
_FINANCIAL_INDEXES = {
    "username_idempotency", "ledger_dedupe", "one_pending_withdrawal",
    "donation_idempotency", "encouragement_idempotency",
    "daily_task_claim_once", "memorization_task_claim_once",
    "apple_event_once", "apple_dedupe_once", "snapshot_once",
    "support_once", "follow_once", "follow_open_once",
    "distribution_token", "distribution_execution_key",
    "distribution_preview_key", "expense_idempotency",
}


def _sys_key(key: str) -> str:
    """بادئة نظام محمية لمفاتيح منع التكرار الداخلية: مفتاح عميل
    ما يقدرش يصطدم بمفتاح داخلي ويضيّع مكافأة أو يزوّر تكرار."""
    key = str(key)
    return key if key.startswith("sys:") else f"sys:{key}"


def _dedupe_variants(key: str) -> list:
    """المفتاح الجديد ببادئة sys: والمفتاح القديم بلا بادئة، عشان
    قيود اتصرفت قبل الإصلاح ما تتصرفش تاني بعد النشر."""
    raw = str(key)[4:] if str(key).startswith("sys:") else str(key)
    return [f"sys:{raw}", raw]


def _require_financial_indexes():
    bad = [n for n in _INDEX_FAILURES if n in _FINANCIAL_INDEXES]
    if bad:
        raise HTTPException(503, detail={
            "detail": "الصرف واقف مؤقتًا لحماية الأرصدة، جرّب كمان شوية",
            "error_code": "financial_index_unavailable",
            "index_failures": bad})


async def _ensure_index(coll, keys, opts):
    """إنشاء فهرس، ولو فيه فهرس قديم بنفس الاسم وخيارات مختلفة
    (sparse القديم مثلًا) يتشال ويتعمل بالخيارات الصحيحة بدل ما
    create_index يفشل والفهرس الغلط يفضل شغال."""
    try:
        await coll.create_index(keys, **opts)
        return
    except Exception:
        name = opts.get("name")
        if not name:
            raise
        info = await coll.index_information()
        existing = info.get(name)
        if not existing:
            raise
        desired_keys = keys if isinstance(keys, list) else [(keys, 1)]
        same = (
            [tuple(k) for k in existing.get("key", [])]
            == [tuple(k) for k in desired_keys]
            and bool(existing.get("unique")) == bool(opts.get("unique"))
            and bool(existing.get("sparse")) == bool(opts.get("sparse"))
            and existing.get("partialFilterExpression")
            == opts.get("partialFilterExpression"))
        if same:
            return
        await coll.drop_index(name)
        await coll.create_index(keys, **opts)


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
        # أقصى مدة شهر لأي إذاعة/إشعار حتى الدائمة القديمة
        # (expires_at=None) لتوفير مساحة Mongo (أحمد 2026-12-28)
        ("broadcasts", db.broadcasts,
         {"$or": [{"expires_at": {"$lt": current}},
                  {"created_at": {"$lt": current - timedelta(days=30)}}]}),
        ("broadcast_reads", db.broadcast_reads,
         {"$or": [{"expires_at": {"$lt": current}},
                  {"read_at": {"$lt": current - timedelta(days=30)}}]}),
        ("memorization_logs", db.memorization_logs,
         {"expires_at": {"$lt": current}}),
        # سجلات تبرع/تشجيع منتهية أقدم من 30 يومًا من الحسم؛
        # قيود ledger المالية نفسها لا تتمسح أبدًا
        ("donations_terminal_old", db.donations,
         {"kind": "person",
          "status": {"$in": ["completed", "refunded", "cancelled",
                             "expired"]},
          "terminal_at": {"$lt": current - timedelta(days=30)}}),
        ("encouragements_terminal_old", db.encouragements,
         {"status": {"$in": ["completed", "refunded", "cancelled",
                             "expired"]},
          "terminal_at": {"$lt": current - timedelta(days=30)},
          "history_deleted": True}),
        # توفير مساحة Mongo (1.0.74): سجلات فترات خلصت من زمان
        # وحقها محفوظ في دفتر القيود/الملخصات، فتفاصيلها تتمسح
        ("daily_task_claims_old", db.daily_task_claims,
         {"created_at": {"$lt": current - timedelta(days=62)}}),
        ("memorization_task_claims_old", db.memorization_task_claims,
         {"created_at": {"$lt": current - timedelta(days=62)}}),
        ("leaderboard_supports_old", db.leaderboard_supports,
         {"created_at": {"$lt": current - timedelta(days=62)}}),
        ("follow_sessions_old", db.follow_sessions,
         {"notified": True,
          "started_at": {"$lt": current - timedelta(days=30)}}),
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
    # واليتيمة (إذاعتها اتحذفت) تتمسح، وأي علامة أقدم من شهر
    # تتمسح مع إذاعتها. دفعات محدودة فلا تقل على الخادم.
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
    # تلخيص دفتر القيود الشهري مرة يوميًا مع التنظيف: تفاصيل
    # الشهور القديمة تتمسح وملخصها يفضل، والرصيد ما يتغيرش
    try:
        result = await _compact_ledger_once()
        counts["ledger_compacted"] = int(result.get("compacted") or 0)
        counts["ledger_summaries"] = int(result.get("summaries") or 0)
    except Exception as e:
        counts["ledger_compacted"] = 0
        print(f"ledger compaction failed: {type(e).__name__}: {e}",
              flush=True)
    # تفاح حفظ أقدم من شهرين: ترتيبه خلص ومكافآته اتصرفت،
    # فتفاصيله تتمسح وبصمات منع تكراره تفضل في مستند واحد
    # لكل مستخدم عشان إعادة مزامنة قديمة ما تحسبوش تاني
    try:
        cutoff = current - timedelta(days=62)
        old_apples = await db.memorization_apple_events.find(
            {"received_at": {"$lt": cutoff}}).limit(50000).to_list(50000)
        by_user = {}
        for ev in old_apples:
            hashes = by_user.setdefault(ev.get("username"), set())
            for value in (ev.get("event_id"), ev.get("dedupe_key")):
                if value:
                    hashes.add(hashlib.sha256(
                        str(value).encode()).hexdigest())
        for username, hashes in by_user.items():
            if not username:
                continue
            await db.apple_event_tombstones.update_one(
                {"_id": username},
                {"$addToSet": {"hashes": {"$each": sorted(hashes)}},
                 "$set": {"updated_at": current}},
                upsert=True)
        if old_apples:
            counts["apple_events_compacted"] = (
                await db.memorization_apple_events.delete_many(
                    {"_id": {"$in": [e["_id"] for e in old_apples]}})
            ).deleted_count
        else:
            counts["apple_events_compacted"] = 0
    except Exception as e:
        counts["apple_events_compacted"] = 0
        print(f"apple compaction failed: {type(e).__name__}: {e}",
              flush=True)
    # توزيعات منفذة قديمة: قائمة المستلمين هي الحجم، تتفرغ
    # والمفاتيح والإجماليات تفضل لمنع إعادة الصرف والسجل
    try:
        counts["distribution_recipients_emptied"] = (
            await db.gem_distributions.update_many(
                {"status": {"$in": ["executed", "failed", "cancelled"]},
                 "created_at": {"$lt": current - timedelta(days=90)},
                 "recipients.0": {"$exists": True}},
                {"$set": {"recipients": []}})).modified_count
    except Exception:
        counts["distribution_recipients_emptied"] = 0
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
        # partial مش sparse: sparse المركّب بيفرس (username, null)
        # لقيود بلا مفتاح فتاني قيد لنفس المستخدم يصطدم. partial
        # بيفرس المفاتيح النصية الحقيقية بس.
        (db.ledger, [("username", 1), ("idempotency_key", 1)],
         {"unique": True, "name": "username_idempotency",
          "partialFilterExpression":
              {"idempotency_key": {"$type": "string"}}}),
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
        # فهارس 1.0.73: منع تكرار مالي وإشعارات ومهام ودعم ومتابعة
        (db.ledger, [("dedupe_key", 1)],
         {"unique": True, "name": "ledger_dedupe",
          "partialFilterExpression": {"dedupe_key": {"$type": "string"}}}),
        (db.broadcasts, [("dedupe_key", 1)],
         {"unique": True, "name": "broadcast_dedupe",
          "partialFilterExpression": {"dedupe_key": {"$type": "string"}}}),
        (db.donations, [("donor", 1), ("idempotency_key", 1)],
         {"unique": True, "name": "donation_idempotency",
          "partialFilterExpression":
              {"idempotency_key": {"$type": "string"}}}),
        (db.donations, [("status", 1), ("expires_at", 1)], {}),
        (db.donations, [("recipient", 1), ("status", 1)], {}),
        (db.donations, [("donor", 1), ("status", 1), ("created_at", -1)], {}),
        (db.encouragements, [("parent", 1), ("idempotency_key", 1)],
         {"unique": True, "name": "encouragement_idempotency",
          "partialFilterExpression":
              {"idempotency_key": {"$type": "string"}}}),
        (db.encouragements, [("status", 1), ("expires_at", 1)], {}),
        (db.encouragements, [("child", 1), ("status", 1)], {}),
        (db.daily_task_claims, [("username", 1), ("period_key", 1),
                                ("task_id", 1)],
         {"unique": True, "name": "daily_task_claim_once"}),
        (db.memorization_task_claims, [("username", 1), ("period_key", 1),
                                       ("task_id", 1)],
         {"unique": True, "name": "memorization_task_claim_once"}),
        (db.memorization_logs, [("username", 1), ("ended_at_ms", -1)], {}),
        (db.memorization_logs, [("email", 1), ("ended_at_ms", -1)], {}),
        (db.memorization_apple_events, [("event_id", 1)],
         {"unique": True, "name": "apple_event_once"}),
        (db.memorization_apple_events, [("dedupe_key", 1)],
         {"unique": True, "name": "apple_dedupe_once"}),
        (db.memorization_apple_events, [("received_at", 1),
                                        ("username", 1)], {}),
        (db.leaderboard_snapshots, [("snapshot_key", 1)],
         {"unique": True, "name": "snapshot_once"}),
        (db.leaderboard_supports, [("support_key", 1)],
         {"unique": True, "name": "support_once"}),
        (db.follows, [("follower", 1), ("target", 1)],
         {"unique": True, "name": "follow_once"}),
        (db.follows, [("target", 1)], {}),
        (db.device_accounts, [("device_hash", 1), ("username", 1)],
         {"unique": True, "name": "device_account_once"}),
        (db.device_accounts, [("device_hash", 1),
                              ("first_linked_at", 1)], {}),
        (db.gem_distributions, [("preview_token", 1)],
         {"unique": True, "name": "distribution_token",
          "partialFilterExpression":
              {"preview_token": {"$type": "string"}}}),
        (db.gem_distributions, [("execution_key", 1)],
         {"unique": True, "name": "distribution_execution_key",
          "partialFilterExpression":
              {"execution_key": {"$type": "string"}}}),
        (db.gem_distributions, [("preview_key", 1)],
         {"unique": True, "name": "distribution_preview_key",
          "partialFilterExpression": {"preview_key": {"$type": "string"}}}),
        (db.manual_expenses, [("idempotency_key", 1)],
         {"unique": True, "name": "expense_idempotency",
          "partialFilterExpression":
              {"idempotency_key": {"$type": "string"}}}),
        # جلسة متابعة مفتوحة واحدة لكل قارئ على مستوى القاعدة
        (db.follow_sessions, [("username", 1)],
         {"unique": True, "name": "follow_open_once",
          "partialFilterExpression": {"notified": False}}),
        (db.users, [("user_id", 1)],
         {"unique": True, "name": "user_id_once",
          "partialFilterExpression": {"user_id": {"$type": "number"}}}),
        (db.user_badges, [("badge_key", 1)],
         {"unique": True, "name": "badge_once"}),
        (db.users, [("bound_device", 1)], {}),
        # حسابات عائلية: بلا فهرس إضافي؛ الخانة الثابتة في _id
        # نفسه ("<email>~family<slot>") هي ضمان الحد على مستوى
        # القاعدة، وفهرس بحث بس لعيلة الرئيسي
        (db.users, [("family_owner", 1), ("family_slot", 1)],
         {"name": "family_owner_slot"}),
        (db.ledger_monthly_summaries,
         [("username", 1), ("status", 1), ("type", 1)], {}),
        (db.ledger_monthly_summaries, [("status", 1), ("type", 1)], {}),
        (db.ledger_monthly_summaries, [("dedupe_keys", 1)], {}),
        (db.ledger_monthly_summaries, [("idempotency_keys", 1)], {}),
    ]
    # دمج جلسات متابعة مفتوحة مكررة قديمة (سباق إنشاء) قبل فهرس
    # الجلسة الواحدة، وإلا الفهرس يفشل على البيانات الموجودة.
    try:
        _open = {}
        async for _sess in db.follow_sessions.find(
                {"notified": False}).sort("started_at", 1):
            _open.setdefault(_sess.get("username"), []).append(_sess)
        for _uname, _rows in _open.items():
            if len(_rows) < 2:
                continue
            _keep = _rows[-1]
            await db.follow_sessions.update_one(
                {"_id": _keep["_id"]},
                {"$set": {
                    "started_at": _rows[0].get("started_at"),
                    "from_surah": _rows[0].get("from_surah"),
                    "from_ayah": _rows[0].get("from_ayah"),
                    "ayahs": sum(int(r.get("ayahs") or 0) for r in _rows)}})
            await db.follow_sessions.delete_many(
                {"_id": {"$in": [r["_id"] for r in _rows[:-1]]}})
    except Exception as e:
        print(f"follow session merge failed: {type(e).__name__}",
              flush=True)
    _INDEX_FAILURES.clear()
    for coll, keys, opts in index_specs:
        try:
            await _ensure_index(coll, keys, opts)
        except Exception as e:
            # فشل فهرس فريد = حماية تكرار أضعف، لازم يبان في الصحة
            # واللوج بدل ما يعدي ساكت (غالبًا بيانات مكررة قديمة).
            name = opts.get("name") or str(keys)
            _INDEX_FAILURES.append(name)
            print(f"index {name} failed: {type(e).__name__}: {e}",
                  flush=True)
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
             "broadcast_read_expiry_ttl"),
            (db.memorization_logs, "expires_at", 0,
             "memorization_log_ttl"),
            (db.gem_distributions, "preview_expires_at", 0,
             "distribution_preview_ttl")]:
        await _ensure_ttl_index(coll, field, seconds, name)
    # تنظيف فوري في الخلفية ثم يوميًا، بلا تأخير إقلاع الخادم
    global _cleanup_task, _periodic_73_task
    if _cleanup_task is None or _cleanup_task.done():
        _cleanup_task = asyncio.create_task(_temporary_cleanup_loop())
    if _periodic_73_task is None or _periodic_73_task.done():
        _periodic_73_task = asyncio.create_task(_periodic_73_loop())
    # بداية من الصفر بجوجل (أحمد 1.0.36): حذف مرة واحدة موثق لكل
    # الحسابات وبياناتها والأدمن القديم، مع حفظ إعدادات البرنامج
    # والكلمات والإعلانات (مجموعة settings وإذاعات عامة بلا مستخدم).
    try:
        _wipe = await db.settings.find_one({"_id": "google_reset_1_0_36"})
        if not _wipe:
            # حماية نشر: قاعدة فيها ناس فعلًا ما تتمسحش أبدًا لو
            # العلامة ناقصة (نسخة مسترجعة مثلًا)؛ المسح لقاعدة فاضية بس.
            _existing = await db.users.count_documents({})
            if _existing == 0:
                for _coll in (db.users, db.ledger, db.withdrawals,
                              db.user_log, db.broadcast_reads,
                              db.request_nonces):
                    await _coll.delete_many({})
                await db.broadcasts.delete_many(
                    {"target_username": {"$ne": ""}})
            await db.settings.update_one(
                {"_id": "google_reset_1_0_36"},
                {"$set": {"done_at": now(),
                          "skipped_existing_users": _existing}},
                upsert=True)
    except Exception:
        pass
    # ترحيل خبرة القراءة: اللي ما عندوش reading_xp_gems ياخد
    # total_gems التاريخي، عشان أول آية ما تصفّرش ليفله.
    try:
        async for _u in db.users.find(
                {"reading_xp_gems": {"$exists": False}},
                {"total_gems": 1}):
            await db.users.update_one(
                {"_id": _u["_id"],
                 "reading_xp_gems": {"$exists": False}},
                {"$set": {"reading_xp_gems":
                          int(_u.get("total_gems") or 0)}})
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
        await _ensure_index(
            db.users, [("user_id", 1)],
            {"unique": True, "name": "user_id_once",
             "partialFilterExpression": {"user_id": {"$type": "number"}}})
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
    return {"ok": ok, "app": "إقرأ", "version": VERSION,
            "min_version": MIN_VERSION,
            "supported_versions": list(SUPPORTED_VERSIONS),
            "indexes_ok": not _INDEX_FAILURES,
            "index_failures": list(_INDEX_FAILURES),
            # حدود صفحات المصحف: نقصها كان بيصفّر تقدم مهام
            # الصفحات عند كل الناس، فلازم تبان في فحص الصحة.
            "page_refs": len(PAGE_REFS),
            "page_fraction_ayahs": len(AYAH_PAGE_FRACTION)}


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
    # مفتاح توقيع الجهاز مع الدخول نفسه (1.0.74): يتخزن مع ربط
    # الجهاز في نفس الكتابة، فمفيش نافذة طلبات بمفتاح قديم عند
    # الخادم ترجع 401 وتطرد المستخدم بعد دخوله على طول.
    device_public_key: str = Field(default="", max_length=2000)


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
    # الحد على المحاولات الفاشلة بس (1.0.74): قبل كده كل دخول
    # ناجح بيتحسب، فناس كتير على نفس IP (شبكة موبايل/واي فاي
    # مشترك) كانوا بيقفلوا على بعض بعد 30 دخول في 10 دقايق.
    hits = [t for t in _login_hits.get(ip, []) if now_ts - t < 600]
    _login_hits[ip] = hits
    if len(hits) >= 300:
        raise HTTPException(429, "حاولت كتير بسرعة، استنى شوية وحاول تاني")
    def _login_failed():
        hits.append(time.time())
        _login_hits[ip] = hits
    if not GOOGLE_WEB_CLIENT_ID:
        raise HTTPException(503, "دخول جوجل لسه محتاج إعداد من حساب جوجل")
    import urllib.parse, urllib.request, urllib.error
    url = "https://oauth2.googleapis.com/tokeninfo?id_token=" + urllib.parse.quote(body.id_token)
    # تحقق جوجل بيتحاول 3 مرات: عطل عابر عند جوجل/الشبكة ما
    # يرفضش ناس سليمة، والتوكن الغلط فعلًا (400) يترفض على طول
    info = None
    last_transient = False
    async with _login_queue:
      for attempt in range(3):
         try:
             def _fetch():
                 with urllib.request.urlopen(url, timeout=8) as r:
                     return json.loads(r.read().decode())
             info = await asyncio.to_thread(_fetch)
             break
         except urllib.error.HTTPError as e:
             if e.code in (400, 401, 403):
                 _login_failed()
                 raise HTTPException(
                     401, "معرفناش نتحقق من حساب جوجل، اختار حسابك وحاول تاني")
             last_transient = True
         except Exception:
             last_transient = True
         if attempt < 2:
             await asyncio.sleep(0.4 * (attempt + 1))
    if info is None:
        raise HTTPException(
            503, "خدمة جوجل مش بترد دلوقتي، استنى لحظة وحاول تاني")
    if info.get("aud") != GOOGLE_WEB_CLIENT_ID or info.get("email_verified") not in ("true", True):
        _login_failed()
        raise HTTPException(401, "حساب جوجل ده مش موثق للتطبيق، اختار حساب Gmail تاني وحاول")
    email = (info.get("email") or "").strip().lower()
    sub = (info.get("sub") or "").strip()
    if not email or not sub:
        _login_failed()
        raise HTTPException(401, "حساب جوجل ناقص بيانات، اختار حسابك وحاول تاني")
    username = email
    device_id = (body.device_id or "").strip()[:128]
    # ربط الجهاز إجباري (أحمد 1.0.52): دخول من غير device_id كان
    # بيخلي bound_device فاضي والفحص يتلغي، فحساب واحد يشتغل على
    # جهازين من عميل معدل. التطبيق الأصلي بيبعته دايمًا.
    if not device_id:
        raise HTTPException(403, "سجّل دخولك من التطبيق")
    device_public_key = (body.device_public_key or "").strip()
    if device_public_key:
        try:
            from cryptography.hazmat.primitives import serialization
            serialization.load_der_public_key(
                base64.b64decode(device_public_key))
        except Exception:
            device_public_key = ""
    # قفل قصير على جزء قاعدة البيانات بس: حسابين ما يتسجلوش
    # على نفس الجهاز في نفس اللحظة، وحذف الأدمن ما يتصادمش مع تسجيل جديد.
    async with _account_mutation_lock:
        # بوابة تعدد الحسابات: منحة شخص محدد على جهازه بس، والقفل
        # الحالي (قفل تسلسل الكتابات) + روابط فريدة يمنعوا سباق
        # آخر مكان. الأدمن مستثنى زي ما كان.
        if email != ADMIN_EMAIL:
            await _device_login_gate(username, device_id)
        user = await db.users.find_one({"_id": username})
        prev_bound_device = (user or {}).get("bound_device") or ""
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
                "total_gems": 0,
                "position": {"surah": 1, "ayah": 1, "khatma": 1},
                "settings": {"theme": "dark", "shape": "emerald",
                             "reciter": "alafasy", "mushaf_dark": False,
                             "font": "uthmanic"},
                "banned": False, "ban_reason": "", "is_admin": is_admin,
                "family_profile_enabled": False,
                "family_profile_limit": 1, "is_family_profile": False,
                "gems": 0, "reading_xp_gems": 0,
                "balance_reconciled_1_0_74": True,
                "last_open_at": now(), "last_read_at": None,
                "account_epoch": secrets.token_hex(16),
                "device_ids": [device_id] if device_id else [],
                "bound_device": device_id,
                "device_public_key": device_public_key or None,
                "last_login_app_version":
                    request.headers.get("x-app-version", "").strip(),
                "last_login_at": now(),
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
            # المحظور يدخل بجلسة محدودة: يشوف شاشة الحظر والسبب،
            # وكل العمليات المؤثرة مقفولة بـensure_not_banned،
            # والاستطلاع يفك الشاشة لوحده بعد فك الحظر.
            # إعادة تثبيت/تحديث ثم دخول جوجل: الربط والجلسة بس
            # اللي يتجددوا هنا. الرصيد وكل اللي جمعه والموضع
            # والختمة ما يتلمسوش أبدًا في الدخول، فمفيش جواهر
            # تضيع عشان التطبيق اتمسح واتنزّل من جديد.
            update = {"last_seen": now(), "last_open_at": now(),
                      "is_admin": is_admin, "google_sub": sub,
                      "google_picture": (info.get("picture") or "").strip(),
                      "last_login_app_version":
                          request.headers.get("x-app-version", "").strip(),
                      "last_login_at": now(),
                      "account_epoch": user.get("account_epoch") or secrets.token_hex(16)}
            if not user.get("display_name"):
                update["display_name"] = (user.get("name") if user.get("name") not in (None, "", email) else (info.get("name") or email.split("@")[0]))[:40]
            if device_id:
                update["device_ids"] = [device_id]
                update["bound_device"] = device_id
                if device_public_key:
                    update["device_public_key"] = device_public_key
                elif (user.get("bound_device") or "") != device_id:
                    # جهاز اتغير من غير مفتاح جديد: المفتاح القديم
                    # يتمسح فما يفضلش يرفض طلبات الجهاز الحالي
                    update["device_public_key"] = None
            await db.users.update_one({"_id": username}, {"$set": update})
            user = {**user, **update}
        _device_key_cache.pop(username, None)
        # الحسابات العائلية الإضافية تمشي مع الرئيسي لنفس التليفون
        # ومفتاح توقيعه في نفس الدخول، فالتبديل بعدها ما يصطدمش
        # بربط جهاز قديم ولا مفتاح قديم
        await _sync_family_device_binding(
            username, device_id,
            device_public_key or (None if prev_bound_device != device_id
                                  else ""))
        await _link_device_account(username, device_id)
        settings = await get_settings()
        # حالة المهام من Mongo مع رد الدخول نفسه: بعد مسح
        # البرنامج التسجيل اليومي المستلم يبان «تم الاستلام»
        # من أول لحظة، مش جاهز تاني واستلامه بلا جواهر
        view = public_user(user, settings)
        try:
            view["daily_tasks"] = await _daily_tasks_state(user, settings)
            view["memorization_tasks"] = \
                await _memorization_tasks_state(user, settings)
        except Exception:
            pass
        return {"token": make_token(username, device_id,
                                        user.get("account_epoch") or ""),
                "user": view}


@app.get("/api/me")
async def me(user: dict = Depends(current_user)):
    settings = await get_settings()
    extras = await _user_extras(user, settings)
    # حسابي يظهر مصالحًا من الدفتر فورًا بعد تحديث/إعادة
    # تثبيت، حتى قبل ما مصالحة Mongo الدورية تثبّت الرقم:
    # رصيد الدفتر الأكبر هو اللي يبان ويتسحب منه، ولفوق بس.
    totals = await _ledger_reading_totals([user["_id"]])
    view = _apply_ledger_totals(
        public_user(user, settings), user,
        totals.get(user["_id"], {}), settings)
    reconciled_user = {**user, "gems": view["gems"],
                       "total_gems": view["total_gems"],
                       "reading_xp_gems": view["reading_xp_gems"]}
    return {**view,
            **await withdraw_availability(reconciled_user, settings),
            **extras,
            "child_lock": _child_lock_view(user),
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


# ---------------- حسابات عائلية: قائمة/إنشاء/تبديل (1.0.74) ----------------
class FamilyProfileCreateIn(BaseModel):
    name: str = Field(max_length=120)
    idempotency_key: str = Field(default="", max_length=128)


class FamilyProfileSwitchIn(BaseModel):
    user_id: int | None = Field(default=None, ge=1)
    username: str = Field(default="", max_length=254)


@app.get("/api/me/family-profiles")
async def my_family_profiles(user: dict = Depends(current_user)):
    """قائمة حسابات العيلة على نفس الجيميل والتليفون. تتقرأ من
    الرئيسي أو أي إضافي، ولو المنحة مقفولة الرئيسي يشوف الحالة
    والحسابات الموجودة بس can_create مقفول والتبديل مرفوض."""
    settings = await get_settings()
    return await _family_state_view(user, settings)


@app.post("/api/me/family-profiles")
async def create_family_profile(
        body: FamilyProfileCreateIn,
        user: dict = Depends(current_user)):
    """إنشاء حساب إضافي مستقل بالاسم، من الرئيسي بس وبمنحة أدمن
    سارية على جهازه المربوط. الحد إجمالي شامل الرئيسي (2..100,000)
    وصارم: الخانة الثابتة في _id تتصادم عند التوازي فما فيش
    طلبين يعدّوا الحد، ومفتاح منع التكرار يرجّع نفس الحساب عند
    إعادة المحاولة بدل استهلاك خانة تانية."""
    ensure_not_banned(user)
    if _is_family_profile(user):
        raise HTTPException(
            403, "إنشاء حساب إضافي من الحساب الرئيسي بس، "
                 "بدّل للرئيسي الأول")
    owner = await db.users.find_one({"_id": user["_id"]},
                                    {"avatar_jpeg": 0}) or user
    if not _family_grant_active(owner):
        raise HTTPException(
            403, "الحسابات العائلية مش مفعّلة لحسابك، كلّم الإدارة")
    bound = owner.get("bound_device") or ""
    if not bound or bound != (user.get("bound_device") or ""):
        raise HTTPException(403, "سجّل دخولك من تليفونك الأول")
    name = clean_display_name(body.name)
    limit = _family_limit_of(owner)
    create_key = (body.idempotency_key or "").strip()
    settings = await get_settings()
    if create_key:
        prev = await db.users.find_one(
            {"family_owner": owner["_id"], "is_family_profile": True,
             "family_create_key": create_key}, {"avatar_jpeg": 0})
        if prev:
            state = await _family_state_view(owner, settings)
            return {"ok": True, "duplicate": True,
                    "account": _family_account_view(prev, settings,
                                                    owner["_id"]),
                    **state}
    members = await _family_member_docs(owner["_id"])
    if len(members) >= limit:
        raise HTTPException(
            422, f"وصلت لحد الحسابات العائلية ({limit} حسابات "
                 "بالرئيسي)، كلّم الإدارة لو محتاج تزوده")
    taken = {_family_slot_of(m) for m in members}
    from pymongo import ReturnDocument
    for slot in range(2, limit + 1):
        if slot in taken:
            continue
        counter = await db.counters.find_one_and_update(
            {"_id": "user_seq"}, {"$inc": {"seq": 1}},
            upsert=True, return_document=ReturnDocument.AFTER)
        new_user_id = int(counter.get("seq") or 1)
        extra_id = f"{owner['_id']}~family{slot}"
        doc = {
            "_id": extra_id, "username": extra_id,
            "email": owner.get("email") or owner["_id"],
            "user_id": new_user_id,
            "google_sub": owner.get("google_sub") or "",
            "google_picture": "",
            "name": name, "display_name": name,
            "total_gems": 0, "gems": 0, "reading_xp_gems": 0,
            "level_bonus": 0,
            "position": {"surah": 1, "ayah": 1, "khatma": 1},
            # إعدادات تبدأ نسخة من الرئيسي وبعدين مستقلة تمامًا
            "settings": dict(owner.get("settings") or
                             {"theme": "dark", "shape": "emerald",
                              "reciter": "alafasy",
                              "mushaf_dark": False, "font": "uthmanic"}),
            "banned": False, "ban_reason": "",
            "is_admin": False, "is_moderator": False, "permissions": [],
            "is_family_profile": True, "family_owner": owner["_id"],
            "family_slot": slot,
            # مراية عرض بس؛ الإذن الحقيقي على الرئيسي وحده
            "family_profile_enabled": True,
            "family_profile_limit": limit,
            "balance_reconciled_1_0_74": True,
            "account_epoch": secrets.token_hex(16),
            "device_ids": [bound], "bound_device": bound,
            "device_public_key": owner.get("device_public_key"),
            "created_at": now(), "last_seen": now(),
            "last_open_at": now(), "nonce": None,
        }
        if create_key:
            doc["family_create_key"] = create_key
        try:
            await db.users.insert_one(doc)
        except DuplicateKeyError:
            # خانة اتاخدت بطلب متوازي أو نفس مفتاح الإنشاء:
            # لو المفتاح بتاعنا نرجّع الحساب اللي اتعمل، غير
            # كده نجرّب الخانة اللي بعدها لحد ما الحد يقفل
            if create_key:
                prev = await db.users.find_one(
                    {"family_owner": owner["_id"],
                     "is_family_profile": True,
                     "family_create_key": create_key},
                    {"avatar_jpeg": 0})
                if prev:
                    state = await _family_state_view(owner, settings)
                    return {"ok": True, "duplicate": True,
                            "account": _family_account_view(
                                prev, settings, owner["_id"]),
                            **state}
            continue
        await log_event(owner["_id"], "family_profile_created",
                        extra_username=extra_id,
                        extra_user_id=new_user_id, family_slot=slot)
        await log_event(extra_id, "family_profile_created",
                        owner=owner["_id"], family_slot=slot)
        state = await _family_state_view(owner, settings)
        return {"ok": True, "duplicate": False,
                "account": _family_account_view(doc, settings,
                                                owner["_id"]),
                **state}
    # كل الخانات اتاخدت (سباق متوازي) أو الحد اكتمل أثناء الطلب
    raise HTTPException(
        422, f"وصلت لحد الحسابات العائلية ({limit} حسابات "
             "بالرئيسي)، كلّم الإدارة لو محتاج تزوده")


@app.post("/api/me/family-profiles/switch")
async def switch_family_profile(
        body: FamilyProfileSwitchIn,
        user: dict = Depends(current_user)):
    """تبديل لحساب تاني من نفس العيلة وإرجاع token جديد من غير
    تسجيل خروج جوجل. الهدف لازم يكون من عيلة صاحب الطلب نفسه،
    والمنحة سارية والجهاز مربوط وخانة الهدف جوه الحد. المحظور
    يقدر يبدّل راجعًا (حظره على حسابه هو)، وحظر الرئيسي أو سحب
    المنحة يقفل التبديل كله."""
    owner = await _family_owner_doc(user)
    if not owner or owner.get("deleting"):
        raise HTTPException(403, "الحساب الرئيسي مش متاح دلوقتي")
    if not _family_grant_active(owner):
        raise HTTPException(
            403, "الحسابات العائلية مش مفعّلة لحسابك، كلّم الإدارة")
    if owner.get("banned"):
        raise HTTPException(403, "الحساب الرئيسي موقوف، كلّم الدعم")
    bound = owner.get("bound_device") or ""
    if not bound or bound != (user.get("bound_device") or ""):
        raise HTTPException(403, "سجّل دخولك من تليفونك الأول")
    members = await _family_member_docs(owner["_id"])
    target = None
    wanted_name = (body.username or "").strip().lower()
    for member in members:
        if body.user_id is not None and \
                int(member.get("user_id") or 0) == int(body.user_id):
            target = member
            break
        if wanted_name and member["_id"].lower() == wanted_name:
            target = member
            break
    if target is None:
        raise HTTPException(404, "الحساب ده مش من حسابات عيلتك")
    if _family_slot_of(target) > _family_limit_of(owner):
        raise HTTPException(
            403, "الحساب ده بره حد الحسابات العائلية الحالي، "
                 "كلّم الإدارة")
    if target.get("deleting"):
        raise HTTPException(409, "الحساب ده في نص حذف")
    # تزامن ربط الهدف مع الرئيسي قبل إصدار التوكن، وepoch ثابت
    # لكل حساب فتوكن حساب ما يشتغلش على التاني
    epoch = target.get("account_epoch") or secrets.token_hex(16)
    update = {"bound_device": bound, "device_ids": [bound],
              "account_epoch": epoch, "last_seen": now(),
              "last_open_at": now()}
    if _is_family_profile(target):
        update["device_public_key"] = owner.get("device_public_key")
        update["family_profile_enabled"] = True
        update["family_profile_limit"] = _family_limit_of(owner)
    await db.users.update_one({"_id": target["_id"]}, {"$set": update})
    target = {**target, **update}
    _device_key_cache.pop(target["_id"], None)
    settings = await get_settings()
    state = await _family_state_view(target, settings)
    return {"ok": True,
            "token": make_token(target["_id"], bound, epoch),
            "user": public_user(target, settings),
            "account": _family_account_view(target, settings,
                                            target["_id"]),
            **state}


class ChildLockPinIn(BaseModel):
    pin: str = Field(min_length=6, max_length=6)
    pin_version: int = 0


def _child_lock_view(user: dict) -> dict:
    """حالة قفل الأطفال لجهاز صاحب الحساب نفسه بس (استطلاع/me):
    كلمة السر الحالية ونسختها، أمر القفل/الفتح من الأدمن ونسخته،
    والتعطيل لشخص محدد. ما تتبعتش لأي حد تاني ولا تتسجل في لوج."""
    remote_locked = user.get("child_lock_remote_locked")
    return {
        "pin": str(user.get("child_lock_pin") or ""),
        "pin_version": int(user.get("child_lock_pin_version") or 0),
        "remote_locked": (bool(remote_locked)
                          if remote_locked is not None else None),
        "remote_version": int(user.get("child_lock_remote_version") or 0),
        "disabled": bool(user.get("child_lock_disabled")),
    }


@app.put("/api/me/child-lock-pin")
async def save_child_lock_pin(body: ChildLockPinIn,
                              user: dict = Depends(current_user)):
    """كلمة سر قفل الأطفال 6 أرقام (أحمد 2026-12-28): تتحفظ في
    حساب المستخدم عشان لو نسيها يتواصل مع أحمد واتساب من تليفون
    تاني ببريده والID بتاعه، وأحمد يقولهاله من لوحة القفل في
    تفاصيله بالأدمن. ما تظهرش إلا للأدمن الحقيقي ولجهاز صاحبها،
    ومش في أي رد عام ولا تتسجل في لوج."""
    ensure_not_banned(user)
    pin = (body.pin or "").strip()
    if len(pin) != 6 or not pin.isdigit():
        raise HTTPException(422, "كلمة سر القفل لازم 6 أرقام")
    # لو الأدمن غيّر كلمة السر ولسه ما وصلتش الجهاز، مزامنة قديمة
    # من الجهاز ما تدوسش على تغيير الأدمن الأحدث.
    if int(body.pin_version or 0) < int(
            user.get("child_lock_pin_version") or 0):
        return {"ok": True, "ignored": True}
    await db.users.update_one(
        {"_id": user["_id"]},
        {"$set": {"child_lock_pin": pin,
                  "child_lock_pin_updated_at": now()}})
    return {"ok": True}


class ChildLockStateIn(BaseModel):
    locked: bool = False
    has_pin: bool = False
    disabled: bool = False
    pin_version: int = 0
    remote_version: int = 0


@app.put("/api/me/child-lock-state")
async def report_child_lock_state(body: ChildLockStateIn,
                                  user: dict = Depends(current_user)):
    """الجهاز يبلّغ حالة القفل الفعلية عنده عشان الأدمن يشوف في
    لوحة القفل إن أمره اتنفذ فعلًا على تليفون المستخدم."""
    ensure_not_banned(user)
    await db.users.update_one(
        {"_id": user["_id"]},
        {"$set": {
            "child_lock_device_locked": bool(body.locked),
            "child_lock_device_has_pin": bool(body.has_pin),
            "child_lock_device_disabled": bool(body.disabled),
            "child_lock_device_pin_version": int(body.pin_version or 0),
            "child_lock_device_remote_version": int(
                body.remote_version or 0),
            "child_lock_device_reported_at": now(),
        }})
    return {"ok": True}


class DeviceKeyIn(BaseModel):
    public_key: str = Field(min_length=40, max_length=2000)
    device_id: str = Field(default="", max_length=128)

@app.post("/api/me/device-key")
async def register_device_key(body: DeviceKeyIn,
                              user: dict = Depends(current_user)):
    ensure_not_banned(user)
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
    # مفتاح التليفون واحد لكل حسابات العيلة على نفس الجهاز
    _owner_id = _family_owner_id(user)
    if _owner_id and _owner_id != user["_id"]:
        await db.users.update_one(
            {"_id": _owner_id},
            {"$set": {"device_public_key": body.public_key}})
    await _sync_family_device_binding(
        _owner_id, user.get("bound_device") or "", body.public_key)
    _device_key_cache[user["_id"]] = (
        body.public_key, user.get("bound_device") or "",
        user.get("account_epoch") or "", time.time() + 300)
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
    _hidden = ("percent", "_shares", "winner_count", "apple_",
               "support_max", "support_min", "distribution_",
               "expenses_", "max_accounts_per_device",
               "hourly_gems_cap", "daily_gems_cap", "accuracy_floor",
               "daily_page_cap", "follow_max", "follow_idle",
               "follow_min_ayahs", "follow_grouping", "ledger_")
    public_settings = {k: v for k, v in settings.items()
                       if k in DEFAULT_SETTINGS
                       and not any(h in k for h in _hidden)}
    return {
        "app": "إقرأ", "version": VERSION, "min_version": MIN_VERSION,
        "supported_versions": list(SUPPORTED_VERSIONS),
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
    _require_financial_indexes()

    # الحل النهائي لضياع الجواهر المتكرر (أحمد 1.0.30): إتمام وصل
    # الخادم من حساب موثّق وموقّع لا يترفض أبدًا بسبب nonce قديم/
    # متبدل أو جهاز اتغير مع تحديث، ولا بسبب إن موضع الخادم سبق
    # الإتمام أو اتأخر عنه بآيات ضاعت مزامنتها. الحماية الفعلية
    # باقية: توكن + توقيع جهاز + قيد فريد لكل آية وختمة مرة
    # واحدة + مدة/دقة منطقية + سقوف كسب + لوج وتحليل سرعة.
    server_pos = user.get("position", {"surah": 1, "ayah": 1, "khatma": 1})
    target = {"surah": body.surah, "ayah": body.ayah,
              "khatma": getattr(body, "khatma", None) or server_pos.get("khatma", 1)}
    if not valid_position(target):
        raise HTTPException(422, "الموضع مش صحيح")
    gap = position_rank(target) - position_rank(server_pos)

    # idempotency: نفس الطلب لنفس الآية اتبعت قبل كده؟ رجّع
    # نتيجته من غير إضافة تانية. مفتاح قديم اتعاد استخدامه
    # لآية مختلفة (طابور معلق من قبل تحديث 1.0.72 مثلًا) ما
    # يرجعش جائزة الآية القديمة ويضيّع الجديدة والترتيب:
    # يتحسب إتمامًا جديدًا بمفتاح مشتق، وقيد الآية الفريد
    # يمنع أي تكرار فعلي.
    client_key = f"client:reading:{body.idempotency_key}"
    prev = await db.ledger.find_one({
        "username": user["_id"], "type": "reading",
        "idempotency_key": {"$in": [client_key, body.idempotency_key]},
        "backfilled": {"$ne": True}})
    if prev and (int(prev.get("surah") or 0) != target["surah"]
                 or int(prev.get("ayah") or 0) != target["ayah"]
                 or int(prev.get("khatma") or 1) != target.get("khatma", 1)):
        client_key = (f"{client_key}:{target.get('khatma', 1)}:"
                      f"{target['surah']}:{target['ayah']}")
        prev = None
    if prev:
        if prev.get("applied") is False and prev.get("dedupe_key"):
            await _apply_ledger_doc(prev)
        fresh = await db.users.find_one({"_id": user["_id"]})
        level, _ = level_of(reading_xp_of(fresh), settings, fresh.get("level_bonus", 0))
        nonce_doc = fresh.get("nonce") or {}
        return {"awarded": prev["delta"], "leaderboard_gems": 0,
                "gems": fresh.get("gems", 0),
                "balance_gems": fresh.get("gems", 0),
                "total_gems": fresh.get("total_gems", 0), "level": level,
                "next": fresh.get("position"), "duplicate": True,
                "tajweed_report": tajweed_report_view(fresh),
                "next_nonce": nonce_doc.get("value", "")}

    # آية اتحسبت قبل كده بأي مفتاح/نسخة: نجاح مكرر بلا جواهر
    # تانية وبلا ترتيب تاني، والموضع يتقدم بعدها لو واقف
    # عليها أو قبلها عشان طابور المعلقات ما يعلقش بعد تحديث.
    # قيد الترقيع صفر ما يمنعش إتمامًا حقيقيًا متأخرًا.
    already = await db.ledger.find_one({
        "username": user["_id"], "type": "reading",
        "surah": target["surah"], "ayah": target["ayah"],
        "khatma": target.get("khatma", 1),
        "backfilled": {"$ne": True}})
    if already:
        if already.get("applied") is False and already.get("dedupe_key"):
            await _apply_ledger_doc(already)
        if gap >= 0:
            nxt = next_position(target)
            if position_rank(server_pos) > position_rank(nxt):
                nxt = server_pos
            fresh_nonce = secrets.token_urlsafe(24)
            await db.users.update_one(
                {"_id": user["_id"],
                 "position.surah": server_pos["surah"],
                 "position.ayah": server_pos["ayah"],
                 "position.khatma": server_pos.get("khatma", 1)},
                {"$set": {"position": nxt,
                          "nonce": {"value": fresh_nonce,
                                    "surah": nxt["surah"],
                                    "ayah": nxt["ayah"],
                                    "khatma": nxt.get("khatma", 1),
                                    "issued_at": now()},
                          "last_seen": now()}})
        fresh = await db.users.find_one(
            {"_id": user["_id"]}, {"avatar_jpeg": 0})
        level, _ = level_of(reading_xp_of(fresh), settings,
                            fresh.get("level_bonus", 0))
        nonce_doc = fresh.get("nonce") or {}
        return {"awarded": 0, "leaderboard_gems": 0,
                "gems": fresh.get("gems", 0),
                "balance_gems": fresh.get("gems", 0),
                "total_gems": fresh.get("total_gems", 0),
                "level": level, "next": fresh.get("position"),
                "duplicate": True,
                "tajweed_report": tajweed_report_view(fresh),
                "next_nonce": nonce_doc.get("value", "")}
    # فجوة معلقات بعد تحديث إجباري ممكن تعدي 20 آية: لحد 500
    # آية في نفس الختمة تتحسب الآية الهدف وآيات النص ترقيع
    # صفر للمهام بس. قفزة ختمة تانية أو أكبر من كده تترفض،
    # فمفيش صيد آيات طويلة من ختمات وهمية.
    if gap > 500 or (gap > 20 and target.get("khatma", 1)
                     != server_pos.get("khatma", 1)):
        raise HTTPException(409, "دي مش الآية الحالية بتاعتك، كمّل من مكانك")
    if gap < -500 and target.get("khatma", 1) != server_pos.get("khatma", 1):
        raise HTTPException(409, "دي مش الآية الحالية بتاعتك، كمّل من مكانك")
    # nonce قديم/متبدل بعد تحديث ما يرفضش آية لسه ما اتحسبتش:
    # قيد الآية الفريد هو منع التكرار الفعلي، والنونس المطابق
    # بس هو اللي يفعّل فحص مدة الإصدار تحت.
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
    if issued is not None and issued.tzinfo is None:
        issued = issued.replace(tzinfo=timezone.utc)
    if (gap == 0 and issued is not None and body.nonce
            and body.nonce == (user.get("nonce") or {}).get("value")):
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
        earned_today = sum(
            r["delta"] for r in await _deduped_reading_rows(
                usernames=[user["_id"]], start=cairo_day_start()))
        remaining = cap - earned_today
        # السقف يصفّر الجائزة ولا يوقف القراءة ولا التقدم
        awarded = min(awarded, max(0, remaining))

    # سقف معدل كسب بالساعة ضد القراءة الآلية، القراءة والتقدم يكملوا
    earned_hour = sum(
        r["delta"] for r in await _deduped_reading_rows(
            usernames=[user["_id"]],
            start=now() - timedelta(hours=1)))
    awarded = min(awarded, max(0, 40000 - earned_hour))
    nxt = next_position(pos)
    if position_rank(server_pos) > position_rank(nxt):
        nxt = server_pos  # إتمام متأخر: جواهره تتحسب والموضع ما يرجعش
    # nonce الآية التالية يتصدر مع الإتمام نفسه: العميل يبعت إتمام
    # اللي بعدها فورًا من غير رحلة reading/next ولا سباق تبديل.
    next_nonce = secrets.token_urlsafe(24)
    if user.get("reading_xp_gems") is None:
        await db.users.update_one(
            {"_id": user["_id"], "reading_xp_gems": {"$exists": False}},
            {"$set": {"reading_xp_gems":
                      int(user.get("total_gems") or 0)}})
    # مطالبة فريدة للآية نفسها قبل أي صرف: قيد ledger بمفتاح
    # نظام (مستخدم+ختمة+سورة+آية) هو القفل، فإتمام متأخر متوازي
    # بمفاتيح مختلفة يصرف مرة واحدة بس مهما كان عدد الطلبات.
    ayah_key = (f"reading:{user['_id']}:{pos.get('khatma', 1)}:"
                f"{pos['surah']}:{pos['ayah']}")
    ledger_doc = {
        "username": user["_id"], "delta": awarded, "type": "reading",
        "surah": pos["surah"], "ayah": pos["ayah"],
        "khatma": pos.get("khatma", 1),
        "accuracy": accuracy, "duration_ms": duration_ms,
        "page_fraction": ayah_page_fraction(pos["surah"], pos["ayah"]),
        "page": ayah_info(pos["surah"], pos["ayah"]).get("page"),
        "engine": engine, "device_id": device_id,
        "dedupe_key": _sys_key(ayah_key), "applied": False,
        "idempotency_key": client_key, "created_at": now(),
    }
    # آية اتلخصت قبل كده: قيدها التفصيلي اتمسح فالفهرس الفريد
    # مش هيمنع صرف تاني، فالفحص على الملخص قبل الإدخال واجب
    _compacted_prev = await _find_ledger_dedupe(ayah_key)
    if _compacted_prev and _compacted_prev.get("compacted"):
        fresh = await db.users.find_one(
            {"_id": user["_id"]}, {"avatar_jpeg": 0}) or user
        level, _ = level_of(reading_xp_of(fresh), settings,
                            fresh.get("level_bonus", 0))
        nonce_doc = fresh.get("nonce") or {}
        return {"awarded": 0, "leaderboard_gems": 0,
                "gems": fresh.get("gems", 0),
                "balance_gems": fresh.get("gems", 0),
                "total_gems": fresh.get("total_gems", 0), "level": level,
                "next": fresh.get("position"), "duplicate": True,
                "tajweed_report": tajweed_report_view(fresh),
                "next_nonce": nonce_doc.get("value", "")}
    try:
        _res = await db.ledger.insert_one(ledger_doc)
        ledger_doc["_id"] = _res.inserted_id
    except DuplicateKeyError:
        prev = await _find_ledger_dedupe(ayah_key) or await db.ledger.find_one({
            "username": user["_id"], "type": "reading",
            "idempotency_key": client_key, "backfilled": {"$ne": True}})
        if not prev:
            raise HTTPException(409, "الآية دي اتحسبت خلاص")
        if prev.get("applied") is not True and prev.get("dedupe_key"):
            await _apply_ledger_doc(prev)
        fresh = await db.users.find_one(
            {"_id": user["_id"]}, {"avatar_jpeg": 0}) or user
        level, _ = level_of(reading_xp_of(fresh), settings,
                            fresh.get("level_bonus", 0))
        nonce_doc = fresh.get("nonce") or {}
        same_key = prev.get("idempotency_key") in (
            client_key, body.idempotency_key)
        same_ayah = (int(prev.get("surah") or 0) == pos["surah"]
                     and int(prev.get("ayah") or 0) == pos["ayah"]
                     and int(prev.get("khatma") or 1)
                     == pos.get("khatma", 1))
        return {"awarded": int(prev.get("delta") or 0)
                if same_key and same_ayah else 0,
                "leaderboard_gems": 0,
                "gems": fresh.get("gems", 0),
                "balance_gems": fresh.get("gems", 0),
                "total_gems": fresh.get("total_gems", 0), "level": level,
                "next": fresh.get("position"), "duplicate": True,
                "tajweed_report": tajweed_report_view(fresh),
                "next_nonce": nonce_doc.get("value", "")}
    await _apply_ledger_doc(ledger_doc)
    # تقدم الموضع بشرط الموضع اللي بدأنا بيه بس، مش النونس:
    # نونس قديم بعد تحديث كان بيخلي الآية تتحسب والموضع واقف
    # مكانه فاللي بعدها تتلخبط. لو طلب تاني سبقنا الموضع ما
    # يرجعش للخلف والرد يبقى بالحالي.
    claimed = await db.users.update_one(
        {"_id": user["_id"],
         "position.surah": server_pos["surah"],
         "position.ayah": server_pos["ayah"],
         "position.khatma": server_pos.get("khatma", 1)},
        {"$set": {"nonce": {"value": next_nonce, "surah": nxt["surah"],
                            "ayah": nxt["ayah"],
                            "khatma": nxt.get("khatma", 1),
                            "issued_at": now()},
                  "position": nxt, "last_seen": now(),
                  "last_read_at": now()}},
    )
    if claimed.matched_count != 1:
        fresh_pos_doc = await db.users.find_one(
            {"_id": user["_id"]}, {"position": 1, "nonce": 1})
        if fresh_pos_doc:
            fresh_pos = fresh_pos_doc.get("position") or nxt
            if position_rank(fresh_pos) >= position_rank(nxt):
                nxt = fresh_pos
                next_nonce = (fresh_pos_doc.get("nonce") or {}).get(
                    "value", next_nonce)
    if gap > 0:
        # إتمامات الآيات اللي قبل الهدف ضاعت في الطريق (تحديث
        # إجباري/قطع/رفض مؤقت) والموضع قفز فوقها بالإتمام ده:
        # التطبيق عدّ صفحاتها محليًا فالمهمة باينة جاهزة، لكن
        # الخادم ما عندوش قيودها فيرفض الاستلام. ترقيع بصفر
        # جواهر لصفحات المهام بس: لا رصيد ولا خبرة ولا ترتيب
        # (الترتيب بيعد delta الموجب بس)، ولو الإتمام الحقيقي
        # وصل متأخر جواهره تتحسب وصفحته ما تتضاعفش.
        _cur = dict(server_pos)
        while position_rank(_cur) < position_rank(pos):
            try:
                await db.ledger.insert_one({
                    "username": user["_id"], "delta": 0,
                    "type": "reading", "backfilled": True,
                    "surah": _cur["surah"], "ayah": _cur["ayah"],
                    "khatma": _cur.get("khatma", 1),
                    "page_fraction": ayah_page_fraction(
                        _cur["surah"], _cur["ayah"]),
                    "engine": engine, "device_id": device_id,
                    "dedupe_key": _sys_key(
                        f"backfill:{user['_id']}:"
                        f"{_cur.get('khatma', 1)}:"
                        f"{_cur['surah']}:{_cur['ayah']}"),
                    "idempotency_key": _sys_key(
                        f"backfill:{user['_id']}:"
                        f"{_cur.get('khatma', 1)}:"
                        f"{_cur['surah']}:{_cur['ayah']}"),
                    "applied": True,
                    "created_at": now(),
                })
            except DuplicateKeyError:
                pass
            _cur = next_position(_cur)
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
    # تقدم تبرعات الأشخاص المعلقة + جلسة متابعة: فشل أي منهما
    # ما يبوّظش إتمامًا اتحسب خلاص، والمصالحة الدورية تكمل الناقص
    try:
        await _on_reading_completed(user, pos, awarded)
    except Exception as e:
        print(f"post-complete hooks failed: {type(e).__name__}", flush=True)
    fresh = await db.users.find_one({"_id": user["_id"]}, {"avatar_jpeg": 0})
    level, _ = level_of(reading_xp_of(fresh), settings, fresh.get("level_bonus", 0))
    extras = await _user_extras(fresh, settings)
    return {"awarded": awarded, "leaderboard_gems": awarded,
            "duplicate": False,
            "gems": fresh.get("gems", 0),
            "balance_gems": fresh.get("gems", 0),
            "reading_xp_gems": reading_xp_of(fresh),
            "daily_tasks": extras.get("daily_tasks"),
            "pending_donations": extras.get("pending_donations", []),
            "total_gems": fresh.get("total_gems", 0),
            "collected_reading_gems": fresh.get("total_gems", 0),
            "level": level, "next": nxt,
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
    _require_financial_indexes()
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
    # إنشاء بحالة وسيطة الأول، ثم خصم بقيد فريد، ثم تفعيل pending:
    # فشل إدخال ما يضيّعش جواهر، وانقطاع بعد الخصم تكمله المصالحة
    # بالتفعيل، وسباق طلبين يمسكه فهرس pending الواحد عند التفعيل
    # فيرجع خصم الخاسر مرة واحدة بقيد فريد.
    doc = {"username": user["_id"], "phone": phone,
           "amount_gems": body.amount_gems,
           "amount_egp": body.amount_gems // per_egp,
           "gems_per_egp": per_egp,
           "status": "creating", "created_at": now(),
           "decided_at": None, "decided_by": None}
    result = await db.withdrawals.insert_one(doc)
    doc["_id"] = result.inserted_id
    wid = str(result.inserted_id)
    paid_hold = await _debit_ledger_once(
        f"withdraw_hold:{wid}", user["_id"], body.amount_gems,
        {"type": "withdraw_hold", "withdrawal_id": wid,
         "created_at": now()})
    if not paid_hold:
        await db.withdrawals.delete_one(
            {"_id": doc["_id"], "status": "creating"})
        await db.ledger.delete_one(
            {"dedupe_key": _sys_key(f"withdraw_hold:{wid}"),
             "applied": False})
        raise HTTPException(422, "جواهرك مش مكفية مبلغ السحب ده")
    try:
        activated = await db.withdrawals.find_one_and_update(
            {"_id": doc["_id"], "status": "creating"},
            {"$set": {"status": "pending"}}, return_document=True)
    except DuplicateKeyError:
        activated = None
    if not activated:
        await _credit_once(
            f"withdraw_create_refund:{wid}", user["_id"],
            body.amount_gems,
            {"type": "withdraw_refund", "withdrawal_id": wid,
             "reason": "duplicate_pending", "created_at": now()})
        await db.withdrawals.delete_one(
            {"_id": doc["_id"], "status": "creating"})
        raise HTTPException(409, "عندك طلب سحب لسه بيتراجع، استنى لما يخلص")
    doc = activated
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
    ensure_not_banned(user)
    settings = await get_settings()
    rows = await db.withdrawals.find(
        {"username": user["_id"],
         "status": {"$in": ["pending", "approved", "rejected"]}}).sort(
        "created_at", -1).limit(50).to_list(50)
    return {"items": [withdrawal_view(w, settings) for w in rows]}


@app.get("/api/withdrawals/public")
async def public_withdrawals(user: dict = Depends(current_user)):
    # إثباتات السحب للمستخدمين المسجلين بس (مراجعة 1.0.54)،
    # ومن غير بريد/يوزر صاحب السحب: الاسم والمبلغ ووقته بس
    ensure_not_banned(user)
    settings = await get_settings()
    rows = await db.withdrawals.find({"status": "approved"}).sort("decided_at", -1).limit(50).to_list(50)
    users = {u["_id"]: u for u in await db.users.find(
        {"_id": {"$in": list({w["username"] for w in rows})}},
        {"display_name": 1, "name": 1, "username": 1}).to_list(50)}
    # الأدمن بس يقدر يضغط صاحب السحب ويفتح تفاصيله ويتحكم فيه
    # زي الترتيب (1.0.74)؛ المستخدم العادي من غير بريد زي ما هو
    is_admin = bool(user.get("is_admin")) or user["_id"] == ADMIN_EMAIL
    items = []
    for w in rows:
        if w["username"] not in users:
            continue  # سحب يتيم لحساب محذوف لا يظهر
        item = withdrawal_view(w, settings)
        if is_admin:
            item["username"] = w["username"]
        else:
            item.pop("username", None)
        item["display_name"] = display_name_of(users.get(w["username"], {"username": w["username"]}))
        items.append(item)
    return {"items": items}


# ---------------- الترتيب ----------------
_lb_cache: dict = {}  # period -> (expires_at, rows) كاش 5 ثواني للسرعة

@app.get("/api/leaderboard")
async def leaderboard(period: str = Query("daily"),
                      user: dict = Depends(current_user)):
    settings = await get_settings()
    if not settings["leaderboard_enabled"]:
        raise HTTPException(403, "الترتيب مقفول دلوقتي من الإدارة")
    ensure_not_banned(user)
    return await _leaderboard_board("reading", period, user, settings)


# ---------------- الإذاعة / الإشعارات ----------------

async def _notify(target: str, title: str, body: str, kind: str,
                  days: int = 30, about: str = "",
                  dedupe_key: str = "", extra: dict | None = None,
                  expires_at=None):
    """وثيقة إشعار موجهة؛ بمفتاح dedupe فريد الإعادة ما تعملش
    نسخة تانية أبدًا (فهرس unique على dedupe_key)."""
    created = now()
    # أقصى مدة لأي إشعار/إذاعة شهر (أحمد 2026-12-28) لتوفير
    # مساحة Mongo؛ الحساس المالي في دفتر القيود والسحب مش هنا
    cap = created + timedelta(days=30)
    expiry = expires_at or (created + timedelta(
        days=max(1, min(30, int(days or 30)))))
    if expiry > cap:
        expiry = cap
    doc = {"title": title, "body": body, "image_url": "", "link_url": "",
           "target_username": target, "about_username": about,
           "kind": kind, "created_at": created,
           "expires_at": expiry}
    if dedupe_key:
        doc["dedupe_key"] = dedupe_key
    if extra:
        doc.update({k: v for k, v in extra.items()
                    if k not in ("_id", "target_username")})
    for attempt in range(2):
        try:
            await db.broadcasts.insert_one(dict(doc))
            return True
        except DuplicateKeyError:
            return False
        except Exception as e:
            print(f"notify failed kind={kind} attempt={attempt}: {e}")
    return False


async def _notify_public(title: str, body: str, kind: str,
                         dedupe_key: str, extra: dict | None = None,
                         days: int = 7):
    """إذاعة عامة واحدة بمفتاح فريد، بلا بريد/username/نسبة/إجمالي."""
    return await _notify("", title, body, kind, days=days,
                         dedupe_key=dedupe_key, extra=extra)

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

def broadcast_view(b: dict, read: bool = False,
                   viewer: dict | None = None) -> dict:
    view = {
        "id": str(b["_id"]), "title": b.get("title", ""), "body": b.get("body", ""),
        "image_url": b.get("image_url", ""), "link_url": b.get("link_url", ""),
        "created_at": b["created_at"].isoformat() if b.get("created_at") else None,
        "expires_at": b["expires_at"].isoformat() if b.get("expires_at") else None,
        "target_username": (b.get("target_username") or None)
        if viewer and (viewer.get("is_admin")
                       or viewer.get("is_moderator")) else None,
        "kind": b.get("kind") or "",
        "about_username": (b.get("about_username") or "")
        if viewer and (viewer.get("is_admin")
                       or viewer.get("is_moderator")) else "",
        "read": read,
    }
    # حقول منظمة لإشعارات 1.0.73 (فائز/تبرع/تشجيع/دعم/متابعة):
    # التطبيق يصيغ منها، ومفيهاش بريد ولا نسبة ولا إجمالي فترة
    for k in ("dedupe_key", "period", "rank", "reward_gems", "display_name",
              "donation_id", "amount_gems", "required_pages", "task_id",
              "board", "supporter_name", "follower_name", "apples",
              "from_surah", "from_ayah", "to_surah", "to_ayah",
              "duration_minutes", "avatar_url"):
        if b.get(k) is not None:
            view[k] = b[k]
    return view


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
    items = [broadcast_view(b, str(b["_id"]) in read_ids, user) for b in rows]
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
    avail, inbox, pending, extras = await asyncio.gather(
        withdraw_availability(user, settings),
        _broadcast_items(user, settings),
        pending_count(),
        _user_extras(user, settings))
    # التقرير ما يسافرش مع poll كل كام ثانية؛ رد إتمام الآية
    # و/api/me بيحدثوه، والحساب مربوط بجهاز واحد.
    out = {"me": {**public_user(user, settings), **avail, **extras,
                  "child_lock": _child_lock_view(user)},
           "broadcasts": inbox, "admin_pending_withdrawals": pending,
           "pending_donations": extras.get("pending_donations", []),
           "outgoing_donations": extras.get("outgoing_donations", [])}
    perms = user.get("permissions") or []
    if user.get("is_admin") or "donations" in perms:
        out["admin_pending_donations"] = await db.donations.count_documents(
            {"kind": "person", "status": "pending"})
        rows = await db.donations.find(
            {"kind": "person",
             "status": {"$in": ["pending", "completed", "refunded",
                                "cancelled", "expired"]}}).sort(
            "created_at", -1).limit(20).to_list(20)
        out["admin_donation_notifications"] = [
            await _donation_admin_view(r) for r in rows]
    return out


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
    if _is_family_profile(target):
        raise HTTPException(
            422, "الحساب العائلي الإضافي ما يبقاش مشرف ولا أدمن، "
                 "الصلاحيات على الحساب الرئيسي بس")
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

# ---------------- تلخيص دفتر القيود الشهري (أحمد 1.0.74) ----------------
# القيود القديمة تتلخص في مستند واحد لكل مستخدم وشهر ونوع في
# ledger_monthly_summaries وبعدين تتمسح تفاصيلها، فالمساحة تقل
# جدًا وحق كل واحد يفضل: الرصيد و«كل اللي جمعه» وعدد الآيات
# من الملخص، ومفاتيح منع التكرار محفوظة فيه فمفيش صرف مزدوج،
# ومواضع آيات القراءة محفوظة كمجاميع مضغوطة فآية اتلخصت ما
# تتحسبش تاني لو اتقرأت بعد التلخيص. الملخص بيتبني pending
# الأول ومش بيتحسب، التفاصيل تتمسح، وبعدين يبقى active؛ أي
# انقطاع في النص يكمل من نفس الملخص في التشغيل اللي بعده
# بلا فقد وبلا مضاعفة. القيود غير المطبقة ما تتلخصش أبدًا.

def _ayah_global_index(surah, ayah):
    try:
        surah, ayah = int(surah), int(ayah)
    except (TypeError, ValueError):
        return None
    if surah not in AYAH_COUNTS or not (1 <= ayah <= AYAH_COUNTS[surah]):
        return None
    return sum(AYAH_COUNTS[s] for s in range(1, surah)) + ayah - 1


def _ranges_from_indices(indices) -> list:
    ranges = []
    for idx in sorted(set(indices)):
        if ranges and idx == ranges[-1][1] + 1:
            ranges[-1][1] = idx
        else:
            ranges.append([idx, idx])
    return ranges


def _merge_ranges(all_ranges) -> list:
    flat = sorted([list(r) for r in all_ranges if r and len(r) == 2])
    merged = []
    for start, end in flat:
        if merged and start <= merged[-1][1] + 1:
            merged[-1][1] = max(merged[-1][1], end)
        else:
            merged.append([int(start), int(end)])
    return merged


def _in_ranges(ranges, idx) -> bool:
    if idx is None or not ranges:
        return False
    starts = [r[0] for r in ranges]
    pos = bisect.bisect_right(starts, idx) - 1
    return pos >= 0 and ranges[pos][0] <= idx <= ranges[pos][1]


async def _reading_summary_ranges(usernames=None) -> dict:
    """مواضع الآيات المتلخصة: {(مستخدم, ختمة): مجاميع مدمجة}."""
    if db is None:
        return {}
    query = {"status": "active", "type": "reading"}
    if usernames is not None:
        query["username"] = {"$in": list(usernames)}
    out = {}
    try:
        async for s in db.ledger_monthly_summaries.find(
                query, {"username": 1, "khatma": 1, "ayah_ranges": 1}):
            key = (s.get("username"), int(s.get("khatma") or 1))
            out.setdefault(key, []).extend(s.get("ayah_ranges") or [])
    except Exception:
        return {}
    return {k: _merge_ranges(v) for k, v in out.items()}


async def _ledger_summary_totals(usernames: list) -> dict:
    out = {name: {"reading_total_gems": 0, "reading_ayahs": 0,
                  "non_reading_net_gems": 0} for name in usernames}
    if db is None or not usernames:
        return out
    try:
        async for s in db.ledger_monthly_summaries.find(
                {"status": "active",
                 "username": {"$in": list(usernames)}}):
            slot = out.get(s.get("username"))
            if slot is None:
                continue
            if s.get("type") == "reading":
                slot["reading_total_gems"] += int(
                    s.get("reading_total_gems") or 0)
                slot["reading_ayahs"] += int(s.get("reading_ayahs") or 0)
            else:
                slot["non_reading_net_gems"] += int(
                    s.get("net_delta") or 0)
    except Exception:
        pass
    return out


def _month_key_and_bounds(dt):
    local = _aware(dt).astimezone(CAIRO)
    start_local = local.replace(day=1, hour=0, minute=0, second=0,
                                microsecond=0)
    if start_local.month == 12:
        end_local = start_local.replace(year=start_local.year + 1, month=1)
    else:
        end_local = start_local.replace(month=start_local.month + 1)
    return (f"{start_local.year:04d}-{start_local.month:02d}",
            start_local.astimezone(timezone.utc),
            end_local.astimezone(timezone.utc))


def _ledger_compaction_cutoff(detail_months: int, moment=None):
    """بداية أقدم شهر يفضل بالتفصيل بتوقيت مصر."""
    detail_months = max(2, min(120, int(detail_months or 3)))
    local = (moment or now()).astimezone(CAIRO).replace(
        day=1, hour=0, minute=0, second=0, microsecond=0)
    total = local.year * 12 + (local.month - 1) - (detail_months - 1)
    year, month = divmod(total, 12)
    return local.replace(year=year, month=month + 1).astimezone(
        timezone.utc)


async def _finish_pending_ledger_summaries() -> int:
    """يكمل ملخصات pending بعد انقطاع: يمسح تفاصيلها الباقية
    وبعدين يفعّلها، فلا فقد ولا مضاعفة."""
    done = 0
    async for s in db.ledger_monthly_summaries.find(
            {"status": "pending"}):
        source_ids = s.get("source_ids") or []
        if source_ids:
            await db.ledger.delete_many({"_id": {"$in": source_ids}})
        await db.ledger_monthly_summaries.update_one(
            {"_id": s["_id"], "status": "pending"},
            {"$set": {"status": "active", "activated_at": now()},
             "$unset": {"source_ids": ""}})
        done += 1
    return done


async def _compact_ledger_once(moment=None) -> dict:
    """يلخص قيود الشهور الأقدم من مدة التفصيل ويمسح تفاصيلها.

    أمان الفلوس: قيد غير مطبق ما يدخلش، قراءة مكررة لنفس الآية
    ما تتحسبش في الملخص، ومفاتيح منع التكرار بتتنقل للملخص.
    الشهور بتتعالج من الأقدم للأحدث عشان أول قيد للآية هو اللي
    يتحسب زي الترتيب والمصالحة بالضبط."""
    if db is None:
        return {"enabled": False, "compacted": 0, "summaries": 0}
    settings = await get_settings()
    if not settings.get("ledger_compaction_enabled", True):
        return {"enabled": False, "compacted": 0, "summaries": 0}
    finished = await _finish_pending_ledger_summaries()
    cutoff = _ledger_compaction_cutoff(
        settings.get("ledger_detail_months", 3), moment)
    query = {"created_at": {"$lt": cutoff},
             "applied": {"$nin": [False, "applying"]}}
    docs = await db.ledger.find(query).sort(
        [("created_at", 1), ("_id", 1)]).to_list(200000)
    if not docs:
        return {"enabled": True, "compacted": 0,
                "summaries": finished, "cutoff": cutoff.isoformat()}
    # آيات اتحسبت قبل كده: ملخصات نشطة + قيود تفصيلية أقدم من
    # أول قيد في الدفعة دي لنفس المستخدم، عشان المكرر ما يدخلش
    summary_ranges = await _reading_summary_ranges()
    seen_ayahs = set()
    groups: dict = {}
    for doc in docs:
        created = _aware(doc.get("created_at"))
        if created is None:
            continue
        month, month_start, month_end = _month_key_and_bounds(created)
        typ = str(doc.get("type") or "other")
        khatma = int(doc.get("khatma") or 1) if typ == "reading" else None
        key = (doc.get("username"), month, typ, khatma)
        group = groups.setdefault(key, {
            "username": doc.get("username"), "month": month,
            "month_start": month_start, "month_end": month_end,
            "type": typ, "khatma": khatma, "docs": []})
        group["docs"].append(doc)
    compacted = summaries = 0
    for key in sorted(groups, key=lambda k: (k[1], str(k[0]), k[2])):
        group = groups[key]
        gdocs = group["docs"]
        source_ids = [d["_id"] for d in gdocs]
        batch = hashlib.sha256(
            ",".join(str(i) for i in source_ids).encode()).hexdigest()[:20]
        summary_id = (f"{group['username']}|{group['month']}|"
                      f"{group['type']}|{group['khatma'] or ''}|{batch}")
        existing = await db.ledger_monthly_summaries.find_one(
            {"_id": summary_id})
        if existing and existing.get("status") == "active":
            await db.ledger.delete_many({"_id": {"$in": source_ids}})
            compacted += len(source_ids)
            continue
        dedupe_keys, idempotency_keys = [], []
        net_delta = reading_total = reading_ayahs = 0
        donation_piasters = 0
        ayah_indices = []
        for doc in gdocs:
            for field, bucket in (("dedupe_key", dedupe_keys),
                                  ("idempotency_key", idempotency_keys)):
                value = doc.get(field)
                if isinstance(value, str) and value:
                    bucket.append(value)
            delta = int(doc.get("delta") or 0)
            if group["type"] == "reading":
                if (delta > 0 and doc.get("backfilled") is not True):
                    idx = _ayah_global_index(doc.get("surah"),
                                             doc.get("ayah"))
                    ayah_key = (group["username"], group["khatma"],
                                idx if idx is not None
                                else f"doc:{doc['_id']}")
                    ranges = summary_ranges.get(
                        (group["username"], group["khatma"]), [])
                    if ayah_key in seen_ayahs or _in_ranges(ranges, idx):
                        continue
                    seen_ayahs.add(ayah_key)
                    reading_total += delta
                    reading_ayahs += 1
                    if idx is not None:
                        ayah_indices.append(idx)
            else:
                net_delta += delta
                if group["type"] == "donation_program":
                    snap = doc.get("amount_piasters_at_donation")
                    if snap is not None:
                        donation_piasters += int(snap)
        summary = {
            "_id": summary_id, "username": group["username"],
            "month": group["month"],
            "month_start": group["month_start"],
            "month_end": group["month_end"],
            "type": group["type"], "status": "pending",
            "source_ids": source_ids, "source_count": len(gdocs),
            "net_delta": net_delta,
            "reading_total_gems": reading_total,
            "reading_ayahs": reading_ayahs,
            "ayah_ranges": _ranges_from_indices(ayah_indices),
            "dedupe_keys": sorted(set(dedupe_keys)),
            "idempotency_keys": sorted(set(idempotency_keys)),
            "donation_piasters": donation_piasters,
            "created_at": now(),
        }
        if group["khatma"] is not None:
            summary["khatma"] = group["khatma"]
        if existing:
            await db.ledger_monthly_summaries.update_one(
                {"_id": summary_id}, {"$set": summary})
        else:
            try:
                await db.ledger_monthly_summaries.insert_one(summary)
            except DuplicateKeyError:
                pass
        await db.ledger.delete_many({"_id": {"$in": source_ids}})
        await db.ledger_monthly_summaries.update_one(
            {"_id": summary_id, "status": "pending"},
            {"$set": {"status": "active", "activated_at": now()},
             "$unset": {"source_ids": ""}})
        # حدّث مجاميع الآيات عشان الشهر اللي بعده ما يضاعفش
        if ayah_indices:
            rkey = (group["username"], group["khatma"])
            summary_ranges[rkey] = _merge_ranges(
                summary_ranges.get(rkey, [])
                + _ranges_from_indices(ayah_indices))
        compacted += len(source_ids)
        summaries += 1
    return {"enabled": True, "compacted": compacted,
            "summaries": summaries + finished,
            "cutoff": cutoff.isoformat()}


def _reading_ledger_match(usernames=None) -> dict:
    """قيد قراءة حقيقي قابل للعدّ في الرصيد و«كل اللي جمعه»
    والترتيب بنفس التعريف في كل حتة (1.0.74): موجب، مش ترقيع
    صفر، ومطبق فعلًا على الرصيد. قيود قبل نظام applied ما
    فيهاش الحقل أصلًا وكانت مطبقة تاريخيًا فتتحسب؛ قيد
    applied=False أو applying لسه ما حرّكش رصيد فما يتحسبش
    لحد ما المصالحة تطبقه، وإلا الأدمن والترتيب يسبقوا الرصيد."""
    match = {"type": "reading", "delta": {"$gt": 0},
             "backfilled": {"$ne": True},
             "applied": {"$nin": [False, "applying"]}}
    if usernames is not None:
        match["username"] = {"$in": list(usernames)}
    return match


async def _deduped_reading_rows(usernames=None, start=None, end=None):
    """قيود قراءة بلا تكرار آية: أول قيد حقيقي لكل
    (مستخدم، ختمة، سورة، آية) هو اللي يتحسب، وأي قيد تاني
    لنفس الآية (قديم بلا dedupe_key + جديد، أو إعادة بعد
    تحديث/إعادة تثبيت) ما يضاعفش لا رصيد ولا إجمالي ولا
    ترتيب. ترشيح الفترة بعد إزالة التكرار عالميًا، فقيد
    مكرر النهاردة لآية اتحسبت الشهر اللي فات ما يدخلش
    ترتيب النهاردة. قيد قديم بلا سورة/آية يتحسب لوحده."""
    pipeline = [
        {"$match": _reading_ledger_match(usernames)},
        {"$sort": {"created_at": 1, "_id": 1}},
        {"$group": {
            "_id": {"username": "$username",
                    "khatma": {"$ifNull": ["$khatma", 1]},
                    "surah": {"$ifNull": ["$surah", "$_id"]},
                    "ayah": {"$ifNull": ["$ayah", 0]}},
            "delta": {"$first": "$delta"},
            "duration_ms": {"$first": "$duration_ms"},
            "accuracy": {"$first": "$accuracy"},
            "created_at": {"$first": "$created_at"},
            "ledger_id": {"$first": "$_id"}}},
    ]
    rows = []
    try:
        async for r in db.ledger.aggregate(pipeline):
            key = r.get("_id") or {}
            rows.append({
                "username": key.get("username"),
                "khatma": key.get("khatma"),
                "surah": key.get("surah"), "ayah": key.get("ayah"),
                "delta": int(r.get("delta") or 0),
                "duration_ms": r.get("duration_ms"),
                "accuracy": r.get("accuracy"),
                "created_at": _aware(r.get("created_at")),
                "ledger_id": str(r.get("ledger_id") or "")})
    except Exception:
        rows = []
        seen = set()
        cursor = db.ledger.find(
            _reading_ledger_match(usernames)).sort(
            [("created_at", 1), ("_id", 1)])
        async for r in cursor:
            surah, ayah = r.get("surah"), r.get("ayah")
            key = (r.get("username"), int(r.get("khatma") or 1),
                   surah if surah else str(r.get("_id")),
                   ayah if ayah else 0)
            if key in seen:
                continue
            seen.add(key)
            rows.append({
                "username": r.get("username"),
                "khatma": key[1], "surah": surah, "ayah": ayah,
                "delta": int(r.get("delta") or 0),
                "duration_ms": r.get("duration_ms"),
                "accuracy": r.get("accuracy"),
                "created_at": _aware(r.get("created_at")),
                "ledger_id": str(r.get("_id"))})
    # آية اتلخصت قبل كده وقيدها التفصيلي رجع (إعادة قراءة بعد
    # التلخيص) ما تتحسبش تاني لا رصيد ولا ترتيب ولا تحليل
    _ranges = await _reading_summary_ranges(usernames)
    if _ranges:
        rows = [r for r in rows if not _in_ranges(
            _ranges.get((r["username"], int(r.get("khatma") or 1)), []),
            _ayah_global_index(r.get("surah"), r.get("ayah")))]
    if start is not None or end is not None:
        rows = [r for r in rows if r["created_at"] is not None
                and (start is None or r["created_at"] >= _aware(start))
                and (end is None or r["created_at"] < _aware(end))]
    rows.sort(key=lambda r: (r["created_at"] or now(),
                             r["ledger_id"]))
    return rows


async def _ledger_reading_totals(usernames: list) -> dict:
    """مصالحة رصيد وإجمالي من دفتر القيود (1.0.74):
    reading_total = قراءة حقيقية بلا تكرار آية،
    ledger_balance = نفس القراءة بلا تكرار + صافي كل القيود
    التانية المطبقة (مهام/أدمن/تبرع/سحب/توزيع...).
    كده رصيد 84 ألف ما يبانش 71 ألف في الأدمن عشان قيد
    مكرر أو قيد لسه ما اتطبقش أو ترقيع صفر اتعدّ غلط."""
    out = {name: {"reading_total_gems": 0, "reading_ayahs": 0,
                  "ledger_balance_gems": 0,
                  "non_reading_net_gems": 0} for name in usernames}
    if not usernames:
        return out
    for r in await _deduped_reading_rows(usernames=usernames):
        slot = out.get(r["username"])
        if slot is not None:
            slot["reading_total_gems"] += r["delta"]
            slot["reading_ayahs"] += 1
    async for r in db.ledger.aggregate([
            {"$match": {"username": {"$in": usernames},
                        "type": {"$ne": "reading"},
                        "applied": {"$nin": [False, "applying"]}}},
            {"$group": {"_id": "$username",
                        "net": {"$sum": "$delta"}}}]):
        if r["_id"] in out:
            out[r["_id"]]["non_reading_net_gems"] = int(
                r.get("net") or 0)
    # الملخصات الشهرية جزء من الدفتر: قراءتها وصافي قيودها
    # يضافوا فوق التفاصيل الباقية فالرصيد ما ينقصش بعد التلخيص
    for name, extra in (await _ledger_summary_totals(usernames)).items():
        slot = out.get(name)
        if slot is None:
            continue
        slot["reading_total_gems"] += extra["reading_total_gems"]
        slot["reading_ayahs"] += extra["reading_ayahs"]
        slot["non_reading_net_gems"] += extra["non_reading_net_gems"]
    for slot in out.values():
        slot["ledger_balance_gems"] = (
            slot["reading_total_gems"]
            + slot["non_reading_net_gems"])
    return out


def _apply_ledger_totals(view: dict, user: dict, totals: dict,
                         settings: dict) -> dict:
    """عرض أدمن مصالح من الدفتر، لفوق بس: لو الدفتر بيقول
    الرصيد 84 ألف والمخزن 71 ألف يظهر 84 ألف فورًا (والمصالحة
    في Mongo تثبته)، ولو المخزن أكبر من الدفتر عشان قيد قديم
    ناقص ما ناخدش من المستخدم حقه وننزّله. نفس القاعدة
    لـ«كل اللي جمعه» والخبرة والليفل."""
    stored_gems = int(user.get("gems") or 0)
    stored_total = int(user.get("total_gems") or 0)
    reading_total = int(totals.get("reading_total_gems") or 0)
    ledger_balance = int(totals.get("ledger_balance_gems") or 0)
    balance = max(stored_gems, ledger_balance)
    collected = max(stored_total, reading_total,
                    reading_xp_of(user))
    view["stored_gems"] = stored_gems
    view["stored_total_gems"] = stored_total
    view["reading_total_gems"] = reading_total
    view["reading_ayahs_total"] = int(totals.get("reading_ayahs") or 0)
    view["ledger_balance_gems"] = ledger_balance
    view["non_reading_net_gems"] = int(
        totals.get("non_reading_net_gems") or 0)
    view["gems"] = balance
    view["balance_gems"] = balance
    view["egp"] = egp_of(balance, settings)
    view["total_gems"] = collected
    view["collected_reading_gems"] = collected
    view["reading_xp_gems"] = collected
    level, progress = level_of(collected, settings,
                               user.get("level_bonus", 0))
    view["level"] = level
    view["level_progress_gems"] = progress
    view["gems_mismatch"] = bool(
        stored_gems != ledger_balance
        or stored_total != reading_total)
    view["balance_reconciled_gems"] = balance - stored_gems
    return view


@app.get("/api/admin/stats")
async def admin_stats(user: dict = Depends(admin_user)):
    settings = await get_settings()
    local = now().astimezone(CAIRO)
    today_start = cairo_day_start()
    month_start = local.replace(day=1, hour=0, minute=0, second=0, microsecond=0).astimezone(timezone.utc)
    # الأسبوع جمعة→خميس بتوقيت مصر زي مكافآت الترتيب بالظبط
    _fri = (local.weekday() - 4) % 7
    week_start = (local - timedelta(days=_fri)).replace(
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
        # نفس تعريف الترتيب والمصالحة: قراءة حقيقية مطبقة بلا
        # تكرار آية وبلا ترقيع، فإجمالي الأدمن ما يختلفش عن
        # مجموع ترتيب الفترة ولا عن رصيد الناس.
        return await _reading_total_between(since, None)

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
    extra = await _admin_stats_extra(settings, today_start, week_start,
                                     month_start)
    return {
        **extra,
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
               {"display_name": {"$regex": re.escape(term), "$options": "i"}},
               {"ban_reason": {"$regex": re.escape(term), "$options": "i"}}]
        if term.isdigit():
            ors.append({"user_id": int(term)})
            # بحث جزئي برقم الـID (123 يلاقي 1234)
            ors.append({"$expr": {"$regexMatch": {
                "input": {"$toString": "$user_id"},
                "regex": re.escape(term)}}})
        query["$or"] = ors
    limit = 500 if banned else 50
    sort_key = "banned_at" if banned else "created_at"
    rows = await db.users.find(query, {"avatar_jpeg": 0,
                                       "device_public_key": 0,
                                       "bound_device": 0}).sort(
        [(sort_key, -1), ("created_at", -1)]).limit(limit).to_list(limit)
    totals = await _ledger_reading_totals([u["_id"] for u in rows])
    items = []
    for u in rows:
        view = _apply_ledger_totals(public_user(u, settings), u,
                                    totals.get(u["_id"], {}), settings)
        view["device_accounts_count"] = await db.device_accounts.count_documents(
            {"device_hash": _device_hash(u.get("bound_device") or "")}) \
            if u.get("bound_device") else 0
        items.append(view)
    return {"items": items}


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
    _totals = await _ledger_reading_totals([target["_id"]])
    detail = _apply_ledger_totals(public_user(target, settings), target,
                                  _totals.get(target["_id"], {}), settings)
    detail["device_ids"] = target.get("device_ids", [])
    # كلمة سر قفل الأطفال للأدمن الحقيقي بس (أحمد 2026-12-28)
    # عشان يقولها لصاحبها لو نسيها وتواصل معاه واتساب ببريده
    # والID؛ المشرف ما يشوفهاش.
    if user.get("is_admin"):
        detail["child_lock_pin"] = str(target.get("child_lock_pin") or "")
        detail["child_lock_disabled"] = bool(
            target.get("child_lock_disabled"))
        _remote_locked = target.get("child_lock_remote_locked")
        detail["child_lock_remote_locked"] = (
            bool(_remote_locked) if _remote_locked is not None else None)
        detail["child_lock_device_locked"] = bool(
            target.get("child_lock_device_locked"))
        detail["child_lock_device_has_pin"] = bool(
            target.get("child_lock_device_has_pin"))
        _reported = target.get("child_lock_device_reported_at")
        detail["child_lock_device_reported_at"] = (
            _reported.isoformat() if _reported else None)
    detail["is_moderator"] = bool(target.get("is_moderator")) \
        and not _is_family_profile(target)
    detail["permissions"] = ([] if _is_family_profile(target)
                             else list(target.get("permissions") or []))
    # حالة الحسابات العائلية في تفاصيل المستخدم: المنحة والحد
    # وقائمة العيلة، سواء فتحت الرئيسي أو أي إضافي منهم
    detail["family_profiles"] = await _family_state_view(target, settings)
    detail["last_seen"] = target["last_seen"].isoformat() if target.get("last_seen") else None
    detail["device_accounts_count"] = await db.device_accounts.count_documents(
        {"device_hash": _device_hash(target.get("bound_device") or "")}) \
        if target.get("bound_device") else 0
    detail.update(await _user_extras(target, settings))
    detail["ledger"] = [{
        "delta": r["delta"], "type": r["type"], "surah": r.get("surah"), "ayah": r.get("ayah"),
        "reason": r.get("reason", ""),
        "created_at": r["created_at"].isoformat() if r.get("created_at") else None,
    } for r in ledger]
    detail["withdrawals"] = [withdrawal_view(w, settings, admin=True) for w in withdrawals]
    return detail


class AdminChildLockIn(BaseModel):
    action: str = Field(max_length=20)
    pin: str = Field(default="", max_length=6)


@app.post("/api/admin/users/{username}/child-lock")
async def admin_child_lock(username: str, body: AdminChildLockIn,
                           user: dict = Depends(admin_user)):
    """لوحة القفل في تفاصيل أي مستخدم (أحمد 2026-12-28):
    الأدمن الحقيقي بس يقفل التطبيق على المستخدم من عنده ويفتحه
    في أي وقت، ويغيّر كلمة السر، ويعطّل القفل لشخص محدد أو
    يشيله من عنده خالص. الأمر يوصل جهاز المستخدم مع الاستطلاع
    (كل 4 ثواني وهو فاتح التطبيق). كلمة السر ما تتسجلش في لوج."""
    if not user.get("is_admin"):
        raise HTTPException(403, "لوحة القفل للأدمن الحقيقي بس")
    target_id = await _resolve_user_id(username)
    target = await db.users.find_one({"_id": target_id})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    action = (body.action or "").strip()
    pin_version = int(target.get("child_lock_pin_version") or 0)
    remote_version = int(target.get("child_lock_remote_version") or 0)
    updates: dict = {}
    if action == "lock":
        updates = {"child_lock_remote_locked": True,
                   "child_lock_remote_version": remote_version + 1,
                   "child_lock_disabled": False}
    elif action == "unlock":
        updates = {"child_lock_remote_locked": False,
                   "child_lock_remote_version": remote_version + 1}
    elif action == "set_pin":
        pin = (body.pin or "").strip()
        if len(pin) != 6 or not pin.isdigit():
            raise HTTPException(422, "كلمة سر القفل لازم 6 أرقام")
        updates = {"child_lock_pin": pin,
                   "child_lock_pin_version": pin_version + 1,
                   "child_lock_pin_updated_at": now()}
    elif action == "disable":
        # تعطيل لشخص محدد: الأيقونة تختفي والقفل يتفك فورًا
        updates = {"child_lock_disabled": True,
                   "child_lock_remote_locked": False,
                   "child_lock_remote_version": remote_version + 1}
    elif action == "enable":
        updates = {"child_lock_disabled": False,
                   "child_lock_remote_version": remote_version + 1}
    elif action == "remove":
        # شيل القفل خالص: كلمة السر تتمسح والقفل يتفك، والمستخدم
        # يقدر يعيّن كلمة سر جديدة بعدين لو عايز
        updates = {"child_lock_pin": "",
                   "child_lock_pin_version": pin_version + 1,
                   "child_lock_pin_updated_at": now(),
                   "child_lock_remote_locked": False,
                   "child_lock_remote_version": remote_version + 1,
                   "child_lock_disabled": False}
    else:
        raise HTTPException(422, "إجراء القفل ده مش معروف")
    await db.users.update_one({"_id": target_id}, {"$set": updates})
    # اللوج بالإجراء بس، من غير كلمة السر نهائيًا
    await log_event(target_id, "admin_child_lock",
                    action=action, by=user["_id"])
    fresh = await db.users.find_one({"_id": target_id}) or {}
    _remote_locked = fresh.get("child_lock_remote_locked")
    return {
        "ok": True,
        "child_lock_pin": str(fresh.get("child_lock_pin") or ""),
        "child_lock_disabled": bool(fresh.get("child_lock_disabled")),
        "child_lock_remote_locked": (
            bool(_remote_locked) if _remote_locked is not None else None),
        "child_lock_device_locked": bool(
            fresh.get("child_lock_device_locked")),
        "child_lock_device_has_pin": bool(
            fresh.get("child_lock_device_has_pin")),
    }


@app.post("/api/admin/users/{username}/ban")
async def admin_ban(username: str, body: BanIn, user: dict = Depends(admin_user)):
    target_id = await _resolve_user_id(username)
    if target_id == user["_id"]:
        raise HTTPException(422, "مش هتحظر نفسك يا أدمن")
    target = await db.users.find_one(
        {"_id": target_id},
        {"is_admin": 1, "email": 1, "deleting": 1,
         "is_family_profile": 1})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    # إضافي الأدمن نفسه يتحظر عادي؛ المحمي هو الرئيسي الأدمن بس
    if (target.get("is_admin") and not _is_family_profile(target)) \
            or target_id == ADMIN_EMAIL:
        raise HTTPException(422, "حساب الأدمن ما يتحظرش")
    if target.get("deleting"):
        raise HTTPException(
            409, "الحساب ده في نص حذف، كمّل الحذف من تفاصيل المستخدم")
    reason = (body.ban_reason or body.reason or "").strip()[:500] \
        if body.banned else ""
    if body.banned:
        update = {"$set": {"banned": True, "ban_reason": reason,
                           "banned_at": now(), "banned_by": user["_id"]}}
    else:
        update = {"$set": {"banned": False, "ban_reason": "",
                           "unbanned_at": now(), "unbanned_by": user["_id"]},
                  "$unset": {"banned_at": "", "banned_by": ""}}
    result = await db.users.update_one(
        {"_id": target_id, "is_admin": {"$ne": True},
         "deleting": {"$ne": True}}, update)
    if result.matched_count == 0:
        raise HTTPException(404, "المستخدم ده مش موجود")
    await log_event(target_id, "admin_ban" if body.banned else "admin_unban",
                    by=user["_id"], reason=reason)
    _lb_cache.clear()
    await _notify(target_id,
                  "حسابك اتوقف" if body.banned else "حسابك رجع يشتغل",
                  "حسابك موقوف من الإدارة، كلّم الدعم لو شايف إن ده غلط."
                  if body.banned else
                  "تم فك الحظر عن حسابك، تقدر تكمل قراءتك دلوقتي.",
                  "admin_ban")
    settings = await get_settings()
    fresh = await db.users.find_one({"_id": target_id},
                                    {"avatar_jpeg": 0,
                                     "device_public_key": 0})
    return {"ok": True, "username": target_id, "banned": body.banned,
            "ban_reason": reason,
            "user": public_user(fresh, settings) if fresh else None}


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
    # قيود مالية (تبرع/مكافأة/توزيع/تشجيع) ما تتمسحش بحذف
    # مستخدم؛ تتجهل هويتها عشان الإجماليات التاريخية ما تتغيرش
    # وحساب جديد بنفس البريد ما يرثهاش
    _financial = ["donation_program", "donation_completed",
                  "donation_refund", "donation_person_hold",
                  "leaderboard_reward", "memorization_reward",
                  "gem_distribution", "encouragement_completed",
                  "encouragement_refund", "encouragement_hold"]
    await update_many(
        "ledger_financial_anonymized", db.ledger,
        {"username": target_id, "type": {"$in": _financial}},
        {"$set": {"username": "deleted:" + _device_hash(target_id)[:16]}})
    await delete_many("ledger", db.ledger,
                      {"username": target_id,
                       "type": {"$nin": _financial}})
    # ملخصات دفتر القيود زي القيود نفسها: المالية تتجهل هويتها
    # عشان الإجماليات التاريخية ما تتغيرش، والباقي يتمسح
    await update_many(
        "ledger_summaries_anonymized", db.ledger_monthly_summaries,
        {"username": target_id, "type": {"$in": _financial}},
        {"$set": {"username": "deleted:" + _device_hash(target_id)[:16]}})
    await delete_many("ledger_summaries", db.ledger_monthly_summaries,
                      {"username": target_id,
                       "type": {"$nin": _financial}})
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
    # مجموعات 1.0.73: لوج/تفاح/متابعة/روابط جهاز/مهام/دعم تتمسح،
    # والالتزامات المالية المعلقة (تبرع/تشجيع) ما تختفيش صامتًا:
    # ترجع لصاحبها أو تفضل لحد حسمها بقرار أدمن (انظر المساعد)
    counts.update(await _delete_user_73_data(target_id))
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
    if not user.get("is_admin") or _is_family_profile(user):
        raise HTTPException(403, "حذف المستخدم للأدمن بس")
    confirm_email = body.confirm_email.strip().lower()
    target_id = await _resolve_user_id(username)
    if "@" not in target_id:
        raise HTTPException(422, "تأكيد البريد مش مطابق للمستخدم")
    if target_id == user["_id"] or target_id == ADMIN_EMAIL:
        raise HTTPException(422, "مش هتحذف حساب الأدمن")

    async with _account_mutation_lock:
        target = await db.users.find_one({"_id": target_id})
        # تأكيد الحذف: الرئيسي ببريده، والإضافي العائلي ببريد
        # رئيسيه + ID الإضافي نفسه (بريده نفس بريد الرئيسي)
        expected_confirm = (_family_owner_id(target) if target
                            else target_id.split("~family")[0])
        if confirm_email != expected_confirm:
            raise HTTPException(422, "تأكيد البريد مش مطابق للمستخدم")
        if target:
            if (target.get("is_admin")
                    and not _is_family_profile(target)) \
                    or target_id == ADMIN_EMAIL:
                raise HTTPException(422, "مش هتحذف حساب الأدمن")
            if not _is_family_profile(target):
                # الرئيسي ما يتحذفش ولسه عنده حسابات عائلية
                # إضافية، عشان ما تفضلش يتيمة بلا صاحب منحة؛
                # الإضافيين يتحذفوا الأول واحد واحد من الأدمن
                extras = await db.users.count_documents(
                    {"family_owner": target_id,
                     "is_family_profile": True})
                if extras:
                    raise HTTPException(
                        422, "الحساب الرئيسي ده عنده حسابات عائلية "
                             "إضافية، احذف الإضافيين الأول وبعدين "
                             "احذف الرئيسي")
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
            "deleted_email": expected_confirm,
            "deleted_username": target_id,
            "deleted_user_id": body.expected_user_id,
            "already_deleted": target is None,
            "device_released": True,
            "id_reused": False,
            "deleted_withdrawal_ids": deleted_withdrawal_ids,
            "deleted_counts": {**counts, "users": deleted_user},
        }


@app.post("/api/admin/users/{username}/gems")
async def admin_gems(username: str, body: GemsIn, user: dict = Depends(admin_user)):
    """إضافة/خصم أدمن وشحن يدوي: رصيد سحب فقط، لا خبرة ولا ليفل
    ولا ترتيب. مفتاح منع تكرار العميل لو اتبعت، ولو ما اتبعتش
    الخادم بيولّد مفتاحًا فريدًا آمنًا فالشحن ما يحرّكش الرصيد
    وبعدين يقع بـ500 تصادم. الخصم الشرطي بالرصيد هو المطالبة
    نفسها بعلامة قيد، فالمصالحة ما تخصمش تاني ولا بالسالب."""
    _require_financial_indexes()
    settings = await get_settings()
    target_id = await _resolve_user_id(username)
    if body.delta == 0:
        raise HTTPException(422, "العدد لازم يكون غير الصفر")
    if abs(body.delta) > 1_000_000_000_000:
        raise HTTPException(422, "العدد ضخم قوي")
    target = await db.users.find_one({"_id": target_id}, {"_id": 1})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    client_key = body.idempotency_key.strip()
    dedupe = (f"admin_gems:{user['_id']}:client:{client_key}"
              if client_key else
              f"admin_gems:{user['_id']}:auto:{secrets.token_urlsafe(18)}")
    # مفتاح قديم بلا client: في النص بيتفحص عشان إعادة محاولة
    # عملية قبل الإصلاح ما تتنفذش تاني
    legacy = (f"admin_gems:{user['_id']}:{client_key}"
              if client_key else None)
    prev = await _find_ledger_dedupe(dedupe)
    if not prev and legacy:
        prev = await _find_ledger_dedupe(legacy)
    if prev:
        if prev.get("username") != target_id or prev.get("delta") != body.delta:
            raise HTTPException(409, "مفتاح منع التكرار مستخدم لعملية تانية")
        if prev.get("applied") is not True:
            applied = await _ensure_ledger_applied(prev)
            if not applied and body.delta < 0:
                raise HTTPException(
                    422, "جواهر المستخدم أقل من اللي عايز تخصمه")
        fresh = await db.users.find_one({"_id": target_id})
        return {"ok": True, "duplicate": True,
                "user": public_user(fresh, settings)}
    doc = {"type": "admin", "reason": body.reason[:300],
           "by": user["_id"], "created_at": now()}
    if body.delta < 0:
        done = await _debit_ledger_once(
            dedupe, target_id, -body.delta, doc)
        if not done:
            # خصم ما اتطبقش لعدم كفاية الرصيد: شيل القيد غير
            # المطبق عشان نفس المفتاح يقدر يتحاول بعد شحن الرصيد،
            # والمصالحة ما تخصمش فجأة في وقت تاني
            await db.ledger.delete_one(
                {"dedupe_key": _sys_key(dedupe), "applied": False})
            raise HTTPException(422, "جواهر المستخدم أقل من اللي عايز تخصمه")
    else:
        applied = await _credit_once(
            dedupe, target_id, body.delta, doc,
            legacy_keys=[legacy] if legacy else None)
        if not applied:
            fresh = await db.users.find_one({"_id": target_id})
            return {"ok": True, "duplicate": True,
                    "user": public_user(fresh, settings)}
    egp_delta = egp_of(abs(body.delta), settings)
    egp_str = ("%f" % float(egp_delta)).rstrip("0").rstrip(".")
    if body.delta > 0:
        title, body_text = "تم إضافة جواهر ليك", (
            f"تم إضافة {body.delta:,} جوهرة ({egp_str} جنيه) لرصيدك من الإدارة.")
    else:
        title, body_text = "اتخصم من رصيدك", (
            f"اتخصم {abs(body.delta):,} جوهرة ({egp_str} جنيه) من رصيدك من الإدارة.")
    await _notify(target_id, transform_text(title, settings),
                  transform_text(body_text, settings), "admin_gems",
                  days=1,
                  dedupe_key=f"sys:admin_gems_notify:{dedupe}")
    fresh = await db.users.find_one({"_id": target_id})
    return {"ok": True, "user": public_user(fresh, settings)}


@app.post("/api/admin/users/{username}/level")
async def admin_level(username: str, body: LevelIn, user: dict = Depends(admin_user)):
    """تزويد/ترجيع ليفل يدويًا، منفصل تمامًا عن الجواهر والرصيد."""
    settings = await get_settings()
    if body.delta not in (1, -1):
        raise HTTPException(422, "تعديل الليفل لازم يكون +1 أو -1")
    target = await db.users.find_one({"_id": await _resolve_user_id(username)})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    level, _ = level_of(reading_xp_of(target), settings,
                        target.get("level_bonus", 0))
    if body.delta < 0 and level <= 0:
        raise HTTPException(422, "المستخدم أصلًا في ليفل صفر")
    await db.users.update_one(
        {"_id": target["_id"]}, {"$inc": {"level_bonus": body.delta}})
    _lk = _sys_key(f"admin_level:{secrets.token_urlsafe(18)}")
    await db.ledger.insert_one({
        "username": target["_id"], "delta": 0, "type": "admin_level",
        "level_delta": body.delta, "by": user["_id"],
        "dedupe_key": _lk, "idempotency_key": _lk, "applied": True,
        "created_at": now()})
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
    natural, _ = level_of(reading_xp_of(target), settings, 0)
    bonus = body.level - natural
    await db.users.update_one(
        {"_id": target["_id"]}, {"$set": {"level_bonus": bonus}})
    _lk = _sys_key(f"admin_level_set:{secrets.token_urlsafe(18)}")
    await db.ledger.insert_one({
        "username": target["_id"], "delta": 0, "type": "admin_level_set",
        "level": body.level, "level_bonus": bonus,
        "by": user["_id"], "dedupe_key": _lk, "idempotency_key": _lk,
        "applied": True, "created_at": now()})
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
            {"username": target, "type": "reading", "delta": {"$gt": 0},
             "backfilled": {"$ne": True},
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
    # قراءة فعلية بس: جواهر موجبة، فقيود الترقيع/الصفر ما تتحسبش
    reading_rows = [r for r in rows if r.get("kind") == "reading"
                    and int(r.get("gems") or 0) > 0]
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


# ---------- نسبة الثقة وتفصيل مصادر الجواهر (أحمد 1.0.74) ----------
_TASK_TYPES = {"daily_task_reward", "memorization_task_reward"}
_REWARD_TYPES = {"leaderboard_reward", "memorization_reward",
                 "gem_distribution"}
_OTHER_CREDIT_TYPES = {"admin", "donation_completed", "donation_refund",
                       "encouragement_completed", "encouragement_refund",
                       "withdraw_refund"}

def _trust_from_rows(rows):
    """نسبة ثقة 0-100 من أدلة الخادم: أوقات وصول القيود نفسها
    (created_at بساعة الخادم) مش مدة العميل اللي يقدر يزوّرها.
    مؤشر مراجعة مش حكم نهائي، وبيانات قليلة = ثقة محدودة."""
    rows = sorted([r for r in rows if r.get("created_at")],
                  key=lambda r: _aware(r["created_at"]) or now())
    gems = sum(int(r.get("delta") or 0) for r in rows)
    if not rows or gems <= 0:
        return {"trust_percent": 0, "trust_label": "مفيش قراءة",
                "trust_reasons": ["مفيش جواهر قراءة مسجلة في آخر 30 يوم"]}
    score, reasons = 100, []
    # أقصى جواهر وصلت الخادم في أي ربع ساعة (ساعة الخادم بس)
    from collections import deque as _dq2
    dq, total, best15 = _dq2(), 0, 0
    for r in rows:
        created = _aware(r["created_at"])
        dq.append((created, int(r.get("delta") or 0)))
        total += int(r.get("delta") or 0)
        while dq and (created - dq[0][0]).total_seconds() >= 900:
            total -= dq.popleft()[1]
        best15 = max(best15, total)
    if best15 >= 10000:
        score -= 70; reasons.append(f"جمع {best15:,} جوهرة وصلت في ربع ساعة واحدة (جزء كامل) — قاعدة السكربت")
    elif best15 >= 7000:
        score -= 40; reasons.append(f"جمع {best15:,} جوهرة في ربع ساعة — أسرع من قراءة طبيعية")
    elif best15 >= 5000:
        score -= 20; reasons.append(f"جمع {best15:,} جوهرة في ربع ساعة — سرعة عالية تستاهل مراجعة")
    # وصول آيات متتالية للخادم أسرع من قراءة بشرية
    burst_gems = burst_pairs = 0
    for prev, cur in zip(rows, rows[1:]):
        elapsed = (_aware(cur["created_at"]) - _aware(prev["created_at"])).total_seconds()
        delta = int(cur.get("delta") or 0)
        if 0 <= elapsed < 2 and delta >= 50:
            burst_pairs += 1; burst_gems += delta
    if burst_pairs >= 10:
        score -= 25; reasons.append(f"{burst_pairs} آية طويلة وصلت ورا بعض في أقل من ثانيتين بين كل واحدة")
    elif burst_pairs >= 5:
        score -= 12; reasons.append(f"{burst_pairs} آية طويلة وصلت بسرعة غير معتادة ورا بعض")
    fast_long = [r for r in rows if int(r.get("delta") or 0) >= 100
                 and 0 < (r.get("duration_ms") or 0) < int(r.get("delta") or 0) * 70]
    if len(fast_long) >= 3:
        score -= 20; reasons.append(f"{len(fast_long)} آيات طويلة بمدة أسرع من 70ms للحرف")
    rates = [((r.get("duration_ms") or 0) / 1000.0) / int(r["delta"])
             for r in rows if int(r.get("delta") or 0) >= 50
             and (r.get("duration_ms") or 0) > 0]
    if len(rates) >= 20:
        mean = sum(rates) / len(rates)
        var = sum((x - mean) ** 2 for x in rates) / len(rates)
        if mean > 0 and (var ** 0.5) / mean < 0.08:
            score -= 15; reasons.append("معدل قراءة ثابت جدًا من غير تفاوت بشري طبيعي")
    accs = [float(r["accuracy"]) for r in rows if r.get("accuracy") is not None]
    if len(accs) >= 30 and all(a >= 0.999 for a in accs):
        score -= 8; reasons.append("دقة كاملة 100% في كل الآيات من غير أي تفاوت")
    if len(rows) < 20:
        score = min(score, 70)
        reasons.append("بيانات قراءة قليلة لسه، النسبة مش حاسمة")
    score = max(0, min(100, score))
    label = ("ثقة عالية" if score >= 85 else "ثقة متوسطة" if score >= 60
             else "راجع قبل الدفع" if score >= 35 else "مشبوه جدًا")
    if not reasons:
        reasons.append("سرعة وتوزيع قراءة طبيعيين في آخر 30 يوم")
    return {"trust_percent": score, "trust_label": label,
            "trust_reasons": reasons, "trust_best_15min_gems": best15}

async def _gem_breakdown(username):
    """جمع كام منين وباقي كام: من دفتر القيود وملخصاته الشهرية."""
    cats = {"reading_gems": 0, "tasks_gems": 0, "rewards_gems": 0,
            "other_gems": 0, "spent_gems": 0}
    def add(typ, delta):
        if delta > 0:
            if typ == "reading": cats["reading_gems"] += delta
            elif typ in _TASK_TYPES: cats["tasks_gems"] += delta
            elif typ in _REWARD_TYPES or "leaderboard" in typ: cats["rewards_gems"] += delta
            elif typ not in ("withdraw_refund", "donation_refund",
                             "encouragement_refund"):
                cats["other_gems"] += delta
        elif delta < 0:
            cats["spent_gems"] += -delta
    seen_ayahs = set()
    async for r in db.ledger.find({"username": username}):
        if r.get("applied") is False or r.get("applied") == "applying":
            continue
        typ = str(r.get("type") or "other")
        if typ == "reading":
            if r.get("backfilled") is True or int(r.get("delta") or 0) <= 0:
                continue
            key = (int(r.get("khatma") or 1), r.get("surah"), r.get("ayah"))
            if key in seen_ayahs:
                continue
            seen_ayahs.add(key)
        add(typ, int(r.get("delta") or 0))
    try:
        async for sm in db.ledger_monthly_summaries.find(
                {"username": username, "status": "active"}):
            typ = str(sm.get("type") or "other")
            if typ == "reading":
                cats["reading_gems"] += int(sm.get("reading_total_gems") or 0)
            else:
                add(typ, int(sm.get("net_delta") or 0))
    except Exception:
        pass
    doc = await db.users.find_one({"_id": username}, {"gems": 1}) or {}
    cats["balance_gems"] = int(doc.get("gems") or 0)
    # إجمالي اللي سحبه فعلًا واتحوله (approved بس) بالجنيه والجواهر
    approved = await db.withdrawals.find(
        {"username": username, "status": "approved"}).to_list(10000)
    cats["withdrawn_egp"] = round(sum(
        float(w.get("amount_egp") or 0) for w in approved), 2)
    cats["withdrawn_gems"] = sum(
        int(w.get("amount_gems") or 0) for w in approved)
    cats["withdrawn_count"] = len(approved)
    cats["collected_gems"] = (cats["reading_gems"] + cats["tasks_gems"]
                              + cats["rewards_gems"] + cats["other_gems"])
    return cats

KHATMA_LETTERS = 325665

@app.get("/api/admin/usage-analysis")
async def admin_usage_analysis(q: str = Query(""),
                               user: dict = Depends(admin_user)):
    """تحليل استخدام دقيق لحظيًا (أحمد 1.0.49): بحث بالبريد/الاسم/ID،
    بدأ إمتى وخلص إمتى وآخر نشاط، وجمع كام النهاردة/الأسبوع/الشهر
    ومدة قراءة كل فترة بالثانية. سرعة غير طبيعية = تحذير سكربت:
    معدل يخلص الختمة في أقل من 15 دقيقة."""
    month_ago = now() - timedelta(days=30)
    # قراءة فعلية بس (1.0.74): قيود الترقيع صفر جواهر وbackfilled
    # ما تتحسبش قراءة لا هنا ولا في الترتيب، فمحدش يظهر قارئ وهو
    # ما قرأش، ولا قارئ يختفي عشان قيوده ترقيع.
    match = {**_reading_ledger_match(),
             "created_at": {"$gte": month_ago}}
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
    # نفس آية وختمة مرة واحدة بس زي الترتيب والمصالحة: قيد
    # مكرر بعد تحديث ما يضاعفش تحليل الاستخدام ولا يتهم قارئ
    _seen_ayahs = set()
    _deduped = []
    for r in sorted(rows, key=lambda x: (
            _aware(x.get("created_at")) or now(), str(x.get("_id")))):
        _key = (r.get("username"), int(r.get("khatma") or 1),
                r.get("surah") or str(r.get("_id")),
                r.get("ayah") or 0)
        if _key in _seen_ayahs:
            continue
        _seen_ayahs.add(_key)
        _deduped.append(r)
    rows = _deduped
    day_start = cairo_day_start()
    week_start = now() - timedelta(days=7)
    # أحدث 10 أيام بتوقيت مصر (النهاردة و9 قبله) لكل مستخدم
    today_cairo = now().astimezone(CAIRO).date()
    recent_dates = [today_cairo - timedelta(days=i) for i in range(10)]
    by_user: dict = {}
    for r in rows:
        u = by_user.setdefault(r["username"], {
            "username": r["username"], "gems_today": 0, "ayahs_today": 0,
            "seconds_today": 0.0, "gems_week": 0, "ayahs_week": 0,
            "seconds_week": 0.0, "gems_month": 0, "ayahs_month": 0,
            "seconds_month": 0.0, "first_at": None, "last_at": None,
            "days": {d.isoformat(): {"date": d.isoformat(), "gems": 0,
                                      "ayahs": 0, "seconds": 0.0,
                                      "first_at": None, "last_at": None}
                     for d in recent_dates}})
        created = r.get("created_at")
        if created and created.tzinfo is None:
            created = created.replace(tzinfo=timezone.utc)
        dur_s = min(max(0.0, (r.get("duration_ms") or 0) / 1000.0),
                    int(r.get("delta") or 0) * 1.5 + 10)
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
        if created:
            day_key = created.astimezone(CAIRO).date().isoformat()
            day = u["days"].get(day_key)
            if day is not None:
                day["gems"] += gems; day["ayahs"] += 1
                day["seconds"] += dur_s
                if started and (day["first_at"] is None
                                or started < day["first_at"]):
                    day["first_at"] = started
                if day["last_at"] is None or created > day["last_at"]:
                    day["last_at"] = created
    # بحث بلا قراءة في آخر شهر: المستخدم يظهر بصفر وآخر نشاطه الحقيقي.
    # setdefault بس (1.0.74): قبل كده البحث كان بيكتب صفر فوق قراءة
    # المستخدم الحقيقية فأي حد يتبحث عنه يبان ما قرأش أصلًا.
    if term:
        ors = [{"_id": {"$regex": re.escape(term)}},
               {"email": {"$regex": re.escape(term)}},
               {"display_name": {"$regex": re.escape(term), "$options": "i"}}]
        if term.isdigit():
            ors.append({"user_id": int(term)})
        for doc in await db.users.find({"$or": ors}).to_list(100):
            by_user.setdefault(doc["_id"], {
                "username": doc["_id"], "gems_today": 0, "ayahs_today": 0,
                "seconds_today": 0.0, "gems_week": 0, "ayahs_week": 0,
                "seconds_week": 0.0, "gems_month": 0, "ayahs_month": 0,
                "seconds_month": 0.0, "first_at": None, "last_at": None,
                "days": {d.isoformat(): {"date": d.isoformat(), "gems": 0,
                                          "ayahs": 0, "seconds": 0.0,
                                          "first_at": None, "last_at": None}
                         for d in recent_dates}})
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
        dq.append((created, int(r.get("delta") or 0)))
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
               for k, v in u.items()
               if k not in ("first_at", "last_at", "days")},
            # أحدث 10 أيام قراءة فعلية بتوقيت مصر، الأحدث الأول،
            # واليوم اللي ما قرأش فيه صفر صريح مش غايب
            "recent_days": [{
                "date": d.isoformat(),
                "gems": u["days"][d.isoformat()]["gems"],
                "ayahs": u["days"][d.isoformat()]["ayahs"],
                "seconds": round(u["days"][d.isoformat()]["seconds"]),
                "first_at": (u["days"][d.isoformat()]["first_at"].isoformat()
                             if u["days"][d.isoformat()]["first_at"] else None),
                "last_at": (u["days"][d.isoformat()]["last_at"].isoformat()
                            if u["days"][d.isoformat()]["last_at"] else None),
            } for d in recent_dates],
            "has_reading_month": u["ayahs_month"] > 0,
            "last_reading_at": u["last_at"].isoformat() if u["last_at"] else None,
            "last_seen_at": last_seen.isoformat() if last_seen else None,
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
            **_trust_from_rows(per_user_rows.get(u["username"], [])),
            "gem_breakdown": await _gem_breakdown(u["username"]),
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
    query = ({"status": {"$in": ["pending", "approved", "rejected"]}}
             if status == "all" else {"status": status})
    # أحدث 50 طلب بس إجمالًا مهما كانت حالتها لسهولة التصفح
    rows = await db.withdrawals.find(query).sort("created_at", -1).limit(200).to_list(200)
    rows.sort(key=lambda w: (w.get("status") != "pending",))
    rows = rows[:50]
    items = []
    trust_cache = {}
    for w in rows:
        item = withdrawal_view(w, settings, admin=True)
        uname = w["username"]
        if uname not in trust_cache:
            rrows = await _deduped_reading_rows(
                usernames=[uname], start=now() - timedelta(days=30))
            trust_cache[uname] = {**_trust_from_rows(rrows),
                                  "gem_breakdown": await _gem_breakdown(uname)}
        item.update(trust_cache[uname])
        items.append(item)
    return {"items": items}


async def decide_withdrawal(withdrawal_id: str, approve: bool, admin: dict):
    _require_financial_indexes()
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
    if updated["username"] == admin["_id"] and admin["_id"] != ADMIN_EMAIL:
        await db.withdrawals.update_one(
            {"_id": oid}, {"$set": {"status": "pending",
                                    "decided_at": None, "decided_by": None}})
        raise HTTPException(403, "ما تقدرش تحسم طلب سحبك بنفسك")
    hold = await db.ledger.find_one(
        {"dedupe_key": _sys_key(f"withdraw_hold:{withdrawal_id}")})
    if (not hold or hold.get("applied") is not True
            or hold.get("username") != updated["username"]
            or int(hold.get("delta") or 0) != -int(updated["amount_gems"])):
        await db.withdrawals.update_one(
            {"_id": oid}, {"$set": {"status": "pending",
                                    "decided_at": None, "decided_by": None}})
        raise HTTPException(409, "حجز جواهر الطلب مش مثبت، راجعه قبل الحسم")
    if approve:
        # لقطة مصاريف: قيمة السحب بالقرش وقت الاعتماد، مرة واحدة
        # لأن الانتقال pending->approved ذري أصلًا
        per_egp = int(updated.get("gems_per_egp")
                      or settings.get("gems_per_egp", 5000) or 5000)
        await db.withdrawals.update_one(
            {"_id": oid},
            {"$set": {"amount_piasters": int(round(
                updated["amount_gems"] * 100 / max(1, per_egp))),
                      "gems_per_egp_at_decision": per_egp}})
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
                      "withdrawal_approved",
                      dedupe_key=f"sys:withdraw_approved:{withdrawal_id}")
    if not approve:
        # إشعار موجه يعرف المستخدم إن الطلب اتلغى وجواهره رجعت، 24 ساعة
        egp_r = updated.get("amount_egp")
        if egp_r is None:
            egp_r = egp_of(updated["amount_gems"], settings)
        egp_r_str = ("%f" % float(egp_r)).rstrip("0").rstrip(".")
        # إعادة الجواهر الأول، وبعدها الإشعار: فشل الإشعار ما
        # يضيّعش فلوس حد ولا يقفل إعادة المحاولة (أحمد 1.0.49)
        await _credit_once(
            f"withdraw_refund:{withdrawal_id}", updated["username"],
            updated["amount_gems"],
            {"username": updated["username"],
             "delta": updated["amount_gems"],
             "type": "withdraw_refund", "withdrawal_id": withdrawal_id,
             "by": admin["_id"], "created_at": now()})
        await _notify(updated["username"],
                      transform_text("طلب السحب اتلغى", settings),
                      transform_text(
                          f"طلب سحب {egp_r_str} جنيه "
                          f"({updated['amount_gems']:,} جوهرة) اتلغى من "
                          "الإدارة، وجواهرك رجعت لحسابك زي ما هي.", settings),
                      "withdrawal_rejected",
                      dedupe_key=f"sys:withdraw_rejected:{withdrawal_id}")
    return {"withdrawal": withdrawal_view(updated, settings, admin=True)}



@app.post("/api/admin/withdrawals/delete-all")
async def admin_delete_all_withdrawals(user: dict = Depends(admin_user)):
    """حذف كل طلبات السحب اللي في اللقطة بس. المستني يُطالَب ذريًا
    (pending->deleted_refunded) وجواهره ترجع مرة واحدة بـ_credit_once
    قبل حذف وثيقته، فتكرار الحذف ما يولّدش جواهر وطلب جديد دخل
    بعد اللقطة ما يتمسحش. انقطاع بعد المطالبة تكمله المصالحة."""
    _require_financial_indexes()
    rows = await db.withdrawals.find(
        {"status": {"$in": ["pending", "approved", "rejected"]}}).to_list(100_000)
    refunded = 0
    deleted = 0
    for w in rows:
        wid = str(w["_id"])
        if w.get("status") == "pending":
            claimed = await db.withdrawals.find_one_and_update(
                {"_id": w["_id"], "status": "pending"},
                {"$set": {"status": "deleted_refunded",
                          "decided_at": now(), "decided_by": user["_id"]}},
                return_document=True)
            if not claimed:
                continue  # اتحسم/اتطالب من عملية تانية؛ هي تكمل
            amount = int(claimed.get("amount_gems", 0) or 0)
            if amount > 0:
                await _credit_once(
                    f"withdraw_refund:{wid}", claimed["username"], amount,
                    {"type": "withdraw_refund", "withdrawal_id": wid,
                     "reason": "admin_delete_all", "by": user["_id"],
                     "created_at": now()})
                refunded += 1
                await _notify(
                    claimed["username"], "طلب السحب اتلغى وجواهرك رجعت",
                    f"طلب سحب {amount:,} جوهرة اتلغى من الإدارة "
                    "وجواهرك رجعت لحسابك زي ما هي.",
                    "withdrawal_rejected",
                    dedupe_key=f"sys:withdraw_rejected:{wid}")
            result = await db.withdrawals.delete_one(
                {"_id": w["_id"], "status": "deleted_refunded"})
            deleted += int(result.deleted_count or 0)
        else:
            result = await db.withdrawals.delete_one(
                {"_id": w["_id"], "status": w.get("status")})
            deleted += int(result.deleted_count or 0)
    return {"ok": True, "deleted": deleted,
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
        {"$and": [
            {"$or": [{"kind": {"$exists": False}}, {"kind": None},
                     {"kind": ""}, {"kind": "private_message"}]},
            {"$or": [{"expires_at": None},
                     {"expires_at": {"$gt": now()}}]}]}
    ).sort("created_at", -1).limit(50).to_list(50)
    return {"items": [broadcast_view(b, viewer=user) for b in rows]}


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
                 "month": timedelta(days=30), "forever": timedelta(days=30)}
    if body.duration not in durations:
        raise HTTPException(422, "المدة لازم ساعة أو يوم أو شهر")
    delta = durations[body.duration]
    kind = (body.kind or "").strip().lower()
    # رسالة خاصة حدها الأقصى 24 ساعة، ومجدولة حدها ساعة (1.0.73)
    if body.target_username.strip():
        delta = timedelta(hours=24) if delta is None else min(
            delta, timedelta(hours=24))
    if kind in ("scheduled", "reminder", "task"):
        delta = timedelta(hours=1) if delta is None else min(
            delta, timedelta(hours=1))
    if body.ttl_hours is not None:
        try:
            ttl = float(body.ttl_hours)
        except Exception:
            raise HTTPException(422, "مدة الرسالة مش صحيحة")
        if ttl <= 0:
            raise HTTPException(422, "مدة الرسالة لازم تكون أكبر من صفر")
        cap = timedelta(hours=24) if body.target_username.strip() else (
            timedelta(hours=1) if kind in ("scheduled", "reminder", "task")
            else timedelta(days=30))
        delta = timedelta(hours=ttl)
        if cap is not None:
            delta = min(delta, cap)
    target = await _resolve_user_id(body.target_username)
    if target and not user.get("is_admin") and "message" not in (user.get("permissions") or []):
        raise HTTPException(403, "صلاحية الرسالة الخاصة مش معاك، كلّم الأدمن")
    if target and not await db.users.find_one({"_id": target}, {"_id": 1}):
        raise HTTPException(404, "المستخدم ده مش موجود")
    doc = {"title": body.title.strip(), "body": body.body.strip(),
           "kind": "private_message" if target else kind,
           "target_username": target or None,
           "image_url": body.image_url.strip(), "link_url": body.link_url.strip(),
           "created_at": now(), "expires_at": now() + (delta or timedelta(days=30)),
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
        # حذف الكل بطلب أحمد: كل الرسائل في الداتا (إذاعة وخاصة
        # ومجدولة وإشعارات) وحالات قراءتها، ويرجع العدد الحقيقي
        result = await db.broadcasts.delete_many({})
        reads = await db.broadcast_reads.delete_many({})
        return {"ok": True, "deleted": result.deleted_count,
                "deleted_reads": reads.deleted_count, "scope": "all"}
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
    await db.broadcast_reads.delete_many({"broadcast_id": broadcast_id})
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


# صلاحية كل مجموعة مفاتيح: صلاحية settings = الكل، وصلاحية القسم
# = مفاتيح قسمه بس. الأدمن الحقيقي دايمًا.
_SETTINGS_KEY_PERM = {}
for _k in ("memorization_enabled", "memorization_review_enabled",
           "memorization_encourage_enabled",
           "memorization_encourage_min_gems",
           "memorization_encourage_max_days", "encourage_child_max_days",
           "memorization_tasks_enabled", "memorization_task_rewards",
           "memorization_leaderboard_enabled",
           "memorization_leaderboard_rewards_enabled",
           "memorization_leaderboard_reward_total_percent",
           "memorization_leaderboard_reward_winner_count",
           "memorization_leaderboard_reward_shares",
           "memorization_apple_same_ayah_cap",
           "memorization_apple_hourly_cap"):
    _SETTINGS_KEY_PERM[_k] = "memorization"
for _k in ("leaderboard_rewards_enabled",
           "leaderboard_reward_total_percent",
           "leaderboard_reward_winner_count", "leaderboard_reward_shares",
           "leaderboard_daily_reset_hour_cairo",
           "leaderboard_config_freeze", "leaderboard_support_enabled",
           "leaderboard_support_min_account_days"):
    _SETTINGS_KEY_PERM[_k] = "leaderboard"
for _k in ("donations_enabled", "program_donations_enabled",
           "person_donations_enabled", "donation_min_gems",
           "donation_max_duration_days", "person_donation_max_duration_days"):
    _SETTINGS_KEY_PERM[_k] = "donations"
for _k in ("daily_tasks_enabled", "daily_tasks_reset_hour_cairo",
           "daily_task_rewards", "daily_tasks_definitions"):
    _SETTINGS_KEY_PERM[_k] = "daily_tasks"


@app.put("/api/admin/settings")
async def admin_put_settings(body: dict, user: dict = Depends(admin_user)):
    incoming = body.get("settings", body)
    if isinstance(incoming, dict):
        # أسماء بديلة من التطبيق تتحول للرسمي قبل التحقق والحفظ،
        # والرسمي لو موجود يكسب.
        mapped = {}
        for k, v in incoming.items():
            official = _SETTINGS_ALIASES.get(k, k)
            if official not in incoming or k == official:
                mapped[official] = v
        incoming = mapped
    if not isinstance(incoming, dict):
        raise HTTPException(422, "الإعدادات لازم تكون كائن")
    # حدود لكل رقم: صفر/سالب/ضخم يُرفض بـ422 واضح بدل ما يبوّظ الحسابات أو يعمل 500
    bounds = {
        "min_accuracy": (0, 1, False),
        "daily_gem_cap": (0, 10_000_000, True),
        "gems_per_egp": (1, 1_000_000, True),
        "min_withdraw_gems": (1, 100_000_000, True),
        "level_gems": (1, 100_000_000, True),
        "max_accounts_per_device": (1, 100, True),
        "daily_withdraw_egp_limit": (0, 1_000_000, True),
        "scheduled_reminder_start_hour": (0, 23, True),
        "scheduled_reminder_end_hour": (0, 23, True),
        "boot_phrase_notification_interval_hours": (1, 720, True),
        "daily_tasks_reset_hour_cairo": (0, 23, True),
        "leaderboard_daily_reset_hour_cairo": (0, 23, True),
        "leaderboard_reward_total_percent": (0, 100, True),
        "leaderboard_reward_winner_count": (1, 100000, True),
        "memorization_leaderboard_reward_total_percent": (0, 100, True),
        "memorization_leaderboard_reward_winner_count": (1, 100000, True),
        "memorization_apple_same_ayah_cap": (0, 1000000, True),
        "memorization_apple_hourly_cap": (0, 1000000, True),
        "leaderboard_support_min_account_days": (0, 3650, True),
        "donation_min_gems": (1, 1_000_000_000, True),
        "memorization_encourage_min_gems": (1, 1_000_000_000, True),
        "donation_max_duration_days": (1, 30, True),
        "person_donation_max_duration_days": (1, 30, True),
        "memorization_encourage_max_days": (1, 30, True),
        "encourage_child_max_days": (1, 30, True),
        "follows_max_per_user": (1, 100000, True),
        "follow_session_idle_minutes": (1, 1440, True),
        "follow_session_min_ayahs": (1, 10000, True),
        "follow_notify_group_minutes": (0, 10080, True),
        # أقل حاجة شهرين بالتفصيل عشان ترتيب الأسبوع والشهر
        # وتحليل أحدث 10 أيام ما يتأثروش بالتلخيص أبدًا
        "ledger_detail_months": (2, 120, True),
    }
    perms = user.get("permissions") or []
    clean = {}
    for key, value in incoming.items():
        if key not in DEFAULT_SETTINGS:
            continue  # مفتاح مجهول يتجاهل، وحفظ التحكم ما يمسحش جديد
        if not user.get("is_admin") and "settings" not in perms:
            need = _SETTINGS_KEY_PERM.get(key)
            if not need or need not in perms:
                raise HTTPException(403, "الصلاحية دي مش معاك، كلّم الأدمن")
        if key == "max_accounts_per_device" and not user.get("is_admin"):
            raise HTTPException(403, "حد الحسابات على الجهاز للأدمن بس")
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
            first = tasks[0] if tasks else None
            clean["scheduled_reminder_enabled"] = bool(
                first and first["enabled"])
            if first:
                clean["scheduled_reminder_title"] = first["title"]
                clean["scheduled_reminder_body"] = first["body"]
                clean["scheduled_reminder_start_hour"] = first["start_hour"]
                clean["scheduled_reminder_end_hour"] = first["end_hour"]
            continue
        if key == "daily_tasks_definitions":
            if not isinstance(value, list) or len(value) > 200:
                raise HTTPException(422, "تعريفات المهام لازم تكون قائمة بحد أقصى 200 مهمة")
            clean[key] = sanitize_daily_task_definitions(value)
            clean["daily_task_rewards"] = {
                d["id"]: d["reward_gems"] for d in clean[key]}
            continue
        if key in ("daily_task_rewards", "memorization_task_rewards"):
            if not isinstance(value, dict) or len(value) > 500:
                raise HTTPException(422, f"إعداد {key} لازم يكون كائن مكافآت")
            rewards = {}
            for rid, rv in value.items():
                if isinstance(rv, bool) or not isinstance(rv, (int, float)) \
                        or rv < 0 or rv > 1_000_000_000_000 or rv != int(rv):
                    raise HTTPException(422, "قيمة مكافأة المهمة لازم تكون عددًا صحيحًا من صفر لتريليون")
                rewards[_clean_id(rid, "task")] = int(rv)
            clean[key] = rewards
            continue
        if key in ("leaderboard_reward_shares",
                   "memorization_leaderboard_reward_shares"):
            if not isinstance(value, list) or len(value) > 100000:
                raise HTTPException(422, "نسب المراكز لازم تكون قائمة")
            shares = []
            for v in value:
                if isinstance(v, bool) or not isinstance(v, (int, float)):
                    raise HTTPException(422, "نسبة كل مركز لازم تكون رقمًا")
                shares.append(v)
            clean[key] = shares
            continue
        if key == "wirdi_items":
            if not isinstance(value, list) or len(value) > 100:
                raise HTTPException(422, "بنود الورد لازم تكون قائمة بحد أقصى 100 بند")
            clean[key] = sanitize_wirdi_items(value)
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
            if isinstance(default, int) and value != int(value):
                raise HTTPException(422, f"إعداد {key} لازم يكون عددًا صحيحًا")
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
    # تحقق مشترك ذري: نسب المراكز بعدد الفائزين ومجموعها 100%
    # قبل أي حفظ، فلا حفظ جزئي لإعدادات فاسدة
    current = await get_settings()
    merged_check = {**current, **clean}
    for prefix in ("leaderboard", "memorization_leaderboard"):
        count = merged_check[f"{prefix}_reward_winner_count"]
        shares = merged_check[f"{prefix}_reward_shares"]
        if not _valid_shares(shares, count):
            raise HTTPException(
                422, "نسب المراكز لازم تكون بعدد الفائزين ومجموعها 100% بالظبط")
    # مزامنة المفاتيح المشتركة قبل الحفظ
    if "memorization_enabled" in clean or "memorization_review_enabled" in clean:
        mem = clean.get("memorization_enabled",
                        clean.get("memorization_review_enabled"))
        clean["memorization_enabled"] = bool(mem)
        clean["memorization_review_enabled"] = bool(mem)
    max_day_keys = [k for k in ("donation_max_duration_days",
                                "person_donation_max_duration_days",
                                "memorization_encourage_max_days",
                                "encourage_child_max_days") if k in clean]
    if max_day_keys:
        vals = {clean[k] for k in max_day_keys}
        if len(vals) > 1:
            raise HTTPException(422, "الحد الأقصى للأيام قيمة واحدة مشتركة لكل الأنظمة")
        for k in ("donation_max_duration_days",
                  "person_donation_max_duration_days",
                  "memorization_encourage_max_days",
                  "encourage_child_max_days"):
            clean[k] = vals.pop() if vals else clean[max_day_keys[0]]
    # ساعة التجديد: تغييرها يسري من بكرة بتوقيت مصر، والنهاردة
    # يفضل بالساعة الحالية فلا استلام/مكافأة تتكرر نفس اليوم
    today_cairo = now().astimezone(CAIRO).date()
    for hour_key in ("daily_tasks_reset_hour_cairo",
                     "leaderboard_daily_reset_hour_cairo"):
        if hour_key not in clean:
            continue
        effective_today = _effective_reset_hour(
            current, hour_key, today_cairo)
        if clean[hour_key] == effective_today:
            clean[hour_key] = effective_today
            # حفظ إعدادات تانية بنفس الساعة الحالية ما يلغيش
            # تغييرًا معلقًا لبكرة بالغلط
            pending = current.get(f"{hour_key}_pending")
            if not (isinstance(pending, dict)
                    and str(pending.get("effective_from") or "")
                    > today_cairo.isoformat()):
                clean[f"{hour_key}_pending"] = None
        else:
            clean[f"{hour_key}_pending"] = {
                "hour": clean[hour_key],
                "effective_from": (today_cairo + timedelta(days=1)).isoformat()}
            clean[hour_key] = int(current.get(hour_key, 0) or 0)
    if clean:
        await db.settings.update_one({"_id": "app"}, {"$set": clean}, upsert=True)
        invalidate_settings_cache()
    return {"settings": await get_settings()}


# ---------------- أنظمة 1.0.73: خادم النشر ----------------
# قبول مزدوج 1.0.72+1.0.73. كل صرف/خصم بقفل ذري أو قيد فريد
# ومنع تكرار، والجواهر غير القراءة رصيد سحب فقط: لا خبرة ولا
# ليفل ولا ترتيب قراءة ولا توليد مكافأة من مكافأة.


def _aware(dt):
    if dt is None:
        return None
    if isinstance(dt, datetime) and dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt


def _iso(dt):
    dt = _aware(dt)
    return dt.isoformat() if isinstance(dt, datetime) else None


def _device_hash(device_id: str) -> str:
    return hashlib.sha256(
        f"iqra-device-v1:{device_id or ''}".encode()).hexdigest()


def _effective_reset_hour(settings: dict, key: str, local_date) -> int:
    """ساعة تجديد سارية في تاريخ معين: تغيير الأدمن يسري من اليوم
    التالي، فتغيير الساعة النهاردة ما يعملش فترة جديدة ولا يعيد
    صرف مهام/مكافآت/دعم نفس اليوم."""
    pending = settings.get(f"{key}_pending")
    if isinstance(pending, dict):
        eff = str(pending.get("effective_from") or "")
        if eff and local_date.isoformat() >= eff:
            try:
                return max(0, min(23, int(pending.get("hour"))))
            except Exception:
                pass
    try:
        return max(0, min(23, int(settings.get(key, 0) or 0)))
    except Exception:
        return 0


def _period_bounds(period: str, settings: dict, at=None):
    """حدود فترة [بداية، نهاية) بتوقيت مصر: يومي بساعة تجديد
    الأدمن، أسبوعي جمعة→جمعة، شهري 1→1. التوقيت الصيفي من
    قاعدة المنطقة الزمنية مش إزاحة ثابتة."""
    moment = _aware(at) or now()
    local = moment.astimezone(CAIRO)
    if period == "daily":
        hour = _effective_reset_hour(
            settings, "leaderboard_daily_reset_hour_cairo", local.date())
        start_date = local.date()
        if local.hour < hour:
            start_date -= timedelta(days=1)
        start_local = datetime(start_date.year, start_date.month,
                               start_date.day, hour, tzinfo=CAIRO)
        end_date = start_date + timedelta(days=1)
        end_local = datetime(end_date.year, end_date.month, end_date.day,
                             hour, tzinfo=CAIRO)
        key = start_date.isoformat()  # هوية الفترة بالتاريخ: تغيير ساعة التجديد ما يعيدش الصرف نفس اليوم
    elif period == "weekly":
        start_date = local.date() - timedelta(days=(local.weekday() - 4) % 7)
        start_local = datetime(start_date.year, start_date.month,
                               start_date.day, tzinfo=CAIRO)
        end_date = start_date + timedelta(days=7)
        end_local = datetime(end_date.year, end_date.month, end_date.day,
                             tzinfo=CAIRO)
        key = start_date.isoformat()
    elif period == "monthly":
        start_local = local.replace(day=1, hour=0, minute=0, second=0,
                                    microsecond=0)
        if local.month == 12:
            end_local = start_local.replace(year=local.year + 1, month=1)
        else:
            end_local = start_local.replace(month=local.month + 1)
        key = f"{local.year:04d}-{local.month:02d}"
    else:
        raise HTTPException(422, "الفترة لازم daily أو weekly أو monthly")
    return (start_local.astimezone(timezone.utc),
            end_local.astimezone(timezone.utc), key, start_local)


def _task_period_bounds(settings: dict, at=None):
    moment = _aware(at) or now()
    local = moment.astimezone(CAIRO)
    # مهام التسجيل والقراءة تتصفر 12 بالليل القاهرة دائمًا
    # بطلب أحمد، مهما كانت ساعة تجديد مخزنة أو معلقة قديمة.
    hour = 0
    start_date = local.date()
    start_local = datetime(start_date.year, start_date.month,
                           start_date.day, hour, tzinfo=CAIRO)
    end_date = start_date + timedelta(days=1)
    end_local = datetime(end_date.year, end_date.month, end_date.day,
                         hour, tzinfo=CAIRO)
    return (start_local.astimezone(timezone.utc),
            end_local.astimezone(timezone.utc),
            start_date.isoformat())  # هوية بالتاريخ لا بالساعة


def _base_period_key(period_key) -> str:
    """قاعدة فترة المهام بلا لاحقة ساعة قديمة (@) ولا لاحقة
    تصفير (#rN): سلسلة التسجيل بتتحسب باليوم نفسه، فالتصفير
    في نفس اليوم لا يكسرها ولا يقدّمها يوم زيادة."""
    return str(period_key or "").split("#")[0].split("@")[0]


def _tasks_reset_epoch(settings: dict) -> dict:
    epoch = sanitize_tasks_reset_epoch(
        (settings or {}).get("daily_tasks_reset_epoch"))
    at = None
    if epoch["reset_at"]:
        try:
            at = _aware(datetime.fromisoformat(epoch["reset_at"]))
        except Exception:
            at = None
    return {**epoch, "reset_at_dt": at}


def _epoch_period(settings: dict, kind: str, base_key: str):
    """(period_key, reset_at|None, seq الخام) لفترة مهام: التصفير
    ساري بس لو قاعدته هي قاعدة النهاردة لنفس نوع المهام، وساعتها
    الهوية base#r{seq} جديدة تمامًا فاستلامات ومفاتيح صرف ما قبل
    التصفير ما تمنعش استلامًا واحدًا بعده، وبكرة ترجع base عادية.
    seq الخام بيرجع دايمًا عشان الاستلام يكتشف تصفيرًا حصل وهو شغال."""
    epoch = _tasks_reset_epoch(settings)
    if (epoch["seq"] and epoch["reset_at_dt"]
            and epoch.get(f"{kind}_base_period_key") == base_key):
        return f"{base_key}#r{epoch['seq']}", epoch["reset_at_dt"], epoch["seq"]
    return base_key, None, epoch["seq"]


def _daily_task_period(settings: dict, at=None):
    """(بداية طبيعية، بداية فعالة للتقدم، نهاية، period_key،
    base_key، seq، reset_at). التقدم بعد لحظة التصفير بس:
    بداية فعالة = max(بداية الفترة، لحظة التصفير)، من غير ما
    نمس قيود القراءة نفسها ولا الترتيب."""
    start, end, base_key = _task_period_bounds(settings, at=at)
    period_key, reset_at, seq = _epoch_period(settings, "daily", base_key)
    # +1ms: توقيتات Mongo بدقة ملي ثانية، فتقدم اتسجل في نفس
    # ملي ثانية التصفير ما يتحسبش بعده بالغلط
    effective = (max(start, reset_at + timedelta(milliseconds=1))
                 if reset_at else start)
    return start, effective, end, period_key, base_key, seq, reset_at


def _memorization_task_period(settings: dict, at=None):
    """نفس عقد _daily_task_period لمهام الحفظ (يومها بتوقيت مصر
    من نص الليل، مستقل عن ساعة تجديد مهام القراءة)."""
    moment = _aware(at) or now()
    local = moment.astimezone(CAIRO)
    start_local = datetime(local.year, local.month, local.day,
                           tzinfo=CAIRO)
    end_local = start_local + timedelta(days=1)
    start = start_local.astimezone(timezone.utc)
    end = end_local.astimezone(timezone.utc)
    base_key = local.date().isoformat()
    period_key, reset_at, seq = _epoch_period(
        settings, "memorization", base_key)
    # +1ms: توقيتات Mongo بدقة ملي ثانية، فتقدم اتسجل في نفس
    # ملي ثانية التصفير ما يتحسبش بعده بالغلط
    effective = (max(start, reset_at + timedelta(milliseconds=1))
                 if reset_at else start)
    return start, effective, end, period_key, base_key, seq, reset_at


async def _assert_tasks_epoch_unchanged(seq_snapshot: int):
    """تصفير حصل أثناء استلام شغال: الاستلام ده كان بيتحسب
    بتقدم/هوية ما قبل التصفير، فيقف stale والعميل يحدّث
    ويستلم بهوية ما بعد التصفير مرة واحدة. قراءة طازجة من
    القاعدة، مش من كاش الإعدادات."""
    fresh = await get_settings(fresh=True)
    if _tasks_reset_epoch(fresh)["seq"] != int(seq_snapshot or 0):
        raise HTTPException(409, detail={
            "detail": "المهام اتصفّرت، حدّث المهام واستلم من جديد",
            "error_code": "stale_period"})


def _reward_config(board: str, settings: dict) -> dict:
    if board == "memorization":
        return {
            "enabled": bool(settings.get(
                "memorization_leaderboard_rewards_enabled", True)),
            "total_percent": settings.get(
                "memorization_leaderboard_reward_total_percent", 0.10),
            "winner_count": int(settings.get(
                "memorization_leaderboard_reward_winner_count", 3) or 3),
            "shares": list(settings.get(
                "memorization_leaderboard_reward_shares", [50, 30, 20])),
        }
    return {
        "enabled": bool(settings.get("leaderboard_rewards_enabled", True)),
        "total_percent": settings.get("leaderboard_reward_total_percent", 0.10),
        "winner_count": int(settings.get(
            "leaderboard_reward_winner_count", 3) or 3),
        "shares": list(settings.get("leaderboard_reward_shares", [50, 30, 20])),
    }


def _pool_and_amounts(total_gems: int, config: dict):
    """صندوق ومبالغ مراكز بحساب عشري دقيق: أرضية الصندوق،
    أرضية كل مركز، وباقي التقريب جوهرة لكل أكبر كسر ثم الأسبق.
    مجموع المبالغ = الصندوق بالظبط."""
    if not config.get("enabled"):
        return 0, [0] * int(config.get("winner_count", 0) or 0)
    try:
        pct = Decimal(str(config.get("total_percent", 0)))
    except InvalidOperation:
        pct = Decimal(0)
    pct = max(Decimal(0), min(Decimal(100), pct))
    pool = int((Decimal(int(total_gems or 0)) * pct / Decimal(100)).to_integral_value(
        rounding=ROUND_FLOOR))
    shares = config.get("shares") or []
    exact = [Decimal(pool) * Decimal(str(sh)) / Decimal(100) for sh in shares]
    amounts = [int(x.to_integral_value(rounding=ROUND_FLOOR)) for x in exact]
    remainder = pool - sum(amounts)
    order = sorted(range(len(shares)),
                   key=lambda i: (-(exact[i] - amounts[i]), i))
    for i in order[:max(0, remainder)]:
        amounts[i] += 1
    return pool, amounts


async def _apply_ledger_doc(doc: dict) -> bool:
    """تطبيق قيد مالي مرة واحدة بالظبط، بلا نافذة ضياع.

    الترتيب الآمن: مطالبة applied=False->applying، ثم تعديل رصيد
    المستخدم مع علامة القيد في نفس التحديث الذري، ثم applied=True،
    ثم شيل العلامة. انقطاع في أي نقطة: المصالحة تلاقي القيد
    applying/False وتكمل، والعلامة تمنع تعديل الرصيد مرتين.
    الخصم السالب شرطي بالرصيد نفسه: رصيد ما يكفيش = ما يطبقش
    وما يروحش بالسالب، والقيد يفضل غير مطبق للمصالحة/الإلغاء."""
    claimed = await db.ledger.find_one_and_update(
        {"_id": doc["_id"],
         "$or": [{"applied": False},
                 {"applied": "applying",
                  "applying_at": {"$lt": now() - timedelta(seconds=120)}}]},
        {"$set": {"applied": "applying", "applying_at": now()}},
        return_document=True)
    if not claimed:
        return False
    doc = claimed
    delta = int(doc.get("delta") or 0)
    marker = str(doc["_id"])
    inc = {"gems": delta}
    if doc.get("type") == "reading" and delta:
        inc["total_gems"] = delta
        inc["reading_xp_gems"] = delta
    query = {"_id": doc["username"],
             "balance_applied_ids": {"$ne": marker}}
    if delta < 0:
        query["gems"] = {"$gte": -delta}
    result = await db.users.update_one(
        query, {"$inc": inc, "$addToSet": {"balance_applied_ids": marker}})
    if result.matched_count == 0:
        user = await db.users.find_one(
            {"_id": doc["username"]},
            {"gems": 1, "balance_applied_ids": 1})
        if user and marker not in (user.get("balance_applied_ids") or []):
            # رصيد ما يكفيش للخصم: رجّع القيد غير مطبق بلا أي تعديل
            await db.ledger.update_one(
                {"_id": doc["_id"], "applied": "applying"},
                {"$set": {"applied": False},
                 "$unset": {"applying_at": ""}})
            return False
        # العلامة موجودة = الرصيد اتعدل خلاص قبل انقطاع، أو
        # المستخدم اتحذف وقيده المالي اتجهل اسمه فما يروحش لحساب جديد
    await db.ledger.update_one(
        {"_id": doc["_id"]},
        {"$set": {"applied": True, "applied_at": now()},
         "$unset": {"applying_at": ""}})
    try:
        await db.users.update_one(
            {"_id": doc["username"]},
            {"$pull": {"balance_applied_ids": marker}})
    except Exception:
        pass  # علامة باقية غير ضارة؛ المصالحة تنظفها
    return True


async def _ensure_ledger_applied(doc: dict) -> bool:
    """يكمل تطبيق قيد، ولو عملية موازية بتطبقه دلوقتي يستنى
    لحظات بدل ما يعتبره فشل/خصم ناقص. True لو مطبق في الآخر."""
    for _ in range(40):
        fresh = await db.ledger.find_one({"_id": doc["_id"]})
        if not fresh:
            return False
        if fresh.get("applied") is True:
            return True
        if await _apply_ledger_doc(fresh):
            return True
        fresh = await db.ledger.find_one({"_id": doc["_id"]})
        if fresh and fresh.get("applied") is True:
            return True
        if not fresh or fresh.get("applied") is False:
            # خصم رجع غير مطبق = رصيد ما يكفيش، مش سباق
            return False
        await asyncio.sleep(0.05)
    fresh = await db.ledger.find_one({"_id": doc["_id"]})
    return bool(fresh and fresh.get("applied") is True)


async def _find_ledger_dedupe(dedupe_key: str):
    prev = await db.ledger.find_one(
        {"dedupe_key": {"$in": _dedupe_variants(dedupe_key)}})
    if prev:
        return prev
    # قيد اتلخص شهريًا: مفتاح منع التكرار محفوظ في الملخص،
    # فإعادة المحاولة بعد التلخيص ما تصرفش تاني أبدًا
    variants = _dedupe_variants(dedupe_key)
    try:
        summary = await db.ledger_monthly_summaries.find_one(
            {"status": "active",
             "$or": [{"dedupe_keys": {"$in": variants}},
                     {"idempotency_keys": {"$in": variants}}]})
        if summary:
            return {"_id": summary["_id"], "username": summary.get("username"),
                    "type": summary.get("type"), "delta": 0,
                    "applied": True, "compacted": True,
                    "dedupe_key": variants[0]}
        # آية قراءة اتلخصت: موضعها في مجاميع الملخص
        raw = variants[-1]
        parts = raw.split(":")
        if len(parts) >= 5 and parts[0] == "reading":
            username = ":".join(parts[1:-3])
            khatma, surah, ayah = int(parts[-3]), int(parts[-2]), int(parts[-1])
            ranges = await _reading_summary_ranges([username])
            if _in_ranges(ranges.get((username, khatma), []),
                          _ayah_global_index(surah, ayah)):
                return {"_id": f"compacted:{raw}", "username": username,
                        "type": "reading", "delta": 0, "applied": True,
                        "compacted": True, "surah": surah, "ayah": ayah,
                        "khatma": khatma, "dedupe_key": variants[0]}
    except Exception:
        pass
    return None


async def _credit_once(dedupe_key: str, username: str, amount: int,
                       ledger_doc: dict, legacy_keys=None) -> bool:
    """إضافة رصيد مرة واحدة بمفتاح نظام فريد. True لو القيد اتعمل
    دلوقتي، False لو كان موجود (والتطبيق بيكمل لو ناقص).
    مفاتيح قديمة بلا بادئة sys: بتتفحص الأول فصرف قبل الإصلاح
    ما يتكررش بعد النشر."""
    _require_financial_indexes()
    for key in [dedupe_key, *(legacy_keys or [])]:
        prev = await _find_ledger_dedupe(key)
        if prev:
            if prev.get("applied") is not True:
                await _ensure_ledger_applied(prev)
            return False
    sys_key = _sys_key(dedupe_key)
    doc = {**ledger_doc, "username": username, "delta": int(amount),
           "dedupe_key": sys_key, "applied": False,
           "idempotency_key": sys_key}
    doc.setdefault("created_at", now())
    try:
        result = await db.ledger.insert_one(doc)
        doc["_id"] = result.inserted_id
    except DuplicateKeyError:
        prev = await _find_ledger_dedupe(dedupe_key) or await db.ledger.find_one(
            {"idempotency_key": {"$in": _dedupe_variants(dedupe_key)}})
        if prev and prev.get("applied") is not True:
            await _ensure_ledger_applied(prev)
        return False
    await _apply_ledger_doc(doc)
    return True


async def _debit_ledger_once(dedupe_key: str, username: str, amount: int,
                             ledger_doc: dict) -> bool:
    """خصم مرة واحدة بقيد فريد وشرط رصيد: True لو الخصم مطبق
    (دلوقتي أو من محاولة سابقة)، False لو الرصيد ما يكفيش.
    إعادة المحاولة بعد انقطاع ما تخصمش تاني أبدًا."""
    _require_financial_indexes()
    prev = await _find_ledger_dedupe(dedupe_key)
    if prev:
        return await _ensure_ledger_applied(prev)
    sys_key = _sys_key(dedupe_key)
    doc = {**ledger_doc, "username": username, "delta": -int(amount),
           "dedupe_key": sys_key, "applied": False,
           "idempotency_key": sys_key}
    doc.setdefault("created_at", now())
    try:
        result = await db.ledger.insert_one(doc)
        doc["_id"] = result.inserted_id
    except DuplicateKeyError:
        prev = await _find_ledger_dedupe(dedupe_key)
        return bool(prev) and await _ensure_ledger_applied(prev)
    return await _apply_ledger_doc(doc)


async def _debit(username: str, amount: int) -> bool:
    _require_financial_indexes()
    result = await db.users.update_one(
        {"_id": username, "gems": {"$gte": int(amount)}},
        {"$inc": {"gems": -int(amount)}})
    return result.matched_count == 1


async def _claim_cap_slot(counter_id: str, cap: int,
                          existing_count: int) -> bool:
    """حجز مكان في سقف (دعم/متابعة) بعدّاد ذري: العدّ ثم الإدخال
    كان بيكسر السقف تحت التوازي. العدّاد بيتهيأ من العدد الفعلي
    أول مرة بـsetOnInsert فالبيانات القديمة بلا عدّاد تتحسب صح."""
    if cap <= 0:
        return False
    await db.cap_counters.update_one(
        {"_id": counter_id},
        {"$setOnInsert": {"count": int(existing_count),
                          "updated_at": now()}},
        upsert=True)
    claimed = await db.cap_counters.find_one_and_update(
        {"_id": counter_id, "count": {"$lt": int(cap)}},
        {"$inc": {"count": 1}, "$set": {"updated_at": now()}},
        return_document=True)
    return claimed is not None


async def _release_cap_slot(counter_id: str):
    await db.cap_counters.update_one(
        {"_id": counter_id, "count": {"$gt": 0}},
        {"$inc": {"count": -1}, "$set": {"updated_at": now()}})


async def _reading_total_between(start, end) -> int:
    rows = await _deduped_reading_rows(start=start, end=end)
    total = sum(r["delta"] for r in rows)
    # ملخص شهر كامل جوه الفترة يتحسب، وملخص قبل الفترة ما يدخلش
    # ترتيب النهاردة/الأسبوع/الشهر. الإجمالي بلا بداية يشمل الكل.
    if db is not None:
        try:
            async for s in db.ledger_monthly_summaries.find(
                    {"status": "active", "type": "reading"}):
                m_start = _aware(s.get("month_start"))
                m_end = _aware(s.get("month_end"))
                if start is not None and (m_start is None
                                          or m_start < _aware(start)):
                    continue
                if end is not None and (m_end is None
                                        or m_end > _aware(end)):
                    continue
                total += int(s.get("reading_total_gems") or 0)
        except Exception:
            pass
    return total


async def _board_rows(board: str, start, end) -> list:
    """صفوف ترتيب بلا رقم مكرر: قيمة تنازلي، ثم الأقدم وصولًا،
    ثم معرّف قيد الوصول، ثم اسم المستخدم ثباتًا أخيرًا.
    المحظور والمحذوف بره الترتيب."""
    grouped = {}
    if board == "memorization":
        try:
            pipeline = [
                {"$match": {"status": "accepted",
                            "received_at": {"$gte": start, "$lt": end}}},
                {"$sort": {"received_at": 1, "_id": 1}},
                {"$group": {"_id": "$username", "value": {"$sum": 1},
                            "reached_at": {"$last": "$received_at"},
                            "reached_id": {"$last": "$_id"}}}]
            async for r in db.memorization_apple_events.aggregate(pipeline):
                grouped[r["_id"]] = {
                    "username": r["_id"],
                    "value": int(r.get("value") or 0),
                    "reached_at": _aware(r.get("reached_at")),
                    "reached_id": str(r.get("reached_id") or "")}
        except Exception:
            grouped = {}
            cursor = db.memorization_apple_events.find(
                {"status": "accepted",
                 "received_at": {"$gte": start, "$lt": end}}).sort(
                [("received_at", 1), ("_id", 1)])
            async for r in cursor:
                g = grouped.setdefault(r["username"], {
                    "username": r["username"], "value": 0,
                    "reached_at": None, "reached_id": ""})
                g["value"] += 1
                g["reached_at"] = _aware(r.get("received_at"))
                g["reached_id"] = str(r.get("_id"))
    else:
        # ترتيب القراءة من نفس قيود المصالحة بلا تكرار آية
        # وبلا ترقيع وبلا قيد لسه ما اتطبقش، وبلا أي كاش:
        # آية اتحسبت دلوقتي تظهر في اليوم/الأسبوع/الشهر في
        # أول طلب ترتيب بعدها على طول.
        for r in await _deduped_reading_rows(start=start, end=end):
            g = grouped.setdefault(r["username"], {
                "username": r["username"], "value": 0,
                "reached_at": None, "reached_id": ""})
            g["value"] += r["delta"]
            g["reached_at"] = r["created_at"]
            g["reached_id"] = r["ledger_id"]
    if not grouped:
        return []
    users = {}
    async for u in db.users.find(
            {"_id": {"$in": list(grouped)}},
            {"avatar_jpeg": 0, "device_public_key": 0,
             "bound_device": 0, "device_ids": 0}):
        users[u["_id"]] = u
    rows = []
    for username, g in grouped.items():
        u = users.get(username)
        if not u or u.get("banned") or u.get("deleting"):
            continue
        rows.append({**g, "user": u})
    rows.sort(key=lambda r: (-r["value"],
                             r["reached_at"] or now(),
                             r["reached_id"], r["username"]))
    for i, r in enumerate(rows):
        r["rank"] = i + 1
    return rows


def _period_identity(period: str, start) -> str:
    """هوية فترة ثابتة بالتاريخ: تغيير ساعة التجديد اليومية ما
    يعملش فترة جديدة لنفس اليوم ولا يعيد صرف مكافأة/دعم."""
    local = _aware(start).astimezone(CAIRO)
    if period == "monthly":
        return f"{local.year:04d}-{local.month:02d}"
    return local.date().isoformat()


def _support_period_query(board: str, period: str, period_key: str,
                          start) -> dict:
    if period == "daily":
        local = _aware(start).astimezone(CAIRO)
        day_start = datetime(local.year, local.month, local.day,
                             tzinfo=CAIRO).astimezone(timezone.utc)
        return {"board": board, "period": period,
                "$or": [{"period_key": period_key},
                        {"period_start": {"$gte": day_start,
                                          "$lt": day_start + timedelta(days=1)}}]}
    return {"board": board, "period": period,
            "$or": [{"period_key": period_key},
                    {"period_start": start}]}


async def _ensure_snapshot(board: str, period: str, start, end,
                           settings: dict) -> dict:
    identity = _period_identity(period, start)
    key = f"{board}:{period}:{identity}"
    existing = await db.leaderboard_snapshots.find_one(
        {"snapshot_key": key})
    if existing:
        return existing
    # لقطة قديمة بمفتاح وقت البدء لنفس الفترة: ترجع كما هي بحالتها
    # (مقفولة/مصروفة) فما تتعملش لقطة تانية تصرف من جديد
    legacy = await db.leaderboard_snapshots.find_one(
        {"snapshot_key": f"{board}:{period}:{start.isoformat()}"})
    if not legacy and period == "daily":
        local = _aware(start).astimezone(CAIRO)
        day_start = datetime(local.year, local.month, local.day,
                             tzinfo=CAIRO).astimezone(timezone.utc)
        legacy = await db.leaderboard_snapshots.find_one(
            {"board": board, "period": period,
             "period_start": {"$gte": day_start,
                              "$lt": day_start + timedelta(days=1)}})
    if legacy:
        return legacy
    doc = {"snapshot_key": key, "board": board, "period": period,
           "period_key": identity,
           "period_start": start, "period_end": end,
           "config": _reward_config(board, settings),
           "status": "open", "created_at": now()}
    try:
        await db.leaderboard_snapshots.insert_one(doc)
        return doc
    except DuplicateKeyError:
        return await db.leaderboard_snapshots.find_one(
            {"snapshot_key": key}) or doc


async def _streak_map(board: str, period: str, usernames: list) -> dict:
    """توالي المركز الأول من الفترات المغلقة بس، وشارة دائمة."""
    snaps = await db.leaderboard_snapshots.find(
        {"board": board, "period": period,
         "status": {"$in": ["closed", "paid", "notified"]}}).sort(
        "period_start", -1).limit(200).to_list(200)
    streaks = {u: 0 for u in usernames}
    alive = set(usernames)
    for snap in snaps:
        winners = snap.get("winners") or []
        first = winners[0].get("username") if winners else None
        for u in list(alive):
            if u == first:
                streaks[u] += 1
            else:
                alive.discard(u)
        if not alive:
            break
    badges = {}
    if usernames:
        async for b in db.user_badges.find(
                {"username": {"$in": usernames}, "board": board,
                 "period": period}):
            cur = badges.get(b["username"])
            if not cur or int(b.get("level") or 0) > int(cur.get("level") or 0):
                badges[b["username"]] = b
    return {u: {"first_streak": streaks.get(u, 0),
                "latest_badge": (badges[u].get("label")
                                 if u in badges else None),
                "highest_streak": int(
                    (badges.get(u) or {}).get("highest_streak") or 0)}
            for u in usernames}


async def _leaderboard_board(board: str, period: str, user: dict,
                             settings: dict) -> dict:
    if board == "memorization" and not settings.get(
            "memorization_leaderboard_enabled", True):
        raise HTTPException(403, "ترتيب الحفظ والمراجعة مقفول دلوقتي")
    start, end, period_key, _ = _period_bounds(period, settings)
    snapshot = await _ensure_snapshot(board, period, start, end, settings)
    config = (snapshot.get("config")
              if settings.get("leaderboard_config_freeze", True)
              else _reward_config(board, settings)) or _reward_config(
                  board, settings)
    rows = await _board_rows(board, start, end)
    total_reading = await _reading_total_between(start, end)
    pool, amounts = _pool_and_amounts(total_reading, config)
    top = rows[:50]
    me_row = next((r for r in rows if r["username"] == user["_id"]), None)
    shown = list({r["username"]: r for r in top}.values())
    if me_row and me_row["username"] not in [r["username"] for r in shown]:
        shown.append(me_row)
    usernames = [r["username"] for r in shown]
    streaks = await _streak_map(board, period, usernames)
    # دعم أول 3 ومتابعة
    support_counts, supported = {}, set()
    async for sup in db.leaderboard_supports.find(
            _support_period_query(board, period, period_key, start)):
        support_counts[sup["recipient"]] = support_counts.get(
            sup["recipient"], 0) + 1
        if sup["supporter"] == user["_id"]:
            supported.add(sup["recipient"])
    followed = set()
    async for f in db.follows.find({"follower": user["_id"]}):
        followed.add(f["target"])

    def view(r):
        u = r["user"]
        rank = r["rank"]
        item = {
            "rank": rank, "username": r["username"],
            "display_name": display_name_of(u),
            "gems": r["value"], "level": level_of(
                reading_xp_of(u), settings, u.get("level_bonus", 0))[0],
            "avatar_url": avatar_url(u["username"],
                                     u.get("avatar_updated_at"),
                                     u.get("google_picture", "")),
            "expected_reward_gems": (amounts[rank - 1]
                                     if rank <= len(amounts) else 0),
            "reached_at": _iso(r["reached_at"]),
            "reached_ledger_id": r["reached_id"],
            "support_count": support_counts.get(r["username"], 0),
            "supported_by_me": r["username"] in supported,
            "followed_by_me": r["username"] in followed,
            **streaks.get(r["username"], {"first_streak": 0,
                                          "latest_badge": None,
                                          "highest_streak": 0}),
        }
        if board == "memorization":
            item["apples"] = r["value"]
            item["apple_count"] = r["value"]
            if rank == 1:
                item["champion_label"] = "🍎🏆 بطل الحفظ والمراجعة"
        return item

    is_admin_view = bool(user.get("is_admin")) or (
        "leaderboard" in (user.get("permissions") or []))
    out = {
        "board": board, "period": period, "period_key": period_key,
        "period_start_at": _iso(start), "period_end_at": _iso(end),
        "period_ends_at": _iso(end), "server_now": _iso(now()),
        "items": [view(r) for r in top],
        "me": (view(me_row) if me_row else {
            "rank": None, "username": user["_id"],
            "display_name": display_name_of(user), "gems": 0,
            "apples": 0, "apple_count": 0,
            "level": level_of(reading_xp_of(user), settings,
                              user.get("level_bonus", 0))[0],
            "avatar_url": avatar_url(user["username"],
                                     user.get("avatar_updated_at"),
                                     user.get("google_picture", "")),
            "expected_reward_gems": 0,
            "support_count": support_counts.get(user["_id"], 0),
            "supported_by_me": False, "followed_by_me": False,
            **(await _streak_map(board, period, [user["_id"]])).get(
                user["_id"], {"first_streak": 0, "latest_badge": None,
                              "highest_streak": 0}),
        }),
        "reward_config": {"enabled": bool(config.get("enabled"))},
    }
    if is_admin_view:
        # النسبة والإجماليات للأدمن بس؛ الناس تشوف «مكافأة = الرقم»
        out["period_total_gems"] = total_reading
        out["period_total_apples"] = sum(r["value"] for r in rows) \
            if board == "memorization" else None
        out["reward_pool_gems"] = pool
        out["reward_config"] = config
    _lb_cache[period] = (time.time() + 5, rows)
    return out


async def _update_streak_badges(board: str, period: str, snapshot: dict):
    winners = snapshot.get("winners") or []
    if not winners:
        return
    first = winners[0]["username"]
    streaks = await _streak_map(board, period, [first])
    streak = streaks.get(first, {}).get("first_streak", 0)
    for level in (2, 7, 10, 20):
        if streak >= level:
            try:
                await db.user_badges.insert_one({
                    "badge_key": f"badge:{board}:{period}:{first}:{level}",
                    "username": first, "board": board, "period": period,
                    "level": level, "highest_streak": streak,
                    "label": f"🔥 الأول {level} مرات على التوالي",
                    "created_at": now()})
            except DuplicateKeyError:
                await db.user_badges.update_one(
                    {"badge_key": f"badge:{board}:{period}:{first}:{level}"},
                    {"$max": {"highest_streak": streak}})
    if streak == 7:
        await _notify(
            first, "أسبوع كامل في الصدارة",
            "فضلت الأول 7 مرات على التوالي، ربنا يبارك فيك يا بطل!",
            "memorization_leaderboard_streak_7"
            if board == "memorization" else "leaderboard_streak_7",
            days=7,
            dedupe_key=f"streak7:{board}:{period}:{first}:"
                       f"{snapshot['period_start'].isoformat()}")


async def _close_period(board: str, period: str, start, end,
                        settings: dict) -> dict | None:
    """قفل فترة وصرف مرة واحدة: لقطة، ثم صرف بقيد فريد، ثم
    إشعارات بمفاتيح فريدة. إعادة التشغيل تكمل الناقص بس."""
    snapshot = await _ensure_snapshot(board, period, start, end, settings)
    if snapshot.get("status") == "notified":
        return snapshot
    claimed = await db.leaderboard_snapshots.find_one_and_update(
        {"snapshot_key": snapshot["snapshot_key"],
         "$or": [{"status": {"$in": ["open", "closed", "paid"]}},
                 {"status": "closing",
                  "closing_at": {"$lt": now() - timedelta(minutes=10)}}]},
        {"$set": {"status": "closing", "closing_at": now()}},
        return_document=True)
    if not claimed:
        return await db.leaderboard_snapshots.find_one(
            {"snapshot_key": snapshot["snapshot_key"]})
    snapshot = claimed
    config = (snapshot.get("config")
              if settings.get("leaderboard_config_freeze", True)
              else _reward_config(board, settings)) or _reward_config(
                  board, settings)
    if not snapshot.get("winners"):
        rows = await _board_rows(board, start, end)
        total_reading = await _reading_total_between(start, end)
        pool, amounts = _pool_and_amounts(total_reading, config)
        winners = []
        for r in rows[:int(config.get("winner_count", 3) or 3)]:
            winners.append({
                "rank": r["rank"], "username": r["username"],
                "display_name": display_name_of(r["user"]),
                "value": r["value"],
                "reached_at": r["reached_at"],
                "share_percent": (config.get("shares") or [0])[
                    r["rank"] - 1] if r["rank"] <= len(
                        config.get("shares") or []) else 0,
                "reward_gems": amounts[r["rank"] - 1]
                if r["rank"] <= len(amounts) else 0,
            })
        await db.leaderboard_snapshots.update_one(
            {"snapshot_key": snapshot["snapshot_key"]},
            {"$set": {"winners": winners,
                      "period_total_gems": total_reading,
                      "reward_pool_gems": pool, "config": config,
                      "status": "closed", "closed_at": now()}})
        snapshot = await db.leaderboard_snapshots.find_one(
            {"snapshot_key": snapshot["snapshot_key"]})
    else:
        await db.leaderboard_snapshots.update_one(
            {"snapshot_key": snapshot["snapshot_key"]},
            {"$set": {"status": "closed"}})
        snapshot["status"] = "closed"
    # الصرف: رصيد فقط، قيد فريد لكل فائز، والمحذوف بعد اللقطة
    # مكافأته ملغاة موثقة بلا ترقية اللي بعده
    start_key = _period_identity(period, start)
    for w in snapshot.get("winners") or []:
        amount = int(w.get("reward_gems") or 0)
        if amount <= 0 or not config.get("enabled"):
            continue
        exists = await db.users.find_one({"_id": w["username"]},
                                         {"_id": 1, "banned": 1})
        if not exists:
            w["cancelled_deleted"] = True
            continue
        prefix = ("memorization_reward" if board == "memorization"
                  else "leaderboard_reward")
        await _credit_once(
            f"{prefix}:{period}:{start_key}:{w['username']}",
            w["username"], amount,
            {"type": prefix, "period": period, "rank": w["rank"],
             "created_at": now()},
            legacy_keys=[
                f"{prefix}:{period}:{start.isoformat()}:{w['username']}"])
    await db.leaderboard_snapshots.update_one(
        {"snapshot_key": snapshot["snapshot_key"]},
        {"$set": {"status": "paid", "paid_at": now(),
                  "winners": snapshot.get("winners") or []}})
    await _update_streak_badges(board, period, snapshot)
    # الإشعارات بعد الصرف بس وبمكافأة أكبر من صفر
    period_label = {"daily": "اليوم", "weekly": "الأسبوع",
                    "monthly": "الشهر"}[period]
    for w in snapshot.get("winners") or []:
        amount = int(w.get("reward_gems") or 0)
        if amount <= 0 or not config.get("enabled") or w.get(
                "cancelled_deleted"):
            continue
        kind_prefix = ("memorization_leaderboard_winner"
                       if board == "memorization"
                       else "leaderboard_winner")
        if w["rank"] == 1:
            await _notify_public(
                f"🏆 بطل ترتيب {period_label}",
                f"{w['display_name']} هو الأول في ترتيب {period_label} "
                f"وكسب {amount:,} 💎 — كمّل قراءة، الدور الجاي ممكن "
                f"يكون عليك!",
                f"{kind_prefix}_public",
                f"{board}-winner-public:{period}:{start_key}",
                extra={"board": board, "period": period, "rank": 1,
                       "display_name": w["display_name"],
                       "reward_gems": amount,
                       "apples": w.get("value") if board == "memorization"
                       else None},
                days=7)
        rank_word = {1: "الأول", 2: "الثاني", 3: "الثالث"}.get(
            w["rank"], f"رقم {w['rank']}")
        await _notify(
            w["username"], f"🎉 مبروك! ترتيبك {rank_word}",
            f"كسبت {amount:,} 💎 في ترتيب {period_label}، واتضافت "
            f"لرصيدك. كمّل وخلّيك في الصدارة!",
            f"{kind_prefix}_private", days=7,
            dedupe_key=f"{board}-winner-private:{period}:{start_key}:"
                       f"{w['username']}",
            extra={"board": board, "period": period, "rank": w["rank"],
                   "reward_gems": amount,
                   "apples": w.get("value") if board == "memorization"
                   else None})
    await db.leaderboard_snapshots.update_one(
        {"snapshot_key": snapshot["snapshot_key"]},
        {"$set": {"status": "notified", "notified_at": now()}})
    return await db.leaderboard_snapshots.find_one(
        {"snapshot_key": snapshot["snapshot_key"]})


class SupportIn(BaseModel):
    board: str = Field(default="reading", max_length=32)
    period: str = Field(default="daily", max_length=16)
    recipient: str = Field(default="", max_length=254)
    recipient_user_id: int | None = None
    period_key: str = Field(default="", max_length=64)
    idempotency_key: str = Field(default="", max_length=128)


@app.post("/api/leaderboard/support")
async def leaderboard_support(body: SupportIn,
                              user: dict = Depends(current_user)):
    """دعم أول 3: مرة واحدة لكل شخص وفترة وترتيب، سقف 3 أشخاص
    لكل داعم، بلا أي جواهر أو تأثير على مركز أو مكافأة."""
    ensure_not_banned(user)
    settings = await get_settings()
    if not settings.get("leaderboard_support_enabled", True):
        raise HTTPException(403, "الدعم مقفول دلوقتي من الإدارة")
    board = body.board if body.board in ("reading", "memorization") else None
    if not board:
        raise HTTPException(422, "الترتيب لازم reading أو memorization")
    _require_financial_indexes()
    start, end, period_key, _ = _period_bounds(body.period, settings)
    if body.period_key and body.period_key.split("@")[0] != period_key:
        raise HTTPException(409, detail={
            "detail": "الفترة دي خلصت، حدّث الترتيب",
            "error_code": "stale_period"})
    min_days = int(settings.get("leaderboard_support_min_account_days", 0) or 0)
    created = _aware(user.get("created_at"))
    if min_days and created and (now() - created).days < min_days:
        raise HTTPException(403, "حسابك لسه جديد على الدعم، كمّل قراءة الأول")
    recipient = (body.recipient or "").strip().lower()
    if body.recipient_user_id:
        doc = await db.users.find_one(
            {"user_id": body.recipient_user_id}, {"_id": 1})
        recipient = doc["_id"] if doc else recipient
    if not recipient or recipient == user["_id"]:
        raise HTTPException(422, "ما ينفعش تدعم نفسك")
    rows = await _board_rows(board, start, end)
    top3 = [r["username"] for r in rows[:3]]
    if recipient not in top3:
        raise HTTPException(409, detail={
            "detail": "الدعم لأول 3 بس في الترتيب دلوقتي",
            "error_code": "not_top3"})
    key = (f"support:{board}:{body.period}:{period_key}:"
           f"{user['_id']}:{recipient}")
    legacy_key = (f"support:{board}:{body.period}:{start.isoformat()}:"
                  f"{user['_id']}:{recipient}")
    period_query = _support_period_query(
        board, body.period, period_key, start)
    existing = await db.leaderboard_supports.find_one(
        {"support_key": {"$in": [key, legacy_key]}})
    if not existing:
        # مفيش سقف أشخاص (1.0.74): أول 3 بيتبدلوا في الفترة،
        # فدعم اللي دخل أول 3 جديد لازم ينجح من ضغطة واحدة.
        # القيد الوحيد مرة لكل شخص وفترة وترتيب بالمفتاح الفريد.
        try:
            await db.leaderboard_supports.insert_one({
                "support_key": key, "board": board, "period": body.period,
                "period_key": period_key, "period_start": start,
                "supporter": user["_id"],
                "recipient": recipient, "created_at": now()})
        except DuplicateKeyError:
            existing = True
    count = await db.leaderboard_supports.count_documents(
        {**period_query, "recipient": recipient})
    # إشعار بمفتاح فريد دايمًا: إعادة بعد انقطاع قبل الإشعار
    # توصّله، والتكرار العادي ما يعملش نسخة تانية
    expires = min(end + timedelta(hours=24), now() + timedelta(days=7))
    await _notify(
        recipient, "❤️ تم دعمك",
        f"❤️ تم دعمك من {display_name_of(user)} — كمّل يا بطل، "
        f"الناس بتشجعك!",
        "memorization_leaderboard_support"
        if board == "memorization" else "leaderboard_support",
        dedupe_key=f"sys:{key}", expires_at=expires,
        extra={"board": board, "period": body.period,
               "support_count": count,
               "supporter_name": display_name_of(user)})
    return {"ok": True, "support_count": count, "supported_by_me": True,
            "duplicate": bool(existing)}


class FollowIn(BaseModel):
    target: str = Field(max_length=254)
    follow: bool = True


_follow_hits: dict = {}


@app.post("/api/follows")
async def set_follow(body: FollowIn, user: dict = Depends(current_user)):
    ensure_not_banned(user)
    settings = await get_settings()
    if not settings.get("follows_enabled", True):
        raise HTTPException(403, "المتابعة مقفولة دلوقتي من الإدارة")
    hits = [t for t in _follow_hits.get(user["_id"], [])
            if time.time() - t < 60]
    if len(hits) >= 60:
        raise HTTPException(429, "طلبات كتير بسرعة، استنى شوية")
    hits.append(time.time())
    _follow_hits[user["_id"]] = hits
    target = await _resolve_user_id(body.target)
    if target == user["_id"]:
        raise HTTPException(422, "ما ينفعش تتابع نفسك")
    doc = await db.users.find_one({"_id": target},
                                  {"_id": 1, "banned": 1, "deleting": 1})
    if not doc or doc.get("deleting"):
        raise HTTPException(404, "المستخدم ده مش موجود")
    if doc.get("banned"):
        raise HTTPException(403, "المستخدم ده محظور")
    counter_id = f"follows:{user['_id']}"
    if body.follow:
        _require_financial_indexes()
        already = await db.follows.find_one(
            {"follower": user["_id"], "target": target})
        if not already:
            # سقف المتابعة بعدّاد ذري يتهيأ من العدد الفعلي،
            # فطلبات متوازية لأهداف مختلفة ما تكسرش السقف
            count = await db.follows.count_documents(
                {"follower": user["_id"]})
            cap = int(settings.get("follows_max_per_user", 200) or 200)
            if not await _claim_cap_slot(counter_id, cap, count):
                raise HTTPException(409, f"وصلت لحد المتابعة {cap} شخص")
            try:
                await db.follows.insert_one({
                    "follower": user["_id"], "target": target,
                    "created_at": now()})
            except DuplicateKeyError:
                await _release_cap_slot(counter_id)
            except Exception:
                await _release_cap_slot(counter_id)
                raise
    else:
        result = await db.follows.delete_one(
            {"follower": user["_id"], "target": target})
        if result.deleted_count:
            await _release_cap_slot(counter_id)
    return {"ok": True, "followed_by_me": bool(body.follow),
            "target": target}


@app.get("/api/follows")
async def my_follows(user: dict = Depends(current_user)):
    ensure_not_banned(user)
    rows = await db.follows.find({"follower": user["_id"]}).to_list(1000)
    return {"items": [{"username": r["target"],
                       "created_at": _iso(r.get("created_at"))}
                      for r in rows]}


async def _close_follow_session(session: dict, settings: dict):
    """إشعار «خلص قراءته» مرة واحدة لكل جلسة ولكل متابِع حالي.
    المطالبة False->sending، والإشعارات بمفاتيح فريدة، ثم True:
    انقطاع في النص تكمله إعادة بعد مهلة بلا إشعارات مكررة."""
    claimed = await db.follow_sessions.find_one_and_update(
        {"_id": session["_id"],
         "$or": [{"notified": False},
                 {"notified": {"$exists": False}},
                 {"notified": "sending",
                  "sending_at": {"$lt": now() - timedelta(minutes=2)}}]},
        {"$set": {"notified": "sending", "sending_at": now()}},
        return_document=True)
    if not claimed:
        return
    session = claimed
    async def _finish():
        await db.follow_sessions.update_one(
            {"_id": session["_id"], "notified": "sending"},
            {"$set": {"notified": True, "closed_at": now()},
             "$unset": {"sending_at": ""}})
    min_ayahs = int(settings.get("follow_session_min_ayahs", 1) or 1)
    if int(session.get("ayahs") or 0) < min_ayahs:
        await _finish()
        return
    reader = await db.users.find_one({"_id": session["username"]},
                                     {"avatar_jpeg": 0})
    if not reader or reader.get("banned"):
        await _finish()
        return
    started = _aware(session.get("started_at")) or now()
    ended = _aware(session.get("last_progress_at")) or now()
    minutes = max(1, int(round((ended - started).total_seconds() / 60)))
    duration_text = (f"{minutes} دقيقة" if minutes < 60 else
                     f"{minutes // 60} ساعة و{minutes % 60} دقيقة")
    group_minutes = int(settings.get("follow_notify_group_minutes", 60) or 0)
    async for f in db.follows.find({"target": session["username"]}):
        follower = f["follower"]
        dedupe = f"sys:follow-session:{session['_id']}:{follower}"
        if group_minutes > 0:
            recent = await db.broadcasts.find_one({
                "kind": "follow_session_done",
                "target_username": follower,
                "about_username": session["username"],
                "dedupe_key": {"$nin": [dedupe,
                                        f"follow-session:{session['_id']}:{follower}"]},
                "created_at": {"$gte": now() - timedelta(
                    minutes=group_minutes)}})
            if recent:
                continue
        await _notify(
            follower, f"{display_name_of(reader)} خلص قراءته",
            f"{display_name_of(reader)} خلص قراءته وقرأ من سورة "
            f"{session.get('from_surah')} آية {session.get('from_ayah')} "
            f"لسورة {session.get('to_surah')} آية "
            f"{session.get('to_ayah')} وخدت معاه {duration_text}.",
            "follow_session_done", days=1, about=session["username"],
            dedupe_key=dedupe,
            extra={"display_name": display_name_of(reader),
                   "avatar_url": avatar_url(
                       reader["username"], reader.get("avatar_updated_at"),
                       reader.get("google_picture", "")),
                   "from_surah": session.get("from_surah"),
                   "from_ayah": session.get("from_ayah"),
                   "to_surah": session.get("to_surah"),
                   "to_ayah": session.get("to_ayah"),
                   "duration_minutes": minutes})
    await _finish()


_profile_hits: dict = {}


@app.get("/api/users/{username}/public-profile")
async def public_profile(username: str,
                         user: dict = Depends(current_user)):
    """ملف عام بس: بلا بريد ولا رصيد ولا آخر فتح ولا جهاز."""
    ensure_not_banned(user)
    hits = [t for t in _profile_hits.get(user["_id"], [])
            if time.time() - t < 60]
    if len(hits) >= 120:
        raise HTTPException(429, "طلبات كتير بسرعة، استنى شوية")
    hits.append(time.time())
    _profile_hits[user["_id"]] = hits
    target_id = await _resolve_user_id(username)
    target = await db.users.find_one(
        {"_id": target_id}, {"avatar_jpeg": 0, "device_public_key": 0,
                             "bound_device": 0, "device_ids": 0})
    if not target or target.get("banned") or target.get("deleting"):
        raise HTTPException(404, "المستخدم ده مش موجود")
    settings = await get_settings()
    pos = target.get("position") or {"surah": 1, "ayah": 1, "khatma": 1}
    badges = []
    highest = 0
    async for b in db.user_badges.find({"username": target_id}):
        badges.append({"board": b.get("board"), "period": b.get("period"),
                       "level": b.get("level"), "label": b.get("label")})
        highest = max(highest, int(b.get("highest_streak") or 0))
    return {
        "display_name": display_name_of(target),
        "avatar_url": avatar_url(target["username"],
                                 target.get("avatar_updated_at"),
                                 target.get("google_picture", "")),
        "level": level_of(reading_xp_of(target), settings,
                          target.get("level_bonus", 0))[0],
        "khatm_count": max(0, int(pos.get("khatma", 1) or 1) - 1),
        "current_surah": pos.get("surah", 1),
        "current_ayah": pos.get("ayah", 1),
        "badges": badges, "highest_streak": highest,
    }



# ---------------- المهام اليومية ومهام الحفظ ----------------

async def _pages_read_between(username: str, start, end) -> float:
    """صفحات القراءة المؤكدة في الفترة من قيود ledger.

    نسبة الصفحة بتتحسب من السورة والآية نفسها دايمًا، ولا
    نعتمد على page_fraction المخزنة وحدها: قيود قبل 1.0.73
    ما فيهاش الحقل أصلًا، وقيود اتسجلت وبيانات حدود الصفحات
    غايبة اتخزنت صفرًا، فكانت المهمة تظهر جاهزة في التطبيق
    (تقدمه المحلي صح) والخادم يرفض الاستلام «ما خلصتهاش».
    الأكبر بين المخزنة والمحسوبة بيمنع نقصان أي قيد قديم،
    والقيمتين من الخادم نفسه فمفيش باب تلاعب من العميل."""
    # نفس الآية في نفس الختمة تتحسب مرة واحدة في الفترة حتى لو
    # ليها قيد ترقيع وقيد إتمام حقيقي وصل متأخر، فلا تضيع ولا
    # تتضاعف. ختمة جديدة لنفس الآية تقدم حقيقي وتتحسب تاني.
    per_ayah: dict = {}
    async for r in db.ledger.find(
            {"username": username, "type": "reading",
             "created_at": {"$gte": start, "$lt": end}},
            {"page_fraction": 1, "surah": 1, "ayah": 1, "khatma": 1}):
        try:
            stored = float(r.get("page_fraction") or 0)
        except (TypeError, ValueError):
            stored = 0.0
        try:
            surah = int(r.get("surah") or 0)
            ayah = int(r.get("ayah") or 0)
            khatma = int(r.get("khatma") or 1)
        except (TypeError, ValueError):
            surah = ayah = 0
            khatma = 1
        computed = ayah_page_fraction(surah, ayah)
        key = (khatma, surah, ayah) if surah and ayah else ("_id", r.get("_id"))
        per_ayah[key] = max(per_ayah.get(key, 0.0), stored, computed)
    return sum(per_ayah.values())


def _claim_period_query(period_key: str) -> dict:
    """مطالبات الفترة الحالية بس، شاملة صيغة قديمة date@hour
    عشان تغيير ساعة التجديد/النشر ما يعيدش استلام نفس اليوم.
    هوية التصفير date#rN ما بتطابقش date ولا date@hour، وهوية
    date ما بتطابقش date#rN، فاستلامات قبل/بعد التصفير منفصلة."""
    return {"period_key": {"$regex": f"^{re.escape(period_key)}(@|$)"}}


async def _daily_tasks_state(user: dict, settings: dict) -> dict:
    (start, effective_start, end, period_key, base_key,
     reset_seq, reset_at) = _daily_task_period(settings)
    pages = await _pages_read_between(user["_id"], effective_start, end)
    claim_rows = [r async for r in db.daily_task_claims.find(
        {"username": user["_id"], **_claim_period_query(period_key)})]
    # استلام اتسجل وانقطع الرد قبل الصرف: صرفه هنا بمفتاحه
    # الحتمي نفسه، فلا يضيع ولا يتكرر مهما تحدثت الحالة.
    for r in claim_rows:
        rk = str(r.get("period_key") or period_key)
        legacy = ([f"daily_task:{user['_id']}:{base_key}:{r['task_id']}"]
                  if "@" in rk else [])
        await _credit_once(
            f"daily_task:{user['_id']}:{rk}:{r['task_id']}",
            user["_id"], int(r.get("reward_gems") or 0),
            {"type": "daily_task_reward", "task_id": r["task_id"],
             "period_key": rk, "created_at": now()},
            legacy_keys=legacy)
    claimed = list(dict.fromkeys(r["task_id"] for r in claim_rows))
    streaks = user.get("daily_task_streaks") or {}
    first_login = next((d for d in settings["daily_tasks_definitions"]
                        if d["kind"] == "login"), None)
    login_streak_day = 1
    last_start_ms = 0
    last_claimed_day = 0
    if first_login:
        st = streaks.get(first_login["id"]) or {}
        login_streak_day = int(st.get("next_day") or 1)
        last_start_ms = int(st.get("last_period_start_ms") or 0)
        last_key = str(st.get("last_period_key") or "")
        if not last_key and last_start_ms:
            last_key = datetime.fromtimestamp(
                last_start_ms / 1000, timezone.utc).astimezone(
                    CAIRO).date().isoformat()
        last_base = _base_period_key(last_key)
        if last_base and last_base < base_key and first_login.get(
                "sequence_reset_on_miss", True):
            _, _, prev_key = _task_period_bounds(
                settings, at=start - timedelta(seconds=1))
            if last_base < prev_key:
                login_streak_day = 1
        last_claimed_day = int(st.get("last_claimed_day") or 0)
        if (reset_at and last_base == base_key
                and first_login["id"] not in claimed
                and last_claimed_day):
            # استلم النهاردة قبل التصفير ولسه ما استلمش بعده:
            # اللي هياخده نفس يوم السلسلة، مش اليوم اللي بعده
            login_streak_day = last_claimed_day
    return {
        "period_key": period_key,
        "base_period_key": base_key,
        "reset_seq": reset_seq if reset_at else 0,
        "reset_at": _iso(reset_at),
        "period_start_at": _iso(effective_start),
        "period_end_at": _iso(end),
        "period_start_ms": int(effective_start.timestamp() * 1000),
        "period_end_ms": int(end.timestamp() * 1000),
        "pages_read": round(pages, 6),
        "claimed_task_ids": claimed,
        "server_claimed_task_ids": claimed,
        "server_confirmed": True,
        "login_streak_day": login_streak_day,
        "last_login_claim_period_start_ms": last_start_ms,
        "last_login_claimed_day": last_claimed_day,
        "definitions": settings["daily_tasks_definitions"],
    }


class ClaimIn(BaseModel):
    period_key: str = Field(default="", max_length=64)
    idempotency_key: str = Field(default="", max_length=128)


@app.post("/api/daily-tasks/{task_id}/claim")
async def claim_daily_task(task_id: str, body: ClaimIn,
                           user: dict = Depends(current_user)):
    """استلام مرة واحدة: قيد فريد (مستخدم، فترة، مهمة) هو القفل
    الذري، والمكافأة رصيد فقط بقيمة لحظة القفل."""
    ensure_not_banned(user)
    _require_financial_indexes()
    settings = await get_settings(fresh=True)
    if not settings.get("daily_tasks_enabled", True):
        raise HTTPException(403, "المهام اليومية مقفولة دلوقتي")
    definition = next((d for d in settings["daily_tasks_definitions"]
                       if d["id"] == task_id), None)
    if not definition or not definition.get("enabled", True):
        raise HTTPException(404, "المهمة دي مش موجودة")
    (start, effective_start, end, period_key, base_key,
     reset_seq, reset_at) = _daily_task_period(settings)
    # بعد تصفير، هوية ما قبل التصفير (base أو base@hour) قديمة
    # ولازم stale؛ قبل أي تصفير الصيغة القديمة لسه مقبولة
    # عبور نص الليل أو حالة متكاشة ما يقفلش الاستلام: فترة
    # يوم تاني نية استلام الفترة الحالية، والجاهزية والقيد
    # الفريد من الخادم. هوية نفس اليوم قبل تصفير أدمن بس
    # تفضل stale عشان تقدم ما قبل التصفير ما يتصرفش.
    if (body.period_key and body.period_key != period_key
            and _base_period_key(body.period_key) == base_key
            and reset_at):
        raise HTTPException(409, detail={
            "detail": "المهام اتصفّرت، حدّث المهام واستلم من جديد",
            "error_code": "stale_period"})
    # استلمها خلاص في الفترة دي (قبل تحديث إجباري مثلًا) ورجع
    # ضغط من واجهة قديمة: الرد «تم الاستلام» مش «ما خلصتهاش»،
    # حتى لو صفحات الخادم دلوقتي أقل من المطلوب لأي سبب.
    existing = await db.daily_task_claims.find_one(
        {"username": user["_id"], **_claim_period_query(period_key),
         "task_id": task_id})
    if existing:
        reward = int(existing.get("reward_gems") or 0)
        existing_key = str(existing.get("period_key") or period_key)
        # مفتاح قديم بس لو الاستلام نفسه بصيغة date@hour؛ استلام
        # بعد تصفير (#rN) مفتاحه جديد وممنوع يتصادم مع صرف
        # ما قبل التصفير فيضيع الاستلام التاني
        legacy = ([f"daily_task:{user['_id']}:{base_key}:{task_id}"]
                  if "@" in existing_key else [])
        await _credit_once(
            f"daily_task:{user['_id']}:{existing_key}:{task_id}",
            user["_id"], reward,
            {"type": "daily_task_reward", "task_id": task_id,
             "period_key": existing_key, "created_at": now()},
            legacy_keys=legacy)
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True,
                "already_claimed": True, "reward_gems": 0,
                "claimed_reward_gems": reward,
                "gems": fresh.get("gems", 0),
                "daily_tasks": await _daily_tasks_state(fresh, settings)}
    # جاهزية من بيانات الخادم بس
    streak_day = 1
    if definition["kind"] == "pages":
        pages = await _pages_read_between(
            user["_id"], effective_start, end)
        if pages + 1e-9 < definition["required_pages"]:
            raise HTTPException(409, detail={
                "detail": "لسه ما خلصتش المهمة دي",
                "error_code": "not_ready", "pages_read": round(pages, 6),
                "required_pages": definition["required_pages"],
                "period_key": period_key})
    elif definition.get("sequence_enabled"):
        st = (user.get("daily_task_streaks") or {}).get(task_id) or {}
        last_ms = int(st.get("last_period_start_ms") or 0)
        last_key = str(st.get("last_period_key") or "")
        if not last_key and last_ms:
            last_key = datetime.fromtimestamp(
                last_ms / 1000, timezone.utc).astimezone(
                    CAIRO).date().isoformat()
        _, _, prev_key = _task_period_bounds(
            settings, at=start - timedelta(seconds=1))
        last_base = _base_period_key(last_key)
        if last_base == base_key:
            # استلم النهاردة قبل التصفير: نفس يوم السلسلة تاني،
            # لا يرجع للأول ولا يتقدم يوم زيادة في نفس اليوم
            streak_day = int(st.get("last_claimed_day") or 1)
        elif last_base == prev_key:
            streak_day = int(st.get("next_day") or 1)
        elif definition.get("sequence_reset_on_miss", True):
            streak_day = 1
        else:
            streak_day = int(st.get("next_day") or 1)
        days = int(definition.get("sequence_days") or 7)
        if streak_day > days:
            # السلسلة تلف دائمًا ليوم 1: التسجيل اليومي ما
            # يقفلش نهائيًا على قديم أو جديد.
            streak_day = 1
    if definition.get("sequence_enabled") and definition["kind"] == "login":
        seq = definition.get("sequence_rewards") or []
        reward = int(seq[streak_day - 1]) if streak_day - 1 < len(seq) \
            else int(definition["reward_gems"]) * streak_day
        if reward <= 0:
            reward = int(definition["reward_gems"])
    else:
        reward = int(definition["reward_gems"])
    claim = {"username": user["_id"], "period_key": period_key,
             "period_start": effective_start, "task_id": task_id,
             "reward_gems": reward, "streak_day": streak_day,
             "reset_seq": reset_seq if reset_at else 0,
             "idempotency_key": body.idempotency_key[:128],
             "created_at": now()}
    # تصفير أثناء حساب الجاهزية يوقف الاستلام القديم قبل القفل
    await _assert_tasks_epoch_unchanged(reset_seq)
    try:
        await db.daily_task_claims.insert_one(claim)
        won = True
    except DuplicateKeyError:
        won = False
        claim = await db.daily_task_claims.find_one(
            {"username": user["_id"], "period_key": period_key,
             "task_id": task_id}) or claim
        reward = int(claim.get("reward_gems") or 0)
    if won:
        try:
            # وتصفير وقع بين القفل والصرف: شيل قفلنا وارجع stale
            # بلا صرف، فالاستلام يتعاد بهوية وتقدم ما بعد التصفير
            await _assert_tasks_epoch_unchanged(reset_seq)
        except HTTPException:
            await db.daily_task_claims.delete_one(
                {"_id": claim["_id"], "username": user["_id"],
                 "period_key": period_key, "task_id": task_id})
            raise
    await _credit_once(
        f"daily_task:{user['_id']}:{period_key}:{task_id}",
        user["_id"], reward,
        {"type": "daily_task_reward", "task_id": task_id,
         "period_key": period_key, "created_at": now()})
    if won and definition["kind"] == "login":
        days = int(definition.get("sequence_days") or 7)
        next_day = streak_day + 1
        if next_day > days:
            next_day = 1
        await db.users.update_one(
            {"_id": user["_id"]},
            {"$set": {f"daily_task_streaks.{task_id}": {
                "next_day": next_day, "last_claimed_day": streak_day,
                "last_period_key": period_key,
                "last_period_start_ms": int(start.timestamp() * 1000)}}})
        user = await db.users.find_one({"_id": user["_id"]}) or user
    fresh = await db.users.find_one({"_id": user["_id"]}) or user
    return {"ok": True, "duplicate": not won,
            "already_claimed": not won,
            "reward_gems": reward if won else 0,
            "claimed_reward_gems": reward,
            "gems": fresh.get("gems", 0),
            "daily_tasks": await _daily_tasks_state(fresh, settings)}


_MEMORIZATION_TASK_PAGES = {"memorize_1_page": 1, "memorize_10_pages": 10,
                            "memorize_50_pages": 50,
                            "memorize_100_pages": 100}


async def _memorization_tasks_state(user: dict, settings: dict) -> dict:
    (start, effective_start, end, period_key, base_key,
     reset_seq, reset_at) = _memorization_task_period(settings)
    # صفحات مهام الحفظ: نفس الآية في نفس اليوم تتحسب مرة واحدة
    # مهما اتكررت في جلسات/مرات مختلفة، فتكرار آية قصيرة ما
    # يفتحش مهمة صفحات. التفاح نفسه يفضل بعدّ التكرار لترتيب
    # الحفظ (التكرار أصل الحفظ، وسقوفه بتحكم الأدمن) — تغييره
    # كان هيغيّر مراكز ومكافآت قائمة، فالحذر هنا مقصود.
    pages = 0.0
    seen_ayahs = set()
    async for r in db.memorization_apple_events.find(
            {"username": user["_id"], "status": "accepted",
             "received_at": {"$gte": effective_start, "$lt": end}},
            {"surah": 1, "ayah": 1}):
        ayah_key = (int(r.get("surah") or 1), int(r.get("ayah") or 1))
        if ayah_key in seen_ayahs:
            continue
        seen_ayahs.add(ayah_key)
        pages += ayah_page_fraction(*ayah_key)
    claim_rows = [r async for r in db.memorization_task_claims.find(
        {"username": user["_id"], "period_key": period_key})]
    for r in claim_rows:
        await _credit_once(
            f"memorization_task:{user['_id']}:{period_key}:{r['task_id']}",
            user["_id"], int(r.get("reward_gems") or 0),
            {"type": "memorization_task_reward", "task_id": r["task_id"],
             "period_key": period_key, "created_at": now()})
    claimed = [r["task_id"] for r in claim_rows]
    rewards = {**DEFAULT_SETTINGS["memorization_task_rewards"],
               **(settings.get("memorization_task_rewards") or {})}
    return {"period_key": period_key, "base_period_key": base_key,
            "reset_seq": reset_seq if reset_at else 0,
            "reset_at": _iso(reset_at),
            "period_start_at": _iso(effective_start),
            "period_end_at": _iso(end), "pages_read": round(pages, 6),
            "claimed_task_ids": claimed,
            "definitions": [{"id": tid, "required_pages": pg,
                             "reward_gems": int(rewards.get(tid, 0))}
                            for tid, pg in _MEMORIZATION_TASK_PAGES.items()]}


@app.post("/api/memorization-tasks/{task_id}/claim")
async def claim_memorization_task(task_id: str, body: ClaimIn,
                                  user: dict = Depends(current_user)):
    ensure_not_banned(user)
    _require_financial_indexes()
    settings = await get_settings(fresh=True)
    if not settings.get("memorization_tasks_enabled", True):
        raise HTTPException(403, "مهام الحفظ مقفولة دلوقتي")
    if task_id not in _MEMORIZATION_TASK_PAGES:
        raise HTTPException(404, "المهمة دي مش موجودة")
    state = await _memorization_tasks_state(user, settings)
    if (body.period_key and body.period_key != state["period_key"]
            and _base_period_key(body.period_key) == state["base_period_key"]
            and state["reset_at"]):
        raise HTTPException(409, detail={
            "detail": "المهام اتصفّرت، حدّث المهام واستلم من جديد",
            "error_code": "stale_period"})
    if task_id in state["claimed_task_ids"]:
        existing = await db.memorization_task_claims.find_one(
            {"username": user["_id"], "period_key": state["period_key"],
             "task_id": task_id}) or {}
        reward = int(existing.get("reward_gems") or 0)
        await _credit_once(
            f"memorization_task:{user['_id']}:{state['period_key']}:{task_id}",
            user["_id"], reward,
            {"type": "memorization_task_reward", "task_id": task_id,
             "period_key": state["period_key"], "created_at": now()})
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True,
                "already_claimed": True, "reward_gems": 0,
                "claimed_reward_gems": reward,
                "gems": fresh.get("gems", 0),
                "memorization_tasks": await _memorization_tasks_state(
                    fresh, settings)}
    if state["pages_read"] + 1e-9 < _MEMORIZATION_TASK_PAGES[task_id]:
        raise HTTPException(409, detail={
            "detail": "لسه ما خلصتش المهمة دي",
            "error_code": "not_ready",
            "pages_read": state["pages_read"],
            "required_pages": _MEMORIZATION_TASK_PAGES[task_id],
            "period_key": state["period_key"]})
    reward = int({**DEFAULT_SETTINGS["memorization_task_rewards"],
                  **(settings.get("memorization_task_rewards") or {})}.get(
        task_id, 0))
    claim = {"username": user["_id"], "period_key": state["period_key"],
             "task_id": task_id, "reward_gems": reward,
             "reset_seq": state["reset_seq"],
             "idempotency_key": body.idempotency_key[:128],
             "created_at": now()}
    # تصفير أثناء حساب الجاهزية يوقف الاستلام القديم قبل القفل
    epoch_seq = _tasks_reset_epoch(settings)["seq"]
    await _assert_tasks_epoch_unchanged(epoch_seq)
    try:
        await db.memorization_task_claims.insert_one(claim)
        won = True
    except DuplicateKeyError:
        won = False
        claim = await db.memorization_task_claims.find_one(
            {"username": user["_id"], "period_key": state["period_key"],
             "task_id": task_id}) or claim
        reward = int(claim.get("reward_gems") or 0)
    if won:
        try:
            await _assert_tasks_epoch_unchanged(epoch_seq)
        except HTTPException:
            await db.memorization_task_claims.delete_one(
                {"_id": claim["_id"], "username": user["_id"],
                 "period_key": state["period_key"], "task_id": task_id})
            raise
    await _credit_once(
        f"memorization_task:{user['_id']}:{state['period_key']}:{task_id}",
        user["_id"], reward,
        {"type": "memorization_task_reward", "task_id": task_id,
         "period_key": state["period_key"], "created_at": now()})
    fresh = await db.users.find_one({"_id": user["_id"]}) or user
    return {"ok": True, "duplicate": not won,
            "reward_gems": reward if won else 0,
            "claimed_reward_gems": reward,
            "gems": fresh.get("gems", 0),
            "memorization_tasks": await _memorization_tasks_state(
                fresh, settings)}


class ResetTasksTodayIn(BaseModel):
    # مفتاح لكل ضغطة تأكيد مقصودة: إعادة إرسال نفس الطلب
    # (دبل كليك/انقطاع نت) ترجع نفس التصفير بلا seq جديد،
    # ومفتاح جديد = تصفير جديد مقصود. فاضي = كل طلب تصفير.
    idempotency_key: str = Field(default="", max_length=128)


@app.post("/api/admin/tasks/reset-today")
async def admin_reset_tasks_today(
        body: ResetTasksTodayIn | None = None,
        user: dict = Depends(admin_user)):
    """تصفير مهام النهاردة عند كل الناس كإن اليوم لسه بدأ.

    ما بيحذفش حاجة: لا جواهر ولا قيود قراءة ولا استلامات قديمة
    ولا ترتيب. بيكتب reset epoch جديد في settings بس (seq يزيد
    ذريًا + لحظة التصفير + قاعدتا فترة النهاردة للقراءة والحفظ)،
    فالهوية بتبقى base#r{seq} والتقدم بيتحسب من لحظة التصفير
    بس، واللي استلم واللي ما استلمش يقدر يستلم مرة واحدة بعدها
    بمفاتيح صرف جديدة، وبكرة كل حاجة ترجع طبيعية لوحدها."""
    if not user.get("is_admin") and "daily_tasks" not in (
            user.get("permissions") or []):
        raise HTTPException(403, "الصلاحية دي مش معاك، كلّم الأدمن")
    _require_financial_indexes()
    # تصفيرات متزامنة تتسلسل: لحظة كل تصفير بعد اللي قبله،
    # فلا reset_at يرجع لورا ولا تقدم يتحسب في عصرين
    async with _tasks_reset_lock:
        return await _reset_tasks_today_locked(body, user)


_tasks_reset_lock = asyncio.Lock()


async def _reset_tasks_today_locked(body, user):
    key = (body.idempotency_key.strip()[:128] if body else "") \
        or f"auto:{secrets.token_urlsafe(24)}"
    settings = await get_settings(fresh=True)
    moment = now()
    daily_base = _task_period_bounds(settings, at=moment)[2]
    memorization_base = moment.astimezone(CAIRO).date().isoformat()
    # تحديث ذري واحد: seq+1 ولحظة تصفير لا ترجع لورا أبدًا حتى
    # لو تصفيرين اتزامنوا، وشرط المفتاح يمنع تكرار نفس الطلب
    pipeline = [{"$set": {"daily_tasks_reset_epoch": {
        "seq": {"$add": [
            {"$ifNull": ["$daily_tasks_reset_epoch.seq", 0]}, 1]},
        "reset_at": {"$max": [moment, {"$ifNull": [
            "$daily_tasks_reset_epoch.reset_at", moment]}]},
        "daily_base_period_key": daily_base,
        "memorization_base_period_key": memorization_base,
        "idempotency_key": key,
        "reset_by": user["_id"],
    }}}]
    duplicate = False
    doc = None
    for _ in range(3):
        try:
            doc = await db.settings.find_one_and_update(
                {"_id": "app",
                 "daily_tasks_reset_epoch.idempotency_key": {"$ne": key}},
                pipeline, upsert=True, return_document=True)
            break
        except DuplicateKeyError:
            existing = await db.settings.find_one({"_id": "app"})
            epoch = sanitize_tasks_reset_epoch(
                (existing or {}).get("daily_tasks_reset_epoch"))
            if epoch["idempotency_key"] == key and epoch["seq"]:
                duplicate = True
                doc = existing
                break
            # مستند الإعدادات اتعمل لحظيًا من طلب موازي بمفتاح
            # تاني: أعد المحاولة على المستند الموجود
            continue
    if doc is None:
        raise HTTPException(503, "التصفير ما اتحسمش، جرّب تاني")
    invalidate_settings_cache()
    fresh = await get_settings(fresh=True)
    epoch = _tasks_reset_epoch(fresh)
    daily_period = _daily_task_period(fresh)
    memorization_period = _memorization_task_period(fresh)
    if not duplicate:
        await log_event(user["_id"], "tasks_reset_today",
                        reset_seq=epoch["seq"],
                        daily_base_period_key=daily_base,
                        memorization_base_period_key=memorization_base)
    return {"ok": True, "duplicate": duplicate,
            "reset_seq": epoch["seq"],
            "reset_at": _iso(epoch["reset_at_dt"]),
            "daily_period_key": daily_period[3],
            "memorization_period_key": memorization_period[3],
            "daily_base_period_key": daily_period[4],
            "memorization_base_period_key": memorization_period[4]}


# ---------------- التبرعات ----------------

def _fingerprint(payload: dict) -> str:
    return hashlib.sha256(json.dumps(
        payload, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


async def _notify_admins_once(title, body, kind, dedupe_key, about="",
                              perm="donations", extra=None, days=7):
    targets = [ADMIN_EMAIL]
    try:
        async for m in db.users.find(
                {"is_moderator": True, "permissions": perm}, {"_id": 1}):
            if m["_id"] != ADMIN_EMAIL:
                targets.append(m["_id"])
    except Exception:
        pass
    for t in targets:
        await _notify(t, title, body, kind, days=days, about=about,
                      dedupe_key=f"{dedupe_key}:{t}", extra=extra)


def _donation_public_view(d: dict) -> dict:
    anonymous = bool(d.get("anonymous"))
    return {"id": str(d["_id"]), "kind": "program_donation",
            "amount_gems": int(d.get("amount_gems") or 0),
            "anonymous": anonymous,
            "display_name": "فاعل خير" if anonymous else (
                d.get("donor_name") or "فاعل خير"),
            "created_at": _iso(d.get("created_at"))}


async def _donation_admin_view(d: dict) -> dict:
    donor = await db.users.find_one({"_id": d.get("donor")},
                                    {"display_name": 1, "name": 1,
                                     "username": 1})
    recipient = await db.users.find_one({"_id": d.get("recipient")},
                                        {"display_name": 1, "name": 1,
                                         "username": 1}) \
        if d.get("recipient") else None
    required = float(d.get("required_pages") or 0)
    completed = float(d.get("completed_pages") or 0)
    return {
        "id": str(d["_id"]), "kind": d.get("kind"),
        "donor_name": d.get("donor_name") or (
            display_name_of(donor) if donor else ""),
        "donor_email": d.get("donor"),
        "recipient_name": (display_name_of(recipient)
                           if recipient else d.get("recipient_name") or ""),
        "recipient_email": d.get("recipient"),
        "amount_gems": int(d.get("amount_gems") or 0),
        "required_pages": required, "completed_pages": round(completed, 6),
        "remaining_pages": round(max(0.0, required - completed), 6),
        "duration_days": d.get("duration_days"),
        "status": d.get("status"), "anonymous": bool(d.get("anonymous")),
        "created_at": _iso(d.get("created_at")),
        "expires_at": _iso(d.get("expires_at")),
        "completed_at": _iso(d.get("completed_at")),
        "refunded_at": _iso(d.get("refunded_at")),
        "cancelled_at": _iso(d.get("cancelled_at")),
        "terminal_at": _iso(d.get("terminal_at")),
    }


def _pending_donation_view(d: dict) -> dict:
    required = float(d.get("required_pages") or 0)
    completed = float(d.get("completed_pages") or 0)
    return {"id": str(d["_id"]), "donor_name": d.get("donor_name") or "",
            "amount_gems": int(d.get("amount_gems") or 0),
            "required_pages": required,
            "completed_pages": round(completed, 6),
            "remaining_pages": round(max(0.0, required - completed), 6),
            "duration_days": d.get("duration_days"),
            "created_at": _iso(d.get("created_at")),
            "expires_at": _iso(d.get("expires_at")),
            "status": d.get("status")}


def _outgoing_donation_view(d: dict) -> dict:
    required = float(d.get("required_pages") or 0)
    completed = float(d.get("completed_pages") or 0)
    return {"id": str(d["_id"]),
            "recipient_name": d.get("recipient_name") or "",
            "amount_gems": int(d.get("amount_gems") or 0),
            "required_pages": required,
            "completed_pages": round(completed, 6),
            "remaining_pages": round(max(0.0, required - completed), 6),
            "duration_days": d.get("duration_days"),
            "created_at": _iso(d.get("created_at")),
            "expires_at": _iso(d.get("expires_at")),
            "status": d.get("status")}


async def _donation_terminal(donation_id, terminal_status: str,
                             reason: str = "") -> dict | None:
    """انتقال نهائي واحد: صرف أو رجوع، مستحيل الاتنين ولا أيهما
    مرتين. التحديث الشرطي pending->terminal هو القفل الذري."""
    try:
        oid = ObjectId(str(donation_id))
    except Exception:
        return None
    claimed = await db.donations.find_one_and_update(
        {"_id": oid, "status": "pending"},
        {"$set": {"status": terminal_status, "terminal_at": now(),
                  "terminal_reason": reason,
                  f"{terminal_status}_at": now()}},
        return_document=True)
    if not claimed:
        return await db.donations.find_one({"_id": oid})
    await _apply_donation_terminal(claimed)
    return await db.donations.find_one({"_id": oid})


async def _apply_donation_terminal(d: dict):
    """صرف/رجوع وإشعارات لحالة نهائية محسومة؛ آمنة للإعادة
    بمفاتيح فريدة فالمصالحة تكمل الناقص من غير تكرار."""
    status = d.get("status")
    if status not in ("completed", "refunded", "cancelled"):
        return
    amount = int(d.get("amount_gems") or 0)
    did = str(d["_id"])
    if status == "completed":
        await _credit_once(
            f"donation_terminal:{did}", d["recipient"], amount,
            {"type": "donation_completed", "donation_id": did,
             "created_at": now()})
        await _notify(
            d["recipient"], "🎉 خلصت صفحات التبرع",
            f"خلصت {d.get('required_pages')} صفحة وكسبت {amount:,} "
            f"جوهرة من {d.get('donor_name') or 'فاعل خير'}، ونزلت "
            f"رصيدًا في حسابك.",
            "donation_completed", days=7,
            dedupe_key=f"donation_completed:{did}",
            extra={"donation_id": did, "amount_gems": amount,
                   "required_pages": d.get("required_pages"),
                   "display_name": d.get("donor_name") or ""})
        await _notify(
            d["donor"], "🎉 المستلم خلص التبرع",
            f"{d.get('recipient_name') or 'المستلم'} خلص "
            f"{d.get('required_pages')} صفحة وخد {amount:,} جوهرة.",
            "donation_donor_completed", days=1,
            dedupe_key=f"donation_donor_completed:{did}",
            extra={"donation_id": did, "amount_gems": amount,
                   "required_pages": d.get("required_pages"),
                   "display_name": d.get("recipient_name") or ""})
    else:
        await _credit_once(
            f"donation_terminal:{did}", d["donor"], amount,
            {"type": "donation_refund", "donation_id": did,
             "created_at": now()})
        await _notify(
            d["recipient"], "مدة التبرع خلصت",
            f"مدة تبرع {amount:,} جوهرة خلصت والجواهر رجعت "
            f"للمتبرع مرة واحدة.",
            "donation_refunded", days=7,
            dedupe_key=f"donation_refunded:{did}",
            extra={"donation_id": did, "amount_gems": amount})
        await _notify(
            d["donor"], "جواهر التبرع رجعت لك",
            f"{d.get('recipient_name') or 'المستلم'} ما خلصش "
            f"{d.get('required_pages')} صفحة في المدة، و{amount:,} "
            f"جوهرة رجعت لك مرة واحدة.",
            "donation_donor_refunded", days=1,
            dedupe_key=f"donation_donor_refunded:{did}",
            extra={"donation_id": did, "amount_gems": amount,
                   "required_pages": d.get("required_pages"),
                   "display_name": d.get("recipient_name") or ""})


async def _activate_donation(doc: dict):
    """تفعيل تبرع اتعمل بحالة creating: خصم بقيد فريد الأول ثم
    انتقال للحالة الفعلية. فشل إدخال قبل الخصم ما يضيّعش جواهر،
    وإعادة المحاولة تستأنف نفس الوثيقة بلا خصم تاني، وانقطاع
    بعد الخصم تكمله المصالحة بالتفعيل. None = رصيد ما يكفيش
    والوثيقة اتشالت عشان إعادة المحاولة بعد الشحن تنفع."""
    if doc.get("status") != "creating":
        return doc
    did = str(doc["_id"])
    amount = int(doc.get("amount_gems") or 0)
    ledger_doc = {
        "type": "donation_program" if doc.get("kind") == "program"
                else "donation_person_hold",
        "donation_id": did, "created_at": now()}
    if doc.get("kind") == "program":
        ledger_doc["gems_per_egp_at_donation"] = doc.get(
            "gems_per_egp_at_donation")
        ledger_doc["amount_piasters_at_donation"] = doc.get(
            "amount_piasters_at_donation")
    if not await _debit_ledger_once(
            f"donation_debit:{did}", doc["donor"], amount, ledger_doc):
        await db.donations.delete_one(
            {"_id": doc["_id"], "status": "creating"})
        await db.ledger.delete_one(
            {"dedupe_key": _sys_key(f"donation_debit:{did}"),
             "applied": False})
        return None
    target = "completed" if doc.get("kind") == "program" else "pending"
    fields = {"status": target}
    if target == "completed":
        fields["terminal_at"] = now()
        fields["completed_at"] = now()
    claimed = await db.donations.find_one_and_update(
        {"_id": doc["_id"], "status": "creating"},
        {"$set": fields}, return_document=True)
    fresh = claimed or await db.donations.find_one({"_id": doc["_id"]})
    if not fresh:
        return None
    if fresh.get("kind") == "program":
        await _notify_admins_once(
            "تبرع جديد للبرنامج",
            f"{fresh.get('donor_name') or ''} ({fresh['donor']}) اتبرع "
            f"للبرنامج بـ{amount:,} جوهرة"
            + (" واختار يظهر «فاعل خير»." if fresh.get("anonymous")
               else "."),
            "donation_admin_program", f"donation_admin_program:{did}",
            about=fresh["donor"],
            extra={"donation_id": did, "amount_gems": amount})
    else:
        await _notify(
            fresh["recipient"], "🎁 وصلك تبرع",
            f"{fresh.get('donor_name') or 'فاعل خير'} اتبرع لك "
            f"بـ{amount:,} جوهرة لو قرأت {fresh.get('required_pages')} "
            "صفحة قبل انتهاء المدة.",
            "donation_received", days=7,
            dedupe_key=f"sys:donation_received:{did}",
            extra={"donation_id": did, "amount_gems": amount,
                   "required_pages": fresh.get("required_pages"),
                   "display_name": fresh.get("donor_name") or ""})
        await _notify_admins_once(
            "تبرع جديد لشخص",
            f"{fresh.get('donor_name') or ''} ({fresh['donor']}) اتبرع "
            f"لـ{fresh.get('recipient_name') or ''} "
            f"({fresh['recipient']}) بـ{amount:,} جوهرة مقابل "
            f"{fresh.get('required_pages')} صفحة.",
            "donation_admin_person", f"donation_admin_person:{did}",
            about=fresh["donor"],
            extra={"donation_id": did, "amount_gems": amount,
                   "required_pages": fresh.get("required_pages")})
    return fresh


class ProgramDonationIn(BaseModel):
    amount_gems: int
    anonymous: bool = False
    idempotency_key: str = Field(min_length=8, max_length=128)


class PersonDonationIn(BaseModel):
    recipient_email: str = Field(max_length=254)
    amount_gems: int
    required_pages: int
    duration_days: int
    idempotency_key: str = Field(min_length=8, max_length=128)


def _check_donation_amount(amount, settings):
    minimum = int(settings.get("donation_min_gems", 5000) or 5000)
    if isinstance(amount, bool) or int(amount) != amount or amount < minimum:
        raise HTTPException(422, f"أقل تبرع {minimum:,} جوهرة")
    if amount > 1_000_000_000_000:
        raise HTTPException(422, "المبلغ ضخم قوي")


@app.post("/api/donations/program")
async def donate_program(body: ProgramDonationIn,
                         user: dict = Depends(current_user)):
    ensure_not_banned(user)
    _require_financial_indexes()
    settings = await get_settings()
    if not settings.get("donations_enabled", True) or not settings.get(
            "program_donations_enabled", True):
        raise HTTPException(403, "تبرع البرنامج مقفول دلوقتي من الإدارة")
    _check_donation_amount(body.amount_gems, settings)
    payload = {"kind": "program", "amount_gems": body.amount_gems,
               "anonymous": bool(body.anonymous)}
    fp = _fingerprint(payload)
    prev = await db.donations.find_one(
        {"donor": user["_id"], "idempotency_key": body.idempotency_key})
    if prev:
        if prev.get("fingerprint") != fp:
            raise HTTPException(409, "مفتاح منع التكرار مستخدم لعملية تانية")
        prev = await _activate_donation(prev)
        if prev is None:
            raise HTTPException(422, "جواهرك مش مكفية مبلغ التبرع ده")
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True, "gems": fresh.get("gems", 0),
                "donation": _donation_public_view(prev)}
    per_egp = int(settings.get("gems_per_egp", 5000) or 5000)
    doc = {"kind": "program", "donor": user["_id"],
           "donor_name": display_name_of(user), "recipient": None,
           "amount_gems": body.amount_gems,
           "anonymous": bool(body.anonymous), "status": "creating",
           "idempotency_key": body.idempotency_key, "fingerprint": fp,
           "gems_per_egp_at_donation": per_egp,
           "amount_piasters_at_donation": int(round(
               body.amount_gems * 100 / max(1, per_egp))),
           "created_at": now()}
    try:
        result = await db.donations.insert_one(doc)
        doc["_id"] = result.inserted_id
    except DuplicateKeyError:
        prev = await db.donations.find_one(
            {"donor": user["_id"],
             "idempotency_key": body.idempotency_key})
        if not prev or prev.get("fingerprint") != fp:
            raise HTTPException(409, "مفتاح منع التكرار مستخدم لعملية تانية")
        prev = await _activate_donation(prev)
        if prev is None:
            raise HTTPException(422, "جواهرك مش مكفية مبلغ التبرع ده")
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True, "gems": fresh.get("gems", 0),
                "donation": _donation_public_view(prev)}
    doc = await _activate_donation(doc)
    if doc is None:
        raise HTTPException(422, "جواهرك مش مكفية مبلغ التبرع ده")
    fresh = await db.users.find_one({"_id": user["_id"]}) or user
    return {"ok": True, "gems": fresh.get("gems", 0),
            "donation": _donation_public_view(doc)}


@app.post("/api/donations/person")
async def donate_person(body: PersonDonationIn,
                        user: dict = Depends(current_user)):
    ensure_not_banned(user)
    _require_financial_indexes()
    settings = await get_settings()
    if not settings.get("donations_enabled", True) or not settings.get(
            "person_donations_enabled", True):
        raise HTTPException(403, "تبرع الأشخاص مقفول دلوقتي من الإدارة")
    _check_donation_amount(body.amount_gems, settings)
    recipient_email = body.recipient_email.strip().lower()
    if "@" not in recipient_email:
        raise HTTPException(422, "اكتب بريد الشخص صح")
    if recipient_email == user["_id"]:
        raise HTTPException(422, "ما ينفعش تتبرع لنفسك")
    if not (1 <= body.required_pages <= 100000):
        raise HTTPException(422, "عدد الصفحات لازم من صفحة واحدة على الأقل")
    max_days = int(settings.get("donation_max_duration_days", 30) or 30)
    if not (1 <= body.duration_days <= max_days):
        raise HTTPException(422, f"المدة لازم من يوم ل{max_days} يوم")
    recipient = await db.users.find_one(
        {"_id": recipient_email}, {"avatar_jpeg": 0})
    if not recipient or recipient.get("deleting"):
        raise HTTPException(404, "البريد ده مش مسجل في إقرأ")
    if recipient.get("banned"):
        raise HTTPException(403, "المستلم محظور دلوقتي")
    payload = {"kind": "person", "recipient": recipient_email,
               "amount_gems": body.amount_gems,
               "required_pages": body.required_pages,
               "duration_days": body.duration_days}
    fp = _fingerprint(payload)
    prev = await db.donations.find_one(
        {"donor": user["_id"], "idempotency_key": body.idempotency_key})
    if prev:
        if prev.get("fingerprint") != fp:
            raise HTTPException(409, "مفتاح منع التكرار مستخدم لعملية تانية")
        prev = await _activate_donation(prev)
        if prev is None:
            raise HTTPException(422, "جواهرك مش مكفية مبلغ التبرع ده")
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True, "gems": fresh.get("gems", 0),
                "donation": _outgoing_donation_view(prev)}
    created = now()
    pos = recipient.get("position") or {"surah": 1, "ayah": 1, "khatma": 1}
    doc = {"kind": "person", "donor": user["_id"],
           "donor_name": display_name_of(user),
           "recipient": recipient_email,
           "recipient_name": display_name_of(recipient),
           "amount_gems": body.amount_gems,
           "required_pages": body.required_pages, "completed_pages": 0.0,
           "duration_days": body.duration_days, "status": "creating",
           "idempotency_key": body.idempotency_key, "fingerprint": fp,
           "start_position": pos, "created_at": created,
           "expires_at": created + timedelta(days=body.duration_days)}
    try:
        result = await db.donations.insert_one(doc)
        doc["_id"] = result.inserted_id
    except DuplicateKeyError:
        prev = await db.donations.find_one(
            {"donor": user["_id"],
             "idempotency_key": body.idempotency_key})
        if not prev or prev.get("fingerprint") != fp:
            raise HTTPException(409, "مفتاح منع التكرار مستخدم لعملية تانية")
        prev = await _activate_donation(prev)
        if prev is None:
            raise HTTPException(422, "جواهرك مش مكفية مبلغ التبرع ده")
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True, "gems": fresh.get("gems", 0),
                "donation": _outgoing_donation_view(prev)}
    doc = await _activate_donation(doc)
    if doc is None:
        raise HTTPException(422, "جواهرك مش مكفية مبلغ التبرع ده")
    fresh = await db.users.find_one({"_id": user["_id"]}) or user
    extras = await _user_extras(fresh, settings)
    return {"ok": True, "gems": fresh.get("gems", 0),
            "donation": _outgoing_donation_view(doc),
            "outgoing_donations": extras.get("outgoing_donations", [])}


@app.get("/api/donations/public")
async def public_donations(user: dict = Depends(current_user)):
    ensure_not_banned(user)
    rows = await db.donations.find(
        {"kind": "program", "status": "completed"}).sort(
        "created_at", -1).limit(50).to_list(50)
    items = [_donation_public_view(r) for r in rows]
    # الأدمن بس يعرف المتبرع حتى لو «فاعل خير» عشان يضغط عليه
    # ويفتح تفاصيله ويتحكم فيه؛ العرض العام زي ما هو للناس
    if bool(user.get("is_admin")) or user["_id"] == ADMIN_EMAIL:
        for item, r in zip(items, rows):
            item["username"] = r.get("donor") or ""
            item["donor_username"] = r.get("donor") or ""
    return {"items": items}


@app.get("/api/admin/donations")
async def admin_donations(q: str = Query(""), status: str = Query("all"),
                          user: dict = Depends(admin_user)):
    query = {"kind": "person"}
    if status != "all":
        query["status"] = status
    else:
        query["status"] = {"$in": ["pending", "completed", "refunded",
                                   "cancelled", "expired"]}
    rows = await db.donations.find(query).sort(
        "created_at", -1).limit(500).to_list(500)
    term = q.strip().lower()
    items = []
    for r in rows:
        view = await _donation_admin_view(r)
        if term and term not in json.dumps(
                view, ensure_ascii=False).lower():
            continue
        items.append(view)
        if len(items) >= 200:
            break
    stats = await _donation_stats()
    return {"items": items, "stats": stats}


async def _donation_stats() -> dict:
    async def total(query):
        rows = await db.donations.aggregate([
            {"$match": query},
            {"$group": {"_id": None, "gems": {"$sum": "$amount_gems"},
                        "count": {"$sum": 1}}}]).to_list(1)
        return (int(rows[0]["gems"]), int(rows[0]["count"])) if rows else (0, 0)
    program, _ = await total({"kind": "program", "status": "completed"})
    pending, pending_count = await total(
        {"kind": "person", "status": "pending"})
    completed, _ = await total({"kind": "person", "status": "completed"})
    refunded, _ = await total(
        {"kind": "person", "status": {"$in": ["refunded", "cancelled"]}})
    return {"program_donations_total_gems": program,
            "pending_person_donations_gems": pending,
            "pending_count": pending_count,
            "completed_person_donations_gems": completed,
            "refunded_person_donations_gems": refunded}


class CancelIn(BaseModel):
    idempotency_key: str = Field(default="", max_length=128)


@app.post("/api/admin/donations/{donation_id}/cancel")
async def admin_cancel_donation(donation_id: str, body: CancelIn,
                                user: dict = Depends(admin_user)):
    doc = await _donation_terminal(donation_id, "cancelled", "admin")
    if not doc:
        raise HTTPException(404, "التبرع ده مش موجود")
    return {"ok": True, "donation": await _donation_admin_view(doc)}


@app.delete("/api/admin/donations/{donation_id}")
async def admin_delete_donation(donation_id: str,
                                user: dict = Depends(admin_user)):
    try:
        oid = ObjectId(donation_id)
    except Exception:
        raise HTTPException(422, "رقم التبرع غلط")
    doc = await db.donations.find_one({"_id": oid})
    if not doc:
        raise HTTPException(404, "التبرع ده مش موجود")
    if doc.get("status") == "pending":
        raise HTTPException(409, "التبرع لسه جاري، الغيه الأول قبل الحذف")
    await db.donations.delete_one({"_id": oid})
    await db.broadcasts.delete_many({"donation_id": donation_id})
    return {"ok": True}


@app.post("/api/admin/donations/delete-terminal")
async def admin_delete_terminal_donations(user: dict = Depends(admin_user)):
    result = await db.donations.delete_many(
        {"status": {"$in": ["completed", "refunded", "cancelled"]},
         "kind": "person"})
    return {"ok": True, "deleted": result.deleted_count}


@app.post("/api/admin/donations/notifications/delete-all")
async def admin_delete_donation_notifications(
        user: dict = Depends(admin_user)):
    result = await db.broadcasts.delete_many(
        {"kind": {"$regex": "^donation_"}})
    return {"ok": True, "deleted": result.deleted_count}


# ---------------- شجّع ابنك وبنتك ----------------

def _encouragement_view(d: dict, for_parent: bool = False) -> dict:
    view = {"id": str(d["_id"]), "mode": d.get("mode"),
            "from_surah": d.get("from_surah"), "to_surah": d.get("to_surah"),
            "from_ayah": d.get("from_ayah"), "to_ayah": d.get("to_ayah"),
            "repetitions": d.get("repetitions"),
            "amount_gems": int(d.get("amount_gems") or 0),
            "duration_days": d.get("duration_days"),
            "status": d.get("status"),
            "created_at": _iso(d.get("created_at")),
            "expires_at": _iso(d.get("expires_at")),
            "terminal_at": _iso(d.get("terminal_at")),
            "progress": d.get("progress") or {}}
    if for_parent:
        view["child_name"] = d.get("child_name") or ""
    else:
        view["parent_name"] = d.get("parent_name") or ""
    return view


async def _encouragement_terminal(task_id, terminal_status: str,
                                  reason: str = "") -> dict | None:
    try:
        oid = ObjectId(str(task_id))
    except Exception:
        return None
    claimed = await db.encouragements.find_one_and_update(
        {"_id": oid, "status": "pending"},
        {"$set": {"status": terminal_status, "terminal_at": now(),
                  "terminal_reason": reason,
                  f"{terminal_status}_at": now()}},
        return_document=True)
    if not claimed:
        return await db.encouragements.find_one({"_id": oid})
    await _apply_encouragement_terminal(claimed)
    return await db.encouragements.find_one({"_id": oid})


async def _apply_encouragement_terminal(d: dict):
    status = d.get("status")
    if status not in ("completed", "refunded", "cancelled"):
        return
    amount = int(d.get("amount_gems") or 0)
    tid = str(d["_id"])
    what = (f"سورة {d.get('from_surah')}" if d.get("from_surah") == d.get(
        "to_surah") else
        f"من سورة {d.get('from_surah')} لسورة {d.get('to_surah')}")
    if status == "completed":
        await _credit_once(
            f"encouragement_terminal:{tid}", d["child"], amount,
            {"type": "encouragement_completed", "task_id": tid,
             "created_at": now()})
        await _notify(
            d["child"], "🎉 خلصت المهمة",
            f"خلصت {what} وكسبت {amount:,} جوهرة، برافو يا بطل!",
            "encouragement_completed_child", days=7,
            dedupe_key=f"encouragement_completed_child:{tid}",
            extra={"task_id": tid, "amount_gems": amount})
        await _notify(
            d["parent"], "🎉 ابنك خلص المهمة",
            f"{d.get('child_name') or 'ابنك'} خلص {what} وخد "
            f"{amount:,} جوهرة.",
            "encouragement_completed_parent", days=7,
            dedupe_key=f"encouragement_completed_parent:{tid}",
            extra={"task_id": tid, "amount_gems": amount,
                   "display_name": d.get("child_name") or ""})
        await _notify_public(
            "🌟 تشجيع على الحفظ",
            f"{d.get('parent_name') or 'أب'} شجّع ابنه وابنه قرأ "
            f"{what} وخلص المهمة 🎉",
            "encouragement_completed_public",
            f"encouragement_completed_public:{tid}",
            extra={"task_id": tid, "display_name": d.get("child_name") or ""},
            days=7)
    else:
        await _credit_once(
            f"encouragement_terminal:{tid}", d["parent"], amount,
            {"type": "encouragement_refund", "task_id": tid,
             "created_at": now()})
        await _notify(
            d["parent"], "جواهر مهمة التشجيع رجعت لك",
            f"مهمة {what} ما خلصتش في المدة، و{amount:,} جوهرة "
            f"رجعت لك مرة واحدة.",
            "encouragement_refunded_parent", days=1,
            dedupe_key=f"encouragement_refunded_parent:{tid}",
            extra={"task_id": tid, "amount_gems": amount})
        await _notify(
            d["child"], "مدة مهمة التشجيع خلصت",
            f"مدة مهمة {what} خلصت، حاول تاني يا بطل.",
            "encouragement_refunded_child", days=7,
            dedupe_key=f"encouragement_refunded_child:{tid}",
            extra={"task_id": tid, "amount_gems": amount})


def _validate_selection(mode, from_surah, to_surah, from_ayah, to_ayah,
                        repetitions):
    if mode not in ("memorize", "review"):
        raise HTTPException(422, "الوضع لازم حفظ أو مراجعة")
    if not (1 <= from_surah <= 114 and 1 <= to_surah <= 114
            and from_surah <= to_surah):
        raise HTTPException(422, "اختيار السور مش صحيح")
    if from_surah == to_surah:
        if not (1 <= from_ayah <= to_ayah <= AYAH_COUNTS[from_surah]):
            raise HTTPException(422, "اختيار الآيات مش صحيح")
    else:
        from_ayah, to_ayah = 1, AYAH_COUNTS[to_surah]
    if mode == "review":
        from_ayah = 1
        if from_surah == to_surah:
            to_ayah = AYAH_COUNTS[from_surah]
    if not (1 <= repetitions <= 100):
        raise HTTPException(422, "عدد المرات لازم من 1 لـ100")
    return from_ayah, to_ayah


async def _activate_encouragement(doc: dict):
    """تفعيل مهمة تشجيع creating: خصم بقيد فريد ثم pending.
    نفس ضمانات التبرع: فشل إدخال ما يضيّعش جواهر والإعادة
    تستأنف بلا خصم تاني. None = رصيد ما يكفيش واتشالت الوثيقة."""
    if doc.get("status") != "creating":
        return doc
    tid = str(doc["_id"])
    amount = int(doc.get("amount_gems") or 0)
    if not await _debit_ledger_once(
            f"encouragement_debit:{tid}", doc["parent"], amount,
            {"type": "encouragement_hold", "task_id": tid,
             "created_at": now()}):
        await db.encouragements.delete_one(
            {"_id": doc["_id"], "status": "creating"})
        await db.ledger.delete_one(
            {"dedupe_key": _sys_key(f"encouragement_debit:{tid}"),
             "applied": False})
        return None
    claimed = await db.encouragements.find_one_and_update(
        {"_id": doc["_id"], "status": "creating"},
        {"$set": {"status": "pending"}}, return_document=True)
    fresh = claimed or await db.encouragements.find_one(
        {"_id": doc["_id"]})
    if not fresh:
        return None
    await _notify(
        fresh["child"], "🎁 مهمة جديدة ليك",
        f"عندك مهمة {'حفظ' if fresh.get('mode') == 'memorize' else 'مراجعة'} "
        f"بـ{amount:,} جوهرة، نفذها كلها في مرة واحدة يا بطل!",
        "encouragement_received", days=7,
        dedupe_key=f"sys:encouragement_received:{tid}",
        extra={"task_id": tid, "amount_gems": amount})
    return fresh


class EncouragementIn(BaseModel):
    recipient_email: str = Field(max_length=254)
    selection: dict | None = None
    mode: str = Field(default="memorize", max_length=16)
    from_surah: int = 1
    to_surah: int = 1
    from_ayah: int = 1
    to_ayah: int = 1
    repetitions: int = 1
    amount_gems: int = 0
    duration_days: int = 1
    idempotency_key: str = Field(min_length=8, max_length=128)


@app.post("/api/memorization/encouragements")
async def create_encouragement(body: EncouragementIn,
                               user: dict = Depends(current_user)):
    ensure_not_banned(user)
    _require_financial_indexes()
    settings = await get_settings()
    if not settings.get("memorization_enabled", True) or not settings.get(
            "memorization_encourage_enabled", True):
        raise HTTPException(403, "تشجيع الابن مقفول دلوقتي من الإدارة")
    sel = body.selection or {}
    mode = str(sel.get("mode") or body.mode).lower()
    from_surah = int(sel.get("from_surah") or body.from_surah)
    to_surah = int(sel.get("to_surah") or body.to_surah)
    from_ayah = int(sel.get("from_ayah") or body.from_ayah)
    to_ayah = int(sel.get("to_ayah") or body.to_ayah)
    repetitions = int(sel.get("repetitions") or body.repetitions)
    from_ayah, to_ayah = _validate_selection(
        mode, from_surah, to_surah, from_ayah, to_ayah, repetitions)
    minimum = int(settings.get("memorization_encourage_min_gems", 5000)
                  or 5000)
    if body.amount_gems < minimum:
        raise HTTPException(422, f"أقل مهمة تشجيع {minimum:,} جوهرة")
    max_days = int(settings.get("memorization_encourage_max_days", 30) or 30)
    if not (1 <= body.duration_days <= max_days):
        raise HTTPException(422, f"المدة لازم من يوم ل{max_days} يوم")
    child_email = body.recipient_email.strip().lower()
    if child_email == user["_id"]:
        raise HTTPException(422, "ما ينفعش تعمل مهمة لنفسك")
    child = await db.users.find_one({"_id": child_email},
                                    {"avatar_jpeg": 0})
    if not child or child.get("deleting"):
        raise HTTPException(404, "البريد ده مش مسجل في إقرأ")
    if child.get("banned"):
        raise HTTPException(403, "المستلم محظور دلوقتي")
    payload = {"child": child_email, "mode": mode,
               "from_surah": from_surah, "to_surah": to_surah,
               "from_ayah": from_ayah, "to_ayah": to_ayah,
               "repetitions": repetitions,
               "amount_gems": body.amount_gems,
               "duration_days": body.duration_days}
    fp = _fingerprint(payload)
    prev = await db.encouragements.find_one(
        {"parent": user["_id"], "idempotency_key": body.idempotency_key})
    if prev:
        if prev.get("fingerprint") != fp:
            raise HTTPException(409, "مفتاح منع التكرار مستخدم لعملية تانية")
        prev = await _activate_encouragement(prev)
        if prev is None:
            raise HTTPException(422, "جواهرك مش مكفية مبلغ المهمة دي")
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True, "gems": fresh.get("gems", 0),
                "task": _encouragement_view(prev, for_parent=True)}
    created = now()
    doc = {**payload, "parent": user["_id"],
           "parent_name": display_name_of(user),
           "child_name": display_name_of(child), "status": "creating",
           "idempotency_key": body.idempotency_key, "fingerprint": fp,
           "progress": {}, "created_at": created,
           "expires_at": created + timedelta(days=body.duration_days)}
    try:
        result = await db.encouragements.insert_one(doc)
        doc["_id"] = result.inserted_id
    except DuplicateKeyError:
        prev = await db.encouragements.find_one(
            {"parent": user["_id"],
             "idempotency_key": body.idempotency_key})
        if not prev or prev.get("fingerprint") != fp:
            raise HTTPException(409, "مفتاح منع التكرار مستخدم لعملية تانية")
        prev = await _activate_encouragement(prev)
        if prev is None:
            raise HTTPException(422, "جواهرك مش مكفية مبلغ المهمة دي")
        fresh = await db.users.find_one({"_id": user["_id"]}) or user
        return {"ok": True, "duplicate": True, "gems": fresh.get("gems", 0),
                "task": _encouragement_view(prev, for_parent=True)}
    doc = await _activate_encouragement(doc)
    if doc is None:
        raise HTTPException(422, "جواهرك مش مكفية مبلغ المهمة دي")
    fresh = await db.users.find_one({"_id": user["_id"]}) or user
    return {"ok": True, "gems": fresh.get("gems", 0),
            "task": _encouragement_view(doc, for_parent=True)}


@app.get("/api/memorization/encouragements")
async def my_encouragements(user: dict = Depends(current_user)):
    ensure_not_banned(user)
    incoming = await db.encouragements.find(
        {"child": user["_id"], "status": "pending"}).sort(
        "created_at", 1).to_list(100)
    outgoing = await db.encouragements.find(
        {"parent": user["_id"], "status": "pending"}).sort(
        "created_at", 1).to_list(100)
    history = await db.encouragements.find(
        {"parent": user["_id"], "history_deleted": {"$ne": True},
         "status": {"$ne": "creating"}}).sort(
        "created_at", -1).limit(100).to_list(100)
    return {
        "incoming": [_encouragement_view(d) for d in incoming],
        "outgoing": [_encouragement_view(d, for_parent=True)
                     for d in outgoing],
        "outgoing_encouragement_history": [
            _encouragement_view(d, for_parent=True) for d in history],
        "incoming_pending": len(incoming),
        "outgoing_pending": len(outgoing),
    }


@app.post("/api/memorization/encouragements/{task_id}/progress")
async def encouragement_progress(task_id: str, body: dict,
                                 user: dict = Depends(current_user)):
    ensure_not_banned(user)
    try:
        oid = ObjectId(task_id)
    except Exception:
        raise HTTPException(422, "رقم المهمة غلط")
    task = await db.encouragements.find_one({"_id": oid})
    if not task or task.get("child") != user["_id"]:
        raise HTTPException(404, "المهمة دي مش موجودة")
    if task.get("status") != "pending":
        return {"ok": True, "task": _encouragement_view(task)}
    if now() >= _aware(task["expires_at"]):
        task = await _encouragement_terminal(task_id, "refunded", "expired")
        return {"ok": True, "task": _encouragement_view(task)}
    attempt_id = str(body.get("attempt_id") or "")[:128]
    if not attempt_id:
        raise HTTPException(422, "محاولة التنفيذ لازم تبدأ من الأول")
    task_created_ms = int(_aware(task.get("created_at")).timestamp()
                          * 1000) if task.get("created_at") else 0
    session_log_id = str(body.get("session_log_id") or "")[:128]
    log = None
    if session_log_id:
        log = await db.memorization_logs.find_one(
            {"_id": session_log_id, "username": user["_id"]})
    if log and int(log.get("ended_at_ms") or 0) < task_created_ms:
        raise HTTPException(409, detail={
            "detail": "اللوج أقدم من المهمة نفسها",
            "error_code": "log_before_task"})
    progress = task.get("progress") or {}
    attempt_started = int(progress.get("started_at_ms") or 0)
    if log and attempt_started and int(
            log.get("started_at_ms") or 0) < attempt_started - 300_000:
        raise HTTPException(409, detail={
            "detail": "اللوج مش من المحاولة الحالية",
            "error_code": "attempt_mismatch"})
    if progress.get("attempt_id") != attempt_id:
        # محاولة جديدة لازم تبدأ من أول الاختيار، والتقدم المتقطع
        # القديم ما يكملش محاولة جديدة أبدًا
        progress = {"attempt_id": attempt_id, "repetitions_completed": 0,
                    "surah": task["from_surah"], "ayah": task["from_ayah"],
                    "word": 0, "started_at": _iso(now())}
    new_progress = {
        "attempt_id": attempt_id,
        "session_log_id": str(body.get("session_log_id") or "")[:128],
        "surah": max(task["from_surah"], min(task["to_surah"],
                     int(body.get("surah") or progress.get("surah")
                         or task["from_surah"]))),
        "ayah": max(1, int(body.get("ayah") or progress.get("ayah") or 1)),
        "word": max(0, int(body.get("word") or 0)),
        "repetitions_completed": max(
            int(progress.get("repetitions_completed") or 0),
            min(int(task["repetitions"]),
                int(body.get("repetitions_completed") or 0))),
        "updated_at": _iso(now()),
    }
    await db.encouragements.update_one(
        {"_id": oid, "status": "pending"},
        {"$set": {"progress": new_progress}})
    task["progress"] = new_progress
    return {"ok": True, "task": _encouragement_view(task)}


class EncouragementCompleteIn(BaseModel):
    session_log_id: str = Field(default="", max_length=128)
    idempotency_key: str = Field(default="", max_length=128)
    attempt_id: str = Field(default="", max_length=128)


@app.post("/api/memorization/encouragements/{task_id}/complete")
async def encouragement_complete(task_id: str,
                                 body: EncouragementCompleteIn,
                                 user: dict = Depends(current_user)):
    """إتمام في مرة واحدة: لوج جلسة مكتمل مطابق للاختيار والتكرار
    من صاحب المهمة، قبل الانتهاء بساعة الخادم، وقفل ذري واحد."""
    ensure_not_banned(user)
    try:
        oid = ObjectId(task_id)
    except Exception:
        raise HTTPException(422, "رقم المهمة غلط")
    task = await db.encouragements.find_one({"_id": oid})
    if not task or task.get("child") != user["_id"]:
        raise HTTPException(404, "المهمة دي مش موجودة")
    if task.get("status") != "pending":
        return {"ok": True, "duplicate": True,
                "task": _encouragement_view(task)}
    if now() >= _aware(task["expires_at"]):
        task = await _encouragement_terminal(task_id, "refunded", "expired")
        return {"ok": True, "task": _encouragement_view(task)}
    log = None
    if body.session_log_id:
        log = await db.memorization_logs.find_one(
            {"_id": body.session_log_id, "username": user["_id"],
             "encouragement_task_id": task_id})
    if not log:
        # أحدث لوج مرتبط بالمهمة نفسها
        log = await db.memorization_logs.find_one(
            {"username": user["_id"], "encouragement_task_id": task_id,
             "completed": True}, sort=[("ended_at_ms", -1)])
    if not log or not log.get("completed"):
        raise HTTPException(409, detail={
            "detail": "المهمة لسه ما خلصتش كلها في مرة واحدة",
            "error_code": "not_completed"})
    if (log.get("mode") != task["mode"]
            or int(log.get("from_surah") or 0) != task["from_surah"]
            or int(log.get("to_surah") or 0) != task["to_surah"]
            or int(log.get("from_ayah") or 0) != task["from_ayah"]
            or int(log.get("to_ayah") or 0) != task["to_ayah"]
            or int(log.get("repetitions_completed") or 0)
            < int(task["repetitions"])):
        raise HTTPException(409, detail={
            "detail": "جلسة الإتمام مش مطابقة للمهمة المطلوبة",
            "error_code": "log_mismatch"})
    progress = task.get("progress") or {}
    if body.attempt_id and progress.get("attempt_id") not in (
            None, "", body.attempt_id):
        raise HTTPException(409, detail={
            "detail": "المحاولة دي مش هي المحاولة الجارية",
            "error_code": "attempt_mismatch"})
    task = await _encouragement_terminal(task_id, "completed")
    fresh = await db.users.find_one({"_id": user["_id"]}) or user
    return {"ok": True, "gems": fresh.get("gems", 0),
            "task": _encouragement_view(task)}


@app.get("/api/memorization/encouragements/{task_id}/logs")
async def encouragement_logs(task_id: str,
                             user: dict = Depends(current_user)):
    ensure_not_banned(user)
    try:
        oid = ObjectId(task_id)
    except Exception:
        raise HTTPException(422, "رقم المهمة غلط")
    task = await db.encouragements.find_one({"_id": oid})
    perms = user.get("permissions") or []
    allowed = task and (task.get("parent") == user["_id"]
                        or user.get("is_admin")
                        or "memorization" in perms)
    if not allowed:
        raise HTTPException(404, "المهمة دي مش موجودة")
    rows = await db.memorization_logs.find(
        {"username": task["child"],
         "encouragement_task_id": task_id}).sort(
        "ended_at_ms", -1).limit(500).to_list(500)
    return {"task": _encouragement_view(task, for_parent=True),
            "logs": [_memorization_log_view(r) for r in rows],
            "efficiency": await _efficiency(task["child"])}


@app.delete("/api/memorization/encouragements/history/{task_id}")
async def delete_encouragement_history(task_id: str,
                                       user: dict = Depends(current_user)):
    ensure_not_banned(user)
    try:
        oid = ObjectId(task_id)
    except Exception:
        raise HTTPException(422, "رقم المهمة غلط")
    task = await db.encouragements.find_one({"_id": oid})
    if not task or task.get("parent") != user["_id"]:
        return {"ok": True, "deleted": False}
    if task.get("status") == "pending":
        raise HTTPException(409, "المهمة الجارية ما تتمسحش من السجل")
    await db.encouragements.update_one(
        {"_id": oid}, {"$set": {"history_deleted": True}})
    return {"ok": True, "deleted": True}


@app.post("/api/admin/encouragements/{task_id}/cancel")
async def admin_cancel_encouragement(task_id: str, body: CancelIn,
                                     user: dict = Depends(admin_user)):
    task = await _encouragement_terminal(task_id, "cancelled", "admin")
    if not task:
        raise HTTPException(404, "المهمة دي مش موجودة")
    return {"ok": True, "task": _encouragement_view(task, for_parent=True)}


async def _efficiency(username: str) -> dict:
    """تحليل كفاءة تحفيزي من لوج الجلسات: إتمام وقلة تلميح،
    ومقارنة مئوية بتوزيع الناس بلا كشف بيانات حد."""
    rows = await db.memorization_logs.find(
        {"username": username}).limit(500).to_list(500)
    if not rows:
        return {"efficiency_percent": None, "better_than_percent": None,
                "label": None, "sessions": 0}
    def score(rs):
        completed = sum(1 for r in rs if r.get("completed"))
        hints = sum(int(r.get("hint_total") or 0) for r in rs)
        ayahs = sum(max(1, int(r.get("to_ayah") or 1)
                        - int(r.get("from_ayah") or 1) + 1) for r in rs)
        base = 100.0 * completed / max(1, len(rs))
        penalty = min(30.0, 30.0 * hints / max(1, ayahs))
        return max(0.0, min(100.0, base - penalty))
    mine = score(rows)
    others = {}
    async for r in db.memorization_logs.find({}).limit(5000):
        if r["username"] != username:
            others.setdefault(r["username"], []).append(r)
    better = None
    if others:
        scores = [score(rs) for rs in others.values()]
        better = int(round(100.0 * sum(1 for sc in scores if sc < mine)
                           / len(scores)))
    label = ("ممتاز" if mine >= 85 else "جيد" if mine >= 65 else "مقبول")
    return {"efficiency_percent": int(round(mine)),
            "better_than_percent": better, "label": label,
            "sessions": len(rows)}


# ---------------- لوج الحفظ والمراجعة والتفاح ----------------

def _memorization_log_view(r: dict) -> dict:
    view = {k: r.get(k) for k in (
        "mode", "from_surah", "to_surah", "from_ayah", "to_ayah",
        "repetitions_target", "repetitions_completed",
        "started_at_ms", "ended_at_ms", "duration_ms", "completed",
        "actual_start_surah", "actual_start_ayah", "stopped_surah",
        "stopped_ayah", "stopped_word", "hint_total", "hint_counts",
        "encouragement_task_id", "username", "email", "display_name")}
    view["id"] = str(r["_id"])
    view["created_at"] = _iso(r.get("created_at"))
    view["expires_at"] = _iso(r.get("expires_at"))
    return view


@app.post("/api/memorization/logs")
async def create_memorization_log(body: dict,
                                  user: dict = Depends(current_user)):
    ensure_not_banned(user)
    settings = await get_settings()
    if not settings.get("memorization_enabled", True):
        raise HTTPException(403, "خانة الحفظ والمراجعة مقفولة دلوقتي")
    log_id = str(body.get("id") or body.get("_id") or "").strip()[:128]
    if not log_id:
        raise HTTPException(422, "معرّف الجلسة لازم يتبعت")
    mode = str(body.get("mode") or "").lower()
    try:
        from_surah = int(body.get("from_surah") or 0)
        to_surah = int(body.get("to_surah") or 0)
        from_ayah = int(body.get("from_ayah") or 1)
        to_ayah = int(body.get("to_ayah") or 1)
        repetitions = int(body.get("repetitions_target")
                          or body.get("repetitions") or 1)
        completed_reps = int(body.get("repetitions_completed") or 0)
        started_ms = int(body.get("started_at_ms") or 0)
        ended_ms = int(body.get("ended_at_ms") or 0)
    except Exception:
        raise HTTPException(422, "بيانات جلسة الحفظ مش صحيحة")
    from_ayah, to_ayah = _validate_selection(
        mode, from_surah, to_surah, from_ayah, to_ayah, repetitions)
    if not (0 <= completed_reps <= repetitions):
        raise HTTPException(422, "عدد المرات المكتملة مش صحيح")
    if started_ms <= 0 or ended_ms < started_ms \
            or ended_ms - started_ms > 7 * 86400 * 1000:
        raise HTTPException(422, "أوقات الجلسة مش صحيحة")
    hint_counts = {}
    if mode == "memorize" and isinstance(body.get("hint_counts"), dict):
        for k, v in list(body["hint_counts"].items())[:1000]:
            m = re.fullmatch(r"(\d{1,3}):(\d{1,3})", str(k))
            if not m:
                continue
            su, ay = int(m.group(1)), int(m.group(2))
            if not (from_surah <= su <= to_surah
                    and 1 <= ay <= AYAH_COUNTS.get(su, 0)):
                continue
            try:
                hint_counts[f"{su}:{ay}"] = max(0, min(10000, int(v)))
            except Exception:
                continue
    def _pos(prefix):
        try:
            su = int(body.get(f"{prefix}_surah") or 0)
            ay = int(body.get(f"{prefix}_ayah") or 0)
        except Exception:
            return None, None
        if from_surah <= su <= to_surah and 1 <= ay <= AYAH_COUNTS.get(su, 0):
            return su, ay
        return None, None
    actual_su, actual_ay = _pos("actual_start")
    stopped_su, stopped_ay = _pos("stopped")
    try:
        stopped_word = max(0, min(1000, int(body.get("stopped_word") or 0)))
    except Exception:
        stopped_word = 0
    task_id = str(body.get("encouragement_task_id") or "")[:128]
    expires = datetime.fromtimestamp(ended_ms / 1000, timezone.utc) \
        + timedelta(days=30)
    if task_id:
        task = None
        try:
            task = await db.encouragements.find_one(
                {"_id": ObjectId(task_id)})
        except Exception:
            task = None
        if not task or task.get("child") != user["_id"]:
            raise HTTPException(403, "لوج المهمة ده مش بتاعك")
        # لوج المهمة يعيش مدة المهمة + 30 يومًا بعد حسمها على الأقل
        base = _aware(task.get("terminal_at")) or _aware(
            task.get("expires_at")) or now()
        expires = max(expires, base + timedelta(days=30))
    doc = {
        "_id": log_id, "username": user["_id"], "email": user["_id"],
        "display_name": display_name_of(user), "mode": mode,
        "from_surah": from_surah, "to_surah": to_surah,
        "from_ayah": from_ayah, "to_ayah": to_ayah,
        "repetitions_target": repetitions,
        "repetitions_completed": completed_reps,
        "started_at_ms": started_ms, "ended_at_ms": ended_ms,
        "duration_ms": ended_ms - started_ms,
        "completed": bool(body.get("completed")),
        "actual_start_surah": actual_su, "actual_start_ayah": actual_ay,
        "stopped_surah": stopped_su, "stopped_ayah": stopped_ay,
        "stopped_word": stopped_word,
        "hint_counts": hint_counts,
        "hint_total": sum(hint_counts.values()),
        "encouragement_task_id": task_id or None,
        "expires_at": expires, "created_at": now(), "updated_at": now(),
    }
    existing = await db.memorization_logs.find_one({"_id": log_id})
    if existing and existing.get("username") != user["_id"]:
        raise HTTPException(409, "معرّف الجلسة مستخدم لحساب تاني")
    if existing:
        doc["created_at"] = existing.get("created_at") or now()
        await db.memorization_logs.replace_one({"_id": log_id}, doc)
    else:
        try:
            await db.memorization_logs.insert_one(doc)
        except DuplicateKeyError:
            existing = await db.memorization_logs.find_one({"_id": log_id})
            if existing and existing.get("username") != user["_id"]:
                raise HTTPException(409, "معرّف الجلسة مستخدم لحساب تاني")
            doc = existing or doc
    # حد عملي: أحدث 500 جلسة لكل مستخدم
    old = await db.memorization_logs.find(
        {"username": user["_id"]}).sort("ended_at_ms", -1).skip(500).to_list(1000)
    if old:
        await db.memorization_logs.delete_many(
            {"_id": {"$in": [r["_id"] for r in old]}})
    return {"ok": True, "log": _memorization_log_view(doc)}


@app.get("/api/memorization/logs")
async def my_memorization_logs(user: dict = Depends(current_user)):
    ensure_not_banned(user)
    rows = await db.memorization_logs.find(
        {"username": user["_id"],
         "expires_at": {"$gt": now()}}).sort(
        "ended_at_ms", -1).limit(500).to_list(500)
    return {"logs": [_memorization_log_view(r) for r in rows]}


@app.delete("/api/memorization/logs/{log_id}")
async def delete_my_memorization_log(log_id: str,
                                     user: dict = Depends(current_user)):
    ensure_not_banned(user)
    doc = await db.memorization_logs.find_one({"_id": log_id})
    if doc and doc.get("username") == user["_id"]:
        if doc.get("encouragement_task_id"):
            raise HTTPException(
                403, "لوج مهمة التشجيع ما يتمسحش من عند الابن")
        await db.memorization_logs.delete_one({"_id": log_id})
    return {"ok": True}


@app.post("/api/memorization/logs/delete-all")
async def delete_my_memorization_logs(user: dict = Depends(current_user)):
    ensure_not_banned(user)
    result = await db.memorization_logs.delete_many(
        {"username": user["_id"],
         "$or": [{"encouragement_task_id": None},
                 {"encouragement_task_id": {"$exists": False}}]})
    return {"ok": True, "deleted": result.deleted_count}


@app.get("/api/admin/memorization/logs")
async def admin_memorization_logs(q: str = Query(""),
                                  user: dict = Depends(admin_user)):
    query = {}
    term = q.strip().lower()
    if term:
        query["$or"] = [
            {"username": {"$regex": re.escape(term)}},
            {"email": {"$regex": re.escape(term)}},
            {"display_name": {"$regex": re.escape(term), "$options": "i"}}]
    rows = await db.memorization_logs.find(query).sort(
        "ended_at_ms", -1).limit(1000).to_list(1000)
    return {"logs": [_memorization_log_view(r) for r in rows]}


@app.post("/api/admin/memorization/logs/delete-user")
async def admin_delete_memorization_logs_user(
        body: dict, user: dict = Depends(admin_user)):
    target = await _resolve_user_id(
        str(body.get("username") or body.get("email") or ""))
    result = await db.memorization_logs.delete_many({"username": target})
    return {"ok": True, "deleted": result.deleted_count}


@app.post("/api/admin/memorization/logs/delete-all")
async def admin_delete_memorization_logs_all(
        user: dict = Depends(admin_user)):
    result = await db.memorization_logs.delete_many({})
    return {"ok": True, "deleted": result.deleted_count}


@app.post("/api/memorization/apples")
async def submit_apples(body: dict, user: dict = Depends(current_user)):
    """أحداث تفاح: معرّف ومفتاح حتمي فريدان، والفترة بساعة
    استلام الخادم. الخادم ما بيسمعش الصوت؛ سقوف وتحليل وحظر
    هي خط الدفاع، زي بوابة القراءة بالظبط."""
    ensure_not_banned(user)
    settings = await get_settings()
    if not settings.get("memorization_enabled", True):
        raise HTTPException(403, "خانة الحفظ والمراجعة مقفولة دلوقتي")
    events = body.get("events") if isinstance(body.get("events"), list) \
        else [body]
    if len(events) > 200:
        raise HTTPException(422, "دفعة التفاح كبيرة قوي")
    same_cap = int(settings.get("memorization_apple_same_ayah_cap", 0) or 0)
    hourly_cap = int(settings.get("memorization_apple_hourly_cap", 0) or 0)
    results = []
    for ev in events:
        if not isinstance(ev, dict):
            results.append({"ok": False, "error": "invalid"})
            continue
        event_id = str(ev.get("event_id") or ev.get("id") or "")[:128]
        session_id = str(ev.get("session_id") or "")[:128]
        mode = str(ev.get("mode") or "").lower()
        try:
            surah = int(ev.get("surah") or 0)
            ayah = int(ev.get("ayah") or 0)
            round_index = int(ev.get("round_index") or 0)
        except Exception:
            surah = ayah = round_index = 0
        if (not event_id or not session_id or mode not in ("memorize", "review")
                or not (1 <= surah <= 114)
                or not (1 <= ayah <= AYAH_COUNTS.get(surah, 0))
                or not (0 <= round_index <= 1000)):
            results.append({"event_id": event_id, "ok": False,
                            "error": "invalid"})
            continue
        dedupe = f"{user['_id']}:{session_id}:{round_index}:{surah}:{ayah}"
        # حدث قديم اتلخص واتمسح: بصمته في الملخص تمنع إعادة حسابه
        try:
            tomb = await db.apple_event_tombstones.find_one(
                {"_id": user["_id"]}, {"hashes": 1})
            hashes = set((tomb or {}).get("hashes") or [])
            if (hashlib.sha256(event_id.encode()).hexdigest() in hashes
                    or hashlib.sha256(dedupe.encode()).hexdigest()
                    in hashes):
                results.append({"event_id": event_id, "ok": True,
                                "duplicate": True})
                continue
        except Exception:
            pass
        existing = await db.memorization_apple_events.find_one(
            {"$or": [{"event_id": event_id}, {"dedupe_key": dedupe}]})
        if existing:
            same = (existing.get("username") == user["_id"]
                    and existing.get("surah") == surah
                    and existing.get("ayah") == ayah
                    and existing.get("mode") == mode)
            results.append({"event_id": event_id, "ok": same,
                            "duplicate": True,
                            "received_at": _iso(existing.get("received_at")),
                            **({} if same else {"error": "conflict"})})
            continue
        if same_cap > 0:
            start, end, _, _ = _period_bounds("daily", settings)
            count = await db.memorization_apple_events.count_documents(
                {"username": user["_id"], "surah": surah, "ayah": ayah,
                 "status": "accepted",
                 "received_at": {"$gte": start, "$lt": end}})
            if count >= same_cap:
                results.append({"event_id": event_id, "ok": False,
                                "error": "same_ayah_cap"})
                continue
        if hourly_cap > 0:
            count = await db.memorization_apple_events.count_documents(
                {"username": user["_id"], "status": "accepted",
                 "received_at": {"$gte": now() - timedelta(hours=1)}})
            if count >= hourly_cap:
                results.append({"event_id": event_id, "ok": False,
                                "error": "hourly_cap"})
                continue
        # وقت الإتمام الحقيقي من التطبيق لو معقول (آخر 31 يوم
        # ومش مستقبلي): تفاح قديم محلي بيترفع أول مرة في 1.0.74
        # يتحسب في فترته الصح أسبوعيًا/شهريًا، مش يوم الرفع.
        received = now()
        try:
            client_ms = int(ev.get("client_completed_at_ms") or 0)
        except Exception:
            client_ms = 0
        if client_ms:
            client_at = datetime.fromtimestamp(
                client_ms / 1000, tz=timezone.utc)
            created_at = _aware(user.get("created_at"))
            if (received - timedelta(days=31) <= client_at
                    <= received + timedelta(minutes=5)
                    and (not created_at or client_at >= created_at)):
                received = min(client_at, received)
        doc = {"event_id": event_id, "dedupe_key": dedupe,
               "username": user["_id"], "mode": mode, "surah": surah,
               "ayah": ayah, "word_count": _ayah_word_count(surah, ayah),
               "session_id": session_id, "round_index": round_index,
               "hint_used": bool(ev.get("hint_used")),
               "encouragement_task_id": str(
                   ev.get("encouragement_task_id") or "")[:128] or None,
               "client_completed_at_ms": ev.get("client_completed_at_ms"),
               "received_at": received, "status": "accepted"}
        try:
            await db.memorization_apple_events.insert_one(doc)
            results.append({"event_id": event_id, "ok": True,
                            "received_at": _iso(doc["received_at"])})
        except DuplicateKeyError:
            existing = await db.memorization_apple_events.find_one(
                {"$or": [{"event_id": event_id}, {"dedupe_key": dedupe}]})
            results.append({"event_id": event_id, "ok": True,
                            "duplicate": True,
                            "received_at": _iso(
                                (existing or {}).get("received_at"))})
    return {"ok": True, "results": results}


@app.get("/api/memorization/leaderboard")
async def memorization_leaderboard(period: str = Query("daily"),
                                   user: dict = Depends(current_user)):
    ensure_not_banned(user)
    settings = await get_settings()
    return await _leaderboard_board("memorization", period, user, settings)


# ---------------- التوزيع الجماعي والمصاريف ----------------

async def _distribution_recipients(audience: str, settings: dict,
                                   include_admins: bool,
                                   include_moderators: bool) -> list:
    if audience == "active_24h":
        since = now() - timedelta(hours=24)
        query = {"$or": [{"last_open_at": {"$gt": since}},
                         {"last_read_at": {"$gt": since}},
                         {"last_seen": {"$gt": since}}]}
        rows = await db.users.find(
            {**query, "banned": {"$ne": True},
             "deleting": {"$ne": True}},
            {"_id": 1, "is_admin": 1, "is_moderator": 1}).to_list(100000)
    elif audience.startswith("leaderboard_"):
        period = audience.split("_", 1)[1]
        if period not in ("daily", "weekly", "monthly"):
            raise HTTPException(422, "جمهور التوزيع مش صحيح")
        start, end, _, _ = _period_bounds(period, settings)
        board_rows = await _board_rows("reading", start, end)
        ids = [r["username"] for r in board_rows]
        rows = [{"_id": r["username"],
                 "is_admin": bool(r["user"].get("is_admin")),
                 "is_moderator": bool(r["user"].get("is_moderator"))}
                for r in board_rows]
    elif audience == "all_registered":
        rows = await db.users.find(
            {"banned": {"$ne": True}, "deleting": {"$ne": True}},
            {"_id": 1, "is_admin": 1, "is_moderator": 1}).to_list(100000)
    else:
        raise HTTPException(422, "جمهور التوزيع مش صحيح")
    out = []
    for r in rows:
        if r.get("is_admin") and not include_admins:
            continue
        if r.get("is_moderator") and not include_moderators:
            continue
        out.append(r["_id"])
    return out


class DistributionPreviewIn(BaseModel):
    amount_gems: int
    audience: str = Field(max_length=64)
    include_admins: bool = False
    include_moderators: bool = False
    idempotency_key: str = Field(default="", max_length=128)


@app.post("/api/admin/gem-distributions/preview")
async def distribution_preview(body: DistributionPreviewIn,
                               user: dict = Depends(admin_user)):
    _require_financial_indexes()
    settings = await get_settings()
    if not settings.get("gem_distribution_enabled", True):
        raise HTTPException(403, "التوزيع الجماعي مقفول دلوقتي")
    if body.amount_gems <= 0 or body.amount_gems > 1_000_000_000_000:
        raise HTTPException(422, "مبلغ التوزيع لازم يكون موجبًا ومعقولًا")
    preview_key = ""
    if body.idempotency_key.strip():
        preview_key = _sys_key(
            f"distribution_preview:{user['_id']}:"
            f"{body.idempotency_key.strip()}")
        prev = await db.gem_distributions.find_one(
            {"preview_key": preview_key})
        if prev:
            return {"ok": True, "duplicate": True,
                    "recipient_count": prev.get("recipient_count"),
                    "total_gems": prev.get("total_gems"),
                    "preview_token": prev.get("preview_token"),
                    "expires_at": _iso(prev.get("preview_expires_at"))}
    recipients = await _distribution_recipients(
        body.audience, settings, body.include_admins,
        body.include_moderators)
    total = body.amount_gems * len(recipients)
    if total > 9_000_000_000_000_000:
        raise HTTPException(422, "إجمالي التوزيع ضخم قوي")
    token = secrets.token_urlsafe(32)
    doc = {"preview_token": token, "amount_gems": body.amount_gems,
           "audience": body.audience, "recipients": recipients,
           "recipient_count": len(recipients), "total_gems": total,
           "status": "previewed", "created_by": user["_id"],
           "created_at": now(),
           "preview_expires_at": now() + timedelta(minutes=10)}
    if preview_key:
        doc["preview_key"] = preview_key
    try:
        await db.gem_distributions.insert_one(doc)
    except DuplicateKeyError:
        prev = await db.gem_distributions.find_one(
            {"preview_key": preview_key}) if preview_key else None
        if not prev:
            raise
        return {"ok": True, "duplicate": True,
                "recipient_count": prev.get("recipient_count"),
                "total_gems": prev.get("total_gems"),
                "preview_token": prev.get("preview_token"),
                "expires_at": _iso(prev.get("preview_expires_at"))}
    return {"ok": True, "recipient_count": len(recipients),
            "total_gems": total, "preview_token": token,
            "expires_at": _iso(doc["preview_expires_at"])}


async def _apply_distribution(doc: dict):
    """صرف لقطة توزيع مرة واحدة لكل مستلم؛ الإعادة تكمل الناقص."""
    did = str(doc["_id"])
    for username in doc.get("recipients") or []:
        exists = await db.users.find_one({"_id": username},
                                         {"_id": 1, "banned": 1})
        if not exists or exists.get("banned"):
            continue
        await _credit_once(
            f"distribution:{did}:{username}", username,
            int(doc["amount_gems"]),
            {"type": "gem_distribution", "distribution_id": did,
             "created_at": now()})
        await _notify(
            username, "🎁 وصلك توزيع جواهر",
            f"وصلك {int(doc['amount_gems']):,} جوهرة هدية من الإدارة، "
            f"نزلت رصيدًا في حسابك.",
            "gem_distribution", days=7,
            dedupe_key=f"sys:distribution_notify:{did}:{username}",
            extra={"amount_gems": int(doc["amount_gems"])})
    await db.gem_distributions.update_one(
        {"_id": doc["_id"]},
        {"$set": {"status": "executed", "completed_at": now()}})


class DistributionExecuteIn(BaseModel):
    preview_token: str = Field(max_length=200)
    idempotency_key: str = Field(default="", max_length=128)


@app.post("/api/admin/gem-distributions")
async def distribution_execute(body: DistributionExecuteIn,
                               user: dict = Depends(admin_user)):
    """تنفيذ مرة واحدة: مفتاح التنفيذ فريد على مستوى القاعدة،
    فمعاينة تانية بنفس مفتاح التنفيذ ما تصرفش تاني أبدًا."""
    _require_financial_indexes()
    doc = await db.gem_distributions.find_one(
        {"preview_token": body.preview_token})
    if not doc:
        raise HTTPException(404, "معاينة التوزيع دي مش موجودة")
    execution_key = ""
    if body.idempotency_key.strip():
        execution_key = _sys_key(
            f"distribution_execute:{user['_id']}:"
            f"{body.idempotency_key.strip()}")
        prev = await db.gem_distributions.find_one(
            {"execution_key": execution_key})
        if prev and prev["_id"] != doc["_id"]:
            if prev.get("status") in ("executing", "executed"):
                await _apply_distribution(prev)
            return {"ok": True, "duplicate": True,
                    "recipient_count": prev.get("recipient_count"),
                    "total_gems": prev.get("total_gems")}
    if doc.get("status") == "executed":
        await _apply_distribution(doc)
        return {"ok": True, "duplicate": True,
                "recipient_count": doc.get("recipient_count"),
                "total_gems": doc.get("total_gems")}
    if doc.get("status") == "executing":
        await _apply_distribution(doc)
        return {"ok": True, "duplicate": True,
                "recipient_count": doc.get("recipient_count"),
                "total_gems": doc.get("total_gems")}
    if _aware(doc.get("preview_expires_at")) < now():
        raise HTTPException(409, "معاينة التوزيع انتهت، اعمل معاينة جديدة")
    fields = {"status": "executing", "executed_at": now(),
              "executed_by": user["_id"],
              "idempotency_key": body.idempotency_key[:128]}
    if execution_key:
        fields["execution_key"] = execution_key
    try:
        claimed = await db.gem_distributions.find_one_and_update(
            {"_id": doc["_id"], "status": "previewed"},
            {"$set": fields,
             "$unset": {"preview_expires_at": ""}},
            return_document=True)
    except DuplicateKeyError:
        prev = await db.gem_distributions.find_one(
            {"execution_key": execution_key}) if execution_key else None
        if prev:
            if prev.get("status") in ("executing", "executed"):
                await _apply_distribution(prev)
            return {"ok": True, "duplicate": True,
                    "recipient_count": prev.get("recipient_count"),
                    "total_gems": prev.get("total_gems")}
        raise
    if not claimed:
        fresh = await db.gem_distributions.find_one({"_id": doc["_id"]})
        if fresh and fresh.get("status") in ("executing", "executed"):
            await _apply_distribution(fresh)
            return {"ok": True, "duplicate": True,
                    "recipient_count": fresh.get("recipient_count"),
                    "total_gems": fresh.get("total_gems")}
        raise HTTPException(409, "التوزيع ده اتنفذ أو انتهى")
    await _apply_distribution(claimed)
    return {"ok": True, "duplicate": False,
            "recipient_count": claimed.get("recipient_count"),
            "total_gems": claimed.get("total_gems")}


def _expense_view(d: dict) -> dict:
    return {"id": str(d["_id"]), "amount_piasters": d.get("amount_piasters"),
            "amount_egp": (d.get("amount_piasters") or 0) / 100,
            "reason": d.get("reason") or "",
            "created_by": d.get("created_by"),
            "created_at": _iso(d.get("created_at")),
            "updated_at": _iso(d.get("updated_at")),
            "version": int(d.get("version") or 1)}


def _parse_piasters(body: dict) -> int:
    if body.get("amount_piasters") is not None:
        value = body["amount_piasters"]
        if isinstance(value, bool) or not isinstance(value, int) \
                or value <= 0 or value > 100_000_000_000:
            raise HTTPException(422, "المبلغ لازم يكون عدد قروش صحيح موجب")
        return value
    raw = str(body.get("amount_egp") or "").strip()
    arabic = str.maketrans("٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹", "01234567890123456789")
    raw = raw.translate(arabic).replace(",", "")
    try:
        amount = Decimal(raw)
    except InvalidOperation:
        raise HTTPException(422, "اكتب مبلغ المصروف بالجنيه صح")
    if amount <= 0 or amount > Decimal("1000000000"):
        raise HTTPException(422, "مبلغ المصروف لازم يكون موجبًا ومعقولًا")
    piasters = amount * 100
    if piasters != piasters.to_integral_value():
        raise HTTPException(422, "المبلغ ما ينفعش يكون فيه كسر أصغر من قرش")
    return int(piasters)


@app.get("/api/admin/expenses/manual")
async def list_manual_expenses(search: str = Query(""),
                               user: dict = Depends(admin_user)):
    query = {"deleted_at": None}
    if search.strip():
        query["reason"] = {"$regex": re.escape(search.strip()),
                           "$options": "i"}
    rows = await db.manual_expenses.find(query).sort(
        "created_at", -1).limit(200).to_list(200)
    return {"items": [_expense_view(r) for r in rows]}


@app.post("/api/admin/expenses/manual")
async def create_manual_expense(body: dict, request: Request,
                                user: dict = Depends(admin_user)):
    settings = await get_settings()
    if not settings.get("expenses_enabled", True):
        raise HTTPException(403, "المصاريف مقفولة دلوقتي")
    piasters = _parse_piasters(body)
    reason = str(body.get("reason") or "").strip()[:300]
    expense_id = str(body.get("id") or "").strip()[:128] \
        or secrets.token_urlsafe(16)
    idem = (request.headers.get("idempotency-key")
            or str(body.get("idempotency_key") or "")).strip()[:128]
    if idem:
        prev = await db.manual_expenses.find_one(
            {"idempotency_key": idem})
        if prev:
            return {"ok": True, "duplicate": True,
                    "expense": _expense_view(prev)}
    created = now()
    if body.get("created_at"):
        try:
            created = datetime.fromisoformat(
                str(body["created_at"]).replace("Z", "+00:00"))
            created = _aware(created)
            if created > now() + timedelta(days=1):
                raise ValueError
        except Exception:
            raise HTTPException(422, "وقت المصروف مش صحيح")
    doc = {"_id": expense_id, "amount_piasters": piasters,
           "reason": reason, "created_by": user["_id"],
           "created_at": created, "updated_by": user["_id"],
           "updated_at": now(), "version": 1, "deleted_at": None}
    if idem:
        doc["idempotency_key"] = idem
    try:
        await db.manual_expenses.insert_one(doc)
    except DuplicateKeyError:
        prev = await db.manual_expenses.find_one({"_id": expense_id})
        if not prev and idem:
            prev = await db.manual_expenses.find_one(
                {"idempotency_key": idem})
        if prev:
            return {"ok": True, "duplicate": True,
                    "expense": _expense_view(prev)}
        raise HTTPException(409, "المصروف ده موجود قبل كده")
    return {"ok": True, "expense": _expense_view(doc)}


@app.put("/api/admin/expenses/manual/{expense_id}")
async def update_manual_expense(expense_id: str, body: dict,
                                user: dict = Depends(admin_user)):
    piasters = _parse_piasters(body)
    reason = str(body.get("reason") or "").strip()[:300]
    expected = body.get("expected_version")
    query = {"_id": expense_id, "deleted_at": None}
    if expected is not None:
        query["version"] = int(expected)
    updated = await db.manual_expenses.find_one_and_update(
        query,
        {"$set": {"amount_piasters": piasters, "reason": reason,
                  "updated_by": user["_id"], "updated_at": now()},
         "$inc": {"version": 1}},
        return_document=True)
    if not updated:
        exists = await db.manual_expenses.find_one({"_id": expense_id})
        if not exists or exists.get("deleted_at"):
            raise HTTPException(404, "المصروف ده مش موجود")
        raise HTTPException(409, "المصروف اتعدل من مكان تاني، حدّث وحاول تاني")
    return {"ok": True, "expense": _expense_view(updated)}


@app.delete("/api/admin/expenses/manual/{expense_id}")
async def delete_manual_expense(expense_id: str,
                                user: dict = Depends(admin_user)):
    result = await db.manual_expenses.update_one(
        {"_id": expense_id, "deleted_at": None},
        {"$set": {"deleted_at": now(), "deleted_by": user["_id"]}})
    if result.matched_count == 0:
        raise HTTPException(404, "المصروف ده مش موجود")
    return {"ok": True}


@app.delete("/api/admin/expenses/manual")
async def delete_all_manual_expenses(user: dict = Depends(admin_user)):
    result = await db.manual_expenses.update_many(
        {"deleted_at": None},
        {"$set": {"deleted_at": now(), "deleted_by": user["_id"]}})
    await log_event(user["_id"], "expenses_delete_all",
                    count=result.modified_count)
    return {"ok": True, "deleted": result.modified_count}


# ---------------- تعدد الحسابات وملف الأدمن ----------------

class MultiAccountIn(BaseModel):
    expected_user_id: int
    enabled: bool
    limit: int | None = None


@app.put("/api/admin/users/{username}/multi-account")
async def admin_set_multi_account(username: str, body: MultiAccountIn,
                                  user: dict = Depends(admin_user)):
    target_id = await _resolve_user_id(username)
    if target_id == user["_id"] and not user.get("is_admin"):
        raise HTTPException(403, "ما ينفعش تمنح نفسك تعدد حسابات")
    target = await db.users.find_one({"_id": target_id})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    if int(target.get("user_id") or 0) != body.expected_user_id:
        raise HTTPException(409, "الحساب ده اتغير، حدّث القائمة وحاول تاني")
    if body.enabled:
        if body.limit is not None and not (2 <= body.limit <= 1000):
            raise HTTPException(422, "عدد الحسابات لازم من 2 لـ1000 أو فاضي لبلا حد")
        bound = target.get("bound_device") or ""
        if not bound:
            raise HTTPException(
                422, "الشخص ده لسه ما دخلش من جهازه، خليه يدخل مرة الأول")
        update = {"multi_account_enabled": True,
                  "multi_account_limit": body.limit,
                  "multi_account_device_hash": _device_hash(bound),
                  "multi_account_granted_by": user["_id"],
                  "multi_account_updated_at": now()}
    else:
        update = {"multi_account_enabled": False,
                  "multi_account_limit": 1,
                  "multi_account_device_hash": "",
                  "multi_account_granted_by": user["_id"],
                  "multi_account_updated_at": now()}
    result = await db.users.update_one(
        {"_id": target_id, "user_id": body.expected_user_id},
        {"$set": update, "$inc": {"multi_account_epoch": 1}})
    if result.matched_count == 0:
        raise HTTPException(409, "الحساب ده اتغير، حدّث القائمة وحاول تاني")
    await log_event(target_id, "multi_account_set", by=user["_id"],
                    enabled=body.enabled, limit=body.limit)
    settings = await get_settings()
    fresh = await db.users.find_one({"_id": target_id},
                                    {"avatar_jpeg": 0})
    view = public_user(fresh, settings)
    view["device_accounts_count"] = await db.device_accounts.count_documents(
        {"device_hash": _device_hash(fresh.get("bound_device") or "")}) \
        if fresh.get("bound_device") else 0
    return {"ok": True, "user": view}


class FamilyProfileGrantIn(BaseModel):
    expected_user_id: int
    enabled: bool
    limit: int | None = None


@app.put("/api/admin/users/{username}/family-profiles")
async def admin_set_family_profiles(username: str,
                                    body: FamilyProfileGrantIn,
                                    user: dict = Depends(admin_user)):
    """منحة الحسابات العائلية لشخص محدد من تفاصيل المستخدم:
    الأدمن الحقيقي بس (مش مشرف ولا حساب إضافي)، على الرئيسي بس،
    والحد إجمالي شامل الرئيسي برقم يكتبه الأدمن براحته من 2 لـ100,000. تعطيل المنحة أو تقليل
    الحد يجمّد الإضافيين فورًا (جلساتهم تترفض) من غير حذف
    بياناتهم، وإعادة التفعيل ترجّعهم زي ما كانوا."""
    if not user.get("is_admin") or _is_family_profile(user):
        raise HTTPException(403, "منحة الحسابات العائلية للأدمن الحقيقي بس")
    target_id = await _resolve_user_id(username)
    target = await db.users.find_one({"_id": target_id},
                                     {"avatar_jpeg": 0})
    if not target:
        raise HTTPException(404, "المستخدم ده مش موجود")
    if _is_family_profile(target):
        raise HTTPException(
            422, "المنحة على الحساب الرئيسي بس، افتح تفاصيل الرئيسي "
                 f"({target.get('family_owner') or ''}) وعدّل من عنده")
    if int(target.get("user_id") or 0) != body.expected_user_id:
        raise HTTPException(409, "الحساب ده اتغير، حدّث القائمة وحاول تاني")
    if body.enabled:
        if body.limit is None or not (
                FAMILY_PROFILE_MIN_LIMIT <= body.limit
                <= FAMILY_PROFILE_MAX_LIMIT):
            raise HTTPException(
                422, "عدد الحسابات العائلية لازم رقم من 2 لـ100,000 "
                     "شامل الحساب الرئيسي")
        if not (target.get("bound_device") or ""):
            raise HTTPException(
                422, "الشخص ده لسه ما دخلش من جهازه، خليه يدخل مرة الأول")
        limit = int(body.limit)
    else:
        if body.limit is not None and not (
                FAMILY_PROFILE_MIN_LIMIT <= body.limit
                <= FAMILY_PROFILE_MAX_LIMIT):
            raise HTTPException(
                422, "عدد الحسابات العائلية لازم رقم من 2 لـ100,000 "
                     "شامل الحساب الرئيسي")
        # الحد يفضل محفوظ عند التعطيل عشان إعادة التفعيل ترجع
        # بنفس العدد، والتعطيل نفسه هو اللي يقفل الإنشاء/التبديل
        limit = int(body.limit) if body.limit is not None else \
            max(FAMILY_PROFILE_MIN_LIMIT, _family_limit_of(target))
    update = {"family_profile_enabled": bool(body.enabled),
              "family_profile_limit": limit,
              "family_profile_granted_by": user["_id"],
              "family_profile_updated_at": now()}
    result = await db.users.update_one(
        {"_id": target_id, "user_id": body.expected_user_id,
         "is_family_profile": {"$ne": True}},
        {"$set": update, "$inc": {"family_profile_epoch": 1}})
    if result.matched_count == 0:
        raise HTTPException(409, "الحساب ده اتغير، حدّث القائمة وحاول تاني")
    # مراية العرض على الإضافيين تتزامن؛ الإذن نفسه من الرئيسي
    await db.users.update_many(
        {"family_owner": target_id, "is_family_profile": True},
        {"$set": {"family_profile_enabled": bool(body.enabled),
                  "family_profile_limit": limit}})
    await log_event(target_id, "family_profiles_set", by=user["_id"],
                    enabled=bool(body.enabled), limit=limit)
    await _notify(
        target_id, "الحسابات العائلية في إقرأ",
        (f"اتفعّلت الحسابات العائلية لحسابك: تقدر تعمل لحد {limit} "
         "حسابات بنفس الجيميل ونفس التليفون من حسابك الرئيسي."
         if body.enabled else
         "اتوقفت الحسابات العائلية لحسابك من الإدارة، والحسابات "
         "الإضافية متجمدة لحد ما ترجع تتفعّل."),
        "family_profiles_set", days=30)
    settings = await get_settings()
    fresh = await db.users.find_one({"_id": target_id},
                                    {"avatar_jpeg": 0})
    return {"ok": True, "user": public_user(fresh, settings),
            **await _family_state_view(fresh, settings)}


async def _device_login_gate(username: str, device_id: str):
    """حد حسابات الجهاز: الأصل حساب واحد، والمنحة لشخص محدد على
    جهازه بس وحدها شامل الأساسي، والمنح ما تتجمعش."""
    settings = await get_settings()
    device_hash = _device_hash(device_id)
    linked = await db.device_accounts.find(
        {"device_hash": device_hash}).sort(
        "first_linked_at", 1).to_list(10000)
    order = [r["username"] for r in linked]
    # حسابات قديمة مربوطة بالجهاز قبل جدول الروابط؛ الحسابات
    # العائلية الإضافية بره العدّ: نفس الجيميل ونفس التليفون
    # وبمنحة أدمن، فما تقفلش دخول رئيسيها بحد حسابات الجهاز
    async for u in db.users.find(
            {"bound_device": device_id,
             "is_family_profile": {"$ne": True}},
            {"_id": 1, "created_at": 1}):
        if u["_id"] not in order:
            order.append(u["_id"])
    limit = int(settings.get("max_accounts_per_device", 1) or 1)
    sponsor = None
    unlimited = False
    for name in order:
        owner = await db.users.find_one(
            {"_id": name},
            {"multi_account_enabled": 1, "multi_account_limit": 1,
             "multi_account_device_hash": 1, "banned": 1})
        if (owner and owner.get("multi_account_enabled")
                and owner.get("multi_account_device_hash") == device_hash
                and not owner.get("banned")):
            grant = owner.get("multi_account_limit")
            if grant is None:
                unlimited = True
                sponsor = name
            elif int(grant) > limit:
                limit = int(grant)
                sponsor = name
    if username in order:
        if not unlimited and order.index(username) >= limit:
            raise HTTPException(
                403, "الحساب ده موقوف على الجهاز ده عشان حد الحسابات، "
                     "كلّم الإدارة لو محتاج تزوده")
        return sponsor
    if not unlimited and len(order) >= limit:
        raise HTTPException(403, "الجهاز ده مربوط بحساب تاني")
    return sponsor


async def _link_device_account(username: str, device_id: str):
    if not device_id or "~family" in username:
        # الإضافي العائلي ما يتربطش كحساب جهاز مستقل
        return
    device_hash = _device_hash(device_id)
    existing = await db.device_accounts.find_one(
        {"device_hash": device_hash, "username": username})
    if existing:
        await db.device_accounts.update_one(
            {"_id": existing["_id"]}, {"$set": {"last_seen_at": now()}})
        return
    # راعي الحساب الإضافي صاحب أكبر منحة سارية على الجهاز
    sponsor = None
    best = -1
    async for link in db.device_accounts.find({"device_hash": device_hash}):
        owner = await db.users.find_one(
            {"_id": link["username"]},
            {"multi_account_enabled": 1, "multi_account_limit": 1,
             "multi_account_device_hash": 1})
        if (owner and owner.get("multi_account_enabled")
                and owner.get("multi_account_device_hash") == device_hash):
            grant = owner.get("multi_account_limit")
            value = 10 ** 9 if grant is None else int(grant)
            if value > best:
                best, sponsor = value, link["username"]
    user = await db.users.find_one({"_id": username}, {"user_id": 1})
    try:
        await db.device_accounts.insert_one({
            "device_hash": device_hash, "username": username,
            "user_id": int((user or {}).get("user_id") or 0),
            "sponsor_username": sponsor if sponsor != username else None,
            "first_linked_at": now(), "last_seen_at": now()})
    except DuplicateKeyError:
        pass


def _process_avatar_jpeg(image_base64: str) -> bytes:
    raw_b64 = image_base64.split(",", 1)[-1].strip()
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
            return out.getvalue()
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(422, "الصورة مش سليمة، جرّب صورة تانية")


@app.put("/api/admin/users/{username}/name")
async def admin_update_user_name(username: str, body: DisplayNameIn,
                                 user: dict = Depends(admin_user)):
    if not user.get("is_admin"):
        raise HTTPException(403, "تعديل اسم مستخدم تاني للأدمن بس")
    target_id = await _resolve_user_id(username)
    name = clean_display_name(body.name)
    result = await db.users.update_one(
        {"_id": target_id}, {"$set": {"display_name": name}})
    if result.matched_count == 0:
        raise HTTPException(404, "المستخدم ده مش موجود")
    await log_event(target_id, "admin_name_change", by=user["_id"])
    _lb_cache.clear()
    settings = await get_settings()
    fresh = await db.users.find_one({"_id": target_id},
                                    {"avatar_jpeg": 0})
    return {"ok": True, "display_name": name,
            "user": public_user(fresh, settings)}


@app.post("/api/admin/users/{username}/avatar")
async def admin_update_user_avatar(username: str, body: AvatarIn,
                                   user: dict = Depends(admin_user)):
    if not user.get("is_admin"):
        raise HTTPException(403, "تعديل صورة مستخدم تاني للأدمن بس")
    target_id = await _resolve_user_id(username)
    jpeg = _process_avatar_jpeg(body.image_base64)
    version = int(time.time() * 1000)
    result = await db.users.update_one(
        {"_id": target_id},
        {"$set": {"avatar_jpeg": jpeg, "avatar_updated_at": version}})
    if result.matched_count == 0:
        raise HTTPException(404, "المستخدم ده مش موجود")
    await log_event(target_id, "admin_avatar_change", by=user["_id"])
    _lb_cache.clear()
    settings = await get_settings()
    fresh = await db.users.find_one({"_id": target_id},
                                    {"avatar_jpeg": 0})
    return {"ok": True, "avatar_url": avatar_url(target_id, version),
            "user": public_user(fresh, settings)}


# ---------------- إحصائيات وإضافات المستخدم ----------------

async def _admin_stats_extra(settings, today_start, week_start,
                             month_start) -> dict:
    async def sum_field(coll, query, field):
        rows = await coll.aggregate([
            {"$match": query},
            {"$group": {"_id": None, "v": {"$sum": f"${field}"}}}]).to_list(1)
        return int(rows[0]["v"]) if rows and rows[0]["v"] is not None else 0

    available = await sum_field(db.users, {}, "gems")
    since24 = now() - timedelta(hours=24)
    active = await db.users.count_documents(
        {"$or": [{"last_open_at": {"$gt": since24}},
                 {"last_read_at": {"$gt": since24}},
                 {"last_seen": {"$gt": since24}}],
         "banned": {"$ne": True}})
    out = {"available_with_users_gems": available,
           "active_users_24h": active}
    donation_stats = await _donation_stats()
    out.update(donation_stats)
    # تبرعات برنامج بفترات من قيود ledger ولقطة سعر وقت التبرع
    for label, since in (("today", today_start), ("week", week_start),
                         ("month", month_start), ("total", None)):
        query = {"type": "donation_program", "applied": True}
        if since:
            query["created_at"] = {"$gte": since}
        gems = 0
        piasters = 0
        async for r in db.ledger.find(query):
            amount = abs(int(r.get("delta") or 0))
            gems += amount
            snap = r.get("amount_piasters_at_donation")
            piasters += int(snap) if snap is not None else int(round(
                amount * 100 / max(1, int(
                    settings.get("gems_per_egp", 5000) or 5000))))
        # تبرعات برنامج اتلخصت شهريًا تفضل في الإجمالي زي ما هي
        try:
            async for s in db.ledger_monthly_summaries.find(
                    {"status": "active", "type": "donation_program"}):
                m_start = _aware(s.get("month_start"))
                if since and (m_start is None or m_start < _aware(since)):
                    continue
                gems += abs(int(s.get("net_delta") or 0))
                piasters += int(s.get("donation_piasters") or 0)
        except Exception:
            pass
        out[f"program_donations_{label}_gems"] = gems
        out[f"program_donations_{label}_piasters"] = piasters
    for label, since in (("today", today_start), ("month", month_start),
                         ("total", None)):
        manual_query = {"deleted_at": None}
        withdraw_query = {"status": "approved"}
        if since:
            manual_query["created_at"] = {"$gte": since}
            withdraw_query["decided_at"] = {"$gte": since}
        manual = await sum_field(db.manual_expenses, manual_query,
                                 "amount_piasters")
        withdraw_piasters = 0
        withdraw_gems = 0
        async for w in db.withdrawals.find(withdraw_query):
            withdraw_gems += int(w.get("amount_gems") or 0)
            if w.get("amount_piasters") is not None:
                withdraw_piasters += int(w["amount_piasters"])
            elif w.get("amount_egp") is not None:
                withdraw_piasters += int(round(float(w["amount_egp"]) * 100))
            else:
                withdraw_piasters += int(round(
                    int(w.get("amount_gems") or 0) * 100 / max(1, int(
                        settings.get("gems_per_egp", 5000) or 5000))))
        donations_piasters = out[f"program_donations_{label}_piasters"] \
            if label in ("today", "month", "total") else 0
        out[f"manual_expenses_{label}_piasters"] = manual
        out[f"withdrawals_{label}_piasters"] = withdraw_piasters
        out[f"withdrawals_{label}_gems"] = withdraw_gems
        out[f"net_expenses_{label}_piasters"] = (
            manual + withdraw_piasters - donations_piasters)
    donors = []
    async for d in db.donations.find(
            {"kind": "program", "status": "completed"}).sort(
            "created_at", -1).limit(20):
        donors.append({
            "display_name": d.get("donor_name") or "",
            "email": d.get("donor"),
            "amount_gems": int(d.get("amount_gems") or 0),
            "amount_piasters": d.get("amount_piasters_at_donation"),
            "anonymous": bool(d.get("anonymous")),
            "created_at": _iso(d.get("created_at"))})
    out["recent_program_donors"] = donors
    return out


async def _user_extras(user: dict, settings: dict) -> dict:
    username = user["_id"]
    async def total_withdrawn():
        rows = await db.withdrawals.aggregate([
            {"$match": {"username": username, "status": "approved"}},
            {"$group": {"_id": None,
                        "gems": {"$sum": "$amount_gems"}}}]).to_list(1)
        return int(rows[0]["gems"]) if rows else 0

    async def total_program():
        rows = await db.donations.aggregate([
            {"$match": {"kind": "program", "donor": username,
                        "status": "completed"}},
            {"$group": {"_id": None,
                        "gems": {"$sum": "$amount_gems"}}}]).to_list(1)
        return int(rows[0]["gems"]) if rows else 0

    (daily_tasks, memorization_tasks, pending_rows, outgoing_rows,
     withdrawn, program_total, incoming_enc, outgoing_enc) = \
        await asyncio.gather(
            _daily_tasks_state(user, settings),
            _memorization_tasks_state(user, settings),
            db.donations.find(
                {"kind": "person", "recipient": username,
                 "status": "pending"}).sort("created_at", 1).to_list(100),
            db.donations.find(
                {"kind": "person", "donor": username,
                 "status": "pending"}).sort("created_at", 1).to_list(100),
            total_withdrawn(), total_program(),
            db.encouragements.count_documents(
                {"child": username, "status": "pending"}),
            db.encouragements.count_documents(
                {"parent": username, "status": "pending"}),
        )
    device_count = 0
    if user.get("bound_device"):
        device_count = await db.device_accounts.count_documents(
            {"device_hash": _device_hash(user["bound_device"])})
    return {
        "daily_tasks": daily_tasks,
        "memorization_tasks": memorization_tasks,
        "pending_donations": [_pending_donation_view(d)
                              for d in pending_rows],
        "outgoing_donations": [_outgoing_donation_view(d)
                               for d in outgoing_rows],
        "total_withdrawn_gems": withdrawn,
        "total_program_donations_gems": program_total,
        "device_accounts_count": device_count,
        "encouragement_incoming_pending": incoming_enc,
        "encouragement_outgoing_pending": outgoing_enc,
    }


async def _delete_user_73_data(target_id: str) -> dict:
    counts = {}
    async def dm(name, coll, query):
        result = await coll.delete_many(query)
        counts[name] = int(result.deleted_count or 0)
    await dm("memorization_logs", db.memorization_logs,
             {"username": target_id})
    await dm("memorization_apple_events", db.memorization_apple_events,
             {"username": target_id})
    await dm("follows", db.follows,
             {"$or": [{"follower": target_id}, {"target": target_id}]})
    await dm("device_accounts", db.device_accounts,
             {"username": target_id})
    await dm("daily_task_claims", db.daily_task_claims,
             {"username": target_id})
    await dm("memorization_task_claims", db.memorization_task_claims,
             {"username": target_id})
    await dm("leaderboard_supports", db.leaderboard_supports,
             {"$or": [{"supporter": target_id},
                      {"recipient": target_id}]})
    await dm("user_badges", db.user_badges, {"username": target_id})
    await dm("follow_sessions", db.follow_sessions,
             {"username": target_id})
    await dm("cap_counters", db.cap_counters,
             {"$or": [{"_id": f"follows:{target_id}"},
                      {"_id": {"$regex": ":" + re.escape(target_id) + "$"}}]})
    # حالات وسيطة تخص المحذوف تتفعّل الأول عشان التزامها المالي
    # يتحسم تحت بنفس قواعد المعلّق بدل ما المصالحة تفعّلها بعد الحذف
    async for d in db.donations.find(
            {"status": "creating",
             "$or": [{"donor": target_id}, {"recipient": target_id}]}):
        await _activate_donation(d)
    async for t in db.encouragements.find(
            {"status": "creating",
             "$or": [{"parent": target_id}, {"child": target_id}]}):
        await _activate_encouragement(t)
    # التزامات معلقة: المستلم المحذوف يرجع التبرع لمتبرعه،
    # والابن المحذوف ترجع مهمته لأبوه؛ المتبرع/الأب المحذوف
    # التزامه يفضل لحد ما المستلم يكسب أو المدة تخلص
    async for d in db.donations.find(
            {"kind": "person", "recipient": target_id,
             "status": "pending"}):
        await _donation_terminal(d["_id"], "refunded", "recipient_deleted")
        counts["donations_refunded_on_delete"] = counts.get(
            "donations_refunded_on_delete", 0) + 1
    async for t in db.encouragements.find(
            {"child": target_id, "status": "pending"}):
        await _encouragement_terminal(t["_id"], "refunded", "child_deleted")
        counts["encouragements_refunded_on_delete"] = counts.get(
            "encouragements_refunded_on_delete", 0) + 1
    # تبرعات برنامج المحذوف تفضل مالية لكن بلا اسم في العرض العام
    result = await db.donations.update_many(
        {"kind": "program", "donor": target_id},
        {"$set": {"anonymous": True, "donor_name": "فاعل خير"}})
    counts["program_donations_anonymized"] = int(result.modified_count or 0)
    return counts


async def _refresh_donation_progress(d: dict, extra_pos=None):
    """تقدم تبرع شخص محسوب من قيود القراءة نفسها بعد إنشائه،
    بلا تكرار آية: سباق إتمامات أو انقطاع بعد الصرف قبل تحديث
    التقدم ما يضيّعش صفحات ولا يضاعفها، والمصالحة تكمل."""
    if d.get("status") != "pending":
        return d
    moment = now()
    if _aware(d.get("expires_at")) and _aware(d["expires_at"]) <= moment:
        return await _donation_terminal(d["_id"], "refunded", "expired")
    created = _aware(d.get("created_at")) or moment
    per_ayah = {}
    async for r in db.ledger.find(
            {"username": d["recipient"], "type": "reading",
             "backfilled": {"$ne": True},
             "created_at": {"$gt": created}},
            {"surah": 1, "ayah": 1, "khatma": 1}):
        key = (int(r.get("khatma") or 1), int(r.get("surah") or 0),
               int(r.get("ayah") or 0))
        if key[1] and key[2]:
            per_ayah[key] = ayah_page_fraction(key[1], key[2])
    computed = sum(per_ayah.values())
    extra_fraction = 0.0
    if extra_pos:
        # آية الإتمام الحالي: قيدها في ledger محسوب فوق لو موجود؛
        # لو مش موجود (استدعاء مباشر) تتضاف مرة واحدة، ولو قيدها
        # أقدم من التبرع ما تتحسبش
        es, ea = int(extra_pos.get("surah") or 0), int(
            extra_pos.get("ayah") or 0)
        if es and ea and not any(k[1] == es and k[2] == ea
                                  for k in per_ayah):
            prior = await db.ledger.find_one(
                {"username": d["recipient"], "type": "reading",
                 "surah": es, "ayah": ea, "backfilled": {"$ne": True}},
                sort=[("created_at", -1)])
            if not prior:
                extra_fraction = ayah_page_fraction(es, ea)
                computed += extra_fraction
    current = float(d.get("completed_pages") or 0)
    completed = min(float(d["required_pages"]),
                    max(current, computed, current + extra_fraction))
    await db.donations.update_one(
        {"_id": d["_id"], "status": "pending"},
        {"$set": {"completed_pages": completed}})
    if completed + 1e-9 >= float(d["required_pages"]):
        return await _donation_terminal(d["_id"], "completed")
    fresh = await db.donations.find_one({"_id": d["_id"]})
    return fresh or d


async def _on_reading_completed(user: dict, pos: dict, awarded: int):
    """بعد إتمام آية مؤكد: تقدم تبرعات معلقة وجلسة متابعة."""
    settings = await get_settings()
    moment = now()
    async for d in db.donations.find(
            {"kind": "person", "recipient": user["_id"],
             "status": "pending"}):
        await _refresh_donation_progress(d, extra_pos=pos)
    # جلسة متابعة واحدة مفتوحة لكل قارئ بفهرس فريد: إتمامات
    # متوازية تحدّث نفس الجلسة بدل ما تعمل جلسات وإشعارات مكررة
    if settings.get("follows_enabled", True):
        idle = int(settings.get("follow_session_idle_minutes", 10) or 10)
        session = await db.follow_sessions.find_one(
            {"username": user["_id"], "notified": False},
            sort=[("started_at", -1)])
        last = _aware(session.get("last_progress_at")) if session else None
        if session and last and (moment - last).total_seconds() > idle * 60:
            await _close_follow_session(session, settings)
            session = None
        if session:
            updated = await db.follow_sessions.update_one(
                {"_id": session["_id"], "notified": False},
                {"$set": {"last_progress_at": moment,
                          "to_surah": pos["surah"],
                          "to_ayah": pos["ayah"]},
                 "$inc": {"ayahs": 1}})
            if updated.matched_count:
                return
            session = None
        if not session:
            doc = {"_id": secrets.token_urlsafe(16),
                   "username": user["_id"], "started_at": moment,
                   "last_progress_at": moment,
                   "from_surah": pos["surah"], "from_ayah": pos["ayah"],
                   "to_surah": pos["surah"], "to_ayah": pos["ayah"],
                   "ayahs": 1, "notified": False}
            try:
                await db.follow_sessions.insert_one(doc)
            except DuplicateKeyError:
                await db.follow_sessions.update_one(
                    {"username": user["_id"], "notified": False},
                    {"$set": {"last_progress_at": moment,
                              "to_surah": pos["surah"],
                              "to_ayah": pos["ayah"]},
                     "$inc": {"ayahs": 1}})


async def _reconcile_balances_from_ledger() -> dict:
    """مصالحة Mongo مرة واحدة لكل مستخدم قديم (1.0.74):
    اللي حدّث من 1.0.72 من غير حذف، واللي مسح وحمّل تاني،
    رصيده وكل اللي جمعه يرجعوا من دفتر القيود بلا تكرار آية
    ولفوق بس، فمحدش يخسر جوهرة عشان قيد قديم ناقص أو مكرر
    أو لسه ما اتطبقش. نونس قراءة قديم عدى 6 ساعات يتمسح
    عشان ما يعلّقش أول آية بعد التحديث. علم لكل مستخدم
    فاللي يحدّث متأخر يتصالح أول مصالحة بعده، والمتصالح
    ما يتعادش حسابه كل دقيقة."""
    users = await db.users.find(
        {"balance_reconciled_1_0_74": {"$ne": True}},
        {"gems": 1, "total_gems": 1, "reading_xp_gems": 1,
         "nonce": 1}).to_list(100000)
    if not users:
        return {"users": 0, "balance_restored_gems": 0}
    totals = await _ledger_reading_totals([u["_id"] for u in users])
    restored = 0
    done = 0
    for u in users:
        slot = totals.get(u["_id"], {})
        stored_gems = int(u.get("gems") or 0)
        stored_total = int(u.get("total_gems") or 0)
        balance = max(stored_gems,
                      int(slot.get("ledger_balance_gems") or 0))
        collected = max(stored_total,
                        int(slot.get("reading_total_gems") or 0),
                        reading_xp_of(u))
        update = {"gems": balance, "total_gems": collected,
                  "reading_xp_gems": collected,
                  "balance_reconciled_1_0_74": True,
                  "balance_reconciled_at": now()}
        nonce_doc = u.get("nonce") or {}
        issued = _aware(nonce_doc.get("issued_at"))
        if issued is not None and now() - issued > timedelta(hours=6):
            update["nonce"] = None
        result = await db.users.update_one(
            {"_id": u["_id"], "gems": u.get("gems", 0),
             "total_gems": u.get("total_gems", 0)},
            {"$set": update})
        if result.matched_count == 1:
            done += 1
            restored += balance - stored_gems
    return {"users": done, "balance_restored_gems": restored}


async def _reconcile_73():
    """مصالحة دورية: أي صرف/رجوع/استلام/تفعيل اتحسم ولسه ما
    اتطبقش يكمل مرة واحدة بمفاتيحه الفريدة، بلا تكرار. لو فهرس
    مالي فريد فشل، المصالحة ما تصرفش بصمت وتقف لحد ما يتصلح."""
    bad = [n for n in _INDEX_FAILURES if n in _FINANCIAL_INDEXES]
    if bad:
        print(f"reconcile paused, financial indexes failed: {bad}",
              flush=True)
        return
    async for doc in db.ledger.find(
            {"$or": [{"applied": False},
                     {"applied": "applying",
                      "applying_at": {"$lt": now() - timedelta(seconds=120)}}],
             "dedupe_key": {"$type": "string"}}).limit(500):
        await _apply_ledger_doc(doc)
    # أرصدة القدامى من الدفتر نفسه قبل أي حسم تاني، فاللي
    # رصيده ناقص في Mongo يرجع حقه ويظهر صح في الأدمن
    # وحسابه والترتيب من أول قراءة بعدها.
    await _reconcile_balances_from_ledger()
    # حالات وسيطة من انقطاع أثناء الإنشاء: تفعيل أو تنظيف آمن
    async for d in db.donations.find({"status": "creating"}).limit(500):
        await _activate_donation(d)
    async for t in db.encouragements.find(
            {"status": "creating"}).limit(500):
        await _activate_encouragement(t)
    async for w in db.withdrawals.find(
            {"status": "creating"}).limit(500):
        wid = str(w["_id"])
        hold = await _find_ledger_dedupe(f"withdraw_hold:{wid}")
        if hold and hold.get("applied") is True:
            try:
                activated = await db.withdrawals.find_one_and_update(
                    {"_id": w["_id"], "status": "creating"},
                    {"$set": {"status": "pending"}},
                    return_document=True)
            except DuplicateKeyError:
                activated = None
            if not activated:
                fresh = await db.withdrawals.find_one({"_id": w["_id"]})
                if fresh and fresh.get("status") == "creating":
                    await _credit_once(
                        f"withdraw_create_refund:{wid}", w["username"],
                        int(w.get("amount_gems") or 0),
                        {"type": "withdraw_refund", "withdrawal_id": wid,
                         "reason": "duplicate_pending",
                         "created_at": now()})
                    await db.withdrawals.delete_one(
                        {"_id": w["_id"], "status": "creating"})
        elif _aware(w.get("created_at")) and _aware(
                w["created_at"]) < now() - timedelta(minutes=2):
            await db.withdrawals.delete_one(
                {"_id": w["_id"], "status": "creating"})
            await db.ledger.delete_one(
                {"dedupe_key": _sys_key(f"withdraw_hold:{wid}"),
                 "applied": False})
    # سحب مرفوض/محذوف انقطع بعد الحسم وقبل الرد: الجواهر ترجع
    # مرة واحدة بقيد فريد، مهما اتكررت المصالحة
    async for w in db.withdrawals.find(
            {"status": {"$in": ["rejected", "deleted_refunded"]}}).sort(
            "decided_at", -1).limit(500):
        wid = str(w["_id"])
        await _credit_once(
            f"withdraw_refund:{wid}", w["username"],
            int(w.get("amount_gems") or 0),
            {"type": "withdraw_refund", "withdrawal_id": wid,
             "created_at": now()})
        if w.get("status") == "deleted_refunded":
            await db.withdrawals.delete_one(
                {"_id": w["_id"], "status": "deleted_refunded"})
    async for d in db.donations.find(
            {"status": {"$in": ["completed", "refunded", "cancelled"]},
             "kind": "person"}).limit(500):
        ledger = await _find_ledger_dedupe(
            f"donation_terminal:{d['_id']}")
        if not ledger:
            await _apply_donation_terminal(d)
    async for d in db.donations.find(
            {"kind": "person", "status": "pending"}).limit(500):
        await _refresh_donation_progress(d)
    async for t in db.encouragements.find(
            {"status": {"$in": ["completed", "refunded", "cancelled"]}}
            ).limit(500):
        ledger = await _find_ledger_dedupe(
            f"encouragement_terminal:{t['_id']}")
        if not ledger:
            await _apply_encouragement_terminal(t)
    async for claim in db.daily_task_claims.find({}).sort(
            "created_at", -1).limit(10000):
        legacy = ([f"daily_task:{claim['username']}:"
                   f"{_base_period_key(claim['period_key'])}:"
                   f"{claim['task_id']}"]
                  if "@" in str(claim["period_key"]) else [])
        await _credit_once(
            f"daily_task:{claim['username']}:{claim['period_key']}:"
            f"{claim['task_id']}", claim["username"],
            int(claim.get("reward_gems") or 0),
            {"type": "daily_task_reward", "task_id": claim["task_id"],
             "period_key": claim["period_key"], "created_at": now()},
            legacy_keys=legacy)
    async for claim in db.memorization_task_claims.find({}).sort(
            "created_at", -1).limit(10000):
        await _credit_once(
            f"memorization_task:{claim['username']}:"
            f"{claim['period_key']}:{claim['task_id']}",
            claim["username"], int(claim.get("reward_gems") or 0),
            {"type": "memorization_task_reward",
             "task_id": claim["task_id"],
             "period_key": claim["period_key"], "created_at": now()})
    async for dist in db.gem_distributions.find(
            {"status": {"$in": ["executing", "executed"]}}).limit(50):
        await _apply_distribution(dist)
    # عدّادات سقف خاملة أعيد حسابها من الفعلي لو انقطاع سيّبها
    # مختلفة، وعلامات رصيد باقية بعد انقطاع تتنضف
    try:
        async for counter in db.cap_counters.find(
                {"updated_at": {"$lt": now() - timedelta(minutes=10)}}
                ).limit(500):
            cid = str(counter["_id"])
            actual = None
            if cid.startswith("follows:"):
                actual = await db.follows.count_documents(
                    {"follower": cid[len("follows:"):]})
            elif cid.startswith("support:"):
                parts = cid.split(":", 4)
                if len(parts) == 5:
                    actual = await db.leaderboard_supports.count_documents(
                        {"board": parts[1], "period": parts[2],
                         "period_key": parts[3], "supporter": parts[4]})
            if actual is not None and actual != int(
                    counter.get("count") or 0):
                await db.cap_counters.update_one(
                    {"_id": counter["_id"],
                     "updated_at": counter.get("updated_at")},
                    {"$set": {"count": actual, "updated_at": now()}})
    except Exception as e:
        print(f"cap counter reconcile failed: {type(e).__name__}",
              flush=True)
    try:
        async for u in db.users.find(
                {"balance_applied_ids.0": {"$exists": True}},
                {"balance_applied_ids": 1}).limit(100):
            for marker in list(u.get("balance_applied_ids") or [])[:50]:
                try:
                    led = await db.ledger.find_one(
                        {"_id": ObjectId(marker)}, {"applied": 1})
                except Exception:
                    led = None
                if not led or led.get("applied") is True:
                    await db.users.update_one(
                        {"_id": u["_id"]},
                        {"$pull": {"balance_applied_ids": marker}})
    except Exception as e:
        print(f"balance marker cleanup failed: {type(e).__name__}",
              flush=True)


async def _periodic_73_once():
    settings = await get_settings()
    moment = now()
    # أول تفعيل لنظام المكافآت: فترة خلصت قبل النشر ما تتصرفش
    # فجأة ولا تتجمد فاضية؛ الصرف يبدأ من أول فترة تخلص بعد التفعيل.
    _act = await db.settings.find_one({"_id": "rewards_activation_1_0_73"})
    if not _act:
        await db.settings.update_one(
            {"_id": "rewards_activation_1_0_73"},
            {"$setOnInsert": {"activated_at": moment}}, upsert=True)
        _act = {"activated_at": moment}
    activated_at = _aware(_act.get("activated_at")) or moment
    # لقطات الفترة الحالية تتثبت بدري، والفترة اللي فاتت تتقفل
    # وتتصرف مرة واحدة لكل ترتيب وفترة
    for board in ("reading", "memorization"):
        for period in ("daily", "weekly", "monthly"):
            start, end, _, _ = _period_bounds(period, settings)
            await _ensure_snapshot(board, period, start, end, settings)
            prev_start, prev_end, _, _ = _period_bounds(
                period, settings, at=start - timedelta(seconds=1))
            if prev_end > activated_at and prev_end <= moment:
                await _close_period(board, period, prev_start, prev_end,
                                    settings)
    async for d in db.donations.find(
            {"kind": "person", "status": "pending",
             "expires_at": {"$lte": moment}}).limit(500):
        await _donation_terminal(d["_id"], "refunded", "expired")
    async for t in db.encouragements.find(
            {"status": "pending", "expires_at": {"$lte": moment}}).limit(500):
        await _encouragement_terminal(t["_id"], "refunded", "expired")
    idle = int(settings.get("follow_session_idle_minutes", 10) or 10)
    async for session in db.follow_sessions.find(
            {"$or": [{"notified": False,
                      "last_progress_at": {"$lte": moment - timedelta(
                          minutes=idle)}},
                     {"notified": "sending",
                      "sending_at": {"$lte": moment - timedelta(
                          minutes=2)}}]}).limit(500):
        await _close_follow_session(session, settings)
    # قص رسائل قديمة: خاصة 24 ساعة ومجدولة ساعة من إنشائها
    async for b in db.broadcasts.find(
            {"$or": [{"kind": "private_message"},
                     {"kind": {"$in": ["scheduled", "reminder", "task"]}}]}
            ).limit(1000):
        created = _aware(b.get("created_at")) or moment
        cap = created + (timedelta(hours=24)
                         if b.get("kind") == "private_message"
                         else timedelta(hours=1))
        expires = _aware(b.get("expires_at"))
        if expires is None or expires > cap:
            await db.broadcasts.update_one(
                {"_id": b["_id"]}, {"$set": {"expires_at": cap}})
    await _reconcile_73()


async def _periodic_73_loop():
    while True:
        try:
            if db is not None:
                await _periodic_73_once()
        except Exception as e:
            print(f"periodic 1.0.73 failed: {type(e).__name__}: {e}",
                  flush=True)
        await asyncio.sleep(60)



# ---------------- بنر Monetag الثابت في التطبيق ----------------
# منطقة In-Page Push (Banner): حط زون Monetag بتاعك مكان YOUR_MONETAG_BANNER_ZONE.
# كود JS الحرفي من Monetag يتحط هنا بس عند وصوله؛ لا اختراع أكواد.
MONETAG_BANNER_SCRIPT = "<script>(function(s){s.dataset.zone='YOUR_MONETAG_BANNER_ZONE',s.src='https://your-monetag-banner.example.com/tag.min.js'})([document.documentElement, document.body].filter(Boolean).pop().appendChild(document.createElement('script')))</script>"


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


MONETAG_VIDEO_SCRIPT = "<script>(function(s){s.dataset.zone='YOUR_MONETAG_VIDEO_ZONE',s.src='https://your-monetag-video.example.com/vignette.min.js'})([document.documentElement, document.body].filter(Boolean).pop().appendChild(document.createElement('script')))</script>"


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
        f"https://your-server.example.com/download/iqra-v{VERSION}.apk",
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
    if isinstance(detail, dict):
        body = dict(detail)
        try:
            if isinstance(body.get("detail"), str):
                body["detail"] = transform_text(body["detail"],
                                                await get_settings())
        except Exception:
            pass
        return JSONResponse(body, status_code=exc.status_code)
    try:
        detail = transform_text(detail, await get_settings())
    except Exception:
        pass
    return JSONResponse({"detail": detail}, status_code=exc.status_code)
