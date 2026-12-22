// محاكاة سيناريو أحمد: 250 جوهرة، كسب 50 بقوا 300، خروج ودخول،
// ورد خادم أقدم من الكسب. المنطق منسوخ من app.js/AppState.kt بعد
// إصلاح 1.0.9: المعروض = مؤكد الخادم + جواهر المعلقة، وحارس نسخة
// يمنع ردًا أقدم من إنقاص المعروض، والنقص المشروع (سحب) يُطبق.
"use strict";
let failures = 0;
const eq = (name, got, want) => {
  const ok = got === want;
  if (!ok) failures++;
  console.log(`${ok ? "PASS" : "FAIL"} ${name}: got=${got} want=${want}`);
};

// --- نموذج الحالة كما في الكود ---
function makeClient(server) {
  return {
    server,               // {gems, total} على الخادم
    pending: [],          // correct_letters لكل إتمام معلق
    displayed: server.gems,
    displayedTotal: server.total,
    gemsVersion: 0,
    pendingDelta() { return this.pending.reduce((a, b) => a + b, 0); },
    // queueCompletion/localAdvance: كسب محلي فوري + حفظ
    earn(letters) {
      this.pending.push(letters);
      this.displayed += letters;
      this.displayedTotal += letters;
      this.gemsVersion++;
    },
    // flush: الخادم يؤكد المعلقة واحدة واحدة
    flushOne() {
      const letters = this.pending.shift();
      this.server.gems += letters;
      this.server.total += letters;
      // applyCompleteResponse: مؤكد + معلقة باقية
      this.displayed = this.server.gems + this.pendingDelta();
      this.displayedTotal = this.server.total + this.pendingDelta();
      this.gemsVersion++;
    },
    // refreshMe: مزامنة الأول، ثم قراءة، وحارس نسخة ضد الرد الأقدم
    refresh({ staleServerGems = null, earnDuring = 0 } = {}) {
      while (this.pending.length) this.flushOne();
      const v0 = this.gemsVersion;
      const localGems = this.displayed, localTotal = this.displayedTotal;
      const freshGems = staleServerGems ?? this.server.gems;
      const freshTotal = staleServerGems ?? this.server.total;
      if (earnDuring) this.earn(earnDuring); // كسب أثناء الطلب
      let cand = freshGems + this.pendingDelta();
      let candTotal = freshTotal + this.pendingDelta();
      if (this.gemsVersion !== v0) {
        // المحلي وقت التطبيق (شامل كسب أثناء الطلب) لا وقت الطلب
        cand = Math.max(cand, this.displayed);
        candTotal = Math.max(candTotal, this.displayedTotal);
      }
      this.displayed = cand;
      this.displayedTotal = candTotal;
    },
    // إعادة فتح: المعروض من الكاش المحفوظ commit/localStorage
    reopen(cachedDisplayed) { this.displayed = cachedDisplayed; },
  };
}

// سيناريو أحمد حرفيًا
{
  const c = makeClient({ gems: 250, total: 250 });
  eq("start", c.displayed, 250);
  c.earn(50);
  eq("after earn 50", c.displayed, 300);
  const cached = c.displayed; // محفوظ فورًا على القرص
  c.reopen(cached);           // خرج ودخل قبل المزامنة
  eq("reopen before sync", c.displayed, 300);
  c.refresh();                // مزامنة ثم قراءة خادم
  eq("after refresh+sync", c.displayed, 300);
  eq("server", c.server.gems, 300);
  c.refresh();
  eq("second refresh stable", c.displayed, 300);
}
// رد خادم أقدم وصل بعد كسب أثناء الطلب: لا رجوع للخلف
{
  const c = makeClient({ gems: 300, total: 300 });
  c.refresh({ staleServerGems: 250, earnDuring: 19 });
  eq("stale reply + earn during", c.displayed, 319);
  c.refresh();
  eq("then sync settles", c.displayed, 319);
}
// آيتان معلقتان: تأكيد الأولى لا ينقص العدد
{
  const c = makeClient({ gems: 250, total: 250 });
  c.earn(19); c.earn(31);
  eq("two pending", c.displayed, 300);
  c.flushOne();
  eq("first confirmed, second pending", c.displayed, 300);
  c.flushOne();
  eq("both confirmed", c.displayed, 300);
}
// نقص مشروع: سحب 25,000 في تحديث هادئ يُطبق (الخادم مرجع)
{
  const c = makeClient({ gems: 30000, total: 30000 });
  c.server.gems -= 25000; // السحب اتخصم على الخادم
  c.refresh();
  eq("withdraw applied", c.displayed, 5000);
  eq("total untouched by withdraw", c.displayedTotal, 30000);
}
// كاش قديم بلا علامة: معلقة تُضاف مرة واحدة عند الفتح
{
  const cachedOld = 250, pending = [50];
  const displayed = cachedOld + pending.reduce((a, b) => a + b, 0);
  eq("old cache + pending once", displayed, 300);
}

console.log(failures ? `\n${failures} FAILURES` : "\nALL PASS");
process.exit(failures ? 1 : 0);
