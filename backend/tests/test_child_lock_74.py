"""اختبارات قفل الأطفال ولوحة القفل في الأدمن (1.0.74) على قاعدة
وهمية: حفظ كلمة السر، عرضها للأدمن الحقيقي بس، قفل/فتح/تغيير/
تعطيل/إزالة عن بُعد، وإن كلمة السر ما تتسجلش في لوج.
تشغيل: ~/workspace/tools/venv/bin/python tests/test_child_lock_74.py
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

async def seed(db, email, admin=False, mod=False, perms=None, user_id=1):
    device = f"dev-{email}"
    doc = {"_id": email, "username": email, "email": email,
           "user_id": user_id, "display_name": email.split("@")[0],
           "name": email.split("@")[0], "gems": 0, "total_gems": 0,
           "reading_xp_gems": 0, "level_bonus": 0,
           "position": {"surah": 1, "ayah": 1, "khatma": 1},
           "settings": {}, "banned": False, "ban_reason": "",
           "is_admin": admin, "is_moderator": mod,
           "permissions": perms or [], "account_epoch": "epoch1",
           "bound_device": device, "device_ids": [device],
           "created_at": A.now() - timedelta(days=30),
           "last_seen": A.now(), "last_open_at": A.now(), "nonce": None}
    await db.users.insert_one(doc)
    return doc

def tok(email):
    return A.make_token(email, f"dev-{email}", "epoch1")

async def main():
    from httpx import AsyncClient, ASGITransport
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    await db.settings.insert_one({"_id": "app"})
    await db.settings.insert_one(
        {"_id": "google_reset_1_0_36", "done_at": A.now()})
    admin = await seed(db, "admin@x.com", admin=True, user_id=1)
    A.ADMIN_EMAIL = "admin@x.com"
    mod = await seed(db, "mod@x.com", mod=True, perms=["users"], user_id=2)
    user = await seed(db, "kid@x.com", user_id=3)
    other = await seed(db, "other@x.com", user_id=4)
    A.app.user_middleware = []
    A.app.middleware_stack = A.app.build_middleware_stack()
    await A.startup()

    def H(email):
        return {"Authorization": f"Bearer {tok(email)}"}

    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        # المستخدم يعيّن كلمة السر وتتحفظ في حسابه
        r = await c.put("/api/me/child-lock-pin", headers=H("kid@x.com"),
                        json={"pin": "123456", "pin_version": 0})
        ok(r.status_code == 200, "حفظ كلمة سر القفل")
        r = await c.put("/api/me/child-lock-pin", headers=H("kid@x.com"),
                        json={"pin": "12345", "pin_version": 0})
        ok(r.status_code == 422, "كلمة سر أقل من 6 أرقام تترفض")

        # الأدمن الحقيقي يشوفها في التفاصيل، المشرف لا
        r = await c.get("/api/admin/users/kid@x.com", headers=H("admin@x.com"))
        ok(r.status_code == 200 and r.json().get("child_lock_pin") == "123456",
           "الأدمن يشوف كلمة السر الحالية في التفاصيل")
        r = await c.get("/api/admin/users/other@x.com", headers=H("admin@x.com"))
        ok(r.json().get("child_lock_pin") == "",
           "مستخدم ما كتبش: كلمة السر فاضية عند الأدمن")
        r = await c.get("/api/admin/users/kid@x.com", headers=H("mod@x.com"))
        ok(r.status_code == 200 and "child_lock_pin" not in r.json(),
           "المشرف ما يشوفش كلمة السر")

        # المشرف ما يقدرش يستعمل لوحة القفل
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("mod@x.com"), json={"action": "lock"})
        ok(r.status_code == 403, "لوحة القفل للأدمن الحقيقي بس")

        # قفل عن بُعد يوصل في الاستطلاع
        r = await c.post("/api/admin/users/3/child-lock",
                         headers=H("admin@x.com"), json={"action": "lock"})
        ok(r.status_code == 200 and r.json()["child_lock_remote_locked"] is True,
           "الأدمن يقفل على المستخدم بالID")
        r = await c.get("/api/poll", headers=H("kid@x.com"))
        cl = r.json()["me"]["child_lock"]
        ok(cl["remote_locked"] is True and cl["remote_version"] == 1
           and cl["pin"] == "123456" and not cl["disabled"],
           "أمر القفل وكلمة السر يوصلوا جهاز صاحب الحساب في الاستطلاع")

        # الجهاز يبلّغ التنفيذ والأدمن يشوفه
        r = await c.put("/api/me/child-lock-state", headers=H("kid@x.com"),
                        json={"locked": True, "has_pin": True,
                              "disabled": False, "pin_version": 0,
                              "remote_version": 1})
        ok(r.status_code == 200, "الجهاز يبلّغ حالة القفل")
        r = await c.get("/api/admin/users/kid@x.com", headers=H("admin@x.com"))
        ok(r.json().get("child_lock_device_locked") is True,
           "الأدمن يشوف القفل مقفول فعلًا على تليفون المستخدم")

        # فتح عن بُعد
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("admin@x.com"), json={"action": "unlock"})
        ok(r.json()["child_lock_remote_locked"] is False, "الأدمن يفتح القفل")

        # تغيير كلمة السر من الأدمن، ومزامنة قديمة ما تدوسش عليها
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("admin@x.com"),
                         json={"action": "set_pin", "pin": "654321"})
        ok(r.json()["child_lock_pin"] == "654321", "الأدمن يغيّر كلمة السر")
        r = await c.put("/api/me/child-lock-pin", headers=H("kid@x.com"),
                        json={"pin": "123456", "pin_version": 0})
        doc = await db.users.find_one({"_id": "kid@x.com"})
        ok(doc["child_lock_pin"] == "654321",
           "مزامنة قديمة من الجهاز ما تدوسش على تغيير الأدمن")
        r = await c.get("/api/poll", headers=H("kid@x.com"))
        cl = r.json()["me"]["child_lock"]
        ok(cl["pin"] == "654321" and cl["pin_version"] == 1,
           "كلمة السر الجديدة توصل الجهاز بنسخة أحدث")

        # تعطيل لشخص محدد ثم تشغيل
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("admin@x.com"), json={"action": "disable"})
        ok(r.json()["child_lock_disabled"] is True
           and r.json()["child_lock_remote_locked"] is False,
           "تعطيل القفل لشخص محدد يفك القفل")
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("admin@x.com"), json={"action": "enable"})
        ok(r.json()["child_lock_disabled"] is False, "تشغيل القفل تاني")

        # شيل القفل خالص
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("admin@x.com"), json={"action": "remove"})
        ok(r.json()["child_lock_pin"] == ""
           and r.json()["child_lock_remote_locked"] is False,
           "شيل القفل خالص يمسح كلمة السر ويفك القفل")
        r = await c.get("/api/poll", headers=H("kid@x.com"))
        cl = r.json()["me"]["child_lock"]
        ok(cl["pin"] == "" and cl["pin_version"] == 2,
           "الإزالة توصل الجهاز فتتمسح كلمة السر منه")

        # إجراء غلط وكلمة سر غلط
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("admin@x.com"), json={"action": "bogus"})
        ok(r.status_code == 422, "إجراء قفل مجهول يترفض")
        r = await c.post("/api/admin/users/kid@x.com/child-lock",
                         headers=H("admin@x.com"),
                         json={"action": "set_pin", "pin": "12ab56"})
        ok(r.status_code == 422, "كلمة سر فيها حروف تترفض")

        # كلمة السر ما ظهرتش في أي لوج
        logs = await db.user_log.find({}).to_list(100)
        blob = str(logs)
        ok(any(r.get("kind") == "admin_child_lock" for r in logs)
           and "123456" not in blob and "654321" not in blob,
           "لوج إجراءات القفل موجود وكلمة السر ما اتسجلتش فيه")
        # ولا في الرد العام/الترتيب
        r = await c.get("/api/users/kid@x.com/public-profile",
                        headers=H("other@x.com"))
        ok("child_lock" not in r.text and "654321" not in r.text,
           "كلمة السر مش في الملف العام")

    print(f"\nPASS {PASS} checks")

asyncio.run(main())
