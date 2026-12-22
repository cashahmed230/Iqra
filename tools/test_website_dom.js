"use strict";
const fs = require("fs"), zlib = require("zlib"), assert = require("assert");
const { JSDOM } = require("jsdom");
const base = __dirname + "/.."; // يتطلب jsdom: NODE_PATH=<مجلد فيه node_modules/jsdom> node tools/test_website_dom.js
const quran = JSON.parse(zlib.gunzipSync(fs.readFileSync(base + "/backend/data/quran.json.gz")));
const items = [3, 4, 5].map(ayah => {
  const a = quran.surahs[1].ayahs[ayah - 1];
  return { surah: 2, ayah, surah_name: "البقرة", text: a.t, letters: a.l,
           ayahs_in_surah: 286, khatma: 1, page: 2, juz: 1, hizb: 1, hizb_quarter: 1 };
});
let html = fs.readFileSync(base + "/backend/static/index.html", "utf8")
  .replace(/<script[^>]*><\/script>/, "").replace(/<link[^>]*>/g, "");
const dom = new JSDOM(html, { url: "https://iqra.test/", runScripts: "dangerously",
                              pretendToBeVisual: true });
const { window } = dom;
window.HTMLElement.prototype.scrollIntoView = function () {};
window.HTMLElement.prototype.animate = function () { return { set onfinish(f) {} }; };
window.Audio = class { pause() {} play() { return Promise.resolve(); } };
let rec = null;
window.SpeechRecognition = class {
  constructor() { rec = this; }
  start() {} stop() { if (this.onend) this.onend(); }
};
window.fetch = () => Promise.reject(new Error("offline")); // بلا نت تمامًا
const ls = window.localStorage;
ls.setItem("iqra_token", "test-token");
ls.setItem("iqra_onboarded", "1");
ls.setItem("iqra_config", JSON.stringify({ settings: {}, reciters: [{ id: "alafasy", name: "العفاسي", folder: "Alafasy_128kbps" }], shapes: [], everyayah_base: "https://everyayah.com/data/" }));
ls.setItem("iqra_me", JSON.stringify({ username: "ahmed", gems: 0, total_gems: 0, level: 0,
  level_progress_gems: 0, level_gems: 10000, is_admin: false,
  position: { surah: 2, ayah: 3, khatma: 1 },
  settings: { theme: "light", shape: "classic", reciter: "alafasy" } }));
ls.setItem("iqra_passage", JSON.stringify({ _username: "ahmed", page: null, start_index: 0,
  position: { surah: 2, ayah: 3, khatma: 1 }, items }));
ls.setItem("iqra_position_ahmed", JSON.stringify({ surah: 2, ayah: 4, khatma: 1 }));

const appJs = fs.readFileSync(base + "/backend/static/app.js", "utf8");
window.eval(appJs);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const feed = transcript => rec.onresult({ resultIndex: 0,
  results: [{ isFinal: true, length: 1, 0: { transcript } }] });
let passed = 0;
const ok = (name, cond) => { assert(cond, name); passed++; console.log("PASS", name); };

(async () => {
  await sleep(300);
  const meta = window.document.querySelector(".page-meta");
  ok("فتح بلا نت: الموضع المحلي المتقدم (آية 4) هو المعروض لا موضع me/الكاش (3)",
     meta && meta.textContent.includes("آية 4"));
  ok("آية 3 ظاهرة مقروءة والكلمات قبل الموضع ملوّنة",
     window.document.querySelector('.ayah[data-ayah="0"]').classList.contains("ayah-done"));
  ok("لسه داخل بحسابه رغم فشل الشبكة (لا خروج قسري)",
     !!ls.getItem("iqra_token") && !!window.document.querySelector("#micBtn"));

  window.document.querySelector("#micBtn").click();
  await sleep(50);
  feed("والذين يؤمنون بما أنزل إليك وما أنزل من قبلك وبالآخرة");
  feed("أولئك على هدى من ربهم وأولئك هم المفلحون");
  feed("إن الذين كفروا سواء عليهم أأنذرتهم أم لم تنذرهم لا يؤمنون");
  await sleep(100);
  ok("تخطي هم يوقنون وقول اللي بعدها: صفر إتمام معلّق والموضع ثابت عند 4",
     !ls.getItem("iqra_pending_ahmed") &&
     JSON.parse(ls.getItem("iqra_position_ahmed")).ayah === 4);
  ok("الآية رجعت باهتة بصريًا (كلماتها مش ملوّنة كمقروءة)",
     !window.document.querySelector('.ayah[data-ayah="1"]').classList.contains("ayah-done"));

  feed("والذين يؤمنون بما أنزل إليك وما أنزل من قبلك وبالآخرة هم يوقنون");
  await sleep(100);
  const pending = JSON.parse(ls.getItem("iqra_pending_ahmed") || "[]");
  ok("قراءة الآية كاملة بالترتيب: الموضع اتحفظ فورًا عند 5 والإتمام في القائمة رغم قطع النت",
     JSON.parse(ls.getItem("iqra_position_ahmed")).ayah === 5 &&
     pending.length === 1 && pending[0].ayah === 4);
  ok("مؤشر الصفحة المخزنة تقدم فورًا لآية 5",
     JSON.parse(ls.getItem("iqra_passage")).start_index === 2);

  feed("أولئك على هدى من ربهم وأولئك هم المفلحون");
  await sleep(2800); // قلب صفحة بلا نت: محاولات ثم بقاء على الصفحة كلها مقروءة
  const meta2 = window.document.querySelector(".page-meta");
  ok("إتمام آخر آية بالصفحة بلا نت: الموضع 6 محفوظ ومعروض، لا رجوع للأول",
     JSON.parse(ls.getItem("iqra_position_ahmed")).ayah === 6 &&
     JSON.parse(ls.getItem("iqra_pending_ahmed")).length === 2 &&
     meta2 && meta2.textContent.includes("آية 6"));
  console.log("\nALL PASS (" + passed + ")");
  window.close();
})().catch(e => { console.error(e); process.exit(1); });
