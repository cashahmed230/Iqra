"""اختبارات قبول وسباق خادم نشر 1.0.73 على قاعدة وهمية.
تشغيل: ~/workspace/tools/venv/bin/python tests/test_server_73.py
لا يلمس أي خادم حي ولا قاعدة حقيقية."""
import asyncio, os, sys, uuid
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

async def seed(db, email, gems=0, admin=False, perms=None, mod=False,
               device=None, user_id=None, **kw):
    device = device or f"dev-{email}"
    doc = {"_id": email, "username": email, "email": email,
           "user_id": user_id or abs(hash(email)) % 900000 + 1000,
           "display_name": kw.pop("display_name", email.split("@")[0]),
           "name": email.split("@")[0], "gems": gems, "total_gems": kw.pop("total_gems", 0),
           "reading_xp_gems": kw.pop("reading_xp_gems", kw.get("total_gems", 0)),
           "level_bonus": 0, "position": {"surah": 1, "ayah": 1, "khatma": 1},
           "settings": {"theme": "dark", "shape": "emerald", "reciter": "alafasy"},
           "banned": False, "ban_reason": "", "is_admin": admin,
           "is_moderator": mod, "permissions": perms or [],
           "account_epoch": "epoch1", "bound_device": device,
           "device_ids": [device], "created_at": A.now() - timedelta(days=30),
           "last_seen": A.now(), "last_open_at": A.now(), "nonce": None}
    doc.update(kw)
    await db.users.insert_one(doc)
    return doc

def tok(email, device=None):
    return A.make_token(email, device or f"dev-{email}", "epoch1")

async def main():
    from httpx import AsyncClient, ASGITransport
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    await db.settings.insert_one({"_id": "app"})
    await db.settings.insert_one({"_id": "google_reset_1_0_36", "done_at": A.now()})
    admin = await seed(db, "admin@x.com", gems=0, admin=True, user_id=1)
    A.ADMIN_EMAIL = "admin@x.com"
    u1 = await seed(db, "u1@x.com", gems=100000, user_id=2)
    u2 = await seed(db, "u2@x.com", gems=100000, user_id=3)
    u3 = await seed(db, "u3@x.com", gems=50000, user_id=4)

    print("== إصدار وقبول مزدوج ==")
    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        r = await c.get("/api/config")
        ok(r.status_code == 200 and r.json()["version"] == "1.0.74"
           and r.json()["min_version"] == "1.0.74"
           and r.json()["supported_versions"] == ["1.0.74"],
           "config تحديث إجباري 1.0.74 بس بعد فترة القبول المزدوج")
        cert = {"x-app-cert-sha256":
                "0000000000000000000000000000000000000000000000000000000000000000"}
        for v, expect in (("1.0.71", 426), ("1.0.72", 426), ("1.0.73", 426), ("1.0.74", 401),
                          ("9.9.9", 426)):
            r = await c.get("/api/me", headers={**cert, "x-app-version": v})
            ok(r.status_code == expect, f"إصدار {v} -> {expect}")
        cfg = (await c.get("/api/config")).json()["settings"]
        for k in ("daily_tasks_definitions", "donation_min_gems",
                  "memorization_enabled",
                  "boot_phrase_notifications_enabled", "wirdi_items",
                  "follows_enabled"):
            ok(k in cfg, f"إعداد {k} في config")
        for k in ("leaderboard_reward_shares",
                  "leaderboard_reward_total_percent",
                  "memorization_leaderboard_shares",
                  "gem_distribution_enabled"):
            ok(k not in cfg, f"سر {k} مخفي من config العام")

    # شيل طبقات الحماية الشبكية لاختبار HTTP الوظيفي (اتختبرت فوق)
    A.app.user_middleware = []
    A.app.middleware_stack = A.app.build_middleware_stack()
    await A.startup()  # فهارس وTTL على الوهمية

    def H(email, device=None):
        return {"Authorization": f"Bearer {tok(email, device)}"}

    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        print("== إعدادات الأدمن والتحقق الذري ==")
        r = await c.put("/api/admin/settings", headers=H("admin@x.com"),
                        json={"settings": {"leaderboard_reward_shares": [60, 30]}})
        ok(r.status_code == 422, "نسب مجموعها مش 100 تترفض")
        s = await A.get_settings()
        ok(s["leaderboard_reward_shares"] == [50, 30, 20],
           "رفض النسب بلا حفظ جزئي")
        r = await c.put("/api/admin/settings", headers=H("admin@x.com"),
                        json={"settings": {"boot_phrase_notification_interval_hours": 0.5}})
        ok(r.status_code == 422, "مدة عبارات أقل من ساعة تترفض")
        r = await c.put("/api/admin/settings", headers=H("admin@x.com"),
                        json={"settings": {"donation_max_duration_days": 10}})
        s = r.json()["settings"]
        ok(all(s[k] == 10 for k in ("donation_max_duration_days",
               "person_donation_max_duration_days",
               "memorization_encourage_max_days", "encourage_child_max_days")),
           "حد الأيام المشترك يتزامن في الأربع مفاتيح")
        r = await c.put("/api/admin/settings", headers=H("admin@x.com"),
                        json={"settings": {"donation_max_duration_days": 30,
                                           "memorization_enabled": False}})
        s = r.json()["settings"]
        ok(s["memorization_enabled"] is False
           and s["memorization_review_enabled"] is False,
           "مفتاحا الحفظ والمراجعة يتحدثا معًا")
        await c.put("/api/admin/settings", headers=H("admin@x.com"),
                    json={"settings": {"memorization_enabled": True}})
        mod = await seed(db, "mod@x.com", mod=True, perms=["memorization"],
                         user_id=50)
        r = await c.put("/api/admin/settings", headers=H("mod@x.com"),
                        json={"settings": {"memorization_encourage_min_gems": 7000}})
        ok(r.status_code == 200, "مشرف حفظ يعدل مفاتيح قسمه")
        r = await c.put("/api/admin/settings", headers=H("mod@x.com"),
                        json={"settings": {"gems_per_egp": 1}})
        ok(r.status_code == 403, "مشرف حفظ ما يعدلش سعر الجوهرة")
        await c.put("/api/admin/settings", headers=H("admin@x.com"),
                    json={"settings": {"memorization_encourage_min_gems": 5000}})

        print("== حظر بالسبب وجلسة محدودة ==")
        r = await c.post("/api/admin/users/u3%40x.com/ban",
                         headers=H("admin@x.com"),
                         json={"banned": True, "ban_reason": "غش متكرر"})
        ok(r.status_code == 200 and r.json()["user"]["ban_reason"] == "غش متكرر",
           "حظر بسبب يرجع في user")
        r = await c.get("/api/me", headers=H("u3@x.com"))
        ok(r.json()["banned"] is True and r.json()["ban_reason"] == "غش متكرر",
           "المحظور يشوف حالته وسببه في me")
        r = await c.get("/api/poll", headers=H("u3@x.com"))
        ok(r.status_code == 200 and r.json()["me"]["banned"] is True,
           "استطلاع المحظور شغال لفك الشاشة تلقائيًا")
        r = await c.post("/api/reading/complete", headers=H("u3@x.com"),
                         json={"surah": 1, "ayah": 1, "accuracy": 100,
                               "duration_ms": 5000,
                               "idempotency_key": "ban-test-1"})
        ok(r.status_code == 403 and r.json().get("banned") is True
           and r.json().get("error_code") == "banned",
           "المحظور ما يكسبش جواهر ورد منظم")
        r = await c.get("/api/admin/users?q=غش&banned=true",
                        headers=H("admin@x.com"))
        ok(any(i["username"] == "u3@x.com" for i in r.json()["items"]),
           "بحث المحظورين بسبب الحظر")
        r = await c.get("/api/admin/users?q=4&banned=true",
                        headers=H("admin@x.com"))
        ok(any(i["username"] == "u3@x.com" for i in r.json()["items"]),
           "بحث المحظورين بجزء من ID")
        r = await c.post("/api/admin/users/admin%40x.com/ban",
                         headers=H("admin@x.com"), json={"banned": True})
        ok(r.status_code == 422, "حظر الأدمن مرفوض")
        r = await c.post("/api/admin/users/u3%40x.com/ban",
                         headers=H("mod@x.com"), json={"banned": False})
        ok(r.status_code == 403, "مشرف بلا صلاحية حظر يترفض خادميًا")
        r = await c.post("/api/admin/users/u3%40x.com/ban",
                         headers=H("admin@x.com"), json={"banned": False})
        ok(r.json()["user"]["banned"] is False
           and r.json()["user"]["ban_reason"] == "", "فك الحظر يمسح السبب")

        print("== تعديل أدمن اسم/صورة ==")
        r = await c.put("/api/admin/users/u1%40x.com/name",
                        headers=H("mod@x.com"), json={"name": "اسم جديد"})
        ok(r.status_code == 403, "مشرف ما يغيرش اسم مستخدم")
        r = await c.put("/api/admin/users/u1%40x.com/name",
                        headers=H("admin@x.com"), json={"name": "بطل القراءة"})
        ok(r.status_code == 200
           and r.json()["user"]["display_name"] == "بطل القراءة",
           "الأدمن يغير اسم مستخدم")
        r = await c.post("/api/admin/users/u1%40x.com/avatar",
                         headers=H("admin@x.com"),
                         json={"image_base64": "aGVsbG8=" * 40})
        ok(r.status_code == 422, "صورة فاسدة تترفض")

        print("== قراءة وإتمام وخبرة ==")
        await db.users.update_one({"_id": "u1@x.com"}, {"$set": {
            "nonce": {"value": "nonce-1", "surah": 1, "ayah": 1,
                      "khatma": 1, "issued_at": A.now() - timedelta(minutes=5)}}})
        body = {"surah": 1, "ayah": 1, "khatma": 1, "nonce": "nonce-1",
                "accuracy": 100, "duration_ms": 10000,
                "idempotency_key": "read-u1-1"}
        r = await c.post("/api/reading/complete", headers=H("u1@x.com"),
                         json=body)
        ok(r.status_code == 200 and r.json()["awarded"] > 0
           and r.json()["reading_xp_gems"] == r.json()["awarded"],
           "إتمام آية يزود رصيد وخبرة قراءة")
        gems_after = r.json()["gems"]
        r2 = await c.post("/api/reading/complete", headers=H("u1@x.com"),
                          json=body)
        ok(r2.json().get("duplicate") is True
           and r2.json()["gems"] == gems_after,
           "إعادة إتمام بنفس المفتاح بلا جواهر تانية")
        led = await db.ledger.find_one(
            {"idempotency_key": "client:reading:read-u1-1"})
        ok(led.get("page_fraction", 0) > 0, "قيد القراءة فيه نسبة الصفحة")

        print("== مهام يومية وسباق استلام ==")
        user = await db.users.find_one({"_id": "u1@x.com"})
        results = await asyncio.gather(*[
            A.claim_daily_task("daily_login",
                               A.ClaimIn(period_key="", idempotency_key=f"k{i}"),
                               dict(user)) for i in range(50)])
        won = [x for x in results if not x["duplicate"]]
        fresh = await db.users.find_one({"_id": "u1@x.com"})
        ok(len(won) == 1 and fresh["gems"] == gems_after + 1000,
           "50 استلام متوازي يصرف مرة واحدة")
        ok(fresh["reading_xp_gems"] == led["delta"],
           "مكافأة المهمة رصيد بس بلا خبرة")
        try:
            await A.claim_daily_task(
                "read_100_pages",
                A.ClaimIn(period_key="2000-01-01@00", idempotency_key="x"),
                dict(fresh)); ok(False, "فترة قديمة")
        except Exception as e:
            ok(e.detail.get("error_code") == "not_ready",
               "فترة عميل قديمة لا تقفل، والجاهزية من فترة الخادم")
        try:
            await A.claim_daily_task(
                "read_100_pages", A.ClaimIn(idempotency_key="y"), dict(fresh))
            ok(False, "غير جاهز")
        except Exception as e:
            ok(e.detail.get("error_code") == "not_ready",
               "مهمة صفحات غير مكتملة ما تتصرفش")

        print("== ترتيب بلا تكرار ومكافآت ==")
        settings = await A.get_settings()
        start, end, key, _ = A._period_bounds("daily", settings)
        # تعادل: u2 وصل الأول ثم u1 بنفس المجموع
        await db.ledger.insert_many([
            {"username": "u2@x.com", "delta": 10000, "type": "reading",
             "idempotency_key": "seed-lb-1",
             "created_at": start + timedelta(minutes=1)},
            {"username": "u1@x.com", "delta": 10000 - led["delta"],
             "type": "reading", "idempotency_key": "seed-lb-2",
             "created_at": start + timedelta(minutes=2)},
            {"username": "u3@x.com", "delta": 5000, "type": "reading",
             "idempotency_key": "seed-lb-3",
             "created_at": start + timedelta(minutes=3)},
            {"username": "u3@x.com", "delta": 999999, "type": "admin",
             "idempotency_key": "seed-lb-4",
             "created_at": start + timedelta(minutes=4)},
        ])
        r = await c.get("/api/leaderboard?period=daily", headers=H("u1@x.com"))
        items = r.json()["items"]
        ok([i["rank"] for i in items] == [1, 2, 3]
           and items[0]["username"] == "u2@x.com",
           "تعادل بلا رقم مكرر والأقدم وصولًا الأول")
        ok("period_total_gems" not in r.json()
           and "total_percent" not in str(r.json()["reward_config"]),
           "نسبة وإجمالي الترتيب مخفيين عن المستخدم")
        ok(items[0]["expected_reward_gems"] == 13,
           "صندوق 0.10% من 25000=25 وتوزيع 50/30/20 مع باقي تقريب")
        r = await c.get("/api/leaderboard?period=daily",
                        headers=H("admin@x.com"))
        ok(r.json()["period_total_gems"] == 25000
           and r.json()["reward_pool_gems"] == 25,
           "الأدمن يشوف إجمالي الفترة والصندوق")
        pool, amounts = A._pool_and_amounts(1000000, {
            "enabled": True, "total_percent": 0.10, "winner_count": 3,
            "shares": [50, 30, 20]})
        ok((pool, amounts) == (1000, [500, 300, 200]), "مثال الصندوق المعتمد")
        pool, amounts = A._pool_and_amounts(999, {
            "enabled": True, "total_percent": 0.10, "winner_count": 3,
            "shares": [50, 30, 20]})
        ok(pool == 0 and amounts == [0, 0, 0], "999 جوهرة صندوقها صفر")
        # حدود أسبوع جمعة
        fri = A.datetime(2026, 12, 25, 12, tzinfo=A.CAIRO)  # جمعة
        ws, we, wk, _ = A._period_bounds("weekly", settings, at=fri)
        ok(ws.astimezone(A.CAIRO).weekday() == 4
           and (we - ws).days == 7, "الأسبوع يبدأ الجمعة بتوقيت مصر")

        print("== دعم ومتابعة وملف عام ==")
        r = await c.post("/api/leaderboard/support", headers=H("u1@x.com"),
                         json={"board": "reading", "period": "daily",
                               "recipient": "u2@x.com"})
        ok(r.status_code == 200 and r.json()["support_count"] == 1, "دعم أول 3")
        r = await c.post("/api/leaderboard/support", headers=H("u1@x.com"),
                         json={"board": "reading", "period": "daily",
                               "recipient": "u2@x.com"})
        ok(r.json()["support_count"] == 1 and r.json()["duplicate"],
           "دعم مكرر ما يزودش العدد")
        r = await c.post("/api/leaderboard/support", headers=H("u1@x.com"),
                         json={"board": "reading", "period": "daily",
                               "recipient": "u1@x.com"})
        ok(r.status_code == 422, "دعم النفس مرفوض")
        r = await c.post("/api/follows", headers=H("u1@x.com"),
                         json={"target": "u2@x.com", "follow": True})
        ok(r.json()["followed_by_me"] is True, "متابعة شخص")
        r = await c.post("/api/follows", headers=H("u1@x.com"),
                         json={"target": "u1@x.com", "follow": True})
        ok(r.status_code == 422, "متابعة النفس مرفوضة")
        r = await c.get("/api/users/u2%40x.com/public-profile",
                        headers=H("u1@x.com"))
        prof = r.json()
        ok("email" not in prof and "gems" not in prof
           and "last_seen" not in prof, "ملف عام بلا حساسيات")

        print("== صرف فترة مرة واحدة تحت سباق ==")
        # فترة من يومين: الدوري قفل امبارح خلاص أثناء الاختبار
        prev_start, prev_end, _, _ = A._period_bounds(
            "daily", settings, at=start - timedelta(days=1, seconds=1))
        await db.ledger.insert_one(
            {"username": "u2@x.com", "delta": 100000, "type": "reading",
             "idempotency_key": "seed-prev-1",
             "created_at": prev_start + timedelta(hours=1)})
        before = (await db.users.find_one({"_id": "u2@x.com"}))["gems"]
        await asyncio.gather(*[
            A._close_period("reading", "daily", prev_start, prev_end,
                            settings) for _ in range(20)])
        after = (await db.users.find_one({"_id": "u2@x.com"}))["gems"]


        ok(after - before == 50, "20 قفل متوازي يصرف مكافأة الأول مرة واحدة")
        notes = await db.broadcasts.count_documents(
            {"kind": "leaderboard_winner_public"})
        ok(notes == 1, "إذاعة فائز أول واحدة بس")
        priv = await db.broadcasts.count_documents(
            {"kind": "leaderboard_winner_private",
             "target_username": "u2@x.com"})
        ok(priv == 1, "إشعار فائز شخصي واحد")

        print("== تبرعات ==")
        r = await c.post("/api/donations/program", headers=H("u1@x.com"),
                         json={"amount_gems": 5000, "anonymous": True,
                               "idempotency_key": "don-prog-1"})
        ok(r.status_code == 200
           and r.json()["donation"]["display_name"] == "فاعل خير",
           "تبرع برنامج مجهول يظهر فاعل خير")
        gems1 = r.json()["gems"]
        results = await asyncio.gather(*[
            A.donate_program(A.ProgramDonationIn(
                amount_gems=5000, anonymous=True,
                idempotency_key="don-prog-1"),
                dict(await db.users.find_one({"_id": "u1@x.com"})))
            for _ in range(20)])
        fresh = await db.users.find_one({"_id": "u1@x.com"})
        ok(fresh["gems"] == gems1, "تبرع برنامج مكرر متوازي خصم واحد")
        r = await c.get("/api/donations/public", headers=H("u2@x.com"))
        ok(all("donor" not in i and "@" not in str(i.get("display_name"))
               for i in r.json()["items"]),
           "إثباتات تبرع عامة بلا بريد")
        r = await c.post("/api/donations/person", headers=H("u1@x.com"),
                         json={"recipient_email": "u2@x.com",
                               "amount_gems": 5000, "required_pages": 1,
                               "duration_days": 31,
                               "idempotency_key": "don-person-bad"})
        ok(r.status_code == 422, "مدة تبرع فوق 30 تترفض")
        r = await c.post("/api/donations/person", headers=H("u1@x.com"),
                         json={"recipient_email": "u2@x.com",
                               "amount_gems": 5000, "required_pages": 1,
                               "duration_days": 3,
                               "idempotency_key": "don-person-1"})
        ok(r.status_code == 200
           and r.json()["donation"]["status"] == "pending",
           "تبرع شخص معلق بخصم فوري")
        did = r.json()["donation"]["id"]
        r = await c.get("/api/me", headers=H("u2@x.com"))
        ok(len(r.json()["pending_donations"]) == 1
           and len(r.json()["outgoing_donations"]) == 0,
           "شريط تبرع عند المستلم")
        # قرب الإتمام ثم آية مؤكدة تصرف
        await db.donations.update_one({"_id": A.ObjectId(did)},
                                      {"$set": {"completed_pages": 0.999}})
        u2doc = await db.users.find_one({"_id": "u2@x.com"})
        before2 = u2doc["gems"]
        await A._on_reading_completed(u2doc, {"surah": 1, "ayah": 1}, 10)
        fresh2 = await db.users.find_one({"_id": "u2@x.com"})
        don = await db.donations.find_one({"_id": A.ObjectId(did)})
        ok(don["status"] == "completed" and fresh2["gems"] == before2 + 5000,
           "إتمام صفحات التبرع يصرف للمستلم مرة واحدة")
        # سباق صرف/رجوع/إلغاء
        r = await c.post("/api/donations/person", headers=H("u1@x.com"),
                         json={"recipient_email": "u3@x.com",
                               "amount_gems": 5000, "required_pages": 10,
                               "duration_days": 1,
                               "idempotency_key": "don-race-1"})
        race_id = r.json()["donation"]["id"]
        balances = {e: (await db.users.find_one({"_id": e}))["gems"]
                    for e in ("u1@x.com", "u3@x.com")}
        await asyncio.gather(*[
            A._donation_terminal(race_id, st, "race")
            for st in (["completed", "refunded", "cancelled"] * 10)])
        don = await db.donations.find_one({"_id": A.ObjectId(race_id)})
        gained = 0
        for e in balances:
            gained += (await db.users.find_one({"_id": e}))["gems"] - balances[e]
        ok(don["status"] in ("completed", "refunded", "cancelled")
           and gained == 5000,
           "سباق صرف/رجوع/إلغاء: حالة نهائية واحدة و5000 مرة واحدة")
        term_ledgers = await db.ledger.count_documents(
            {"dedupe_key": f"sys:donation_terminal:{race_id}"})
        ok(term_ledgers == 1, "قيد نهائي واحد للتبرع")

        print("== حفظ ومراجعة ولوج وتفاح ==")
        log_body = {"id": "log-1", "mode": "review", "from_surah": 112,
                    "to_surah": 112, "from_ayah": 1, "to_ayah": 4,
                    "repetitions_target": 3, "repetitions_completed": 3,
                    "started_at_ms": int(A.now().timestamp()*1000)-600000,
                    "ended_at_ms": int(A.now().timestamp()*1000),
                    "completed": True, "hint_counts": {"112:1": 5},
                    "stopped_surah": 112, "stopped_ayah": 4,
                    "stopped_word": 5}
        r = await c.post("/api/memorization/logs", headers=H("u1@x.com"),
                         json=log_body)
        ok(r.status_code == 200 and r.json()["log"]["hint_total"] == 0,
           "لوج مراجعة بلا تلميحات صوت شيخ")
        r = await c.post("/api/memorization/logs", headers=H("u2@x.com"),
                         json=log_body)
        ok(r.status_code == 409, "معرّف لوج مستخدم تاني يترفض")
        r = await c.get("/api/memorization/logs", headers=H("u1@x.com"))
        ok(len(r.json()["logs"]) == 1, "لوج المستخدم لنفسه بس")
        apples = {"events": [
            {"event_id": f"apple-{i}", "session_id": "sess-1",
             "mode": "memorize", "surah": 112, "ayah": i + 1,
             "round_index": 0} for i in range(4)]}
        r = await c.post("/api/memorization/apples", headers=H("u1@x.com"),
                         json=apples)
        ok(all(x["ok"] for x in r.json()["results"]), "أحداث تفاح تتقبل")
        r = await c.post("/api/memorization/apples", headers=H("u1@x.com"),
                         json=apples)
        ok(all(x.get("duplicate") for x in r.json()["results"]),
           "تفاح مكرر إقرار بلا عد تاني")
        r = await c.get("/api/memorization/leaderboard?period=daily",
                        headers=H("u1@x.com"))
        ok(r.json()["items"][0]["apples"] == 4
           and r.json()["me"]["rank"] == 1,
           "ترتيب حفظ بالتفاح بلا تكرار")

        print("== تشجيع ابنك وبنتك ==")
        parent = await seed(db, "parent@x.com", gems=50000, user_id=60)
        child = await seed(db, "child@x.com", gems=0, user_id=61)
        r = await c.post("/api/memorization/encouragements",
                         headers=H("parent@x.com"),
                         json={"recipient_email": "child@x.com",
                               "mode": "memorize", "from_surah": 112,
                               "to_surah": 112, "from_ayah": 1,
                               "to_ayah": 4, "repetitions": 1,
                               "amount_gems": 5000, "duration_days": 3,
                               "idempotency_key": "enc-key-1"})
        ok(r.status_code == 200, "إنشاء مهمة تشجيع بخصم وحجز")
        task_id = r.json()["task"]["id"]
        r = await c.get("/api/memorization/encouragements",
                        headers=H("child@x.com"))
        ok(r.json()["incoming_pending"] == 1, "شارة مهمة عند الابن")
        log2 = {**log_body, "id": "log-child-1", "mode": "memorize",
                "repetitions_target": 1, "repetitions_completed": 1,
                "encouragement_task_id": task_id,
                "hint_counts": {"112:2": 2}}
        r = await c.post("/api/memorization/logs", headers=H("child@x.com"),
                         json=log2)
        ok(r.status_code == 200 and r.json()["log"]["hint_total"] == 2,
           "لوج حفظ ابن مرتبط بالمهمة")
        r = await c.delete("/api/memorization/logs/log-child-1",
                           headers=H("child@x.com"))
        ok(r.status_code == 403, "الابن ما يحذفش لوج مهمة أبوه")
        results = await asyncio.gather(*[
            A.encouragement_complete(
                task_id, A.EncouragementCompleteIn(
                    session_log_id="log-child-1"),
                dict(await db.users.find_one({"_id": "child@x.com"})))
            for _ in range(10)], return_exceptions=True)
        fresh_child = await db.users.find_one({"_id": "child@x.com"})
        ok(fresh_child["gems"] == 5000,
           "إتمام تشجيع متوازي يصرف مرة واحدة")
        r = await c.get(f"/api/memorization/encouragements/{task_id}/logs",
                        headers=H("parent@x.com"))
        ok(r.status_code == 200 and len(r.json()["logs"]) == 1
           and r.json()["efficiency"]["sessions"] >= 1,
           "الأب يشوف لوج ابنه وتحليل كفاءته")
        r = await c.get(f"/api/memorization/encouragements/{task_id}/logs",
                        headers=H("u1@x.com"))
        ok(r.status_code == 404, "غريب ما يشوفش لوج الابن")

        print("== توزيع جماعي ==")
        await db.users.update_one({"_id": "u3@x.com"},
                                  {"$set": {"banned": True}})
        r = await c.post("/api/admin/gem-distributions/preview",
                         headers=H("admin@x.com"),
                         json={"amount_gems": 1000,
                               "audience": "all_registered"})
        prev = r.json()
        ok(prev["recipient_count"] >= 3
           and prev["total_gems"] == 1000 * prev["recipient_count"],
           "معاينة توزيع بلقطة وإجمالي")
        u3_before = (await db.users.find_one({"_id": "u3@x.com"}))["gems"]
        results = await asyncio.gather(*[
            A.distribution_execute(A.DistributionExecuteIn(
                preview_token=prev["preview_token"],
                idempotency_key="dist-1"),
                dict(admin)) for _ in range(10)])
        u3_after = (await db.users.find_one({"_id": "u3@x.com"}))["gems"]
        dist_ledgers = await db.ledger.count_documents(
            {"type": "gem_distribution"})
        ok(u3_after == u3_before, "محظور مستبعد من التوزيع")
        ok(dist_ledgers == prev["recipient_count"],
           "تنفيذ توزيع متوازي مرة واحدة لكل مستلم")
        await db.users.update_one({"_id": "u3@x.com"},
                                  {"$set": {"banned": False}})

        print("== مصاريف وشحن وسحب ==")
        r = await c.post("/api/admin/expenses/manual",
                         headers={**H("admin@x.com"),
                                  "Idempotency-Key": "exp-1"},
                         json={"amount_egp": "١٥٠.٥٠", "reason": "إعلان ممول"})
        ok(r.status_code == 200
           and r.json()["expense"]["amount_piasters"] == 15050,
           "مصروف يدوي بأرقام عربية وقروش صحيحة")
        exp_id = r.json()["expense"]["id"]
        r = await c.post("/api/admin/expenses/manual",
                         headers={**H("admin@x.com"),
                                  "Idempotency-Key": "exp-1"},
                         json={"amount_egp": "150.50", "reason": "إعلان ممول"})
        ok(r.json().get("duplicate") is True, "مصروف مكرر ما يتسجلش مرتين")
        r = await c.put(f"/api/admin/expenses/manual/{exp_id}",
                        headers=H("admin@x.com"),
                        json={"amount_piasters": 20000, "reason": "إعلان",
                              "expected_version": 99})
        ok(r.status_code == 409, "تعديل مصروف بإصدار قديم يترفض")
        # شحن أدمن بلا تكرار وبلا خبرة
        xp_before = (await db.users.find_one({"_id": "u3@x.com"}))["reading_xp_gems"]
        results = await asyncio.gather(*[
            A.admin_gems("u3@x.com", A.GemsIn(
                delta=15000, reason="شحن 5 جنيه",
                idempotency_key="recharge-1"), dict(admin))
            for _ in range(10)])
        u3doc = await db.users.find_one({"_id": "u3@x.com"})
        ok(u3doc["reading_xp_gems"] == xp_before,
           "شحن جواهر رصيد بس بلا خبرة ولا ليفل")
        recharge_ledgers = await db.ledger.count_documents(
            {"dedupe_key": "sys:admin_gems:admin@x.com:client:recharge-1"})
        ok(recharge_ledgers == 1, "شحن متوازي مرة واحدة")
        # سحب واعتماد ورفض
        await db.users.update_one({"_id": "u3@x.com"},
                                  {"$set": {"gems": 100000}})
        r = await c.post("/api/withdraw", headers=H("u3@x.com"),
                         json={"phone": "01012345678", "amount_gems": 25000})
        ok(r.status_code == 200, "طلب سحب يحجز الجواهر")
        wid = r.json()["withdrawal"]["id"]
        results = await asyncio.gather(*[
            A.decide_withdrawal(wid, False, dict(admin))
            for _ in range(5)], return_exceptions=True)
        fresh3 = await db.users.find_one({"_id": "u3@x.com"})
        ok(fresh3["gems"] == 100000,
           "رفض سحب متوازي يرجع الجواهر مرة واحدة")
        r = await c.get("/api/admin/stats", headers=H("admin@x.com"))
        stats = r.json()
        ok("available_with_users_gems" in stats
           and "net_expenses_total_piasters" in stats
           and "active_users_24h" in stats,
           "إحصائيات متاح مع الناس وصافي مصاريف ونشطين")

        print("== تعدد حسابات ==")
        owner = await seed(db, "owner@x.com", user_id=70,
                           device="shared-dev")
        await A._link_device_account("owner@x.com", "shared-dev")
        try:
            await A._device_login_gate("new@x.com", "shared-dev")
            ok(False, "حساب تاني بلا منحة")
        except Exception:
            ok(True, "حساب تاني على نفس الجهاز بلا منحة يترفض")
        r = await c.put("/api/admin/users/owner%40x.com/multi-account",
                        headers=H("admin@x.com"),
                        json={"expected_user_id": 999, "enabled": True,
                              "limit": 2})
        ok(r.status_code == 409, "منحة بـID متوقع غلط تترفض")
        r = await c.put("/api/admin/users/owner%40x.com/multi-account",
                        headers=H("admin@x.com"),
                        json={"expected_user_id": 70, "enabled": True,
                              "limit": 2})
        ok(r.status_code == 200
           and r.json()["user"]["multi_account_limit"] == 2,
           "منحة تعدد حسابات لشخص وجهازه")
        await A._device_login_gate("second@x.com", "shared-dev")
        second = await seed(db, "second@x.com", user_id=71,
                            device="shared-dev")
        await A._link_device_account("second@x.com", "shared-dev")
        try:
            await A._device_login_gate("third@x.com", "shared-dev")
            ok(False, "حساب تالت فوق الحد")
        except Exception:
            ok(True, "حساب فوق حد المنحة يترفض")
        await c.put("/api/admin/users/owner%40x.com/multi-account",
                    headers=H("admin@x.com"),
                    json={"expected_user_id": 70, "enabled": True,
                          "limit": None})
        await A._device_login_gate("third@x.com", "shared-dev")
        ok(True, "منحة بلا حد تسمح بحسابات جديدة")

        print("== رسائل وانتهاء وتجويد أحدث 10 ==")
        r = await c.post("/api/admin/broadcasts", headers=H("admin@x.com"),
                         json={"title": "خاصة", "body": "رسالة خاصة",
                               "target_username": "u1@x.com",
                               "duration": "month"})
        exp = A.datetime.fromisoformat(r.json()["broadcast"]["expires_at"])
        created = A.datetime.fromisoformat(
            r.json()["broadcast"]["created_at"])
        ok((exp - created).days == 1, "رسالة خاصة حدها 24 ساعة")
        r = await c.post("/api/admin/broadcasts", headers=H("admin@x.com"),
                         json={"title": "مجدولة", "body": "تذكير",
                               "kind": "scheduled", "duration": "month"})
        exp = A.datetime.fromisoformat(r.json()["broadcast"]["expires_at"])
        created = A.datetime.fromisoformat(
            r.json()["broadcast"]["created_at"])
        ok(abs((exp - created).total_seconds() - 3600) < 2,
           "رسالة مجدولة حدها ساعة")
        report = {"recent": [{"surah": 1, "ayah": i, "word_count": 10,
                              "notes_count": 1, "score": 90,
                              "categories": {}}
                             for i in range(1, 26)],
                  "ayahs": 100000, "words": 1000000, "notes": 99999}
        view = A.tajweed_report_view({"tajweed_report": report})
        ok(view["ayahs"] == 10 and view["words"] == 100
           and view["notes"] == 10, "تجويد أحدث 10 آيات بس")

        print("== دوري ومصالحة وحذف رسائل ==")
        await A._periodic_73_once()
        ok(True, "تشغيل دوري كامل بلا خطأ")
        r = await c.post("/api/admin/broadcasts/delete",
                         headers=H("admin@x.com"), json={"scope": "all"})
        ok(r.json()["deleted"] > 0
           and await db.broadcasts.count_documents({}) == 0,
           "حذف الكل يمسح كل الرسائل فعلًا")

        print("== حذف مستخدم شامل ==")
        victim = await seed(db, "victim@x.com", gems=10000, user_id=80)
        await db.memorization_logs.insert_one(
            {"_id": "log-victim", "username": "victim@x.com",
             "mode": "memorize", "ended_at_ms": 1,
             "expires_at": A.now() + timedelta(days=1)})
        r = await c.post("/api/admin/users/victim%40x.com/delete-user",
                         headers=H("admin@x.com"),
                         json={"confirm_email": "victim@x.com",
                               "expected_user_id": 80})
        ok(r.status_code == 200
           and await db.users.find_one({"_id": "victim@x.com"}) is None
           and await db.memorization_logs.find_one(
               {"_id": "log-victim"}) is None,
           "حذف مستخدم يمسح حسابه ولوج حفظه")

    print(f"\nALL PASS: {PASS} checks")

if __name__ == "__main__":
    asyncio.run(main())
