"""اختبارات سباق إصلاحات 1.0.73 المالية على قاعدة وهمية.
تشغيل: ~/workspace/tools/venv/bin/python tests/test_race_fixes_73.py
لا يلمس أي خادم حي ولا قاعدة حقيقية."""
import asyncio, os, sys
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

async def seed(db, email, gems=0, admin=False, user_id=None, **kw):
    device = f"dev-{email}"
    doc = {"_id": email, "username": email, "email": email,
           "user_id": user_id or abs(hash(email)) % 900000 + 1000,
           "display_name": email.split("@")[0],
           "name": email.split("@")[0], "gems": gems,
           "total_gems": 0, "reading_xp_gems": 0, "level_bonus": 0,
           "position": {"surah": 1, "ayah": 1, "khatma": 1},
           "settings": {}, "banned": False, "ban_reason": "",
           "is_admin": admin, "is_moderator": False, "permissions": [],
           "account_epoch": "epoch1", "bound_device": device,
           "device_ids": [device],
           "created_at": A.now() - timedelta(days=30),
           "last_seen": A.now(), "last_open_at": A.now(), "nonce": None}
    doc.update(kw)
    await db.users.insert_one(doc)
    return doc

async def gems(db, email):
    return (await db.users.find_one({"_id": email}))["gems"]

async def main():
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    await db.settings.insert_one({"_id": "app"})
    await db.settings.insert_one(
        {"_id": "google_reset_1_0_36", "done_at": A.now()})
    admin = await seed(db, "admin@x.com", admin=True, user_id=1)
    A.ADMIN_EMAIL = "admin@x.com"
    for i in range(1, 16):
        await seed(db, f"u{i}@x.com", gems=500000, user_id=i + 1)
    A.app.user_middleware = []
    A.app.middleware_stack = A.app.build_middleware_stack()
    await A.startup()
    ok(not A._INDEX_FAILURES, "كل الفهارس اتعملت بلا فشل")

    print("== 1) قيود بلا مفتاح وسحب متكرر وحذف الكل ==")
    await db.ledger.insert_one(
        {"username": "u1@x.com", "delta": -5, "type": "x",
         "created_at": A.now()})
    await db.ledger.insert_one(
        {"username": "u1@x.com", "delta": -6, "type": "x",
         "created_at": A.now()})
    ok(True, "قيدان بلا مفتاح لنفس المستخدم بلا تصادم sparse")
    u3 = await db.users.find_one({"_id": "u3@x.com"})
    r = await A.withdraw(A.WithdrawIn(phone="01012345678",
                                      amount_gems=25000), dict(u3))
    await A.decide_withdrawal(r["withdrawal"]["id"], True, dict(admin))
    u3 = await db.users.find_one({"_id": "u3@x.com"})
    r2 = await A.withdraw(A.WithdrawIn(phone="01012345678",
                                       amount_gems=25000), dict(u3))
    ok(r2["withdrawal"]["status"] == "pending",
       "تاني سحب بعد الأول ينجح بلا 500")
    before = await gems(db, "u3@x.com")
    results = await asyncio.gather(
        *[A.admin_delete_all_withdrawals(dict(admin)) for _ in range(5)])
    await A.admin_delete_all_withdrawals(dict(admin))
    ok(await gems(db, "u3@x.com") == before + 25000,
       "حذف كل السحوبات متوازيًا ومكررًا يرد مرة واحدة")
    # طلب جديد يدخل أثناء حذف الكل ما يتمسحش
    u4 = await db.users.find_one({"_id": "u4@x.com"})
    await A.withdraw(A.WithdrawIn(phone="01012345678",
                                  amount_gems=25000), dict(u4))
    orig_credit = A._credit_once
    inserted = {}
    async def credit_with_insert(*a, **kw):
        if not inserted:
            res = await db.withdrawals.insert_one({
                "username": "u5@x.com", "phone": "01012345678",
                "amount_gems": 25000, "amount_egp": 5,
                "status": "pending", "created_at": A.now(),
                "decided_at": None, "decided_by": None})
            inserted["id"] = res.inserted_id
        return await orig_credit(*a, **kw)
    A._credit_once = credit_with_insert
    try:
        await A.admin_delete_all_withdrawals(dict(admin))
    finally:
        A._credit_once = orig_credit
    ok(await db.withdrawals.find_one({"_id": inserted["id"]}) is not None,
       "طلب دخل بعد لقطة حذف الكل ما اتمسحش")
    await db.withdrawals.delete_one({"_id": inserted["id"]})

    print("== 2) إتمام آية متأخرة متوازيًا ==")
    await db.users.update_one(
        {"_id": "u6@x.com"},
        {"$set": {"position": {"surah": 1, "ayah": 5, "khatma": 1},
                  "gems": 0, "total_gems": 0, "reading_xp_gems": 0}})
    u6 = await db.users.find_one({"_id": "u6@x.com"})
    results = await asyncio.gather(*[
        A.reading_complete(A.CompleteIn(
            surah=1, ayah=3, khatma=1, accuracy=100, duration_ms=30000,
            idempotency_key=f"late-key-{i}"), dict(u6)) for i in range(20)])
    won = [x for x in results if x["awarded"] > 0]
    led = await db.ledger.count_documents(
        {"username": "u6@x.com", "type": "reading", "surah": 1,
         "ayah": 3, "backfilled": {"$ne": True}})
    ok(len(won) == 1 and led == 1
       and await gems(db, "u6@x.com") == won[0]["awarded"],
       "20 إتمام متأخر متوازي بمفاتيح مختلفة يصرف مرة واحدة")

    print("== 3+5+10) خصم/شحن أدمن ومصالحة وعلامة تطبيق ==")
    await db.users.update_one({"_id": "u7@x.com"}, {"$set": {"gems": 1000}})
    await A.admin_gems("u7@x.com", A.GemsIn(
        delta=-400, idempotency_key="debit-1"), dict(admin))
    await A._reconcile_73()
    await A._reconcile_73()
    ok(await gems(db, "u7@x.com") == 600,
       "خصم أدمن + مصالحة مكررة بلا خصم مزدوج")
    try:
        await A.admin_gems("u7@x.com", A.GemsIn(
            delta=-1000, idempotency_key="debit-2"), dict(admin))
        ok(False, "خصم أكبر من الرصيد")
    except Exception as e:
        ok(e.status_code == 422, "خصم أكبر من الرصيد يترفض")
    await A._reconcile_73()
    ok(await gems(db, "u7@x.com") == 600,
       "خصم مرفوض ما يطبقش في المصالحة ولا يروح بالسالب")
    # قيد خصم انقطع قبل التطبيق: المصالحة تطبقه مرة واحدة
    await db.ledger.insert_one({
        "username": "u7@x.com", "delta": -200, "type": "admin",
        "dedupe_key": "sys:admin_gems:admin@x.com:client:debit-crash",
        "idempotency_key": "sys:admin_gems:admin@x.com:client:debit-crash",
        "applied": False, "created_at": A.now()})
    await A._reconcile_73()
    await A._reconcile_73()
    ok(await gems(db, "u7@x.com") == 400,
       "قيد خصم غير مطبق يتطبق مرة واحدة في المصالحة")
    # انقطاع بعد تعديل الرصيد وقبل applied=True: العلامة تمنع التكرار
    res = await db.ledger.insert_one({
        "username": "u7@x.com", "delta": 300, "type": "admin",
        "dedupe_key": "sys:test-applying",
        "idempotency_key": "sys:test-applying",
        "applied": "applying",
        "applying_at": A.now() - timedelta(minutes=5),
        "created_at": A.now()})
    await db.users.update_one(
        {"_id": "u7@x.com"},
        {"$inc": {"gems": 300},
         "$addToSet": {"balance_applied_ids": str(res.inserted_id)}})
    await A._reconcile_73()
    led = await db.ledger.find_one({"_id": res.inserted_id})
    ok(await gems(db, "u7@x.com") == 700 and led["applied"] is True,
       "نافذة applying بعد الرصيد ما تضيّعش ولا تضاعف")
    # شحن بلا مفتاح مرتين
    await A.admin_gems("u7@x.com", A.GemsIn(delta=100), dict(admin))
    await A.admin_gems("u7@x.com", A.GemsIn(delta=100), dict(admin))
    ok(await gems(db, "u7@x.com") == 900,
       "شحن أدمن بلا مفتاح مرتين بلا تصادم ولا 500")

    print("== 4) تبرع/تشجيع: إنشاء قبل خصم واستئناف ==")
    u8 = await db.users.find_one({"_id": "u8@x.com"})
    before = u8["gems"]
    results = await asyncio.gather(*[
        A.donate_person(A.PersonDonationIn(
            recipient_email="u9@x.com", amount_gems=5000,
            required_pages=1, duration_days=3,
            idempotency_key="don-race-x"), dict(u8)) for _ in range(10)])
    ok(await gems(db, "u8@x.com") == before - 5000,
       "تبرع شخص متوازي بنفس المفتاح خصم واحد")
    # وثيقة creating انقطعت قبل التفعيل: الإعادة تستأنف بلا خصم تاني
    u10 = await db.users.find_one({"_id": "u10@x.com"})
    payload = {"kind": "person", "recipient": "u9@x.com",
               "amount_gems": 5000, "required_pages": 1,
               "duration_days": 3}
    await db.donations.insert_one({
        **payload, "donor": "u10@x.com", "donor_name": "u10",
        "recipient_name": "u9", "completed_pages": 0.0,
        "status": "creating", "idempotency_key": "don-crash-1",
        "fingerprint": A._fingerprint(payload),
        "created_at": A.now(), "expires_at": A.now() + timedelta(days=3)})
    before10 = u10["gems"]
    r = await A.donate_person(A.PersonDonationIn(
        recipient_email="u9@x.com", amount_gems=5000, required_pages=1,
        duration_days=3, idempotency_key="don-crash-1"), dict(u10))
    r = await A.donate_person(A.PersonDonationIn(
        recipient_email="u9@x.com", amount_gems=5000, required_pages=1,
        duration_days=3, idempotency_key="don-crash-1"), dict(u10))
    ok(r["donation"]["status"] == "pending"
       and await gems(db, "u10@x.com") == before10 - 5000,
       "تبرع creating يستأنف ويخصم مرة واحدة")
    # تشجيع متوازي + creating
    u11 = await db.users.find_one({"_id": "u11@x.com"})
    before11 = u11["gems"]
    results = await asyncio.gather(*[
        A.create_encouragement(A.EncouragementIn(
            recipient_email="u12@x.com", mode="memorize",
            from_surah=112, to_surah=112, from_ayah=1, to_ayah=4,
            repetitions=1, amount_gems=5000, duration_days=3,
            idempotency_key="enc-race-x"), dict(u11)) for _ in range(10)])
    ok(await gems(db, "u11@x.com") == before11 - 5000,
       "تشجيع متوازي بنفس المفتاح خصم واحد")

    print("== 6) توزيع بمعاينة تانية ومفتاح تنفيذ ==")
    p1 = await A.distribution_preview(A.DistributionPreviewIn(
        amount_gems=100, audience="all_registered",
        idempotency_key="prev-1"), dict(admin))
    p1b = await A.distribution_preview(A.DistributionPreviewIn(
        amount_gems=100, audience="all_registered",
        idempotency_key="prev-1"), dict(admin))
    ok(p1["preview_token"] == p1b["preview_token"],
       "معاينة بنفس المفتاح ترجع نفس المعاينة")
    before13 = await gems(db, "u13@x.com")
    await A.distribution_execute(A.DistributionExecuteIn(
        preview_token=p1["preview_token"],
        idempotency_key="exec-1"), dict(admin))
    mid13 = await gems(db, "u13@x.com")
    p2 = await A.distribution_preview(A.DistributionPreviewIn(
        amount_gems=100, audience="all_registered"), dict(admin))
    dup = await A.distribution_execute(A.DistributionExecuteIn(
        preview_token=p2["preview_token"],
        idempotency_key="exec-1"), dict(admin))
    ok(mid13 == before13 + 100 and dup["duplicate"]
       and await gems(db, "u13@x.com") == mid13,
       "معاينة تانية بنفس مفتاح التنفيذ ما تصرفش تاني")

    print("== 7) تغيير ساعة التجديد ==")
    settings = await A.get_settings()
    _, _, key_before = A._task_period_bounds(settings)
    u14 = await db.users.find_one({"_id": "u14@x.com"})
    claim = await A.claim_daily_task(
        "daily_login", A.ClaimIn(idempotency_key="hour-1"), dict(u14))
    gems14 = await gems(db, "u14@x.com")
    await A.admin_put_settings(
        {"settings": {"daily_tasks_reset_hour_cairo": 23,
                      "leaderboard_daily_reset_hour_cairo": 23}},
        dict(admin))
    settings2 = await A.get_settings()
    _, _, key_after = A._task_period_bounds(settings2)
    claim2 = await A.claim_daily_task(
        "daily_login", A.ClaimIn(idempotency_key="hour-2"),
        dict(await db.users.find_one({"_id": "u14@x.com"})))
    ok(key_before == key_after and claim2["duplicate"]
       and await gems(db, "u14@x.com") == gems14,
       "تغيير ساعة التجديد يسري من بكرة وما يعيدش استلام النهاردة")
    ok(settings2.get("daily_tasks_reset_hour_cairo_pending", {})
       .get("hour") == 23, "ساعة التجديد الجديدة محفوظة معلقة لبكرة")
    # هوية الفترة بالتاريخ حتى لو اتحسبت بساعة مختلفة
    fake = dict(settings2)
    fake["daily_tasks_reset_hour_cairo"] = 0
    fake["daily_tasks_reset_hour_cairo_pending"] = None
    _, _, k0 = A._task_period_bounds(fake)
    ok("@" not in k0, "هوية فترة المهام بالتاريخ بلا ساعة")

    print("== 8) تكرار آية الحفظ: صفحات بلا تضاعف ==")
    u15 = await db.users.find_one({"_id": "u15@x.com"})
    events = [{"event_id": f"apple-{i}", "session_id": f"sess-{i}",
               "mode": "memorize", "surah": 112, "ayah": 1,
               "round_index": 0} for i in range(30)]
    await A.submit_apples({"events": events}, dict(u15))
    state = await A._memorization_tasks_state(u15, settings)
    one = A.ayah_page_fraction(112, 1)
    ok(abs(state["pages_read"] - one) < 1e-6,
       "نفس الآية في 30 جلسة تتحسب صفحاتها مرة واحدة لمهام الحفظ")
    apples = await db.memorization_apple_events.count_documents(
        {"username": "u15@x.com", "status": "accepted"})
    ok(apples == 30,
       "التفاح يفضل بعدّ التكرار لترتيب الحفظ (قرار حذر موثق)")

    print("== 9) تصادم مفاتيح داخلية وعميل ==")
    # مفتاح عميل شبه مفتاح داخلي ما يضيّعش مكافأة ولا يزوّر تكرار
    await db.ledger.insert_one({
        "username": "u6@x.com", "delta": 1000,
        "type": "daily_task_reward",
        "dedupe_key": "sys:daily_task:u6@x.com:x:daily_login",
        "idempotency_key": "sys:daily_task:u6@x.com:x:daily_login",
        "applied": True, "created_at": A.now()})
    await db.users.update_one(
        {"_id": "u6@x.com"},
        {"$set": {"position": {"surah": 1, "ayah": 6, "khatma": 1}}})
    u6 = await db.users.find_one({"_id": "u6@x.com"})
    before6 = u6["gems"]
    r = await A.reading_complete(A.CompleteIn(
        surah=1, ayah=4, khatma=1, accuracy=100, duration_ms=30000,
        idempotency_key="sys:daily_task:u6@x.com:x:daily_login"),
        dict(u6))
    ok(r["awarded"] > 0 and await gems(db, "u6@x.com") > before6,
       "مفتاح عميل بصيغة داخلية ما يصطدمش ولا يضيّع مكافأة")

    print("== 11) جلسة متابعة وسقفا دعم ومتابعة ==")
    # جلسات متوازية لنفس القارئ = جلسة واحدة
    u1 = await db.users.find_one({"_id": "u1@x.com"})
    await asyncio.gather(*[
        A._on_reading_completed(dict(u1), {"surah": 1, "ayah": i + 1}, 10)
        for i in range(10)])
    open_sessions = await db.follow_sessions.count_documents(
        {"username": "u1@x.com", "notified": False})
    ok(open_sessions == 1, "إتمامات متوازية تعمل جلسة متابعة واحدة")
    # سقف متابعة متوازي
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"follows_max_per_user": 3}})
    A.invalidate_settings_cache()
    u2 = await db.users.find_one({"_id": "u2@x.com"})
    targets = [f"u{i}@x.com" for i in range(3, 13)]
    results = await asyncio.gather(*[
        A.set_follow(A.FollowIn(target=t, follow=True), dict(u2))
        for t in targets], return_exceptions=True)
    followed = await db.follows.count_documents({"follower": "u2@x.com"})
    ok(followed == 3, "سقف المتابعة ما يتكسرش بالتوازي")
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"follows_max_per_user": 200}})
    A.invalidate_settings_cache()
    # سقف دعم متوازي: أول 3 في الترتيب، داعمون متوازيون لنفس الداعم
    settings = await A.get_settings()
    start, end, pkey, _ = A._period_bounds("daily", settings)
    for i, email in enumerate(["u3@x.com", "u4@x.com", "u5@x.com",
                               "u6@x.com"]):
        await db.ledger.insert_one({
            "username": email, "delta": 10000 - i * 100,
            "type": "reading",
            "idempotency_key": f"client:reading:seed-support-{i}",
            "created_at": start + timedelta(minutes=i + 1)})
    u7 = await db.users.find_one({"_id": "u7@x.com"})
    results = await asyncio.gather(*[
        A.leaderboard_support(A.SupportIn(
            board="reading", period="daily", recipient=r), dict(u7))
        for r in ["u3@x.com", "u4@x.com", "u5@x.com"] * 4],
        return_exceptions=True)
    supports = await db.leaderboard_supports.count_documents(
        {"supporter": "u7@x.com"})
    ok(supports == 3, "دعم متوازي مكرر يسجل 3 بس بلا تجاوز سقف")
    notifs = await db.broadcasts.count_documents(
        {"kind": "leaderboard_support"})
    ok(notifs == 3, "إشعارات الدعم بلا تكرار تحت التوازي")

    print("== 12) رفض سحب انقطع قبل الرد ==")
    res = await db.withdrawals.insert_one({
        "username": "u8@x.com", "phone": "01012345678",
        "amount_gems": 25000, "amount_egp": 5, "status": "rejected",
        "created_at": A.now(), "decided_at": A.now(),
        "decided_by": "admin@x.com"})
    before8 = await gems(db, "u8@x.com")
    await A._reconcile_73()
    await A._reconcile_73()
    ok(await gems(db, "u8@x.com") == before8 + 25000,
       "مصالحة سحب مرفوض ترجع الجواهر مرة واحدة")

    print("== 13) فشل فهرس مالي يوقف الصرف ==")
    A._INDEX_FAILURES.append("ledger_dedupe")
    try:
        before9 = await gems(db, "u9@x.com")
        try:
            await A.admin_gems("u9@x.com", A.GemsIn(
                delta=100, idempotency_key="blocked-1"), dict(admin))
            ok(False, "صرف مع فهرس فاشل")
        except Exception as e:
            ok(e.status_code == 503, "فشل فهرس مالي يوقف الشحن بـ503")
        await A._reconcile_73()
        ok(await gems(db, "u9@x.com") == before9,
           "المصالحة ما تصرفش بصمت مع فهرس مالي فاشل")
    finally:
        A._INDEX_FAILURES.remove("ledger_dedupe")

    print("== إضافي: فهرس قديم وفشل إدخال وسباقات أخرى ==")
    # فهرس sparse قديم بنفس الاسم يتشال ويتعمل partial
    db2 = AsyncMongoMockClient()["iqra2"]
    await db2.ledger.create_index(
        [("username", 1), ("idempotency_key", 1)],
        unique=True, sparse=True, name="username_idempotency")
    await A._ensure_index(
        db2.ledger, [("username", 1), ("idempotency_key", 1)],
        {"unique": True, "name": "username_idempotency",
         "partialFilterExpression":
             {"idempotency_key": {"$type": "string"}}})
    await db2.ledger.insert_one({"username": "a@x.com", "delta": 1})
    await db2.ledger.insert_one({"username": "a@x.com", "delta": 2})
    info = await db2.ledger.index_information()
    ok("partialFilterExpression" in info["username_idempotency"],
       "فهرس sparse قديم اتبدل بـpartial بلا تصادم قيود بلا مفتاح")
    # فشل إدخال تبرع قبل الخصم: الجواهر ما تضيعش والإعادة تنجح مرة
    u9 = await db.users.find_one({"_id": "u9@x.com"})
    before9 = u9["gems"]
    # انقطاع بعد إنشاء الوثيقة وقبل الخصم/التفعيل
    orig_activate = A._activate_donation
    calls = {"n": 0}
    async def failing_activate(doc):
        calls["n"] += 1
        if calls["n"] == 1:
            raise RuntimeError("crash before debit")
        return await orig_activate(doc)
    A._activate_donation = failing_activate
    try:
        try:
            await A.donate_program(A.ProgramDonationIn(
                amount_gems=5000, anonymous=False,
                idempotency_key="don-insert-fail"), dict(u9))
        except RuntimeError:
            pass
    finally:
        A._activate_donation = orig_activate
    ok(await gems(db, "u9@x.com") == before9,
       "انقطاع تبرع قبل الخصم ما يضيّعش جواهر")
    await A.donate_program(A.ProgramDonationIn(
        amount_gems=5000, anonymous=False,
        idempotency_key="don-insert-fail"), dict(u9))
    ok(await gems(db, "u9@x.com") == before9 - 5000,
       "إعادة تبرع بعد انقطاع تخصم مرة واحدة")
    # سحب متوازي لنفس المستخدم: واحد بس والخاسر يرجع له خصمه
    await db.users.update_one({"_id": "u15@x.com"},
                              {"$set": {"gems": 100000}})
    u15 = await db.users.find_one({"_id": "u15@x.com"})
    results = await asyncio.gather(*[
        A.withdraw(A.WithdrawIn(phone="01012345678",
                                amount_gems=25000), dict(u15))
        for _ in range(5)], return_exceptions=True)
    pend = await db.withdrawals.count_documents(
        {"username": "u15@x.com", "status": "pending"})
    ok(pend == 1 and await gems(db, "u15@x.com") == 75000,
       "سحب متوازي: طلب معلق واحد وخصم واحد")
    # إشعار جلسة متابعة متوازي مرة واحدة
    await A.set_follow(A.FollowIn(target="u15@x.com", follow=True),
                       dict(await db.users.find_one({"_id": "u14@x.com"})))
    sess = {"username": "u15@x.com", "from_surah": 1, "from_ayah": 1,
            "to_surah": 1, "to_ayah": 7, "ayahs": 7,
            "started_at": A.now() - timedelta(minutes=20),
            "last_progress_at": A.now() - timedelta(minutes=11),
            "notified": False}
    res = await db.follow_sessions.insert_one(sess)
    sess["_id"] = res.inserted_id
    settings = await A.get_settings()
    await asyncio.gather(*[A._close_follow_session(dict(sess), settings)
                           for _ in range(10)])
    notifs = await db.broadcasts.count_documents(
        {"kind": "follow_session_done", "target_username": "u14@x.com"})
    ok(notifs == 1, "إغلاق جلسة متابعة متوازي إشعار واحد")
    # قيد قديم بلا بادئة sys: ما يتصرفش تاني
    before14 = await gems(db, "u14@x.com")
    paid = await A._credit_once(
        "daily_task:u14@x.com:2000-01-01:daily_login", "u14@x.com",
        1000, {"type": "daily_task_reward", "created_at": A.now()})
    paid2 = await A._credit_once(
        "daily_task:u14@x.com:2000-01-01:daily_login", "u14@x.com",
        1000, {"type": "daily_task_reward", "created_at": A.now()})
    ok(paid and not paid2
       and await gems(db, "u14@x.com") == before14 + 1000,
       "صرف بمفتاح نظام مكرر مرة واحدة")
    await db.ledger.insert_one({
        "username": "u14@x.com", "delta": 500, "type": "admin",
        "dedupe_key": "legacy-key-1",
        "idempotency_key": "legacy-key-1", "applied": True,
        "created_at": A.now()})
    before14 = await gems(db, "u14@x.com")
    paid3 = await A._credit_once(
        "legacy-key-1", "u14@x.com", 500,
        {"type": "admin", "created_at": A.now()})
    ok(not paid3 and await gems(db, "u14@x.com") == before14,
       "قيد قديم بلا بادئة ما يتصرفش تاني بعد الإصلاح")


    print(f"\nALL PASS: {PASS} checks")

asyncio.run(main())
