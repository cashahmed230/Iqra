"""اختبارات حافة إضافية لخادم 1.0.73 على قاعدة وهمية.
تشغيل: ~/workspace/tools/venv/bin/python tests/test_edge_73.py"""
import asyncio, json, os, sys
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
           "display_name": email.split("@")[0], "name": email.split("@")[0],
           "gems": gems, "total_gems": kw.pop("total_gems", 0),
           "reading_xp_gems": kw.pop("reading_xp_gems", 0),
           "level_bonus": 0,
           "position": {"surah": 1, "ayah": 1, "khatma": 1},
           "settings": {"theme": "dark", "shape": "emerald",
                        "reciter": "alafasy"},
           "banned": False, "ban_reason": "", "is_admin": admin,
           "is_moderator": mod, "permissions": perms or [],
           "account_epoch": "epoch1", "bound_device": device,
           "device_ids": [device],
           "created_at": A.now() - timedelta(days=30),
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
    await db.settings.insert_one(
        {"_id": "google_reset_1_0_36", "done_at": A.now()})
    await seed(db, "admin@x.com", admin=True, user_id=1)
    A.ADMIN_EMAIL = "admin@x.com"
    for i in range(1, 8):
        await seed(db, f"u{i}@x.com", gems=200000, user_id=i + 1)
    await seed(db, "mod@x.com", mod=True, perms=["users"], user_id=50)
    A.app.user_middleware = []
    A.app.middleware_stack = A.app.build_middleware_stack()
    await A.startup()

    def H(email, device=None):
        return {"Authorization": f"Bearer {tok(email, device)}"}

    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        print("== ورد وإعدادات محفوظة ==")
        r = await c.put("/api/admin/settings", headers=H("admin@x.com"),
                        json={"settings": {
                            "wirdi_enabled": True,
                            "wirdi_items": [
                                {"id": "fajr", "title": "الفجر",
                                 "enabled": True},
                                {"id": "fajr", "title": ""}],
                            "boot_phrase_notification_interval_hours": 6.5}})
        ok(r.status_code == 200, "حفظ ورد وعناصر")
        s = await A.get_settings()
        ok(len(s["wirdi_items"]) == 1
           and s["boot_phrase_notification_interval_hours"] == 6.5,
           "عنصر ورد فاضي يتنضف وكسور الساعات مقبولة")
        r = await c.put("/api/admin/settings", headers=H("admin@x.com"),
                        json={"settings": {"gems_per_egp": 5000}})
        s = await A.get_settings()
        ok(r.status_code == 200 and s["wirdi_enabled"] is True,
           "حفظ مفتاح واحد ما يمسحش باقي الإعدادات")
        cfg = (await c.get("/api/config")).json()
        ok(len(cfg["reciters"]) == 16, "16 قارئ في config")
        r = await c.put("/api/me/settings", headers=H("u1@x.com"),
                        json={"reciter": "khalidaljalil"})
        ok(r.status_code == 200, "اختيار خالد الجليل يتقبل")

        print("== متابعة وإشعار جلسة ==")
        await c.post("/api/follows", headers=H("u2@x.com"),
                     json={"target": "u1@x.com", "follow": True})
        settings = await A.get_settings()
        sess = {"username": "u1@x.com", "from_surah": 1, "from_ayah": 1,
                "to_surah": 1, "to_ayah": 7, "ayahs": 7,
                "started_at": A.now() - timedelta(minutes=20),
                "last_progress_at": A.now() - timedelta(minutes=11),
                "notified": False}
        res = await db.follow_sessions.insert_one(sess)
        sess["_id"] = res.inserted_id
        await asyncio.gather(*[A._close_follow_session(sess, settings)
                               for _ in range(5)])
        n = await db.broadcasts.count_documents(
            {"kind": "follow_session_done",
             "target_username": "u2@x.com"})
        ok(n == 1, "إشعار خلص قراءته مرة واحدة تحت سباق")
        r = await c.get("/api/broadcasts", headers=H("u2@x.com"))
        item = next(i for i in r.json()["items"]
                    if i["kind"] == "follow_session_done")
        ok(not item["about_username"] and not item["target_username"],
           "إشعار المتابعة بلا بريد عند المستخدم")
        await c.post("/api/follows", headers=H("u2@x.com"),
                     json={"target": "u1@x.com", "follow": False})
        sess2 = dict(sess, notified=False)
        sess2.pop("_id")
        res = await db.follow_sessions.insert_one(sess2)
        sess2["_id"] = res.inserted_id
        await A._close_follow_session(sess2, settings)
        n = await db.broadcasts.count_documents(
            {"kind": "follow_session_done",
             "target_username": "u2@x.com"})
        ok(n == 1, "بعد إلغاء المتابعة مفيش إشعار جديد")

        print("== مهام حفظ وتفاح وحدود ==")
        # كل آيات صفحة 604 تفاحًا = صفحة كاملة
        events = []
        for surah in (112, 113, 114):
            for ayah in range(1, A.AYAH_COUNTS[surah] + 1):
                events.append({"event_id": f"ev-{surah}-{ayah}",
                               "session_id": "edge-session",
                               "mode": "memorize", "round_index": 0,
                               "surah": surah, "ayah": ayah})
        r = await c.post("/api/memorization/apples",
                         headers=H("u3@x.com"), json={"events": events})
        ok(r.status_code == 200, "تفاح صفحة كاملة يتقبل")
        before = (await db.users.find_one({"_id": "u3@x.com"}))["gems"]
        rs = await asyncio.gather(*[
            c.post("/api/memorization-tasks/memorize_1_page/claim",
                   headers=H("u3@x.com"), json={}) for _ in range(10)])
        after = (await db.users.find_one({"_id": "u3@x.com"}))["gems"]
        ok(after - before == 1000, "مهمة حفظ صفحة تتصرف مرة واحدة")
        await c.put("/api/admin/settings", headers=H("admin@x.com"),
                    json={"settings": {"memorization_apple_same_ayah_cap": 1}})
        r = await c.post("/api/memorization/apples",
                         headers=H("u3@x.com"),
                         json={"events": [{"event_id": "ev-again",
                                           "session_id": "edge-2",
                                           "mode": "memorize",
                                           "surah": 112, "ayah": 1}]})
        body = r.json()
        ok(r.status_code == 200
           and body["results"][0]["error"] == "same_ayah_cap",
           "حد تفاح نفس الآية يوقف الزيادة")
        await c.put("/api/admin/settings", headers=H("admin@x.com"),
                    json={"settings": {"memorization_apple_same_ayah_cap": 0}})

        print("== دعم سقف وبره أول 3 ==")
        start, end, _, _ = A._period_bounds("daily", settings)
        for i, gems in ((1, 300), (2, 200), (3, 100), (4, 50)):
            await db.ledger.insert_one({
                "username": f"u{i}@x.com", "delta": gems,
                "type": "reading", "idempotency_key": f"sup-{i}",
                "created_at": start + timedelta(minutes=i)})
        r = await c.post("/api/leaderboard/support",
                         headers=H("u5@x.com"),
                         json={"board": "reading", "period": "daily",
                               "recipient": "u4@x.com"})
        ok(r.status_code == 409, "دعم بره أول 3 يترفض")
        for i in (1, 2, 3):
            r = await c.post("/api/leaderboard/support",
                             headers=H("u5@x.com"),
                             json={"board": "reading", "period": "daily",
                                   "recipient": f"u{i}@x.com"})
            assert r.status_code == 200, r.text
        ok(True, "دعم 3 أشخاص مختلفين")
        n = await db.leaderboard_supports.count_documents(
            {"supporter": "u5@x.com"})
        ok(n == 3, "سقف الدعم 3 بالضبط")

        print("== مكافآت مقفولة وشارة توالي ==")
        await c.put("/api/admin/settings", headers=H("admin@x.com"),
                    json={"settings": {
                        "leaderboard_rewards_enabled": False}})
        settings = await A.get_settings()
        ps, pe, _, _ = A._period_bounds(
            "daily", settings, at=start - timedelta(days=2, seconds=1))
        await db.ledger.insert_one({
            "username": "u1@x.com", "delta": 100000, "type": "reading",
            "idempotency_key": "off-1",
            "created_at": ps + timedelta(hours=1)})
        before = (await db.users.find_one({"_id": "u1@x.com"}))["gems"]
        await A._close_period("reading", "daily", ps, pe, settings)
        after = (await db.users.find_one({"_id": "u1@x.com"}))["gems"]
        ok(after == before, "مكافآت مقفولة = صفر صرف")
        await c.put("/api/admin/settings", headers=H("admin@x.com"),
                    json={"settings": {
                        "leaderboard_rewards_enabled": True}})
        settings = await A.get_settings()
        # امبارح وأول امبارح أولهم u2 = شارة توالي 2
        # (الدوري قفل امبارح فاضي عند الإقلاع، فنعيد بناء الفترتين)
        await db.leaderboard_snapshots.delete_many(
            {"board": "reading", "period": "daily"})
        for back in (2, 1):
            ps, pe, _, _ = A._period_bounds(
                "daily", settings,
                at=start - timedelta(days=back - 1, seconds=1))
            await db.ledger.insert_one({
                "username": "u2@x.com", "delta": 100000,
                "type": "reading", "idempotency_key": f"streak-{back}",
                "created_at": ps + timedelta(hours=1)})
            await A._close_period("reading", "daily", ps, pe, settings)
        badge = await db.user_badges.find_one(
            {"username": "u2@x.com", "board": "reading",
             "period": "daily"})
        ok(badge and int(badge.get("level") or 0) >= 2,
           "شارة توالي أول مرتين")

        print("== انتهاء تبرع وتشجيع بالضبط ==")
        r = await c.post("/api/donations/person", headers=H("u1@x.com"),
                         json={"recipient_email": "u2@x.com",
                               "amount_gems": 5000, "required_pages": 5,
                               "duration_days": 1,
                               "idempotency_key": "edge-don-1"})
        assert r.status_code == 200, r.text
        don = await db.donations.find_one({"kind": "person"})
        before = (await db.users.find_one({"_id": "u1@x.com"}))["gems"]
        await db.donations.update_one(
            {"_id": don["_id"]},
            {"$set": {"expires_at": A.now() - timedelta(seconds=1)}})
        await A._periodic_73_once()
        after = (await db.users.find_one({"_id": "u1@x.com"}))["gems"]
        don = await db.donations.find_one({"_id": don["_id"]})
        ok(don["status"] == "refunded" and after - before == 5000,
           "تبرع منتهي يرجع للمتبرع مرة واحدة")

        print("== توزيع جمهور وانتهاء معاينة ==")
        r = await c.post("/api/admin/gem-distributions/preview",
                         headers=H("admin@x.com"),
                         json={"audience": "active_24h",
                               "amount_gems": 10})
        ok(r.status_code == 200 and r.json()["recipient_count"] >= 7,
           "معاينة نشطين 24 ساعة")
        token = r.json()["preview_token"]
        await db.gem_distributions.update_one(
            {"preview_token": token},
            {"$set": {"preview_expires_at":
                      A.now() - timedelta(minutes=1)}})
        r = await c.post("/api/admin/gem-distributions",
                         headers=H("admin@x.com"),
                         json={"preview_token": token})
        ok(r.status_code in (404, 409), "معاينة منتهية ما تتنفذش")

        print("== مصاريف حذف ==")
        r = await c.post("/api/admin/expenses/manual",
                         headers=H("admin@x.com"),
                         json={"title": "اختبار", "amount_egp": "10.50",
                               "idempotency_key": "edge-exp-1"})
        assert r.status_code == 200, r.text
        exp_id = r.json()["expense"]["id"]
        r = await c.delete(f"/api/admin/expenses/manual/{exp_id}",
                           headers=H("admin@x.com"))
        ok(r.status_code == 200, "حذف مصروف")
        r = await c.get("/api/admin/expenses/manual",
                        headers=H("admin@x.com"))
        ok(all(e["id"] != exp_id for e in r.json()["items"]),
           "المحذوف ما يظهرش")

        print("== سلسلة تسجيل فات يوم ==")
        start, end, period_key = A._task_period_bounds(settings)
        prev_start, _, _ = A._task_period_bounds(
            settings, at=start - timedelta(days=1, seconds=1))
        await db.users.update_one(
            {"_id": "u6@x.com"},
            {"$set": {"daily_task_streaks": {"daily_login": {
                "next_day": 5, "last_claimed_day": 4,
                "last_period_start_ms": int(
                    prev_start.timestamp() * 1000)}}}})
        user = await db.users.find_one({"_id": "u6@x.com"})
        state = await A._daily_tasks_state(user, settings)
        ok(state["login_streak_day"] == 1,
           "عرض السلسلة يرجع لليوم الأول بعد فوات يوم")

        print("== مصالحة أعطال جزئية ==")
        await db.ledger.insert_one({
            "username": "u7@x.com", "delta": 777, "type": "admin",
            "dedupe_key": "edge-reconcile-1",
            "idempotency_key": "edge-reconcile-1", "applied": False,
            "created_at": A.now()})
        before = (await db.users.find_one({"_id": "u7@x.com"}))["gems"]
        await A._reconcile_73()
        await A._reconcile_73()
        after = (await db.users.find_one({"_id": "u7@x.com"}))["gems"]
        ok(after - before == 777, "قيد غير مطبق يتطبق مرة واحدة")

        print("== مشرف محظور ==")
        await db.users.update_one({"_id": "mod@x.com"},
                                  {"$set": {"banned": True,
                                            "ban_reason": "اختبار"}})
        r = await c.get("/api/admin/users", headers=H("mod@x.com"))
        ok(r.status_code == 403, "مشرف محظور ما يدخلش الأدمن")
        await db.users.update_one({"_id": "mod@x.com"},
                                  {"$set": {"banned": False,
                                            "ban_reason": ""}})

        print("== دخول جوجل بمحاكاة تحقق ==")
        import urllib.request
        real_urlopen = urllib.request.urlopen
        emails = {}
        class FakeResp:
            def __init__(self, payload): self.payload = payload
            def __enter__(self): return self
            def __exit__(self, *a): return False
            def read(self): return json.dumps(self.payload).encode()
        def fake_urlopen(url, timeout=8):
            token = url.split("id_token=")[-1]
            email = emails[token]
            return FakeResp({"aud": A.GOOGLE_WEB_CLIENT_ID,
                             "email_verified": "true", "email": email,
                             "sub": f"sub-{email}", "name": "جديد"})
        urllib.request.urlopen = fake_urlopen
        try:
            emails["t-new-12345678901234567890"] = "new@x.com"
            r = await c.post("/api/auth/google",
                             json={"id_token": "t-new-12345678901234567890",
                                   "device_id": "dev-new"})
            ok(r.status_code == 200 and r.json().get("token"),
               "مستخدم جديد يدخل بجوجل")
            emails["t-second-1234567890123456"] = "second@x.com"
            r = await c.post("/api/auth/google",
                             json={"id_token": "t-second-1234567890123456",
                                   "device_id": "dev-new"})
            ok(r.status_code == 403,
               "حساب تاني على نفس الجهاز بلا منحة يترفض")
            await db.users.update_one(
                {"_id": "u1@x.com"},
                {"$set": {"banned": True, "ban_reason": "سبب واضح"}})
            emails["t-banned-1234567890123456"] = "u1@x.com"
            r = await c.post("/api/auth/google",
                             json={"id_token": "t-banned-1234567890123456",
                                   "device_id": "dev-u1@x.com"})
            body = r.json()
            ok(r.status_code == 200 and body["user"]["banned"]
               and body["user"]["ban_reason"] == "سبب واضح",
               "المحظور يدخل جلسة محدودة ويشوف السبب")
            await db.users.update_one(
                {"_id": "u1@x.com"},
                {"$set": {"banned": False, "ban_reason": ""}})
        finally:
            urllib.request.urlopen = real_urlopen

        print("== صورة بروفايل سليمة ==")
        import base64, io
        from PIL import Image
        buf = io.BytesIO()
        Image.new("RGB", (300, 200), (20, 120, 60)).save(buf, "PNG")
        b64 = base64.b64encode(buf.getvalue()).decode()
        r = await c.post("/api/me/avatar", headers=H("u1@x.com"),
                         json={"image_base64": b64})
        ok(r.status_code == 200, "صورة PNG سليمة تتقبل وتتصغر")
        r = await c.post("/api/admin/users/u2@x.com/avatar",
                         headers=H("admin@x.com"),
                         json={"image_base64": b64})
        ok(r.status_code == 200, "الأدمن يغير صورة مستخدم سليمة")
        doc = await db.users.find_one({"_id": "u2@x.com"})
        ok(doc["avatar_jpeg"][:2] == b"\xff\xd8",
           "الصورة المحفوظة JPEG معاد ترميزها")

        print("== تعدد حسابات تخفيض وإلغاء ==")
        r = await c.put("/api/admin/users/u3@x.com/multi-account",
                        headers=H("admin@x.com"),
                        json={"enabled": True, "limit": 3,
                              "expected_user_id": 4})
        ok(r.status_code == 200, "منحة حد 3")
        r = await c.put("/api/admin/users/u3@x.com/multi-account",
                        headers=H("admin@x.com"),
                        json={"enabled": False, "expected_user_id": 4})
        ok(r.status_code == 200, "إلغاء المنحة")
        doc = await db.users.find_one({"_id": "u3@x.com"})
        ok(not doc.get("multi_account_enabled"),
           "المنحة ملغية في القاعدة")

        print("== مهام يومية: قيود قديمة وصفرية وقفزة موضع ==")
        ok(len(A.PAGE_REFS) == 604
           and A._fallback_page_refs() == A.PAGE_REFS
           and abs(sum(A.AYAH_PAGE_FRACTION.values()) - 604) < 1e-6,
           "حدود الصفحات 604 والاحتياطي المضمّن مطابق ونسبها كاملة")
        r = await c.get("/health")
        ok(r.json()["page_refs"] == 604
           and r.json()["page_fraction_ayahs"] == 6236,
           "health يبين حدود الصفحات ونسب الآيات")
        settings = await A.get_settings()
        tstart, tend, tkey = A._task_period_bounds(settings)
        # قيود قبل 1.0.73 بلا page_fraction وقيود اتخزنت صفرًا:
        # 1:1 لحد 2:9 = حوالي 2.35 صفحة، زي حالة 2.3 من 1
        await seed(db, "u8@x.com", gems=0, user_id=90)
        cur = {"surah": 1, "ayah": 1, "khatma": 1}
        for i in range(16):
            doc = {"username": "u8@x.com", "delta": 10,
                   "type": "reading", "surah": cur["surah"],
                   "ayah": cur["ayah"], "khatma": 1,
                   "idempotency_key": f"old-page-{i}",
                   "created_at": tstart + timedelta(hours=1, minutes=i)}
            if i % 2:
                doc["page_fraction"] = 0
            await db.ledger.insert_one(doc)
            cur = A.next_position(cur)
        # قيد مكرر لنفس الآية والختمة ما يضاعفش الصفحات
        await db.ledger.insert_one({
            "username": "u8@x.com", "delta": 10, "type": "reading",
            "surah": 1, "ayah": 1, "khatma": 1, "page_fraction": 0,
            "idempotency_key": "old-page-dup",
            "created_at": tstart + timedelta(hours=2)})
        u8 = await db.users.find_one({"_id": "u8@x.com"})
        state = await A._daily_tasks_state(u8, settings)
        ok(2.3 < state["pages_read"] < 2.4,
           "صفحات قيود قديمة/صفرية تتحسب من السورة والآية بلا تضاعف")
        res = await A.claim_daily_task(
            "read_1_page",
            A.ClaimIn(period_key=tkey, idempotency_key="u8-claim-1"),
            dict(u8))
        ok(res["reward_gems"] == 1000 and res["gems"] == 1000,
           "استلام صفحة واحدة ينجح رغم page_fraction صفر/ناقصة")
        # استلم قبل تحديث إجباري ورجع ضغط: حتى لو قيود الصفحات
        # اختفت، الرد تم الاستلام مش ما خلصتهاش، وبلا صرف تاني
        await db.ledger.delete_many(
            {"username": "u8@x.com", "type": "reading"})
        u8 = await db.users.find_one({"_id": "u8@x.com"})
        res = await A.claim_daily_task(
            "read_1_page",
            A.ClaimIn(period_key=tkey, idempotency_key="u8-claim-2"),
            dict(u8))
        ok(res["duplicate"] and res["already_claimed"]
           and res["reward_gems"] == 0 and res["gems"] == 1000,
           "استلام مكرر بعد التحديث يرجع تم الاستلام بلا صرف تاني")
        # قفزة موضع: إتمامات في النص ضاعت وإتمام لاحق قفز فوقها
        await seed(db, "u9@x.com", gems=0, user_id=91)
        r = await c.post("/api/reading/complete", headers=H("u9@x.com"),
                         json={"surah": 2, "ayah": 5, "khatma": 1,
                               "accuracy": 100, "duration_ms": 30000,
                               "idempotency_key": "gap-complete-1"})
        ok(r.status_code == 200 and r.json()["awarded"] > 0,
           "إتمام بعد فجوة آيات ينجح")
        backfilled = await db.ledger.count_documents(
            {"username": "u9@x.com", "type": "reading",
             "backfilled": True, "delta": 0})
        ok(backfilled == 11, "آيات الفجوة تترقع بصفر جواهر لصفحات المهام")
        u9 = await db.users.find_one({"_id": "u9@x.com"})
        state = await A._daily_tasks_state(u9, settings)
        ok(abs(state["pages_read"] - 2.0) < 1e-6,
           "صفحات الفجوة والهدف = صفحتين بالضبط")
        res = await A.claim_daily_task(
            "read_1_page",
            A.ClaimIn(period_key=tkey, idempotency_key="u9-claim-1"),
            dict(u9))
        ok(res["reward_gems"] == 1000,
           "استلام صفحة بعد قفزة موضع ينجح")
        # إتمام حقيقي متأخر لآية مرقعة: جواهره تتحسب وصفحته
        # ما تتضاعفش في تقدم المهام
        gems_before = (await db.users.find_one(
            {"_id": "u9@x.com"}))["gems"]
        r = await c.post("/api/reading/complete", headers=H("u9@x.com"),
                         json={"surah": 1, "ayah": 3, "khatma": 1,
                               "accuracy": 100, "duration_ms": 30000,
                               "idempotency_key": "gap-late-1"})
        u9 = await db.users.find_one({"_id": "u9@x.com"})
        state = await A._daily_tasks_state(u9, settings)
        ok(r.status_code == 200 and r.json()["awarded"] > 0
           and u9["gems"] > gems_before
           and abs(state["pages_read"] - 2.0) < 1e-6,
           "إتمام متأخر لآية مرقعة يكسب جواهره بلا تضاعف صفحات")

        print("== إحصائيات دقيقة ==")
        r = await c.get("/api/admin/stats", headers=H("admin@x.com"))
        stats = r.json()
        total = 0
        async for u in db.users.find({}, {"gems": 1}):
            total += int(u.get("gems") or 0)
        ok(stats["available_with_users_gems"] == total,
           "المتاح مع الناس = مجموع الأرصدة بالضبط")

    print(f"\nALL PASS: {PASS} checks")

asyncio.run(main())
