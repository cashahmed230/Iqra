"use strict";
/* اختبارات 1.0.8 للموقع: بسملة/قفز/سماع بمحاكاة نصية */
const fs = require("fs"), assert = require("assert");
const src = fs.readFileSync(__dirname + "/../backend/static/app.js", "utf8");
let passed = 0;
const ok = (n, c) => { assert(c, n); passed++; console.log("PASS", n); };
const trackerSrc = src.split("/*TRACKER-START*/")[1].split("/*TRACKER-END*/")[0];
eval(trackerSrc + ";globalThis.ReadingTracker=ReadingTracker;globalThis.normalizeArabic=normalizeArabic;");
const words = (list, surah, ayah) => list.map((norm, i) =>
  ({ norm, letters: norm.length, ayahIdx: 0, surah, ayah, wordNo: i + 1 }));
const feed = (tr, text) => tr.feed(normalizeArabic(text).split(" ").filter(Boolean));

// بسملة قبل أول آية سورة: لا حجز ولا غلط ولا جواهر، ثم الآية تتم
let tr = new ReadingTracker(words(["قل", "هو", "الله", "احد"], 112, 1), 0);
let ev = feed(tr, "بسم الله الرحمن الرحيم");
ok("basmala alone: zero progress zero completion", ev.length === 0 && tr.pointer === 0 && !tr.blocked);
ev = feed(tr, "قل هو الله احد");
ok("ayah after basmala completes", ev.length === 1 && tr.pointer === 4);
// بسملة مقسمة على دفعات تعرف
tr = new ReadingTracker(words(["الم"], 2, 1), 0);
feed(tr, "بسم الله"); feed(tr, "الرحمن الرحيم");
ev = feed(tr, "الم");
ok("split basmala then ayah completes", ev.length === 1);
// بسملة ناقصة ثم الآية مباشرة
tr = new ReadingTracker(words(["قل", "هو", "الله", "احد"], 112, 1), 0);
feed(tr, "بسم الله");
ev = feed(tr, "قل هو الله احد");
ok("partial basmala does not block ayah", ev.length === 1);
// قفز ما زال صفرًا
tr = new ReadingTracker(words(["الذين", "يؤمنون", "بالغيب", "ويقيمون", "الصلاة"], 2, 3), 0);
ev = feed(tr, "الذين الصلاة ويقيمون بالغيب يؤمنون");
ok("jump gives zero completion", ev.length === 0);
// فحوص نصية لعقود 1.0.8 في المصدر
ok("no confirm() popups", !src.includes("if (!confirm"));
ok("api timeout", src.includes("AbortController") && src.includes("timeoutMs"));
ok("listen generation + AbortError", src.includes("listenGen") && src.includes("AbortError"));
ok("fly queue + hidden source fallback", src.includes("flyChain") && src.includes("engine-canvas"));
ok("resize handler", src.includes("orientationchange") && src.includes("handleResize"));
ok("legend allah, no tafkhim", src.includes("لفظ الجلالة") && !src.includes("تفخيم"));
console.log("ALL PASS (" + passed + ")");

// وسوم تجويد برقم قاعدة [h:1[ لا تتسرب للعرض (كل 6,236 آية)
{
  const zlib = require("zlib");
  const tjSrc = src.split("function parseTajweed")[1].split("const wordPlain")[0];
  eval("globalThis.parseTajweed = function parseTajweed" + tjSrc);
  const data = JSON.parse(zlib.gunzipSync(fs.readFileSync(
    __dirname + "/../backend/data/tajweed.json.gz")));
  let ayahs = 0, leaks = 0;
  for (const surah of data.surahs) for (const a of surah) {
    ayahs++;
    const plain = parseTajweed(a.tj).map(w => w.map(x => x.t).join("")).join(" ");
    if (/[\[\]]|[a-z]:\d/.test(plain)) leaks++;
  }
  ok(`tajweed ${ayahs} ayahs zero tag leaks`, ayahs === 6236 && leaks === 0);
}
