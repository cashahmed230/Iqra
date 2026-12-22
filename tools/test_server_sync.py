"""اختبار نقاط مزامنة الموضع في الخادم بقاعدة وهمية في الذاكرة.
التشغيل: PYTHONPATH=/tmp/iqra-deps python3 tools/test_server_sync.py
(الاعتماديات: fastapi motor pydantic httpx — نفس requirements + httpx للاختبار)"""
import copy
import os
import sys
from pathlib import Path

os.environ.setdefault("JWT_SECRET", "test-secret")
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "backend"))
import app as iqra  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402


def match(doc, filt):
    for k, v in filt.items():
        if k == "$or":
            if not any(match(doc, sub) for sub in v):
                return False
            continue
        cur = doc
        for part in k.split("."):
            if not isinstance(cur, dict) or part not in cur:
                cur = None
                break
            cur = cur[part]
        if isinstance(v, dict) and "$exists" in v:
            if (cur is not None) != v["$exists"]:
                return False
        elif cur != v:
            return False
    return True


class Result:
    def __init__(self, modified=0):
        self.modified_count = modified


class Collection:
    def __init__(self):
        self.docs = []

    async def create_index(self, *a, **k):
        return "idx"

    async def find_one(self, filt):
        for d in self.docs:
            if match(d, filt):
                return copy.deepcopy(d)
        return None

    async def insert_one(self, doc):
        self.docs.append(copy.deepcopy(doc))
        return Result(1)

    async def update_one(self, filt, update, upsert=False):
        for d in self.docs:
            if match(d, filt):
                for k, v in update.get("$set", {}).items():
                    cur = d
                    parts = k.split(".")
                    for part in parts[:-1]:
                        cur = cur.setdefault(part, {})
                    cur[parts[-1]] = copy.deepcopy(v)
                for k, v in update.get("$inc", {}).items():
                    d[k] = d.get(k, 0) + v
                return Result(1)
        if upsert:
            doc = {}
            for k, v in update.get("$set", {}).items():
                doc[k] = copy.deepcopy(v)
            self.docs.append(doc)
            return Result(1)
        return Result(0)

    def aggregate(self, pipeline):
        coll = self

        class Cursor:
            async def to_list(self, n):
                rows = [d for d in coll.docs
                        if d.get("type") == "reading" and d.get("delta", 0) > 0]
                return [{"_id": None, "sum": sum(d["delta"] for d in rows)}] if rows else []
        return Cursor()


class FakeDB:
    name = "iqra"

    def __init__(self):
        self.users = Collection()
        self.ledger = Collection()
        self.settings = Collection()
        self.withdrawals = Collection()
        self.broadcast_reads = Collection()
        self.broadcasts = Collection()

    async def command(self, cmd):
        return {"ok": 1}


iqra.db = FakeDB()
iqra.db.users.docs.append({
    "_id": "ahmed", "username": "ahmed", "password_hash": "x",
    "gems": 0, "total_gems": 0,
    "position": {"surah": 2, "ayah": 3, "khatma": 1},
    "settings": {"theme": "light", "shape": "classic", "reciter": "alafasy"},
    "banned": False, "is_admin": False, "device_ids": [], "nonce": None,
})
H = {"Authorization": "Bearer " + iqra.make_token("ahmed")}
passed = 0


def ok(name, cond):
    global passed
    assert cond, name
    passed += 1
    print("PASS", name)


with TestClient(iqra.app) as c:
    r = c.post("/api/reading/sync-position", headers=H,
               json={"surah": 2, "ayah": 6, "khatma": 1})
    ok("مزامنة للأمام تتقدم بالموضع", r.status_code == 200 and
       r.json() == {"position": {"surah": 2, "ayah": 6, "khatma": 1}, "advanced": True})
    r = c.post("/api/reading/sync-position", headers=H,
               json={"surah": 2, "ayah": 3, "khatma": 1})
    ok("مزامنة للخلف لا ترجع بالموضع", r.status_code == 200 and
       r.json()["position"]["ayah"] == 6 and r.json()["advanced"] is False)
    r = c.post("/api/reading/sync-position", headers=H,
               json={"surah": 2, "ayah": 999, "khatma": 1})
    ok("موضع غير صحيح يُرفض", r.status_code == 422)
    r = c.post("/api/reading/sync-position", headers=H,
               json={"surah": 2, "ayah": 6, "khatma": 3})
    ok("قفزة أبعد من ختمة تُرفض والموضع ثابت", r.status_code == 409 and
       iqra.db.users.docs[0]["position"]["ayah"] == 6)
    ok("المزامنة بلا جواهر", iqra.db.users.docs[0]["gems"] == 0 and
       not iqra.db.ledger.docs)

    r = c.get("/api/reading/passage", headers=H)
    body = r.json()
    ok("صفحة الموضع الحالي تحتوي آية 6 ومؤشرها عليها",
       r.status_code == 200 and body["position"]["ayah"] == 6 and
       body["items"][body["start_index"]]["ayah"] == 6)
    last = body["items"][-1]
    nxt = iqra.next_position({"surah": last["surah"], "ayah": last["ayah"], "khatma": 1})
    r = c.get("/api/reading/passage", headers=H,
              params={"surah": nxt["surah"], "ayah": nxt["ayah"], "khatma": 1})
    body2 = r.json()
    ok("تجهيز الصفحة التالية بباراميتر لا يغيّر موضع المستخدم",
       r.status_code == 200 and
       body2["items"][body2["start_index"]]["ayah"] == nxt["ayah"] and
       iqra.db.users.docs[0]["position"]["ayah"] == 6)
    r = c.get("/api/reading/passage", headers=H, params={"surah": 2, "ayah": 999})
    ok("صفحة بموضع غير صحيح تُرفض", r.status_code == 422)

    r = c.get("/api/reading/next", headers=H)
    nonce = r.json()["nonce"]
    ok("next عند الموضع المزامَن", r.json()["ayah"] == 6)
    r = c.post("/api/reading/complete", headers=H, json={
        "nonce": nonce, "surah": 2, "ayah": 6, "accuracy": 1,
        "duration_ms": 6000, "correct_letters": 47,
        "idempotency_key": "test-1", "device_id": "web-test"})
    ok("إتمام بعد المزامنة يمنح الجواهر ويتقدم", r.status_code == 200 and
       r.json()["awarded"] == 47 and r.json()["next"]["ayah"] == 7)
    r = c.get("/api/me", headers=H)
    ok("me يعكس الموضع المتقدم", r.json()["position"]["ayah"] == 7)

print(f"\nALL PASS ({passed})")
