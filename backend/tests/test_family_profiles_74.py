"""اختبارات الحسابات العائلية بنفس الجيميل ونفس التليفون (1.0.74)
على قاعدة وهمية: منحة الأدمن الحقيقي بس لشخص محدد بحد إجمالي
2..100,000 شامل الرئيسي برقم حر يكتبه الأدمن، إنشاء إضافي مستقل من الرئيسي بس، تبديل
بتوكن جديد بلا دخول جوجل، تجميد فوري عند سحب المنحة/تقليل
الحد/حظر الرئيسي، حد صارم تحت طلبات متوازية، الرئيسي ما
يتحذفش وعنده إضافيين، والإضافي ما يمنحش صلاحية ولا يبقى
أدمن/مشرف.
تشغيل: ~/workspace/tools/venv/bin/python tests/test_family_profiles_74.py
لا يلمس أي خادم حي ولا قاعدة حقيقية ولا ينشر حاجة."""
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

async def seed(db, email, admin=False, mod=False, perms=None,
               user_id=1, gems=0, device=None):
    device = device or f"dev-{email}"
    doc = {"_id": email, "username": email, "email": email,
           "user_id": user_id, "display_name": email.split("@")[0],
           "name": email.split("@")[0], "gems": gems, "total_gems": 0,
           "reading_xp_gems": 0, "level_bonus": 0,
           "position": {"surah": 1, "ayah": 1, "khatma": 1},
           "settings": {"theme": "dark", "shape": "emerald",
                        "reciter": "alafasy"},
           "banned": False, "ban_reason": "", "is_admin": admin,
           "is_moderator": mod, "permissions": perms or [],
           "account_epoch": "epoch1", "bound_device": device,
           "device_ids": [device], "created_at": A.now() - timedelta(days=30),
           "last_seen": A.now(), "last_open_at": A.now(), "nonce": None}
    await db.users.insert_one(doc)
    return doc

def tok(username, device, epoch="epoch1"):
    return A.make_token(username, device, epoch)

async def main():
    from httpx import AsyncClient, ASGITransport
    db = AsyncMongoMockClient()["iqra"]
    A.db = db
    await db.settings.insert_one({"_id": "app"})
    await db.settings.insert_one(
        {"_id": "google_reset_1_0_36", "done_at": A.now()})
    await seed(db, "admin@x.com", admin=True, user_id=1)
    A.ADMIN_EMAIL = "admin@x.com"
    await seed(db, "mod@x.com", mod=True,
               perms=["users", "multi_accounts"], user_id=2)
    dad = await seed(db, "dad@x.com", user_id=3, gems=50000)
    await seed(db, "other@x.com", user_id=4)
    await db.counters.insert_one({"_id": "user_seq", "seq": 4})
    A.app.user_middleware = []
    A.app.middleware_stack = A.app.build_middleware_stack()
    await A.startup()

    def H(token):
        return {"Authorization": f"Bearer {token}"}
    admin_h = H(tok("admin@x.com", "dev-admin@x.com"))
    mod_h = H(tok("mod@x.com", "dev-mod@x.com"))
    dad_tok = tok("dad@x.com", "dev-dad@x.com")
    dad_h = H(dad_tok)
    other_h = H(tok("other@x.com", "dev-other@x.com"))

    async with AsyncClient(transport=ASGITransport(app=A.app),
                           base_url="http://t") as c:
        print("== المنحة: أدمن حقيقي بس وحد برقم حر ==")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "ابني"})
        ok(r.status_code == 403, "إنشاء بلا منحة يترفض")
        r = await c.get("/api/me/family-profiles", headers=dad_h)
        ok(r.status_code == 200
           and r.json()["family_profile_enabled"] is False
           and len(r.json()["accounts"]) == 1
           and r.json()["can_create"] is False,
           "القائمة قبل المنحة: الرئيسي بس وبلا إنشاء")
        r = await c.put("/api/admin/users/dad@x.com/family-profiles",
                        headers=mod_h,
                        json={"expected_user_id": 3, "enabled": True,
                              "limit": 3})
        ok(r.status_code == 403, "المشرف ما يمنحش حسابات عائلية")
        r = await c.put("/api/admin/users/dad@x.com/family-profiles",
                        headers=dad_h,
                        json={"expected_user_id": 3, "enabled": True,
                              "limit": 3})
        ok(r.status_code == 403, "المستخدم ما يمنحش نفسه")
        for bad in (1, 100001, None):
            r = await c.put("/api/admin/users/dad@x.com/family-profiles",
                            headers=admin_h,
                            json={"expected_user_id": 3, "enabled": True,
                                  "limit": bad})
            ok(r.status_code == 422, f"حد {bad} يترفض (لازم 2..100,000)")
        r = await c.put("/api/admin/users/dad@x.com/family-profiles",
                        headers=admin_h,
                        json={"expected_user_id": 99, "enabled": True,
                              "limit": 2})
        ok(r.status_code == 409, "expected_user_id غلط يترفض")
        r = await c.put("/api/admin/users/3/family-profiles",
                        headers=admin_h,
                        json={"expected_user_id": 3, "enabled": True,
                              "limit": 2})
        ok(r.status_code == 200
           and r.json()["family_profile_enabled"] is True
           and r.json()["family_profile_limit"] == 2
           and r.json()["can_create"] is True,
           "الأدمن يفعّل بحد 2 شامل الرئيسي (بالID)")
        r = await c.get("/api/me", headers=dad_h)
        ok(r.json()["family_profile_enabled"] is True
           and r.json()["family_profile_limit"] == 2
           and r.json()["family_is_main"] is True
           and r.json()["is_family_profile"] is False,
           "حقول العيلة في /api/me للرئيسي")
        r = await c.get("/api/admin/users/dad@x.com", headers=admin_h)
        ok(r.json()["family_profiles"]["family_profile_limit"] == 2,
           "حالة العيلة في تفاصيل المستخدم عند الأدمن")

        print("== إنشاء إضافي مستقل والحد الصارم ==")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "ابني الكبير",
                               "idempotency_key": "create-1"})
        ok(r.status_code == 200, "إنشاء حساب إضافي بالاسم")
        kid = r.json()["account"]
        ok(kid["user_id"] == 5 and kid["is_family_profile"] is True
           and kid["family_slot"] == 2 and kid["gems"] == 0
           and kid["email"] == "dad@x.com"
           and kid["username"] == "dad@x.com~family2",
           "الإضافي: ID مستقل وخانة 2 وجواهر صفر ونفس الجيميل")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "ابني الكبير",
                               "idempotency_key": "create-1"})
        ok(r.status_code == 200 and r.json()["duplicate"] is True
           and r.json()["account"]["user_id"] == 5,
           "إعادة نفس مفتاح الإنشاء ترجّع نفس الحساب بلا خانة جديدة")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "بنتى"})
        ok(r.status_code == 422, "تجاوز حد 2 يترفض")
        ok(await db.users.count_documents(
            {"family_owner": "dad@x.com"}) == 1,
           "إضافي واحد بس في القاعدة عند حد 2")

        print("== التبديل بتوكن جديد واستقلال الحساب ==")
        r = await c.post("/api/me/family-profiles/switch", headers=dad_h,
                         json={"user_id": 4})
        ok(r.status_code == 404, "التبديل لحساب بره العيلة يترفض")
        r = await c.post("/api/me/family-profiles/switch", headers=dad_h,
                         json={"user_id": kid["user_id"]})
        ok(r.status_code == 200 and r.json()["token"],
           "التبديل للإضافي يرجّع token جديد بلا دخول جوجل")
        kid_tok = r.json()["token"]
        kid_h = H(kid_tok)
        ok(r.json()["user"]["user_id"] == 5
           and r.json()["user"]["is_family_profile"] is True
           and r.json()["user"]["is_admin"] is False,
           "رد التبديل هوية الإضافي ومش أدمن")
        r = await c.get("/api/me", headers=kid_h)
        ok(r.json()["display_name"] == "ابني الكبير"
           and r.json()["gems"] == 0
           and r.json()["family_profile_enabled"] is True,
           "/api/me بالتوكن الجديد هو الإضافي")
        # استقلال: اسم وموضع وجواهر الإضافي ما تلمسش الرئيسي
        r = await c.put("/api/me/name", headers=kid_h,
                        json={"name": "يوسف"})
        ok(r.status_code == 200, "الإضافي يغيّر اسمه بنفسه")
        r = await c.post("/api/reading/sync-position", headers=kid_h,
                         json={"surah": 2, "ayah": 5, "khatma": 1})
        ok(r.status_code == 200, "الإضافي موضعه يتحرك لوحده")
        r = await c.post("/api/admin/users/5/gems", headers=admin_h,
                         json={"delta": 7000, "reason": "test"})
        ok(r.status_code == 200, "الأدمن يزوّد جواهر الإضافي بالID")
        dad_doc = await db.users.find_one({"_id": "dad@x.com"})
        kid_doc = await db.users.find_one({"_id": kid["username"]})
        ok(dad_doc["gems"] == 50000
           and dad_doc["position"] == {"surah": 1, "ayah": 1, "khatma": 1}
           and dad_doc["display_name"] == "dad"
           and kid_doc["gems"] == 7000
           and kid_doc["position"]["surah"] == 2
           and kid_doc["display_name"] == "يوسف",
           "جواهر وموضع واسم الرئيسي والإضافي مستقلين تمامًا")
        r = await c.get("/api/me/family-profiles", headers=kid_h)
        accounts = r.json()["accounts"]
        ok(len(accounts) == 2
           and accounts[0]["is_main"] is True
           and accounts[1]["is_current"] is True
           and accounts[1]["gems"] == 7000,
           "القائمة من الإضافي: الرئيسي أولًا والحالي معلّم")

        print("== الإضافي ما يمنحش ولا يبقى أدمن/مشرف ==")
        r = await c.post("/api/me/family-profiles", headers=kid_h,
                         json={"name": "أخوه"})
        ok(r.status_code == 403, "الإنشاء من الإضافي يترفض (الرئيسي بس)")
        r = await c.put("/api/admin/users/other@x.com/family-profiles",
                        headers=kid_h,
                        json={"expected_user_id": 4, "enabled": True,
                              "limit": 4})
        ok(r.status_code == 403, "الإضافي ما يمنحش صلاحية لحد")
        r = await c.get("/api/admin/users", headers=kid_h)
        ok(r.status_code == 403, "الإضافي بره منطقة الأدمن")
        r = await c.post("/api/admin/users/5/moderator", headers=admin_h,
                         json={"is_moderator": True,
                               "permissions": ["users"]})
        ok(r.status_code == 422, "الإضافي ما يبقاش مشرف")
        r = await c.put(f"/api/admin/users/5/family-profiles",
                        headers=admin_h,
                        json={"expected_user_id": 5, "enabled": True,
                              "limit": 4})
        ok(r.status_code == 422, "المنحة ما تتحطش على الإضافي نفسه")
        # حتى لو اتكتبت علامة أدمن في مستند الإضافي بأي طريق
        await db.users.update_one({"_id": kid["username"]},
                                  {"$set": {"is_admin": True,
                                            "is_moderator": True,
                                            "permissions": ["users"]}})
        r = await c.get("/api/admin/users", headers=kid_h)
        ok(r.status_code == 403,
           "علامة أدمن مزروعة في الإضافي ما تشتغلش")
        r = await c.get("/api/me", headers=kid_h)
        ok(r.json()["is_admin"] is False
           and r.json()["permissions"] == [],
           "عرض الإضافي دايمًا مش أدمن وبلا صلاحيات")
        await db.users.update_one({"_id": kid["username"]},
                                  {"$set": {"is_admin": False,
                                            "is_moderator": False,
                                            "permissions": []}})

        print("== رفع الحد وطلبات إنشاء متوازية ==")
        r = await c.put("/api/admin/users/dad@x.com/family-profiles",
                        headers=admin_h,
                        json={"expected_user_id": 3, "enabled": True,
                              "limit": 4})
        ok(r.status_code == 200, "الأدمن يرفع الحد لـ4")
        # 8 طلبات متوازية والمتاح خانتين بس: اتنين ينجحوا بالظبط
        results = await asyncio.gather(*[
            c.post("/api/me/family-profiles", headers=dad_h,
                   json={"name": f"طفل {i}",
                         "idempotency_key": f"burst-{i}"})
            for i in range(8)])
        codes = [x.status_code for x in results]
        ok(codes.count(200) == 2 and codes.count(422) == 6,
           f"توازي الإنشاء: نجاحين و6 رفض حد ({codes})")
        extras = await db.users.find(
            {"family_owner": "dad@x.com"}).to_list(10)
        ok(len(extras) == 3
           and sorted(e["family_slot"] for e in extras) == [2, 3, 4]
           and len({e["user_id"] for e in extras}) == 3,
           "إجمالي العيلة 4 بالرئيسي وخانات 2..4 بلا تكرار")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "خامس"})
        ok(r.status_code == 422, "الخامس فوق حد 4 يترفض")
        r = await c.put("/api/admin/users/dad@x.com/family-profiles",
                        headers=admin_h,
                        json={"expected_user_id": 3, "enabled": True,
                              "limit": 10})
        ok(r.status_code == 200
           and r.json()["family_profile_limit"] == 10,
           "الأدمن يكتب حد حر 10 براحته")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "خامس"})
        ok(r.status_code == 200
           and r.json()["account"]["family_slot"] == 5
           and len(r.json()["accounts"]) == 5,
           "الخامس يتعمل بعد رفع الحد الحر وخانته 5 والقائمة كاملة")

        print("== تقليل الحد وتعطيل المنحة يجمّد فورًا ==")
        slot4 = [e for e in extras if e["family_slot"] == 4][0]
        r = await c.post("/api/me/family-profiles/switch", headers=dad_h,
                         json={"username": slot4["_id"]})
        slot4_h = H(r.json()["token"])
        r = await c.get("/api/me", headers=slot4_h)
        ok(r.status_code == 200, "خانة 4 شغالة عند حد 4")
        await c.put("/api/admin/users/dad@x.com/family-profiles",
                    headers=admin_h,
                    json={"expected_user_id": 3, "enabled": True,
                          "limit": 3})
        r = await c.get("/api/me", headers=slot4_h)
        ok(r.status_code == 401, "تقليل الحد لـ3 يجمّد خانة 4 فورًا")
        r = await c.post("/api/me/family-profiles/switch", headers=dad_h,
                         json={"user_id": slot4["user_id"]})
        ok(r.status_code == 403, "التبديل لخانة بره الحد يترفض")
        r = await c.get("/api/me", headers=kid_h)
        ok(r.status_code == 200, "خانة 2 جوه الحد تفضل شغالة")
        await c.put("/api/admin/users/dad@x.com/family-profiles",
                    headers=admin_h,
                    json={"expected_user_id": 3, "enabled": False})
        r = await c.get("/api/me", headers=kid_h)
        ok(r.status_code == 401, "تعطيل المنحة يجمّد كل الإضافيين فورًا")
        r = await c.post("/api/me/family-profiles/switch", headers=dad_h,
                         json={"user_id": 5})
        ok(r.status_code == 403, "التبديل والمنحة مقفولة يترفض")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "جديد"})
        ok(r.status_code == 403, "الإنشاء والمنحة مقفولة يترفض")
        r = await c.get("/api/me", headers=dad_h)
        ok(r.status_code == 200
           and r.json()["family_profile_enabled"] is False
           and r.json()["family_profile_limit"] == 3,
           "الرئيسي شغال والحد محفوظ بعد التعطيل")
        await c.put("/api/admin/users/dad@x.com/family-profiles",
                    headers=admin_h,
                    json={"expected_user_id": 3, "enabled": True,
                          "limit": 10})
        r = await c.get("/api/me", headers=kid_h)
        ok(r.status_code == 200 and r.json()["gems"] == 7000,
           "إعادة التفعيل ترجّع الإضافي ببياناته زي ما كانت")

        print("== حظر: الإضافي لوحده والرئيسي يجمّد الكل ==")
        r = await c.post("/api/admin/users/5/ban", headers=admin_h,
                         json={"banned": True, "ban_reason": "test"})
        ok(r.status_code == 200, "الأدمن يحظر الإضافي لوحده")
        r = await c.post("/api/me/family-profiles/switch", headers=kid_h,
                         json={"user_id": 3})
        ok(r.status_code == 200,
           "المحظور الإضافي يقدر يبدّل راجعًا للرئيسي")
        r = await c.get("/api/me", headers=dad_h)
        ok(r.status_code == 200, "حظر الإضافي ما يلمسش الرئيسي")
        await c.post("/api/admin/users/5/ban", headers=admin_h,
                     json={"banned": False})
        await c.post("/api/admin/users/dad@x.com/ban", headers=admin_h,
                     json={"banned": True, "ban_reason": "test"})
        r = await c.get("/api/me", headers=kid_h)
        ok(r.status_code == 401, "حظر الرئيسي يجمّد إضافيينه فورًا")
        await c.post("/api/admin/users/dad@x.com/ban", headers=admin_h,
                     json={"banned": False})

        print("== جهاز الرئيسي وبوابة حسابات الجهاز ==")
        # الإضافيين مربوطين بنفس جهاز الرئيسي فما يقفلوش دخوله
        # بحد حساب واحد للجهاز
        sponsor = await A._device_login_gate("dad@x.com", "dev-dad@x.com")
        ok(True, "بوابة الجهاز تسمح للرئيسي رغم إضافيينه على جهازه")
        # نقل الرئيسي لجهاز تاني ينقل الإضافيين معاه بمفتاحه
        await db.users.update_one(
            {"_id": "dad@x.com"},
            {"$set": {"bound_device": "dev-new",
                      "device_ids": ["dev-new"],
                      "device_public_key": "PUBKEY"}})
        await A._sync_family_device_binding("dad@x.com", "dev-new",
                                            "PUBKEY")
        kid_doc = await db.users.find_one({"_id": kid["username"]})
        ok(kid_doc["bound_device"] == "dev-new"
           and kid_doc["device_public_key"] == "PUBKEY",
           "الإضافي يمشي مع جهاز الرئيسي ومفتاح توقيعه")
        r = await c.get("/api/me", headers=kid_h)
        ok(r.status_code == 401, "توكن الجهاز القديم يقف بعد النقل")
        dad_h = H(tok("dad@x.com", "dev-new"))
        r = await c.post("/api/me/family-profiles/switch", headers=dad_h,
                         json={"user_id": 5})
        ok(r.status_code == 200, "التبديل شغال على الجهاز الجديد")
        kid_h = H(r.json()["token"])

        print("== الحذف: الرئيسي محمي والإضافي من الأدمن بس ==")
        r = await c.post("/api/admin/users/dad@x.com/delete-user",
                         headers=admin_h,
                         json={"confirm_email": "dad@x.com",
                               "expected_user_id": 3})
        ok(r.status_code == 422,
           "الرئيسي ما يتحذفش ولسه عنده حسابات إضافية")
        ok(await db.users.find_one({"_id": "dad@x.com"}) is not None,
           "الرئيسي لسه موجود بعد رفض الحذف")
        slot3 = await db.users.find_one(
            {"family_owner": "dad@x.com", "family_slot": 3})
        r = await c.post(
            f"/api/admin/users/{slot3['user_id']}/delete-user",
            headers=admin_h,
            json={"confirm_email": "other@x.com",
                  "expected_user_id": slot3["user_id"]})
        ok(r.status_code == 422, "حذف إضافي بتأكيد بريد غلط يترفض")
        r = await c.post(
            f"/api/admin/users/{slot3['user_id']}/delete-user",
            headers=admin_h,
            json={"confirm_email": "dad@x.com",
                  "expected_user_id": slot3["user_id"]})
        ok(r.status_code == 200
           and r.json()["deleted_username"] == slot3["_id"],
           "الأدمن يحذف إضافي ببريد رئيسيه وID الإضافي")
        ok(await db.users.find_one({"_id": slot3["_id"]}) is None,
           "الإضافي المحذوف اختفى وخانته اتحررت")
        r = await c.post("/api/me/family-profiles", headers=dad_h,
                         json={"name": "بديل"})
        ok(r.status_code == 200
           and r.json()["account"]["family_slot"] == 3
           and r.json()["account"]["user_id"] != slot3["user_id"],
           "خانة المحذوف تتعاد بحساب جديد وID جديد ما يتكررش")

        print("== نسخة الخادم ثابتة ==")
        r = await c.get("/api/config")
        ok(r.json()["version"] == "1.0.74"
           and r.json()["supported_versions"] == ["1.0.74"],
           "الإصدار يفضل 1.0.74 من غير تغيير رقم")

    print(f"\nALL PASS ({PASS})")

asyncio.run(main())
