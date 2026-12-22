"use strict";
/* اختبار محاكاة نصية لبوابة القراءة وحفظ الموضع في الموقع (بلا متصفح).
   التشغيل: node tools/test_website_gate_position.js */
const fs = require("fs"), zlib = require("zlib"), assert = require("assert");
const src = fs.readFileSync(__dirname + "/../backend/static/app.js", "utf8");
const quran = JSON.parse(zlib.gunzipSync(
  fs.readFileSync(__dirname + "/../backend/data/quran.json.gz")));
let passed = 0;
const ok = (name, cond) => { assert(cond, name); passed++; console.log("PASS", name); };

/* ---- بوابة الكلمات ---- */
const trackerSrc = src.split("/*TRACKER-START*/")[1].split("/*TRACKER-END*/")[0];
eval(trackerSrc + ";globalThis.ReadingTracker=ReadingTracker;" +
     "globalThis.normalizeArabic=normalizeArabic;globalThis.wordMatch=wordMatch;");
function wordsFor(surah, from, to) {
  const words = [];
  quran.surahs[surah - 1].ayahs.slice(from - 1, to).forEach((a, ai) => {
    a.t.split(/\s+/).forEach(w => {
      const norm = normalizeArabic(w);
      if (norm) words.push({ norm, letters: norm.length, ayahIdx: ai, surah, ayah: from + ai });
    });
  });
  return words;
}
function run(surah, from, to, chunks, startAyahIdx = 0) {
  const words = wordsFor(surah, from, to);
  const tr = new ReadingTracker(words, startAyahIdx);
  const events = [];
  for (const c of chunks)
    events.push(...tr.feed(normalizeArabic(c).split(" ").filter(Boolean)));
  return { tr, words, events, cur: words[tr.pointer] || null };
}
const A3 = "الذين يؤمنون بالغيب ويقيمون الصلاة ومما رزقناهم ينفقون";
const A4 = "والذين يؤمنون بما أنزل إليك وما أنزل من قبلك وبالآخرة هم يوقنون";
const A5 = "أولئك على هدى من ربهم وأولئك هم المفلحون";
const A6 = "إن الذين كفروا سواء عليهم أأنذرتهم أم لم تنذرهم لا يؤمنون";
const A7 = "ختم الله على قلوبهم وعلى سمعهم وعلى أبصارهم غشاوة ولهم عذاب عظيم";

let r = run(2, 3, 7, [A3, A4, A5]);
ok("قراءة كاملة بالترتيب تتم كل آية", r.events.length === 3 && r.cur.ayah === 6);

r = run(2, 3, 7, [A3, "والذين يؤمنون بما أنزل إليك وما أنزل من قبلك", A5, A6, A7]);
ok("تخطي وبالآخرة هم يوقنون ثم التالي: صفر إتمام للآية ورجوع لأولها",
   r.events.length === 1 && r.cur.ayah === 4 && r.cur.norm === "والذين" && r.tr.blocked);

r = run(2, 3, 7, [A3, "والذين يؤمنون بما أنزل إليك وما أنزل من قبلك وبالآخرة", A5, A6]);
ok("تخطي هم يوقنون فقط: هم/يؤمنون اللاحقتان لا تمررانها",
   r.events.length === 1 && r.cur.ayah === 4 && r.cur.norm === "والذين");

r = run(2, 3, 7, [A3, "والذين يؤمنون بما أنزل إليك وما أنزل من قبلك", A5, A4, A5]);
ok("بعد التخطي إعادة الآية كاملة تتمها ثم التالية",
   r.events.length === 3 && r.cur.ayah === 6);

r = run(2, 3, 7, [A3, "والذين يؤمنون بما أنزل إليك وما أنزل من قبلك وبالآخرة هم", A5]);
ok("تخطي كلمة أخيرة واحدة: وقوف عندها بلا إتمام وبلا إعادة الآية",
   r.events.length === 1 && r.cur.norm === "يوقنون" && r.tr.blocked);
r = run(2, 3, 7, [A3, "والذين يؤمنون بما أنزل إليك وما أنزل من قبلك وبالآخرة هم", A5,
                   "يوقنون أولئك على", "هدى من ربهم وأولئك هم المفلحون"]);
ok("تصحيح الكلمة المتخطاة وما بعدها بالترتيب يكمل الآيتين",
   r.events.length === 3 && r.cur.ayah === 6);

r = run(2, 3, 7, ["الذين يؤمنون بالغيب", "ومما رزقناهم ينفقون", A4]);
ok("تخطي عبارة داخل الآية: رجوع لأولها وصفر إتمام",
   r.events.length === 0 && r.cur.ayah === 3 && r.cur.norm === "الذين");

r = run(2, 3, 7, [A3, "والذين يؤمنون بما أنزل إليك وما أنزل من قبلك وبالآخرة هم يؤمنون"]);
ok("يؤمنون مكان يوقنون لا تمر", r.events.length === 1 && r.cur.norm === "يوقنون");

ok("رسم إملائي/عثماني يمر: الصلاة/الصلوة والرحمان/الرحمن والسراط/الصراط",
   wordMatch(normalizeArabic("الصلاة"), normalizeArabic("ٱلصَّلَوٰةَ")) &&
   wordMatch(normalizeArabic("الرحمان"), normalizeArabic("ٱلرَّحْمَٰنِ")) &&
   wordMatch(normalizeArabic("السراط"), normalizeArabic("ٱلصِّرَٰطَ")));

r = run(1, 1, 7, ["بسم الله الرحمان الرحيم", "الحمد لله رب العالمين", "الرحمان الرحيم",
  "مالك يوم الدين", "اياك نعبد واياك نستعين", "اهدنا الصراط المستقيم",
  "صراط الذين انعمت عليهم غير المغضوب عليهم ولا الضالين"]);
ok("الفاتحة كاملة بصيغ تعرف شائعة تتم السبع آيات", r.events.length === 7);

r = run(2, 3, 7, ["الذين يؤمنون بالغيب اه ويقيمون الصلاة ومما رزقناهم ينفقون", A4]);
ok("تشويش قصير وسط القراءة لا يعطّل", r.events.length === 2);

r = run(2, 3, 7, ["الذين يؤمنون بالغيب", "كلام غريب تماما عن النص هنا", A3]);
ok("كلام واضح غلط يرجع الآية ثم إعادتها تتمها",
   r.events.length === 1 && r.cur.ayah === 4);

r = run(2, 3, 7, ["الذين يؤمنون بالغيب ويقيمون", A3]);
ok("إعادة اختيارية من أول الآية تُزامَن وتتم", r.events.length === 1 && r.cur.ayah === 4);

r = run(108, 1, 3, ["إنا أعطيناك الكوثر", "إن شانئك هو الأبتر"]);
ok("تخطي آية قصيرة كاملة: صفر إتمام لها ولما بعدها ورجوع لأولها",
   r.events.length === 1 && r.cur.ayah === 2);
r = run(108, 1, 3, ["إنا أعطيناك الكوثر", "إن شانئك هو الأبتر",
                     "فصل لربك وانحر", "إن شانئك هو الأبتر"]);
ok("إعادة الآية القصيرة المتخطاة تتمها وتتم ما بعدها", r.events.length === 3);

{
  const words = wordsFor(2, 3, 7);
  const tr = new ReadingTracker(words, 0);
  tr.feed(normalizeArabic(A3).split(" "));
  const before = tr.pointer;
  const sim = tr.simulate(normalizeArabic(A5).split(" "));
  ok("simulate لا يغيّر الحالة والقفز لا يتقدم في المحاكاة",
     tr.pointer === before && sim.pointer <= before);
}

/* ---- الموضع المحلي والمزامنة ---- */
const store = new Map();
globalThis.localStorage = {
  getItem: k => store.has(k) ? store.get(k) : null,
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: k => store.delete(k),
};
let me = { username: "ahmed", gems: 0, total_gems: 0, level: 0, level_gems: 10000,
           position: { surah: 2, ayah: 3, khatma: 1 }, settings: {} };
let token = "t";
const cacheGet = k => { try { return JSON.parse(localStorage.getItem("iqra_" + k)); } catch (e) { return null; } };
const cacheSet = (k, v) => { try { localStorage.setItem("iqra_" + k, JSON.stringify(v)); } catch (e) {} };
const deviceId = () => "web-test";
const posSrc = src.split("/* ---------- الموضع المحلي")[1].split("async function api")[0];
const flushSrc = src.split("/* ---------- مزامنة الإتمامات")[1]
                    .split("function passageCandidates")[0];
const chooseSrc = src.split("function passageCandidates")[1]
                     .split("/* تجهيز الصفحة التالية")[0];
/* eval واحد بنطاق واحد زي ملف الموقع نفسه (pendingGen مشترك) */
eval("/* الموضع المحلي" + posSrc + "/* مزامنة" + flushSrc +
     "function passageCandidates" + chooseSrc +
     ";globalThis.__pos={cmpPos,nextPosOf,localPos,saveLocalPos,mergePos,pendingQueue," +
     "queueCompletion,savePositionNow,passageImpliedPos,cachePassage,adjustCachedPassages};" +
     "globalThis.__flush=flushPending;globalThis.__sync=syncPositionToServer;" +
     "globalThis.__choose=choosePassage;globalThis.__candidates=passageCandidates;");
const P = globalThis.__pos;

ok("حفظ موضع أبعد ثم محاولة أقدم لا ترجع للخلف",
   P.saveLocalPos("ahmed", { surah: 2, ayah: 5, khatma: 1 }).ayah === 5 &&
   P.saveLocalPos("ahmed", { surah: 2, ayah: 3, khatma: 1 }).ayah === 5);
ok("دمج موضع خادم أقدم يبقي المحلي، وأبعد يتقدم",
   P.mergePos("ahmed", { surah: 2, ayah: 4, khatma: 1 }).ayah === 5 &&
   P.mergePos("ahmed", { surah: 2, ayah: 6, khatma: 1 }).ayah === 6);
ok("موضع مستخدم آخر منفصل", P.localPos("other") === null);

cacheSet("passage", { _username: "ahmed", page: 2, start_index: 0,
  position: { surah: 2, ayah: 6, khatma: 1 },
  items: [6, 7, 8].map(ayah => ({ surah: 2, ayah, khatma: 1 })) });
P.queueCompletion("ahmed", { surah: 2, ayah: 6, khatma: 1, accuracy: 1,
                              duration_ms: 5000, correct_letters: 47 });
ok("إتمام آية يحفظ الموضع التالي والقائمة ومؤشر الصفحة فورًا",
   P.localPos("ahmed").ayah === 7 && P.pendingQueue("ahmed").length === 1 &&
   cacheGet("passage").start_index === 1 && me.position.ayah === 7);

/* flushPending بمحاكاة خادم */
const session = { sessionGems: 0, passage: [] };
const fmt = n => String(n);
const $ = () => null;
const renderHeader = () => {};
const flyGems = (n, el, cb) => cb && cb();
const countUpGems = () => {};
const levelUpBurst = () => {};
const currentView = "reading";
const document = { querySelector: () => null, contains: () => false };
let serverPos = { surah: 2, ayah: 6, khatma: 1 };
let online = false;
const submitted = [];
async function api(path, opts = {}) {
  if (!online) throw new Error("offline");
  if (path === "/api/reading/next")
    return { ...serverPos, nonce: "n" + Math.random() };
  if (path === "/api/reading/sync-position") {
    if (P.cmpPos(opts.body, serverPos) > 0) serverPos = { ...opts.body };
    return { position: serverPos, advanced: true };
  }
  if (path === "/api/reading/complete") {
    assert(opts.body.surah === serverPos.surah && opts.body.ayah === serverPos.ayah,
           "complete must match server position");
    submitted.push(opts.body.ayah);
    serverPos = P.nextPosOf(serverPos);
    return { awarded: 10, gems: 10, total_gems: 10, level: 0, next: serverPos };
  }
  throw new Error("unexpected " + path);
}

(async () => {
  await globalThis.__flush("ahmed");
  ok("بلا نت: القائمة والموضع يفضلان محفوظين",
     P.pendingQueue("ahmed").length === 1 && P.localPos("ahmed").ayah === 7);
  P.queueCompletion("ahmed", { surah: 2, ayah: 7, khatma: 1, accuracy: 1,
                                duration_ms: 5000, correct_letters: 51 });
  ok("إتمام ثانٍ بلا نت يتقدم بالموضع المحلي لآية 8",
     P.localPos("ahmed").ayah === 8 && P.pendingQueue("ahmed").length === 2);
  online = true;
  await globalThis.__flush("ahmed");
  ok("عودة النت: الإتمامات تُرسل بالترتيب والقائمة تفرغ والخادم يصل لموضعنا",
     submitted.join(",") === "6,7" && P.pendingQueue("ahmed").length === 0 &&
     serverPos.ayah === 8 && P.localPos("ahmed").ayah === 8);

  /* فجوة: موضع محلي أبعد بلا قائمة (إتمامات قديمة ضاعت) */
  P.savePositionNow("ahmed", { surah: 2, ayah: 10, khatma: 1 });
  await globalThis.__flush("ahmed");
  ok("فجوة موضع محلي تُزامَن للأمام بلا إرسال إتمامات وهمية",
     serverPos.ayah === 10 && submitted.join(",") === "6,7");
  const back = await globalThis.__sync("ahmed", { surah: 2, ayah: 3, khatma: 1 });
  ok("مزامنة للخلف لا ترجع بالخادم ولا بالمحلي",
     serverPos.ayah === 10 && P.localPos("ahmed").ayah === 10 && back.ayah === 10);

  const cand = [{ _username: "ahmed", start_index: 0,
                  items: [6, 7, 8].map(ayah => ({ surah: 2, ayah, khatma: 1 })) }];
  ok("اختيار صفحة مخزنة: تحتوي الموضع أو كلها مقروءة، لا صفحة قدام الموضع",
     globalThis.__choose(cand, { surah: 2, ayah: 7, khatma: 1 }).startIndex === 1 &&
     globalThis.__choose(cand, { surah: 2, ayah: 9, khatma: 1 }).startIndex === 3 &&
     globalThis.__choose(cand, { surah: 2, ayah: 5, khatma: 1 }) === null);

  console.log("\nALL PASS (" + passed + ")");
})().catch(e => { console.error(e); process.exit(1); });
