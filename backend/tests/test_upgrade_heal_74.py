"""اختبارات إصلاح تحديث 1.0.72 ومصالحة الرصيد 1.0.74.

تشغيل: ~/workspace/tools/venv/bin/python tests/test_upgrade_heal_74.py
قاعدة وهمية بس، لا خادم حي ولا Mongo حقيقي.
الحالة الأصلية: رصيد 84 ألف ظهر 71 ألف في الأدمن بعد حذف
وإعادة تثبيت، وقراءة 280 ما زادتش في الترتيب، واللي حدّث
من غير حذف ما بيتحسبلوش حاجة."""
import asyncio, base64, os, sys, time
os.environ.setdefault("JWT_SECRET", "test-secret-only")
os.environ.pop("MONGODB_URI", None)
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

import app as A
from mongomock_motor import AsyncMongoMockClient
from datetime import timedelta

PASS = 0
def ok(cond, label):
    global PASS
    assert cond, f"FAIL: {label}"
    PASS += 1
    print(f"  ok {PASS}: {label}")

async def seed(db, email, gems=0, total=0, admin=False, user_id=1,
               position=None, pub=None, epoch="epoch1", **kw):
    device = f"dev-{email}"
    doc = {"_id": email, "username": email, "email": email,
           "user_id": user_id, "display_name": email.split("@")[0],
           "name": email.split("@")[0], "gems": gems,
           "total_gems": total, "reading_xp_gems": total,
           "level_bonus": 0,
           "position": position or {"surah": 1, "ayah": 1, "khatma": 1},
           "settings": {"theme": "dark", "shape": "emerald",
                        "reciter": "alafasy"},
           "banned": False, "ban_reason": "", "is_admin": admin,
           "is_moderator": False, "permissions": [],
           "account_epoch": epoch, "bound_device": device,
           "device_ids": [device], "device_public_key": pub,
           "created_at": A.now() - timedelta(days=30),
           "last_seen": A.now(), "last_open_at": A.now(),
           "nonce": {"value": "server-nonce", "surah": 1, "ayah": 1,
                     "khatma": 1,
                     "issued_at": A.now() - timedelta(minutes=5)}}
    doc.update(kw)
    await db.users.insert_one(doc)
    return doc

def tok(email, epoch="epoch1"):
    return A.make_token(email, f"dev-{email}", epoch)

async def main():
    from httpx import AsyncClient, ASGITransport
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives import serialization
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    A.ADMIN_EMAIL = "admin@x.com"
    await db.settings.insert_one({"_id": "app"})
    await seed(db, "admin@x.com", admin=True, user_id=1)
    # أخت أحمد: كان عندها 84 ألف، بعد مسح وإعادة تثبيت الأدمن
    # شاف 71 ألف. الدفتر: قراءة حقيقية 71 ألف بلا تكرار +
    # 13 ألف مهام = رصيد دفتر 84 ألف، والمخزن ناقص 71 ألف،
    # وفيه قيد قراءة مكرر وقيد لسه ما اتطبقش وترقيع صفر.
    sister = await seed(
        db, "sister@x.com", gems=71000, total=84000, user_id=2,
        position={"surah": 2, "ayah": 282, "khatma": 1})
    now = A.now()
    await db.ledger.insert_many([
        {"username": "sister@x.com", "delta": 40000, "type": "reading",
         "surah": 2, "ayah": 1, "khatma": 1, "applied": True,
         "idempotency_key": "old-1", "created_at": now - timedelta(days=2)},
        {"username": "sister@x.com", "delta": 40000, "type": "reading",
         "surah": 2, "ayah": 1, "khatma": 1, "applied": True,
         "idempotency_key": "old-1-dup", "created_at": now - timedelta(days=1)},
        {"username": "sister@x.com", "delta": 31000, "type": "reading",
         "surah": 2, "ayah": 2, "khatma": 1,
         "idempotency_key": "old-2", "created_at": now - timedelta(days=2)},
        {"username": "sister@x.com", "delta": 5000, "type": "reading",
         "surah": 2, "ayah": 3, "khatma": 1, "applied": False,
         "dedupe_key": "sys:reading:sister@x.com:1:2:3",
         "idempotency_key": "old-3", "created_at": now},
        {"username": "sister@x.com", "delta": 0, "type": "reading",
         "surah": 2, "ayah": 4, "khatma": 1, "backfilled": True,
         "applied": True, "idempotency_key": "old-4",
         "created_at": now},
        {"username": "sister@x.com", "delta": 13000,
         "type": "daily_task_reward", "applied": True,
         "idempotency_key": "sys:daily_task:sister",
         "created_at": now - timedelta(days=2)},
    ])
    # مخزن أكبر من الدفتر عشان قيد قديم ناقص: ما ينزلش أبدًا
    await seed(db, "rich@x.com", gems=90000, total=90000, user_id=3)
    await db.ledger.insert_one({
        "username": "rich@x.com", "delta": 10000, "type": "reading",
        "surah": 1, "ayah": 1, "khatma": 1, "applied": True,
        "idempotency_key": "rich-1", "created_at": now})

    print("== جلسة قديمة: مفتاح قابل للإصلاح 409 بلا خروج، وحقبة قديمة 401 ==")
    key = ec.generate_private_key(ec.SECP256R1())
    pub = base64.b64encode(key.public_key().public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo)).decode()
    await seed(db, "broken@x.com", user_id=4, pub=None)
    await seed(db, "epoch@x.com", user_id=5, pub=pub, epoch="new-epoch")
    await seed(db, "badsig@x.com", user_id=6, pub=pub)
    cert = {"x-app-version": "1.0.74",
            "x-app-cert-sha256":
                "0000000000000000000000000000000000000000000000000000000000000000"}
    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        for email, epoch, extra, label in (
                ("broken@x.com", "epoch1", {},
                 "مفتاح جهاز ناقص يرجع 409 قابل للإصلاح بلا خروج"),
                ("epoch@x.com", "old-epoch", {},
                 "توكن جلسة قديمة يرجع 401 قبل فحص التوقيع"),
                ("badsig@x.com", "epoch1",
                 {"x-device-timestamp": str(int(time.time())),
                  "x-device-nonce": "n-1",
                  "x-device-signature": base64.b64encode(b"bad").decode()},
                 "توقيع مفتاح قديم يرجع 409 قابل للإصلاح بلا خروج"),
                ("badsig@x.com", "epoch1", {},
                 "طلب بلا توقيع يرجع 409 قابل للإصلاح بلا خروج")):
            r = await c.get("/api/poll", headers={
                **cert, **extra,
                "Authorization": f"Bearer {tok(email, epoch)}"})
            expected = 401 if "حقبة" in label or "جلسة قديمة" in label else 409
            ok(r.status_code == expected
               and r.json().get("session_reset_required") is True, label)
        r = await c.get("/api/poll", headers={
            **cert, "Authorization": f"Bearer {tok('badsig@x.com')}",
            "x-device-timestamp": str(int(time.time()) - 3600),
            "x-device-nonce": "n-2",
            "x-device-signature": base64.b64encode(b"bad").decode()})
        ok(r.status_code == 403 and r.json().get("error_code") == "clock",
           "ساعة جهاز بره النافذة تفضل 403 وما تطردش المستخدم")
    # بعد دخول جوجل التطبيق بيسجل مفتاح جهازه الحالي من غير
    # حذف ولا إعادة تثبيت، والرصيد والموضع ما يتلمسوش
    broken = await db.users.find_one({"_id": "broken@x.com"})
    res = await A.register_device_key(
        A.DeviceKeyIn(public_key=pub, device_id="dev-broken@x.com"),
        dict(broken))
    fresh = await db.users.find_one({"_id": "broken@x.com"})
    ok(res["ok"] and fresh["device_public_key"] == pub,
       "تسجيل مفتاح الجهاز الحالي بعد إعادة الدخول")

    # شيل طبقات الحماية الشبكية لاختبار HTTP الوظيفي
    A.app.user_middleware = []
    A.app.middleware_stack = A.app.build_middleware_stack()

    def H(email):
        return {"Authorization": f"Bearer {tok(email)}"}

    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        print("== مصالحة رصيد 71 ألف ترجع 84 ألف في الأدمن وحسابي ==")
        r = await c.get("/api/admin/users/sister%40x.com",
                        headers=H("admin@x.com"))
        d = r.json()
        ok(d["gems"] == 84000 and d["balance_gems"] == 84000
           and d["stored_gems"] == 71000
           and d["ledger_balance_gems"] == 84000,
           "الأدمن يشوف رصيد الدفتر 84 ألف فورًا مش المخزن 71 ألف")
        ok(d["total_gems"] == 84000
           and d["collected_reading_gems"] == 84000
           and d["reading_total_gems"] == 71000
           and d["non_reading_net_gems"] == 13000,
           "كل اللي جمعه ما ينزلش، وتفصيل قراءة71+مهام13 باين")
        r = await c.get("/api/me", headers=H("sister@x.com"))
        ok(r.json()["gems"] == 84000
           and r.json()["balance_gems"] == 84000,
           "حسابي بعد إعادة التثبيت يشوف 84 ألف فورًا")
        r = await c.get("/api/leaderboard?period=monthly",
                        headers=H("sister@x.com"))
        ok(r.json()["me"]["gems"] == 71000,
           "ترتيب الشهر قراءة حقيقية بلا مكرر ولا غير مطبق")

        print("== مصالحة Mongo للقدامى لفوق بس ==")
        res = await A._reconcile_balances_from_ledger()
        sister_doc = await db.users.find_one({"_id": "sister@x.com"})
        rich_doc = await db.users.find_one({"_id": "rich@x.com"})
        ok(sister_doc["gems"] == 84000
           and sister_doc["total_gems"] == 84000
           and sister_doc["balance_reconciled_1_0_74"] is True,
           "Mongo يثبّت رصيدها 84 ألف")
        ok(rich_doc["gems"] == 90000 and rich_doc["total_gems"] == 90000,
           "مخزن أكبر من دفتر ناقص ما ينزلش، كل واحد ياخد حقه")
        res2 = await A._reconcile_balances_from_ledger()
        ok(res2["users"] == 0, "المصالحة مرة واحدة لكل مستخدم قديم")

        print("== قراءة 280 تظهر في الترتيب فورًا ==")
        r = await c.post("/api/reading/complete",
                         headers=H("sister@x.com"),
                         json={"surah": 2, "ayah": 282, "khatma": 1,
                               "nonce": "stale-nonce-from-1.0.72",
                               "accuracy": 100, "duration_ms": 200000,
                               "correct_letters": 280,
                               "idempotency_key": "sister-280"})
        ok(r.status_code == 200 and r.json()["awarded"] == 280
           and r.json()["leaderboard_gems"] == 280
           and r.json()["gems"] == 84280,
           "نونس قديم ما يمنعش قراءة 280 ورصيدها يزيد")
        for period in ("daily", "weekly", "monthly"):
            r = await c.get(f"/api/leaderboard?period={period}",
                            headers=H("sister@x.com"))
            body = r.json()
            expected = 280 if period == "daily" else 71280
            ok(body["me"]["gems"] == expected
               and any(i["username"] == "sister@x.com"
                       and i["gems"] == expected for i in body["items"]),
               f"280 ظهرت فورًا في ترتيب {period}")
        r = await c.post("/api/reading/complete",
                         headers=H("sister@x.com"),
                         json={"surah": 2, "ayah": 282, "khatma": 1,
                               "accuracy": 100, "duration_ms": 200000,
                               "correct_letters": 280,
                               "idempotency_key": "sister-280-again"})
        ok(r.json()["awarded"] == 0 and r.json()["duplicate"] is True
           and r.json()["gems"] == 84280,
           "نفس الآية تاني بلا جواهر ولا ترتيب مكرر")

        print("== طابور معلقات اللي حدّث من غير حذف ==")
        await seed(db, "updater@x.com", user_id=7)
        r1 = await c.post("/api/reading/complete",
                          headers=H("updater@x.com"),
                          json={"surah": 1, "ayah": 1, "khatma": 1,
                                "nonce": "old-nonce",
                                "accuracy": 100, "duration_ms": 10000,
                                "idempotency_key": "pending-key"})
        r2 = await c.post("/api/reading/complete",
                          headers=H("updater@x.com"),
                          json={"surah": 1, "ayah": 2, "khatma": 1,
                                "accuracy": 100, "duration_ms": 10000,
                                "idempotency_key": "pending-key"})
        ok(r1.json()["awarded"] > 0 and r2.json()["awarded"] > 0,
           "مفتاح معلق اتعاد لآية تانية ما يضيّعش جائزتها")
        r = await c.get("/api/leaderboard?period=daily",
                        headers=H("updater@x.com"))
        ok(r.json()["me"]["gems"]
           == r1.json()["awarded"] + r2.json()["awarded"],
           "إتمامات المعلقات ظهرت في الترتيب")
        await seed(db, "gap@x.com", user_id=8)
        r = await c.post("/api/reading/complete", headers=H("gap@x.com"),
                         json={"surah": 2, "ayah": 24, "khatma": 1,
                               "accuracy": 100, "duration_ms": 60000,
                               "idempotency_key": "gap-30-pending"})
        backfilled = await db.ledger.count_documents(
            {"username": "gap@x.com", "backfilled": True, "delta": 0})
        ok(r.status_code == 200 and r.json()["awarded"] > 0
           and backfilled == 30,
           "فجوة 30 آية بعد تحديث إجباري تتحسب وترقيعها صفر")
        r = await c.get("/api/admin/stats", headers=H("admin@x.com"))
        deduped_total = sum(
            x["delta"] for x in await A._deduped_reading_rows())
        ok(r.json()["gems_issued_total"] == deduped_total,
           "إجمالي قراءة الأدمن = دفتر بلا تكرار بالضبط")

    print(f"\nALL PASS: {PASS} checks")

if __name__ == "__main__":
    asyncio.run(main())
