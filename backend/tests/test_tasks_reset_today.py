"""اختبارات تصفير مهام النهاردة (POST /api/admin/tasks/reset-today)
على قاعدة وهمية: صلاحية، تقدم قبل/بعد، streak، سباق وتكرار.
تشغيل: ~/workspace/tools/venv/bin/python tests/test_tasks_reset_today.py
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

async def seed(db, email, gems=0, admin=False, mod=False, perms=None,
               user_id=None, **kw):
    device = f"dev-{email}"
    doc = {"_id": email, "username": email, "email": email,
           "user_id": user_id or abs(hash(email)) % 900000 + 1000,
           "display_name": email.split("@")[0],
           "name": email.split("@")[0], "gems": gems,
           "total_gems": 0, "reading_xp_gems": 0, "level_bonus": 0,
           "position": {"surah": 1, "ayah": 1, "khatma": 1},
           "settings": {}, "banned": False, "ban_reason": "",
           "is_admin": admin, "is_moderator": mod,
           "permissions": perms or [], "account_epoch": "epoch1",
           "bound_device": device, "device_ids": [device],
           "created_at": A.now() - timedelta(days=30),
           "last_seen": A.now(), "last_open_at": A.now(), "nonce": None}
    doc.update(kw)
    await db.users.insert_one(doc)
    return doc

def tok(email):
    return A.make_token(email, f"dev-{email}", "epoch1")

async def gems(db, email):
    return (await db.users.find_one({"_id": email}))["gems"]

async def add_reading_page(db, email, at, tag):
    await db.ledger.insert_one({
        "username": email, "delta": 10, "type": "reading",
        "surah": 1, "ayah": 1, "khatma": 1, "page_fraction": 1.0,
        "idempotency_key": f"seed-read-{tag}", "created_at": at})

async def add_apple_page(db, email, at, tag):
    # آيات الفاتحة السبع = صفحة حفظ واحدة تقريبًا
    for ayah in range(1, 8):
        await db.memorization_apple_events.insert_one({
            "event_id": f"apple-{tag}-{ayah}",
            "dedupe_key": f"apple-{tag}-{ayah}",
            "username": email, "status": "accepted",
            "surah": 1, "ayah": ayah, "received_at": at})

async def claim_err(fn):
    try:
        await fn
        return None
    except Exception as e:
        return getattr(e, "detail", None)

async def main():
    from httpx import AsyncClient, ASGITransport
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    await db.settings.insert_one({"_id": "app"})
    await db.settings.insert_one(
        {"_id": "google_reset_1_0_36", "done_at": A.now()})
    admin = await seed(db, "admin@x.com", admin=True, user_id=1)
    A.ADMIN_EMAIL = "admin@x.com"
    mod = await seed(db, "mod@x.com", mod=True,
                     perms=["daily_tasks"], user_id=2)
    mod_other = await seed(db, "mod2@x.com", mod=True,
                           perms=["memorization"], user_id=3)
    claimed = await seed(db, "claimed@x.com", gems=5000, user_id=4)
    fresh_u = await seed(db, "fresh@x.com", gems=5000, user_id=5)
    streak_u = await seed(db, "streak@x.com", gems=5000, user_id=6)
    race_u = await seed(db, "race@x.com", gems=5000, user_id=7)
    A.app.user_middleware = []
    A.app.middleware_stack = A.app.build_middleware_stack()
    await A.startup()
    ok(not A._INDEX_FAILURES, "كل الفهارس اتعملت بلا فشل")

    # سلسلة تسجيل 7 أيام بمكافآت متدرجة لفحص streak
    settings = await A.get_settings()
    defs = [dict(d) for d in settings["daily_tasks_definitions"]]
    for d in defs:
        if d["id"] == "daily_login":
            d.update(sequence_enabled=True, sequence_days=7,
                     sequence_rewards=[100, 200, 300, 400, 500, 600, 700],
                     sequence_reset_on_miss=True, sequence_repeat=True)
    await db.settings.update_one(
        {"_id": "app"}, {"$set": {"daily_tasks_definitions": defs}})
    A.invalidate_settings_cache()
    settings = await A.get_settings()
    _, _, base_key = A._task_period_bounds(settings)
    yesterday = (A.now().astimezone(A.CAIRO).date()
                 - timedelta(days=1)).isoformat()
    await db.users.update_one({"_id": "streak@x.com"}, {"$set": {
        "daily_task_streaks": {"daily_login": {
            "next_day": 4, "last_claimed_day": 3,
            "last_period_key": yesterday,
            "last_period_start_ms": 0}}}})

    def H(email):
        return {"Authorization": f"Bearer {tok(email)}"}

    print("== قبل التصفير: استلام وتقدم ==")
    t0 = A.now() - timedelta(minutes=5)
    for email, tag in (("claimed@x.com", "c1"), ("fresh@x.com", "f1")):
        await add_reading_page(db, email, t0, tag)
        await add_apple_page(db, email, t0, tag)
    u = await db.users.find_one({"_id": "claimed@x.com"})
    r = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=base_key,
                                 idempotency_key="c-login-1"), dict(u))
    ok(r["reward_gems"] == 100, "تسجيل قبل التصفير: يوم سلسلة 1 = 100")
    r = await A.claim_daily_task(
        "read_1_page", A.ClaimIn(period_key=base_key,
                                 idempotency_key="c-read-1"), dict(u))
    ok(r["reward_gems"] == 1000, "صفحة قراءة قبل التصفير = 1000")
    r = await A.claim_memorization_task(
        "memorize_1_page", A.ClaimIn(period_key=base_key,
                                     idempotency_key="c-mem-1"), dict(u))
    ok(r["reward_gems"] == 1000, "صفحة حفظ قبل التصفير = 1000")
    u = await db.users.find_one({"_id": "streak@x.com"})
    r = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=base_key,
                                 idempotency_key="s-login-1"), dict(u))
    ok(r["reward_gems"] == 400, "سلسلة مستمرة: يوم 4 = 400")
    gems_before = {e: await gems(db, e) for e in
                   ("claimed@x.com", "fresh@x.com", "streak@x.com")}
    reading_before = await db.ledger.count_documents({"type": "reading"})
    claims_before = (await db.daily_task_claims.count_documents({})
                     + await db.memorization_task_claims.count_documents({}))

    print("== صلاحية التصفير ==")
    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        r = await c.post("/api/admin/tasks/reset-today",
                         headers=H("mod2@x.com"),
                         json={"idempotency_key": "nope-1"})
        ok(r.status_code == 403, "مشرف حفظ بلا daily_tasks يترفض HTTP")
        r = await c.post("/api/admin/tasks/reset-today",
                         headers=H("claimed@x.com"),
                         json={"idempotency_key": "nope-2"})
        ok(r.status_code == 403, "مستخدم عادي يترفض HTTP")
        r = await c.post("/api/admin/tasks/reset-today",
                         headers=H("mod@x.com"),
                         json={"idempotency_key": "reset-1"})
        ok(r.status_code == 200 and r.json()["reset_seq"] == 1
           and r.json()["daily_period_key"] == f"{base_key}#r1"
           and r.json()["memorization_period_key"] == f"{base_key}#r1",
           "مشرف daily_tasks يصفّر: seq=1 وهوية #r1 للقراءة والحفظ")
        reset_at = r.json()["reset_at"]
        r = await c.post("/api/admin/tasks/reset-today",
                         headers=H("mod@x.com"),
                         json={"idempotency_key": "reset-1"})
        ok(r.json()["duplicate"] is True and r.json()["reset_seq"] == 1,
           "إعادة نفس طلب التصفير duplicate بلا seq جديد")
    err = await claim_err(A.admin_reset_tasks_today(
        A.ResetTasksTodayIn(idempotency_key="nope-3"), dict(mod_other)))
    ok(err and "صلاحية" in str(err), "فحص صلاحية داخل الـendpoint نفسه")
    same_gems = True
    for e, g in gems_before.items():
        same_gems = same_gems and await gems(db, e) == g
    ok(same_gems,
       "التصفير ما مسّش جواهر حد")
    ok(await db.ledger.count_documents({"type": "reading"})
       == reading_before, "التصفير ما حذفش قيود قراءة (ترتيب سليم)")
    ok(await db.daily_task_claims.count_documents({}) \
       + await db.memorization_task_claims.count_documents({}) \
       == claims_before, "التصفير ما حذفش استلامات قديمة")
    cfg = await A.config()
    ok("daily_tasks_reset_epoch" not in cfg["settings"],
       "epoch التصفير مش ظاهر في config العام")
    await A.admin_put_settings(
        {"settings": {"daily_tasks_reset_epoch": {"seq": 999}}},
        dict(admin))
    ok((await A.get_settings(fresh=True))["daily_tasks_reset_epoch"]
       ["seq"] == 1, "حفظ الإعدادات ما يقدرش يزوّر epoch")

    print("== بعد التصفير: حالة صفرية واستلام مرة واحدة ==")
    settings = await A.get_settings(fresh=True)
    for email in ("claimed@x.com", "fresh@x.com"):
        u = await db.users.find_one({"_id": email})
        st = await A._daily_tasks_state(u, settings)
        ok(st["claimed_task_ids"] == [] and st["pages_read"] == 0
           and st["period_key"] == f"{base_key}#r1",
           f"حالة قراءة {email}: صفر تقدم وصفر استلام بعد التصفير")
        ms = await A._memorization_tasks_state(u, settings)
        ok(ms["claimed_task_ids"] == [] and ms["pages_read"] == 0
           and ms["period_key"] == f"{base_key}#r1",
           f"حالة حفظ {email}: صفر تقدم وصفر استلام بعد التصفير")
    u = await db.users.find_one({"_id": "claimed@x.com"})
    st = await A._daily_tasks_state(u, settings)
    ok(st["login_streak_day"] == 1,
       "عرض السلسلة بعد التصفير = نفس يوم ما قبل التصفير (1)")
    u = await db.users.find_one({"_id": "streak@x.com"})
    st = await A._daily_tasks_state(u, settings)
    ok(st["login_streak_day"] == 4,
       "عرض سلسلة streak بعد التصفير = 4 مش 5")
    # هوية قديمة stale بلا صرف
    g = await gems(db, "claimed@x.com")
    err = await claim_err(A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=base_key,
                                 idempotency_key="c-stale"), dict(u)))
    ok(err and err.get("error_code") == "stale_period"
       and await gems(db, "claimed@x.com") == g,
       "استلام بهوية ما قبل التصفير stale بلا صرف")
    err = await claim_err(A.claim_memorization_task(
        "memorize_1_page", A.ClaimIn(period_key=base_key,
                                     idempotency_key="c-stale-m"),
        dict(await db.users.find_one({"_id": "claimed@x.com"}))))
    ok(err and err.get("error_code") == "stale_period",
       "استلام حفظ بهوية قديمة stale")
    # تقدم ما قبل التصفير ما يفتحش صفحات
    u = await db.users.find_one({"_id": "claimed@x.com"})
    err = await claim_err(A.claim_daily_task(
        "read_1_page", A.ClaimIn(period_key=f"{base_key}#r1",
                                 idempotency_key="c-read-early"), dict(u)))
    ok(err and err.get("error_code") == "not_ready",
       "صفحة قبل التصفير ما تفتحش استلام بعد التصفير")
    err = await claim_err(A.claim_memorization_task(
        "memorize_1_page", A.ClaimIn(period_key=f"{base_key}#r1",
                                     idempotency_key="c-mem-early"),
        dict(u)))
    ok(err and err.get("error_code") == "not_ready",
       "حفظ قبل التصفير ما يفتحش استلام بعد التصفير")
    # تسجيل تاني بنفس يوم السلسلة، مرة واحدة
    r = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=f"{base_key}#r1",
                                 idempotency_key="c-login-2"), dict(u))
    ok(r["reward_gems"] == 100 and not r["duplicate"],
       "اللي استلم قبل التصفير يستلم تسجيل تاني بنفس مكافأة اليوم")
    r2 = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=f"{base_key}#r1",
                                 idempotency_key="c-login-3"), dict(u))
    ok(r2["duplicate"] and r2["reward_gems"] == 0
       and await gems(db, "claimed@x.com") == g + 100,
       "استلام تسجيل مكرر بعد التصفير بلا صرف تاني")
    keys = [d["dedupe_key"] async for d in db.ledger.find(
        {"username": "claimed@x.com", "type": "daily_task_reward",
         "task_id": "daily_login"})]
    ok(any(k.endswith(f":{base_key}:daily_login") for k in keys)
       and any(k.endswith(f":{base_key}#r1:daily_login") for k in keys),
       "مفاتيح صرف قبل/بعد التصفير مختلفة")
    # تقدم جديد بعد التصفير يفتح مرة واحدة
    after = A.now() + timedelta(seconds=2)
    await add_reading_page(db, "claimed@x.com", after, "c2")
    await add_apple_page(db, "claimed@x.com", after, "c2")
    r = await A.claim_daily_task(
        "read_1_page", A.ClaimIn(period_key=f"{base_key}#r1",
                                 idempotency_key="c-read-2"), dict(u))
    ok(r["reward_gems"] == 1000, "صفحة بعد التصفير تفتح استلامًا تانيًا")
    r = await A.claim_memorization_task(
        "memorize_1_page", A.ClaimIn(period_key=f"{base_key}#r1",
                                     idempotency_key="c-mem-2"), dict(u))
    ok(r["reward_gems"] == 1000, "حفظ بعد التصفير يفتح استلامًا تانيًا")
    # اللي ما استلمش أصلًا: تسجيله الأول بعد التصفير عادي
    u = await db.users.find_one({"_id": "fresh@x.com"})
    r = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=f"{base_key}#r1",
                                 idempotency_key="f-login-1"), dict(u))
    ok(r["reward_gems"] == 100, "اللي ما استلمش يستلم بعد التصفير عادي")
    # انقطاع صرف بعد التصفير: duplicate path يصرف بمفتاح #r1
    # رغم وجود صرف ما قبل التصفير (ما يتصادمش مع legacy)
    led = await db.ledger.find_one(
        {"dedupe_key": f"sys:daily_task:fresh@x.com:{base_key}#r1:"
                       "daily_login"})
    await db.ledger.delete_one({"_id": led["_id"]})
    await db.users.update_one({"_id": "fresh@x.com"},
                              {"$inc": {"gems": -100}})
    g = await gems(db, "fresh@x.com")
    r = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=f"{base_key}#r1",
                                 idempotency_key="f-login-2"), dict(u))
    ok(r["duplicate"] and await gems(db, "fresh@x.com") == g + 100,
       "مصالحة صرف #r1 ما تتصادمش مع صرف ما قبل التصفير")
    # streak: نفس اليوم تاني وnext_day ما يتقدمش مرتين
    u = await db.users.find_one({"_id": "streak@x.com"})
    r = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=f"{base_key}#r1",
                                 idempotency_key="s-login-2"), dict(u))
    doc = await db.users.find_one({"_id": "streak@x.com"})
    st_doc = doc["daily_task_streaks"]["daily_login"]
    ok(r["reward_gems"] == 400 and st_doc["next_day"] == 5
       and st_doc["last_period_key"] == f"{base_key}#r1",
       "streak بعد التصفير: نفس مكافأة يوم 4 وnext_day يفضل 5")

    print("== سباق استلام متوازي بعد تصفير ==")
    res = await A.admin_reset_tasks_today(
        A.ResetTasksTodayIn(idempotency_key="reset-2"), dict(admin))
    ok(res["reset_seq"] == 2
       and res["daily_period_key"] == f"{base_key}#r2",
       "تصفير تاني مقصود بمفتاح جديد seq=2")
    u = await db.users.find_one({"_id": "race@x.com"})
    g = await gems(db, "race@x.com")
    results = await asyncio.gather(*[
        A.claim_daily_task("daily_login",
                           A.ClaimIn(period_key=f"{base_key}#r2",
                                     idempotency_key=f"race-{i}"),
                           dict(u)) for i in range(30)])
    won = [x for x in results if not x["duplicate"]]
    ok(len(won) == 1 and await gems(db, "race@x.com") == g + 100,
       "30 استلام متوازي بعد التصفير يصرف مرة واحدة")

    print("== سباق تصفير متوازي ==")
    results = await asyncio.gather(*[
        A.admin_reset_tasks_today(
            A.ResetTasksTodayIn(idempotency_key="reset-race"), dict(admin))
        for _ in range(20)])
    ok(sum(1 for x in results if not x["duplicate"]) == 1
       and all(x["reset_seq"] == 3 for x in results),
       "20 تصفير متوازي بنفس المفتاح = seq واحد بس")
    results = await asyncio.gather(*[
        A.admin_reset_tasks_today(
            A.ResetTasksTodayIn(idempotency_key=f"reset-multi-{i}"),
            dict(admin)) for i in range(5)])
    seqs = sorted(x["reset_seq"] for x in results)
    ok(seqs == [4, 5, 6, 7, 8],
       "5 تصفيرات مقصودة بمفاتيح مختلفة = 5 seq متتالية بلا ضياع")
    u = await db.users.find_one({"_id": "race@x.com"})
    r = await A.claim_daily_task(
        "daily_login", A.ClaimIn(period_key=f"{base_key}#r8",
                                 idempotency_key="race-final"), dict(u))
    ok(r["reward_gems"] == 100 and not r["duplicate"],
       "استلام واحد في آخر عصر بعد تصفيرات متتالية")

    print("== سباق استلام × تصفير ==")
    # أ) تصفير أثناء حساب الجاهزية: الاستلام القديم يقف stale
    u = await db.users.find_one({"_id": "fresh@x.com"})
    await add_reading_page(db, "fresh@x.com",
                           A.now() + timedelta(seconds=2), "f2")
    orig_pages = A._pages_read_between
    fired = {}
    async def pages_with_reset(username, start, end):
        if not fired:
            fired["x"] = await A.admin_reset_tasks_today(
                A.ResetTasksTodayIn(idempotency_key="reset-mid-claim"),
                dict(admin))
        return await orig_pages(username, start, end)
    A._pages_read_between = pages_with_reset
    g = await gems(db, "fresh@x.com")
    try:
        err = await claim_err(A.claim_daily_task(
            "read_1_page", A.ClaimIn(idempotency_key="f-read-race"),
            dict(u)))
    finally:
        A._pages_read_between = orig_pages
    ok(err and err.get("error_code") == "stale_period"
       and await gems(db, "fresh@x.com") == g
       and await db.daily_task_claims.count_documents(
           {"username": "fresh@x.com", "task_id": "read_1_page"}) == 0,
       "تصفير أثناء الاستلام: stale بلا قفل ولا صرف قديم")
    # ب) تصفير بين قفل الاستلام والصرف: القفل يتشال وstale
    u = await db.users.find_one({"_id": "race@x.com"})
    # حقن التصفير بين فحص ما قبل القفل وفحص ما بعده: أول نداء
    # للفحص يعدي، والتاني (بعد إدخال القفل) يصفّر الأول
    orig_assert = A._assert_tasks_epoch_unchanged
    calls = {"n": 0}
    async def assert_with_reset(seq):
        calls["n"] += 1
        if calls["n"] == 2:
            await A.admin_reset_tasks_today(
                A.ResetTasksTodayIn(idempotency_key="reset-after-lock"),
                dict(admin))
        return await orig_assert(seq)
    A._assert_tasks_epoch_unchanged = assert_with_reset
    g = await gems(db, "race@x.com")
    try:
        err = await claim_err(A.claim_daily_task(
            "daily_login", A.ClaimIn(idempotency_key="race-lock"),
            dict(u)))
    finally:
        A._assert_tasks_epoch_unchanged = orig_assert
    seq_now = (await A.get_settings(fresh=True))[
        "daily_tasks_reset_epoch"]["seq"]
    ok(err and err.get("error_code") == "stale_period"
       and await gems(db, "race@x.com") == g
       and await db.daily_task_claims.count_documents(
           {"username": "race@x.com",
            "period_key": f"{base_key}#r{seq_now - 1}"}) == 0,
       "تصفير بعد قفل الاستلام: القفل يتشال وبلا صرف")
    r = await A.claim_daily_task(
        "daily_login",
        A.ClaimIn(period_key=f"{base_key}#r{seq_now}",
                  idempotency_key="race-after"), dict(u))
    ok(r["reward_gems"] == 100 and not r["duplicate"],
       "بعد سباق التصفير الاستلام الجديد ينجح مرة واحدة")
    # نفس السباق لمهام الحفظ: قفل يتشال وبلا صرف
    await add_apple_page(db, "race@x.com",
                         A.now() + timedelta(seconds=2), "r1")
    calls = {"n": 0}
    async def assert_with_reset_m(seq):
        calls["n"] += 1
        if calls["n"] == 2:
            await A.admin_reset_tasks_today(
                A.ResetTasksTodayIn(
                    idempotency_key="reset-after-lock-m"), dict(admin))
        return await orig_assert(seq)
    A._assert_tasks_epoch_unchanged = assert_with_reset_m
    g = await gems(db, "race@x.com")
    try:
        err = await claim_err(A.claim_memorization_task(
            "memorize_1_page", A.ClaimIn(idempotency_key="race-lock-m"),
            dict(u)))
    finally:
        A._assert_tasks_epoch_unchanged = orig_assert
    ok(err and err.get("error_code") == "stale_period"
       and await gems(db, "race@x.com") == g
       and await db.memorization_task_claims.count_documents(
           {"username": "race@x.com"}) == 0,
       "تصفير بعد قفل استلام حفظ: القفل يتشال وبلا صرف")

    print("== حدود الفترة وبكرة ==")
    settings = await A.get_settings(fresh=True)
    tomorrow = A.now() + timedelta(days=1)
    _, _, _, pk, bk, _, rat = A._daily_task_period(settings, at=tomorrow)
    ok(pk == bk and rat is None and "#r" not in pk,
       "بكرة هوية الفترة طبيعية والتصفير يقف لوحده")
    fake = dict(settings)
    fake["daily_tasks_reset_epoch"] = {
        "seq": 9, "reset_at": A.now().isoformat(),
        "daily_base_period_key": yesterday,
        "memorization_base_period_key": base_key,
        "idempotency_key": "x", "reset_by": "admin@x.com"}
    ok(A._epoch_period(fake, "daily", base_key)[1] is None
       and A._epoch_period(fake, "memorization", base_key)[0]
       == f"{base_key}#r9",
       "قاعدتا القراءة والحفظ مستقلتان عند اختلاف حدود اليوم")
    # بكرة فعليًا بتقديم ساعة الخادم: streak يكمل ليوم 5
    real_now = A.now
    A.now = lambda: real_now() + timedelta(days=1)
    try:
        u = await db.users.find_one({"_id": "streak@x.com"})
        r = await A.claim_daily_task(
            "daily_login", A.ClaimIn(idempotency_key="s-tomorrow"),
            dict(u))
        ok(r["reward_gems"] == 500,
           "بكرة بعد يوم تصفير: السلسلة تكمل يوم 5 بلا كسر")
    finally:
        A.now = real_now
    # طلب بلا جسم = تصفير مقصود جديد
    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        r = await c.post("/api/admin/tasks/reset-today",
                         headers=H("admin@x.com"))
        ok(r.status_code == 200 and not r.json()["duplicate"],
           "تصفير بلا جسم يشتغل (كل طلب مقصود)")

    print(f"\nALL PASS: {PASS} checks")

asyncio.run(main())
