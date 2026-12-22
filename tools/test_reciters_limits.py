"""اختبار كتالوج القراء (14، 64kbps) وقبول المجلد/المعرف وحد 50 للإثباتات.
التشغيل: PYTHONPATH=/tmp/iqra-deps python3 tools/test_reciters_limits.py"""
import os, sys, copy
os.environ.setdefault("JWT_SECRET","test-secret")
sys.path.insert(0,"/home/hatch/workspace/iqra/backend")
sys.path.insert(0,"/home/hatch/workspace/iqra/tools")
# reuse fake DB classes by exec-ing test file header only
src=open("/home/hatch/workspace/iqra/tools/test_server_sync.py").read()
head=src.split("iqra.db = FakeDB()")[0]
exec(head)
iqra.db=FakeDB()
iqra.db.users.docs.append({"_id":"ahmed","username":"ahmed","password_hash":"x","gems":0,
 "total_gems":0,"position":{"surah":1,"ayah":1,"khatma":1},
 "settings":{"theme":"light","shape":"classic","reciter":"alafasy"},
 "banned":False,"is_admin":False,"device_ids":[],"nonce":None})
# 80 approved withdrawals -> public must cap 50 (fake find needs sort/limit: patch)
from datetime import datetime, timezone
for i in range(80):
    iqra.db.withdrawals.docs.append({"_id":i,"username":f"u{i}","amount_gems":25000,"status":"approved",
      "created_at":datetime.now(timezone.utc),"decided_at":datetime.now(timezone.utc)})
# fake Collection has no find(); endpoint uses find().sort().limit().to_list()
class Cur:
    def __init__(s,docs): s.docs=docs
    def sort(s,*a): return s
    def limit(s,n): s.docs=s.docs[:n]; return s
    async def to_list(s,n): return copy.deepcopy(s.docs[:n])
iqra.db.withdrawals.find=lambda filt: Cur([d for d in iqra.db.withdrawals.docs if match(d,filt)])
H={"Authorization":"Bearer "+iqra.make_token("ahmed")}
with TestClient(iqra.app) as c:
    cfg=c.get("/api/config").json()
    assert len(cfg["reciters"])==14, cfg["reciters"]
    assert cfg["reciters"][0]["folder"]=="Alafasy_64kbps"
    assert sum(cfg["ayah_counts"])==6236 and len(cfg["ayah_counts"])==114
    print("PASS config: 14 reciters, alafasy 64kbps, ayah_counts sum 6236")
    r=c.put("/api/me/settings",headers=H,json={"reciter":"Abu_Bakr_Ash-Shaatree_64kbps"})
    assert r.status_code==200 and r.json()["settings"]["reciter"]=="shatri", r.text
    print("PASS settings accepts android folder, stores id")
    r=c.put("/api/me/settings",headers=H,json={"reciter":"Alafasy_128kbps"})
    assert r.status_code==200 and r.json()["settings"]["reciter"]=="alafasy", r.text
    print("PASS settings accepts old hq folder")
    r=c.put("/api/me/settings",headers=H,json={"reciter":"nope"})
    assert r.status_code==422
    print("PASS settings rejects unknown reciter")
    r=c.get("/api/withdrawals/public")
    assert r.status_code==200 and len(r.json()["items"])==50, r.text[:200]
    print("PASS public withdrawals capped at 50 of 80")
print("ALL PASS")
