"""ترتيب حفظ ومراجعة: يوم/أسبوع/شهر بلا تكرار صفوف.

تشغيل: ~/workspace/tools/venv/bin/python tests/test_memorization_board_periods_74.py
"""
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

async def main():
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    await db.settings.insert_one({"_id": "app"})
    A.invalidate_settings_cache()
    settings = await A.get_settings()
    now = A.now()
    for i, email in enumerate(["a@x.com", "b@x.com"]):
        await db.users.insert_one({
            "_id": email, "username": email, "email": email,
            "display_name": email, "gems": 0, "total_gems": 0,
            "reading_xp_gems": 0, "level_bonus": 0, "banned": False,
            "is_admin": False, "permissions": []})
    # تفاح النهاردة ومن 3 أيام ومن 20 يوم، مع أحداث كتير لنفس الشخص
    events = []
    for i in range(5):
        events.append({"event_id": f"a-today-{i}", "username": "a@x.com",
                       "status": "accepted", "received_at": now})
    for i in range(3):
        events.append({"event_id": f"a-week-{i}", "username": "a@x.com",
                       "status": "accepted",
                       "received_at": now - timedelta(days=3)})
    for i in range(2):
        events.append({"event_id": f"b-month-{i}", "username": "b@x.com",
                       "status": "accepted",
                       "received_at": now - timedelta(days=20)})
    await db.memorization_apple_events.insert_many(events)
    user = await db.users.find_one({"_id": "a@x.com"})
    for period in ("daily", "weekly", "monthly"):
        board = await A._leaderboard_board(
            "memorization", period, user, settings)
        usernames = [r["username"] for r in board["items"]]
        ok(len(usernames) == len(set(usernames)),
           f"{period}: صف واحد لكل مستخدم بلا تكرار")
        ok(board["period"] == period, f"{period}: الفترة صح")
        ranks = [r["rank"] for r in board["items"]]
        ok(ranks == list(range(1, len(ranks) + 1)),
           f"{period}: أرقام تسلسلية بلا تكرار")
    monthly = await A._leaderboard_board(
        "memorization", "monthly", user, settings)
    a_row = next(r for r in monthly["items"]
                 if r["username"] == "a@x.com")
    # الشهر الحالي ممكن يبدأ بعد بعض أحداث 3 أيام لو أول الشهر
    ok(a_row["apples"] >= 5, "شهري: تفاح النهاردة محسوب")
    print(f"ALL PASS ({PASS})")

asyncio.run(main())
