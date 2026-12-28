import asyncio, os, sys
os.environ.setdefault("JWT_SECRET","test-secret-only"); os.environ.pop("MONGODB_URI",None)
sys.path.insert(0, os.path.join(os.path.dirname(__file__),".."))
import app as A
from mongomock_motor import AsyncMongoMockClient
from datetime import datetime, timedelta, timezone
PASS=0
def ok(c,l):
 global PASS; assert c,l; PASS+=1; print(" ok",PASS,l)
async def main():
 base=datetime(2026,12,28,12,tzinfo=timezone.utc)
 normal=[{"delta":100,"created_at":base+timedelta(seconds=i*30),"duration_ms":9000+i*137,"accuracy":0.95} for i in range(30)]
 ok(A._trust_from_rows(normal)["trust_percent"]>=85,"normal reader high trust")
 script=[{"delta":500,"created_at":base+timedelta(seconds=i*20),"duration_ms":60000,"accuracy":1.0} for i in range(25)]
 t=A._trust_from_rows(script); ok(t["trust_percent"]<=35 and t["trust_best_15min_gems"]>=10000,"script burst low trust by server receipt")
 ok(A._trust_from_rows([])["trust_percent"]==0,"no reading zero")
 db=AsyncMongoMockClient()["iqra"]; A.db=db
 await db.users.insert_one({"_id":"a@x.com","gems":700})
 await db.ledger.insert_many([
  {"username":"a@x.com","delta":100,"type":"reading","surah":1,"ayah":1,"khatma":1,"applied":True,"created_at":base},
  {"username":"a@x.com","delta":100,"type":"reading","surah":1,"ayah":1,"khatma":1,"applied":True,"created_at":base},
  {"username":"a@x.com","delta":1000,"type":"daily_task_reward","applied":True,"created_at":base},
  {"username":"a@x.com","delta":500,"type":"gem_distribution","applied":True,"created_at":base},
  {"username":"a@x.com","delta":-300,"type":"withdraw_hold","applied":True,"created_at":base}])
 await db.ledger_monthly_summaries.insert_one({"_id":"s1","username":"a@x.com","status":"active","type":"reading","reading_total_gems":200})
 b=await A._gem_breakdown("a@x.com")
 ok(b["reading_gems"]==300 and b["tasks_gems"]==1000 and b["rewards_gems"]==500,"breakdown categories deduped+summary")
 ok(b["balance_gems"]==700 and b["collected_gems"]==1800,"balance and collected")
 print(f"PASS {PASS}")
asyncio.run(main())
