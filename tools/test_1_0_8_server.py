"""اختبارات 1.0.8 للخادم بقاعدة وهمية في الذاكرة (بلا Mongo حقيقي).
التشغيل: python3 tools/test_1_0_8_server.py
"""
import asyncio
import os
import sys
from datetime import timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "backend"))
os.environ.setdefault("JWT_SECRET", "test-only")
import app as srv  # noqa: E402
from fastapi import HTTPException  # noqa: E402

passed = 0


def ok(name, cond):
    global passed
    assert cond, name
    passed += 1
    print("PASS", name)


class Res:
    def __init__(self, modified=1, matched=1, inserted_id="x", deleted=1):
        self.modified_count = modified
        self.matched_count = matched
        self.inserted_id = inserted_id
        self.deleted_count = deleted


class Cursor:
    def __init__(self, rows):
        self.rows = rows

    def sort(self, *a):
        return self

    def limit(self, n):
        self.rows = self.rows[:n]
        return self

    async def to_list(self, n):
        return self.rows[:n]


def match(doc, q):
    for k, v in q.items():
        if k == "$or":
            if not any(match(doc, sub) for sub in v):
                return False
            continue
        cur = doc
        for part in k.split("."):
            cur = cur.get(part) if isinstance(cur, dict) else None
        if isinstance(v, dict):
            if "$gte" in v and not (cur is not None and cur >= v["$gte"]):
                return False
            if "$gt" in v and not (cur is not None and cur > v["$gt"]):
                return False
            if "$exists" in v and (cur is not None) != v["$exists"]:
                return False
        elif cur != v:
            return False
    return True


class Coll:
    def __init__(self):
        self.docs = []

    async def find_one(self, q):
        return next((d for d in self.docs if match(d, q)), None)

    def find(self, q=None):
        return Cursor([d for d in self.docs if match(d, q or {})])

    async def insert_one(self, doc):
        from bson import ObjectId
        doc.setdefault("_id", ObjectId())
        self.docs.append(doc)
        return Res(inserted_id=doc["_id"])

    async def update_one(self, q, upd, upsert=False):
        doc = await self.find_one(q)
        if doc is None:
            if not upsert:
                return Res(modified=0, matched=0)
            doc = dict(q)
            self.docs.append(doc)
        for k, v in upd.get("$set", {}).items():
            cur = doc
            parts = k.split(".")
            for part in parts[:-1]:
                cur = cur.setdefault(part, {})
            cur[parts[-1]] = v
        for k, v in upd.get("$inc", {}).items():
            doc[k] = doc.get(k, 0) + v
        for k, v in upd.get("$addToSet", {}).items():
            doc.setdefault(k, [])
            if v not in doc[k]:
                doc[k].append(v)
        for k, v in upd.get("$setOnInsert", {}).items():
            doc.setdefault(k, v)
        return Res()

    async def count_documents(self, q):
        return sum(1 for d in self.docs if match(d, q))

    def aggregate(self, pipeline):
        self.last_pipeline = pipeline
        self.all_pipelines = getattr(self, 'all_pipelines', []) + [pipeline]
        if any("$count" in stage for stage in pipeline):
            return Cursor([{"n": 0}])
        return Cursor(getattr(self, "agg_rows", []))

    async def create_index(self, *a, **k):
        return "idx"


class FakeDb:
    def __init__(self):
        self.users = Coll()
        self.ledger = Coll()
        self.withdrawals = Coll()
        self.broadcasts = Coll()
        self.broadcast_reads = Coll()
        self.settings = Coll()


def make_user(**kw):
    u = {"_id": "tester", "username": "tester", "gems": 0, "total_gems": 0,
         "position": {"surah": 1, "ayah": 1, "khatma": 1},
         "settings": {"theme": "light", "shape": "classic", "reciter": "alafasy"},
         "banned": False, "is_admin": False, "device_ids": ["dev-1"],
         "created_at": srv.now(), "nonce": {"value": "nonce-1", "surah": 1,
                                            "ayah": 1, "khatma": 1,
                                            "issued_at": srv.now()}}
    u.update(kw)
    return u


async def expect_http(coro, code, name):
    try:
        await coro
    except HTTPException as e:
        ok(name, e.status_code == code)
        return
    raise AssertionError(name + " (no HTTPException)")


async def main():
    srv.db = FakeDb()
    srv.invalidate_settings_cache()
    user = make_user()
    srv.db.users.docs.append(user)

    def body(**kw):
        b = dict(nonce="nonce-1", surah=1, ayah=1, accuracy=1.0,
                 duration_ms=5000, correct_letters=19,
                 idempotency_key="key-12345678", device_id="dev-1")
        b.update(kw)
        return srv.CompleteIn(**b)

    # دقة صفر: رفض بلا تقدم وبلا جواهر وبلا استهلاك nonce
    await expect_http(srv.reading_complete(body(accuracy=0), user), 422,
                      "accuracy zero rejected")
    ok("no progress/gems after accuracy reject",
       user["position"]["ayah"] == 1 and user["gems"] == 0
       and user["nonce"] is not None)
    # مدة مستحيلة
    await expect_http(srv.reading_complete(body(duration_ms=10), user), 422,
                      "impossible duration rejected")
    # جهاز ناقص/غير مسجل
    await expect_http(srv.reading_complete(body(device_id=""), user), 422,
                      "missing device rejected")
    await expect_http(srv.reading_complete(body(device_id="other"), user), 403,
                      "unregistered device rejected")
    # nonce منتهٍ
    user["nonce"]["issued_at"] = srv.now() - timedelta(hours=7)
    await expect_http(srv.reading_complete(body(), user), 409,
                      "expired nonce rejected")
    user["nonce"]["issued_at"] = srv.now()
    # إتمام شرعي يكسب ويتقدم
    res = await srv.reading_complete(body(), user)
    ok("valid complete awards and advances",
       res["awarded"] == 19 and user["gems"] == 19
       and user["position"]["ayah"] == 2)
    # idempotency: نفس المفتاح لا يكسب مرتين
    res2 = await srv.reading_complete(body(), user)
    ok("idempotent duplicate", res2.get("duplicate") is True and user["gems"] == 19)

    # قفزة sync أكبر من 100
    await expect_http(
        srv.reading_sync_position(srv.SyncPositionIn(surah=2, ayah=200), user),
        409, "sync jump >100 rejected")
    r = await srv.reading_sync_position(srv.SyncPositionIn(surah=1, ayah=7), user)
    ok("sync jump <=100 accepted", r["advanced"] is True)

    # سحب: غير مضاعف يُرفض، مضاعف يحفظ مبلغ الجنيه
    user["gems"] = 60000
    await expect_http(srv.withdraw(
        srv.WithdrawIn(phone="01000000000", amount_gems=26000), user),
        422, "withdraw non-multiple rejected")
    w = await srv.withdraw(
        srv.WithdrawIn(phone="01000000000", amount_gems=25000), user)
    ok("withdraw stores egp at request",
       w["withdrawal"]["egp"] == 5 and user["gems"] == 35000)

    # إعدادات أدمن: صفر/سالب/نوع غلط = 422 لا 500
    admin = make_user(_id="admin", username="admin", is_admin=True)
    await expect_http(srv.admin_put_settings(
        {"settings": {"gems_per_egp": 0}}, admin), 422, "settings zero rejected")
    await expect_http(srv.admin_put_settings(
        {"settings": {"level_gems": -5}}, admin), 422, "settings negative rejected")
    await expect_http(srv.admin_put_settings(
        {"settings": {"reading_enabled": "yes"}}, admin), 422,
        "settings wrong bool type rejected")
    out = await srv.admin_put_settings({"settings": {"daily_gem_cap": 40000}}, admin)
    ok("settings valid + cache invalidated",
       out["settings"]["daily_gem_cap"] == 40000)

    # إذاعة: رابط javascript يُرفض، قراءة غير موجودة 404
    await expect_http(srv.admin_create_broadcast(
        srv.BroadcastIn(body="hi", link_url="javascript:alert(1)"), admin),
        422, "broadcast javascript link rejected")
    from bson import ObjectId
    await expect_http(srv.broadcast_read(str(ObjectId()), user), 404,
                      "broadcast read nonexistent 404")

    # حظر يسري على نقاط المستخدم
    banned = make_user(_id="bad", username="bad", banned=True)
    await expect_http(srv.leaderboard("daily", banned), 403, "banned leaderboard 403")
    await expect_http(srv.broadcasts(banned), 403, "banned broadcasts 403")
    await expect_http(srv.change_password(
        srv.ChangePasswordIn(current_password="x", new_password="yyyyyy"), banned),
        403, "banned change-password 403")

    # ترتيب: خط الأنابيب يستبعد المحظورين ويفرز ثانويًا ويعدّ بـ$count
    srv.db.ledger.agg_rows = [{"_id": "tester", "gems": 19}]
    lb = await srv.leaderboard("daily", user)
    ok("leaderboard returns items+me", lb["items"][0]["username"] == "tester")
    pipe = str(srv.db.ledger.all_pipelines)
    ok("leaderboard pipeline has lookup/banned/count",
       "$lookup" in pipe and "banned" in pipe and "$count" in pipe)

    print(f"ALL PASS ({passed})")


asyncio.run(main())
