"""اختبارات تلخيص دفتر القيود الشهري 1.0.74.

تشغيل: ~/workspace/tools/venv/bin/python tests/test_ledger_compaction_74.py
قاعدة وهمية بس، لا خادم حي ولا Mongo حقيقي.
"""
import asyncio, os, sys
os.environ.setdefault("JWT_SECRET", "test-secret-only")
os.environ.pop("MONGODB_URI", None)
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

import app as A
from mongomock_motor import AsyncMongoMockClient
from datetime import datetime, timedelta, timezone

PASS = 0
def ok(cond, label):
    global PASS
    assert cond, f"FAIL: {label}"
    PASS += 1
    print(f"  ok {PASS}: {label}")

async def main():
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    await db.settings.insert_one({"_id": "app",
                                  "ledger_compaction_enabled": True,
                                  "ledger_detail_months": 3})
    A.invalidate_settings_cache()
    # لحظة ثابتة: 28 ديسمبر 2026، التفصيل 3 شهور = من أول أكتوبر
    moment = datetime(2026, 12, 28, 12, tzinfo=timezone.utc)
    old = datetime(2026, 8, 15, 12, tzinfo=timezone.utc)
    older = datetime(2026, 7, 15, 12, tzinfo=timezone.utc)
    recent = datetime(2026, 12, 20, 12, tzinfo=timezone.utc)
    await db.users.insert_one({"_id": "a@x.com", "email": "a@x.com",
                               "gems": 1000, "total_gems": 600})
    await db.ledger.insert_many([
        # قراءة قديمة + مكررة لنفس الآية في شهر أحدث قديم
        {"username": "a@x.com", "delta": 100, "type": "reading",
         "surah": 1, "ayah": 1, "khatma": 1, "applied": True,
         "dedupe_key": "sys:reading:a@x.com:1:1:1",
         "created_at": older},
        {"username": "a@x.com", "delta": 100, "type": "reading",
         "surah": 1, "ayah": 1, "khatma": 1, "applied": True,
         "dedupe_key": "sys:reading:a@x.com:1:1:1:dup",
         "created_at": old},
        {"username": "a@x.com", "delta": 200, "type": "reading",
         "surah": 1, "ayah": 2, "khatma": 1, "applied": True,
         "dedupe_key": "sys:reading:a@x.com:1:1:2",
         "created_at": old},
        # مهام وسحب وتبرع برنامج قديمة
        {"username": "a@x.com", "delta": 1000, "type": "daily_task_reward",
         "applied": True, "dedupe_key": "sys:daily_task:a@x.com:d1:t1",
         "idempotency_key": "sys:daily_task:a@x.com:d1:t1",
         "created_at": old},
        {"username": "a@x.com", "delta": -300, "type": "withdraw_hold",
         "applied": True, "dedupe_key": "sys:withdraw_hold:w1",
         "created_at": old},
        {"username": "a@x.com", "delta": -100, "type": "donation_program",
         "applied": True, "dedupe_key": "sys:donation_debit:d1",
         "amount_piasters_at_donation": 2, "created_at": old},
        # قيد غير مطبق قديم: ما يتلخصش أبدًا
        {"username": "a@x.com", "delta": 500, "type": "admin",
         "applied": False, "dedupe_key": "sys:admin:pending1",
         "created_at": old},
        # قراءة حديثة بالتفصيل
        {"username": "a@x.com", "delta": 300, "type": "reading",
         "surah": 1, "ayah": 3, "khatma": 1, "applied": True,
         "dedupe_key": "sys:reading:a@x.com:1:1:3",
         "created_at": recent},
    ])
    before = (await A._ledger_reading_totals(["a@x.com"]))["a@x.com"]
    ok(before["reading_total_gems"] == 600, "قبل: قراءة 600 بلا تكرار")
    ok(before["ledger_balance_gems"] == 1200, "قبل: رصيد دفتر 1200")
    total_before = await A._reading_total_between(None, None)
    ok(total_before == 600, "قبل: إجمالي قراءة 600")

    result = await A._compact_ledger_once(moment)
    ok(result["compacted"] == 6, f"اتلخص 6 قيود قديمة ({result})")
    remaining = await db.ledger.find({}).to_list(100)
    ok(len(remaining) == 2, "فضل غير المطبق والحديث بس بالتفصيل")
    ok(any(r.get("applied") is False for r in remaining),
       "القيد غير المطبق ما اتمسش")
    summaries = await db.ledger_monthly_summaries.find(
        {"status": "active"}).to_list(100)
    ok(len(summaries) >= 4, "ملخصات شهرية نشطة اتعملت")

    after = (await A._ledger_reading_totals(["a@x.com"]))["a@x.com"]
    ok(after["reading_total_gems"] == before["reading_total_gems"],
       "بعد: قراءة زي قبل بالضبط")
    ok(after["reading_ayahs"] == before["reading_ayahs"],
       "بعد: عدد آيات زي قبل")
    ok(after["ledger_balance_gems"] == before["ledger_balance_gems"],
       "بعد: رصيد دفتر زي قبل، محدش خسر جوهرة")
    ok(await A._reading_total_between(None, None) == total_before,
       "بعد: إجمالي قراءة زي قبل")

    # صرف مزدوج بعد التلخيص ممنوع بمفتاح الملخص
    prev = await A._find_ledger_dedupe("daily_task:a@x.com:d1:t1")
    ok(prev and prev.get("compacted"), "مفتاح مهمة ملخصة معروف")
    credited = await A._credit_once(
        "daily_task:a@x.com:d1:t1", "a@x.com", 1000,
        {"type": "daily_task_reward", "created_at": A.now()})
    ok(credited is False, "مهمة ملخصة ما اتصرفتش تاني")
    # آية ملخصة معروفة كمكررة
    prev_ayah = await A._find_ledger_dedupe("reading:a@x.com:1:1:1")
    ok(prev_ayah and prev_ayah.get("compacted"), "آية ملخصة معروفة")
    # قيد تفصيلي مكرر لآية ملخصة ما يدخلش الترتيب/الإجمالي
    await db.ledger.insert_one(
        {"username": "a@x.com", "delta": 100, "type": "reading",
         "surah": 1, "ayah": 1, "khatma": 1, "applied": True,
         "created_at": recent})
    after_dup = (await A._ledger_reading_totals(["a@x.com"]))["a@x.com"]
    ok(after_dup["reading_total_gems"] == 600,
       "مكرر بعد التلخيص ما ضاعفش الإجمالي")
    rows = await A._deduped_reading_rows(
        usernames=["a@x.com"], start=recent - timedelta(days=1))
    ok(sum(r["delta"] for r in rows) == 300,
       "ترتيب الفترة الحديثة 300 بس بلا مكرر ملخص")

    # تشغيل تاني ما يعملش حاجة ولا يضاعف
    again = await A._compact_ledger_once(moment)
    ok(again["compacted"] == 0, "تشغيل تاني صفر تلخيص")
    ok((await A._ledger_reading_totals(["a@x.com"]))["a@x.com"]
       ["ledger_balance_gems"] == 1200, "رصيد ثابت بعد تشغيل تاني")

    # انقطاع في النص: ملخص pending بتفاصيل باقية يكمل بأمان
    await db.ledger.insert_one(
        {"username": "b@x.com", "delta": 50, "type": "admin",
         "applied": True, "dedupe_key": "sys:admin:b1",
         "created_at": old})
    doc = await db.ledger.find_one({"username": "b@x.com"})
    await db.ledger_monthly_summaries.insert_one(
        {"_id": "pending-test", "username": "b@x.com", "month": "2026-08",
         "type": "admin", "status": "pending",
         "source_ids": [doc["_id"]], "net_delta": 50,
         "dedupe_keys": ["sys:admin:b1"], "idempotency_keys": [],
         "month_start": old, "month_end": old + timedelta(days=31)})
    await A._finish_pending_ledger_summaries()
    ok(await db.ledger.count_documents({"username": "b@x.com"}) == 0,
       "pending كمل ومسح تفاصيله")
    ok((await A._ledger_reading_totals(["b@x.com"]))["b@x.com"]
       ["ledger_balance_gems"] == 50, "pending بعد تفعيله الرصيد 50")

    # تعطيل من الأدمن يوقف التلخيص
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"ledger_compaction_enabled": False}})
    A.invalidate_settings_cache()
    off = await A._compact_ledger_once(moment)
    ok(off["enabled"] is False and off["compacted"] == 0,
       "تعطيل الأدمن يوقف التلخيص")
    print(f"ALL PASS ({PASS})")

asyncio.run(main())
