"use strict";
/* إقرأ v1.0 — واجهة الويب (مصري عامية) — تصميم مصحف + جلسة قراءة بضغطة واحدة */
const $ = (s, el=document) => el.querySelector(s);
const fmt = n => Number(n || 0).toLocaleString("en-US");
const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const plainName = s => String(s ?? "").replace(/[\u064B-\u065F\u0670\u06D6-\u06ED]/g, "");
const arNum = n => String(n).replace(/\d/g, d => "٠١٢٣٤٥٦٧٨٩"[d]);
/* وقت نسبي بالتوقيت الصح: منذ دقيقة/ساعة/يوم/شهر بدل التاريخ */
function remainingTime(iso) {
  if (!iso) return "دائمة";
  const t = Date.parse(iso);
  if (!t) return "دائمة";
  const seconds = Math.floor((t - Date.now()) / 1000);
  if (seconds <= 0) return "انتهت وهتتحذف";
  const unit = (n, one, two, few, many) =>
    n <= 1 ? `متبقي ${one}` : n === 2 ? `متبقي ${two}`
      : n >= 3 && n <= 10 ? `متبقي ${fmt(n)} ${few}` : `متبقي ${fmt(n)} ${many}`;
  if (seconds < 90) return "متبقي دقيقة";
  if (seconds < 3600) return unit(Math.floor(seconds / 60), "دقيقة", "دقيقتين", "دقائق", "دقيقة");
  if (seconds < 5400) return "متبقي ساعة";
  if (seconds < 86400) return unit(Math.floor(seconds / 3600), "ساعة", "ساعتين", "ساعات", "ساعة");
  if (seconds < 172800) return "متبقي يوم";
  if (seconds < 2592000) return unit(Math.floor(seconds / 86400), "يوم", "يومين", "أيام", "يوم");
  if (seconds < 5184000) return "متبقي شهر";
  return unit(Math.floor(seconds / 2592000), "شهر", "شهرين", "شهور", "شهر");
}
function relativeTime(iso) {
  const t = Date.parse(iso || "");
  if (!t) return "";
  const seconds = Math.max(0, Math.floor((Date.now() - t) / 1000));
  const unit = (n, one, two, few, many) =>
    n <= 1 ? `منذ ${one}` : n === 2 ? `منذ ${two}`
      : n >= 3 && n <= 10 ? `منذ ${fmt(n)} ${few}` : `منذ ${fmt(n)} ${many}`;
  if (seconds < 45) return "الآن";
  if (seconds < 90) return "منذ دقيقة";
  if (seconds < 3600) return unit(Math.floor(seconds / 60), "دقيقة", "دقيقتين", "دقائق", "دقيقة");
  if (seconds < 5400) return "منذ ساعة";
  if (seconds < 86400) return unit(Math.floor(seconds / 3600), "ساعة", "ساعتين", "ساعات", "ساعة");
  if (seconds < 172800) return "منذ يوم";
  if (seconds < 2592000) return unit(Math.floor(seconds / 86400), "يوم", "يومين", "أيام", "يوم");
  if (seconds < 5184000) return "منذ شهر";
  if (seconds < 31536000) return unit(Math.floor(seconds / 2592000), "شهر", "شهرين", "شهور", "شهر");
  return unit(Math.floor(seconds / 31536000), "سنة", "سنتين", "سنين", "سنة");
}

/* أيقونات SVG (أسلوب Lucide) مضمّنة — بدون CDN */
const PATHS = {
  gem:'<polygon points="4.3,1.9 19.7,1.9 24,9.1 0,9.1" fill="#67e8f9" stroke="none"/><polygon points="9.1,9.1 14.9,9.1 12,23.5" fill="#06b6d4" stroke="none"/><polygon points="0,9.1 9.1,9.1 12,23.5" fill="#0e7490" stroke="none"/><polygon points="24,9.1 14.9,9.1 12,23.5" fill="#155e75" stroke="none"/><polygon points="7.2,1.9 16.8,1.9 14.9,9.1 9.1,9.1" fill="#cffafe" stroke="none"/><circle cx="7.2" cy="4.8" r="1.7" fill="#fff" stroke="none"/>',
  book:'<path d="M2 4h6a4 4 0 0 1 4 4v12a3 3 0 0 0-3-3H2z"/><path d="M22 4h-6a4 4 0 0 0-4 4v12a3 3 0 0 1 3-3h7z"/>',
  wallet:'<path d="M21 12V7H5a2 2 0 0 1 0-4h14v4"/><path d="M3 5v14a2 2 0 0 0 2 2h16v-5"/><path d="M18 12a2 2 0 0 0 0 4h4v-4Z"/>',
  receipt:'<path d="M4 2v20l2-1 2 1 2-1 2 1 2-1 2 1 2-1 2 1V2l-2 1-2-1-2 1-2-1-2 1-2-1-2 1Z"/><path d="M8 7h8M8 11h8M8 15h5"/>',
  trophy:'<path d="M6 9a6 6 0 0 0 12 0V3H6z"/><path d="M6 5H4a2 2 0 0 0 0 4h2M18 5h2a2 2 0 0 1 0 4h-2"/><path d="M12 15v3M8 21h8M10 18h4l.5 3h-5z"/>',
  settings:'<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/>',
  shield:'<path d="M12 22s8-3.6 8-10V5l-8-3-8 3v7c0 6.4 8 10 8 10z"/>',
  bell:'<path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9"/><path d="M10.3 21a1.94 1.94 0 0 0 3.4 0"/>',
  mic:'<rect x="9" y="2" width="6" height="12" rx="3"/><path d="M5 10a7 7 0 0 0 14 0M12 19v3"/>',
  stop:'<rect x="6" y="6" width="12" height="12" rx="2.5" fill="currentColor" stroke="none"/>',
  play:'<path d="M7 4.5v15l13-7.5z" fill="currentColor" stroke="none"/>',
  pause:'<rect x="6" y="4" width="4" height="16" rx="1" fill="currentColor" stroke="none"/><rect x="14" y="4" width="4" height="16" rx="1" fill="currentColor" stroke="none"/>',
  volume:'<path d="M11 5 6 9H3v6h3l5 4z"/><path d="M15.5 8.5a5 5 0 0 1 0 7M18.5 5.5a9.4 9.4 0 0 1 0 13"/>',
  sun:'<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
  moon:'<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>',
  key:'<circle cx="7.5" cy="15.5" r="4.5"/><path d="m11 12 10-10M16 4l4 4M13 7l3 3"/>',
  logout:'<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><path d="m16 17 5-5-5-5M21 12H9"/>',
  copy:'<rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>',
  check:'<path d="M20 6 9 17l-5-5"/>',
  x:'<path d="M18 6 6 18M6 6l12 12"/>',
  ban:'<circle cx="12" cy="12" r="10"/><path d="m4.9 4.9 14.2 14.2"/>',
  megaphone:'<path d="m3 11 18-7v16L3 13z"/><path d="M11.6 16.8a3 3 0 1 1-5.8-1.6"/>',
  chart:'<path d="M3 3v18h18"/><path d="M8 17v-6M13 17V7M18 17v-9"/>',
  users:'<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.9M16 3.1a4 4 0 0 1 0 7.8"/>',
  search:'<circle cx="11" cy="11" r="7"/><path d="m21 21-4.3-4.3"/>',
  phone:'<rect x="7" y="2" width="10" height="20" rx="2.5"/><path d="M12 18h.01"/>',
  clock:'<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  undo:'<path d="M9 14 4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 0 11H11"/>',
  trash:'<path d="M3 6h18M8 6V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v2M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"/>',
  sparkle:'<path d="M12 3l1.9 5.6L19.5 10l-5.6 1.9L12 17.5l-1.9-5.6L4.5 10l5.6-1.4z"/><path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z"/>',
  flame:'<path d="M12 22c4.4 0 7.5-3 7.5-7.3 0-3-1.8-5.4-3.4-7C14.5 6 13.5 4.3 13.2 2c-3 1.8-4.7 4.6-4.9 7.6-.1 1.2.1 2.3.5 3.4C8.1 12.3 7.6 11.2 7.5 10 5.9 11.6 4.5 13.6 4.5 15.7 4.5 19.7 7.6 22 12 22z"/>',
  link:'<path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7"/><path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7"/>',
  camera:'<path d="M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z"/><circle cx="12" cy="13" r="4"/>',
  star:'<path d="m12 2.5 2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4l-5.9 3.1 1.2-6.5L2.5 9.4l6.6-.9z"/>',
  info:'<circle cx="12" cy="12" r="9"/><path d="M12 16v-5M12 8h.01"/>',
};
const icon = (name, cls="ic") =>
  `<svg class="${cls}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${PATHS[name] || ""}</svg>`;


/* ===== نظام كلمات قابل للتعديل من الأدمن =====
   الافتراضي هو النص المكتوب في الكود؛ التعديلات تيجي من الخادم
   وتتطبق على عقد النصوص والخصائص الظاهرة دون لمس القرآن أو محتوى الناس. */
let appTextOverrides = [];
const appTextOriginals = new WeakMap();
const appTextAttrOriginals = new WeakMap();
function escapeRegExp(value) {
  return String(value).replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}
function transformAppText(raw) {
  if (typeof raw !== "string" || !appTextOverrides.length) return raw;
  for (const item of appTextOverrides) {
    if (raw === item.default) return item.value;
    const trimmed = raw.trim();
    if (trimmed && trimmed === item.default) {
      const start = raw.indexOf(trimmed);
      return raw.slice(0, start) + item.value + raw.slice(start + trimmed.length);
    }
  }
  for (const item of appTextOverrides) {
    if (!item.default.includes("{…}")) continue;
    const parts = item.default.split("{…}");
    const pattern = new RegExp("^" + parts.map(escapeRegExp).join("([\\s\\S]*?)") + "$");
    const match = raw.match(pattern);
    if (!match) continue;
    const values = match.slice(1);
    const indexed = item.value.replace(/\{(\d+)\}/g, (whole, n) => {
      const value = values[Number(n) - 1];
      return value == null ? whole : value;
    });
    if (/\{\d+\}/.test(indexed) && !item.value.includes("{…}")) continue;
    let index = 0;
    return indexed.replaceAll("{…}", () => values[index++] ?? "");
  }
  let result = raw;
  for (const item of appTextOverrides) {
    if (!item.default.includes("{…}") && item.default.length >= 4 &&
        result.includes(item.default)) {
      result = result.replaceAll(item.default, item.value);
    }
  }
  return result;
}
function appTextExcluded(node) {
  const el = node.nodeType === 1 ? node : node.parentElement;
  if (!el) return true;
  return !!el.closest(
    ".mushaf, #readerWrap, [data-no-app-text], script, style, textarea, " +
    ".bc-item, .notif-item, .admin-text-card, .admin-text-default, " +
    ".pf-name, .lb-name, .admin-user-name, .proof-name, .champ-name"
  );
}
function applyAppTextNode(node) {
  if (!node || node.nodeType !== 3 || appTextExcluded(node)) return;
  if (!appTextOriginals.has(node)) appTextOriginals.set(node, node.nodeValue || "");
  const original = appTextOriginals.get(node);
  const next = transformAppText(original);
  if (node.nodeValue !== next) node.nodeValue = next;
}
function applyAppTextAttrs(el) {
  if (!el || el.nodeType !== 1 || appTextExcluded(el)) return;
  let saved = appTextAttrOriginals.get(el);
  if (!saved) { saved = {}; appTextAttrOriginals.set(el, saved); }
  for (const attr of ["title", "placeholder", "aria-label", "alt"]) {
    if (!el.hasAttribute(attr)) continue;
    if (!(attr in saved)) saved[attr] = el.getAttribute(attr) || "";
    const next = transformAppText(saved[attr]);
    if (el.getAttribute(attr) !== next) el.setAttribute(attr, next);
  }
}
function applyAppTexts(root = document.body) {
  if (!root) return;
  if (root.nodeType === 3) { applyAppTextNode(root); return; }
  if (root.nodeType !== 1 && root !== document.body) return;
  applyAppTextAttrs(root);
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
  let node;
  while ((node = walker.nextNode())) {
    if (node.nodeType === 3) applyAppTextNode(node);
    else applyAppTextAttrs(node);
  }
  if (document.title) {
    if (!window.__iqraOriginalTitle) window.__iqraOriginalTitle = document.title;
    document.title = transformAppText(window.__iqraOriginalTitle);
  }
}
let appTextObserver = null;
function startAppTextObserver() {
  if (appTextObserver || !document.body) return;
  appTextObserver = new MutationObserver((mutations) => {
    for (const mutation of mutations) {
      if (mutation.type === "characterData") {
        const node = mutation.target;
        if (!appTextExcluded(node)) {
          appTextOriginals.set(node, node.nodeValue || "");
          applyAppTextNode(node);
        }
      } else {
        mutation.addedNodes.forEach((node) => applyAppTexts(node));
      }
    }
  });
  appTextObserver.observe(document.body, { childList: true, subtree: true, characterData: true });
}
function installAppTexts(nextConfig) {
  const source = nextConfig && typeof nextConfig === "object" ? nextConfig.texts : null;
  const list = [];
  if (source && typeof source === "object") {
    for (const item of Object.values(source)) {
      if (!item || typeof item.default !== "string" || typeof item.value !== "string") continue;
      if (!item.default || !item.value.trim() || item.default === item.value) continue;
      list.push({ default: item.default, value: item.value });
    }
  }
  list.sort((a, b) => b.default.length - a.default.length);
  appTextOverrides = list;
  applyAppTexts(document.body);
  startAppTextObserver();
}

/* ===== صفحة تحميل أول الفتح ===== */
let bootProgressValue = 0;
let bootFinished = false;
let bootDoneResolve = null;
const bootDonePromise = new Promise((resolve) => { bootDoneResolve = resolve; });
function setBootProgress(value, status) {
  const screen = $("#bootScreen");
  if (!screen || bootFinished) return;
  bootProgressValue = Math.max(bootProgressValue, Math.min(100, Math.round(value)));
  const fill = $("#bootFill");
  const pct = $("#bootPct");
  const label = $("#bootStatus");
  if (fill) fill.style.width = bootProgressValue + "%";
  if (pct) pct.textContent = bootProgressValue + "%";
  if (status && label) label.textContent = transformAppText(status);
}
async function finishBootScreen() {
  if (bootFinished) return;
  setBootProgress(100, "جاهز");
  await new Promise((resolve) => setTimeout(resolve, 320));
  bootFinished = true;
  if (bootDoneResolve) bootDoneResolve();
  const screen = $("#bootScreen");
  if (screen) {
    screen.classList.add("done");
    setTimeout(() => screen.remove(), 450);
  }
}

let token = localStorage.getItem("iqra_token") || "";
const cacheGet = k => { try { return JSON.parse(localStorage.getItem("iqra_" + k)); } catch (e) { return null; } };
const cacheSet = (k, v) => { try { localStorage.setItem("iqra_" + k, JSON.stringify(v)); } catch (e) {} };
let me = null;
let config = null;
let currentView = "reading";
let audioEl = null;

function deviceId() {
  let id = localStorage.getItem("iqra_device");
  if (!id) { id = "web-" + Math.random().toString(36).slice(2) + Date.now().toString(36); localStorage.setItem("iqra_device", id); }
  return id;
}

/* ---------- الموضع المحلي: حفظ فوري ودمج أحادي الاتجاه ----------
   الموضع لا يرجع للخلف أبدًا: عند كل آية مكتملة يُحفظ الموضع التالي محليًا
   فورًا (قبل أي شبكة) مع طلب الإتمام في قائمة محفوظة، فالخروج أو انقطاع
   النت لا يضيّع مكان القارئ، وعند عودة النت تُرسل القائمة بالترتيب
   ويُزامَن الخادم للأمام فقط. */
const AYAH_COUNTS = [7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6];
const validPos = p => !!p && Number.isInteger(p.surah) && Number.isInteger(p.ayah) &&
  p.surah >= 1 && p.surah <= 114 && p.ayah >= 1 && p.ayah <= AYAH_COUNTS[p.surah - 1] &&
  Number.isInteger(p.khatma || 1) && (p.khatma || 1) >= 1;
const normPos = p => ({ surah: p.surah, ayah: p.ayah, khatma: p.khatma || 1 });
/* ترتيب القراءة التسلسلي هو نفسه الترتيب المعجمي (ختمة، سورة، آية) */
const cmpPos = (a, b) => {
  const x = normPos(a), y = normPos(b);
  return (x.khatma - y.khatma) || (x.surah - y.surah) || (x.ayah - y.ayah);
};
function nextPosOf(p) {
  const pos = normPos(p);
  if (pos.ayah < AYAH_COUNTS[pos.surah - 1]) return { ...pos, ayah: pos.ayah + 1 };
  if (pos.surah < 114) return { surah: pos.surah + 1, ayah: 1, khatma: pos.khatma };
  return { surah: 1, ayah: 1, khatma: pos.khatma + 1 };
}
const localPos = username => {
  if (!username) return null;
  const p = cacheGet("position_" + username);
  return validPos(p) ? normPos(p) : null;
};
function saveLocalPos(username, pos) {
  if (!username || !validPos(pos)) return localPos(username);
  const cur = localPos(username);
  const best = cur && cmpPos(cur, pos) > 0 ? cur : normPos(pos);
  cacheSet("position_" + username, best);
  return best;
}
/* دمج موضع الخادم مع المحلي: الأبعد للأمام يكسب، والخادم لا يرجّعنا أبدًا */
function mergePos(username, serverPos) {
  let best = localPos(username);
  if (validPos(serverPos) && (!best || cmpPos(serverPos, best) > 0)) best = normPos(serverPos);
  if (best) saveLocalPos(username, best);
  return best;
}
const pendingQueue = username => {
  const q = username ? cacheGet("pending_" + username) : null;
  return Array.isArray(q) ? q.filter(e => e && validPos(e)) : [];
};
const savePending = (username, q) => { if (username) cacheSet("pending_" + username, q); };
/* ثبات الجواهر: المعروض دائمًا = مؤكد الخادم + جواهر الإتمامات
   المعلقة. كده العدد لا يرجع للخلف عند الخروج والدخول ولا يقفز
   بعد المزامنة؛ ثابت من لحظة الكسب، والخادم يفضل هو المرجع. */
const pendingDelta = username =>
  pendingQueue(username).reduce((s, e) => s + (+e.correct_letters || 0), 0);
let gemsVersion = 0;
function recomputeLevel(obj) {
  const per = obj.level_gems || 10000;
  obj.level = Math.floor((+obj.total_gems || 0) / per);
  obj.level_progress_gems = (+obj.total_gems || 0) % per;
  return obj;
}
function displayedFromServer(obj, username) {
  const d = pendingDelta(username);
  obj.gems = (+obj.gems || 0) + d;
  obj.total_gems = (+obj.total_gems || 0) + d;
  obj._gemsInclPending = true;
  return recomputeLevel(obj);
}
function passageImpliedPos(p) {
  if (!p || !Array.isArray(p.items) || !p.items.length) return null;
  const idx = Math.min(p.start_index || 0, p.items.length);
  if (idx < p.items.length) {
    const a = p.items[idx];
    return { surah: a.surah, ayah: a.ayah, khatma: a.khatma || (p.position && p.position.khatma) || 1 };
  }
  const last = p.items[p.items.length - 1];
  return nextPosOf({ surah: last.surah, ayah: last.ayah,
    khatma: last.khatma || (p.position && p.position.khatma) || 1 });
}
function cachePassage(p, username, key) {
  if (p && Array.isArray(p.items) && p.items.length)
    cacheSet(key || "passage", { ...p, _username: username || p._username || null });
}
/* تقدّم مؤشر الصفحة المخزنة لموضعنا فورًا، عشان الفتح بلا نت يكمل من مكانه */
function adjustCachedPassages(username, pos) {
  for (const key of ["passage", "passage_next"]) {
    const p = cacheGet(key);
    if (!p || !Array.isArray(p.items) || !p.items.length) continue;
    if (p._username && username && p._username !== username) continue;
    const idx = p.items.findIndex(a => a.surah === pos.surah && a.ayah === pos.ayah &&
      (a.khatma || pos.khatma) === pos.khatma);
    if (idx >= 0 && idx > (p.start_index || 0)) {
      p.start_index = idx; p.position = pos; cacheSet(key, p);
    } else if (idx < 0 && cmpPos(pos, passageImpliedPos(p)) === 0 &&
               (p.start_index || 0) < p.items.length) {
      p.start_index = p.items.length; p.position = pos; cacheSet(key, p);
    }
  }
}
/* الحفظ الفوري عند كل آية: موضع محلي + مؤشر صفحة + نسخة me، قبل الشبكة */
function savePositionNow(username, pos) {
  const best = saveLocalPos(username, pos);
  if (!best) return null;
  adjustCachedPassages(username, best);
  if (me && me.username === username) {
    if (!validPos(me.position) || cmpPos(best, me.position) > 0) me.position = best;
    cacheSet("me", me);
  }
  return best;
}
/* إتمام آية يدخل القائمة المحفوظة فورًا؛ يُحذف منها بعد تأكيد الخادم فقط */
let pendingGen = 0;
function queueCompletion(username, entry) {
  if (!username || !validPos(entry)) return;
  pendingGen++;
  const q = pendingQueue(username);
  if (!q.some(e => cmpPos(e, entry) === 0)) {
    q.push({ id: deviceId() + "-" + Date.now().toString(36) + "-" +
                  Math.random().toString(36).slice(2, 10), ...entry });
    q.sort((a, b) => cmpPos(a, b));
    savePending(username, q);
    /* الكسب يظهر فورًا ويُحفظ في نسخة me: الخروج والدخول يلاقي
       نفس العدد، لا عددًا أقدم ثم زيادة بعد شوية. */
    if (me && me.username === username) {
      const letters = +entry.correct_letters || 0;
      me.gems = (+me.gems || 0) + letters;
      me.total_gems = (+me.total_gems || 0) + letters;
      me._gemsInclPending = true;
      recomputeLevel(me);
      gemsVersion++;
      cacheSet("me", me);
      renderHeader();
      if (typeof optimisticLeaderboard === "function")
        optimisticLeaderboard(username, letters);
    }
  }
  savePositionNow(username, nextPosOf(entry));
}

async function api(path, opts = {}) {
  // مهلة لكل طلب: شبكة معلّقة لا تحبس واجهة ولا قلب صفحة للأبد
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), opts.timeoutMs || 15000);
  let res;
  try {
    res = await fetch(path, {
      method: opts.method || "GET",
      headers: { "Content-Type": "application/json", ...(token ? { Authorization: "Bearer " + token } : {}) },
      body: opts.body ? JSON.stringify(opts.body) : undefined,
      signal: ctrl.signal,
    });
  } catch (e) {
    const err = new Error("الشبكة بطيئة أو مقطوعة، جرّب تاني");
    err.status = 0;
    throw err;
  } finally { clearTimeout(timer); }
  let data = {};
  try { data = await res.json(); } catch (e) {}
  if (!res.ok) {
    const err = new Error(data.detail || "حصلت مشكلة، جرّب تاني");
    err.status = res.status;
    throw err;
  }
  return data;
}

/* قاعدة أحمد: ممنوع رسائل نصية منبثقة. النجاح علامة صح متحركة بلا كلام،
   والخطأ المانع يظهر بهدوء داخل مكانه في الشاشة. */
function visualCheck() {
  const t = document.createElement("div");
  t.className = "visual-check"; t.innerHTML = icon("check");
  document.body.appendChild(t);
  setTimeout(() => t.remove(), 1100);
}
function inlineError(msg) {
  // أثناء جلسة القراءة لا رسائل ولا تمرير يقاطع القارئ
  if (typeof session !== "undefined" && session.active) return;
  let box = $("#inlineError");
  if (!box) {
    box = document.createElement("div");
    box.id = "inlineError"; box.className = "error inline-error";
    $("#view").prepend(box);
  }
  box.textContent = msg;
  box.scrollIntoView({ block: "nearest", behavior: "smooth" });
  clearTimeout(box._t); box._t = setTimeout(() => box.remove(), 6000);
}

/* تأكيد داخل الزر نفسه (ضغطة تانية) بدل confirm() المنبثقة الممنوعة */
function twoStep(btn, action) {
  if (!btn) return Promise.resolve();
  if (btn.dataset.armed) {
    clearTimeout(btn._armTimer);
    delete btn.dataset.armed;
    btn.classList.remove("armed");
    if (btn._origHtml) btn.innerHTML = btn._origHtml;
    return action();
  }
  btn.dataset.armed = "1";
  btn._origHtml = btn.innerHTML;
  btn.classList.add("armed");
  btn.textContent = "متأكد؟ نعم: دوس تاني — لا: استنى";
  btn._armTimer = setTimeout(() => {
    delete btn.dataset.armed;
    btn.classList.remove("armed");
    if (btn._origHtml) btn.innerHTML = btn._origHtml;
  }, 4000);
  return Promise.resolve();
}

/* ---------- عرض فوري بلا شاشة تحميل أبدًا (أحمد 1.0.10) ----------
   كل شاشة تعرض آخر نسخة محفوظة فورًا من localStorage وتحدّث في
   الخلفية بهدوء؛ فشل الجلب أو بطؤه لا يمسح المعروض ولا يظهر دوّارًا.
   الكاش لكل مستخدم لوحده حتى لا تتسرب بيانات حساب لحساب تاني على
   نفس الجهاز، ومفاتيح التخزين التقنية كما هي بلا تغيير. */
const inflight = new Map();
function fetchOnce(key, fn) {
  if (inflight.has(key)) return inflight.get(key);
  const p = Promise.resolve().then(fn).finally(() => inflight.delete(key));
  inflight.set(key, p);
  return p;
}
function readDataCache(name, stamp) {
  if (!me || !me.username) return null;
  const entry = cacheGet(name + "_" + me.username);
  if (!entry || entry.data == null) return null;
  if (stamp !== undefined && entry.stamp !== stamp) return null;
  return entry.data;
}
function writeDataCache(name, data, stamp) {
  if (!me || !me.username || data == null) return;
  cacheSet(name + "_" + me.username, { at: Date.now(), stamp: stamp || null, data });
}
/* ختم فترة الترتيب بتوقيت القاهرة: كاش امبارح لا يظهر النهاردة أبدًا */
function lbStamp(period) {
  const parts = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Cairo",
    year: "numeric", month: "2-digit", day: "2-digit" }).formatToParts(new Date());
  const get = t => +parts.find(p => p.type === t).value;
  const d = new Date(Date.UTC(get("year"), get("month") - 1, get("day")));
  if (period === "monthly") return d.toISOString().slice(0, 7);
  if (period === "weekly") d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7));
  return d.toISOString().slice(0, 10);
}
/* إعادة ترتيب صفوف الترتيب محليًا برتبة تنافسية (المتعادلون نفس الرتبة)
   وفرز ثانوي بالاسم، مطابقة لحساب الخادم */
function lbResort(data) {
  data.items.sort((a, b) => (b.gems - a.gems) ||
    (a.username < b.username ? -1 : a.username > b.username ? 1 : 0));
  data.items = data.items.slice(0, 50);
  data.items.forEach((r, i) => {
    r.rank = i && data.items[i - 1].gems === r.gems ? data.items[i - 1].rank : i + 1;
  });
  const mine = data.items.find(r => me && r.username === me.username);
  if (mine) data.me.rank = mine.rank;
  return data;
}
function lbSetMyGems(data, gems) {
  data.me = data.me || { rank: null, gems: 0 };
  data.me.gems = gems;
  data.items = Array.isArray(data.items) ? data.items : [];
  const mine = data.items.find(r => me && r.username === me.username);
  if (mine) mine.gems = gems;
  else if (gems > 0 && me) data.items.push({ rank: 0, username: me.username, gems });
  return lbResort(data);
}
const lbCached = period => readDataCache("lb_" + period, lbStamp(period));
function lbFetch(period) {
  return fetchOnce("lb_" + period, async () => {
    const data = await api("/api/leaderboard?period=" + period);
    /* جواهر الفترة لا تنقص أبدًا: لو كسبت أثناء الجلب أو لسه الإتمام
       ما وصلش الخادم، النسخة المحفوظة المتفائلة أكبر وتفضل هي المعروضة
       لحد ما الخادم يلحقها، فلا عدّ مزدوج ولا رجوع للخلف */
    const cached = lbCached(period);
    if (cached && cached.me && data.me && cached.me.gems > data.me.gems) {
      const keepRank = cached.me.rank;
      lbSetMyGems(data, cached.me.gems);
      if (!data.items.some(r => me && r.username === me.username) && keepRank)
        data.me.rank = keepRank;
    } else lbResort(data);
    writeDataCache("lb_" + period, data, lbStamp(period));
    if (currentView === "leaderboard" && lbPeriod === period && $("#lbBody"))
      lbRender(data);
    return data;
  });
}
/* تحديث تفاؤلي لحظي لصفّي في الترتيب عند الكسب، قبل أي شبكة */
let lbSyncTimer = null;
function optimisticLeaderboard(username, letters) {
  if (!me || me.username !== username || !letters) return;
  for (const period of ["daily", "weekly", "monthly"]) {
    const cached = lbCached(period);
    if (!cached || !cached.me) continue;
    const oldRank = cached.me.rank;
    lbSetMyGems(cached, (cached.me.gems || 0) + letters);
    if (!cached.items.some(r => r.username === username) && oldRank)
      cached.me.rank = oldRank; // بره الخمسين: الرتبة الدقيقة من الخادم
    writeDataCache("lb_" + period, cached, lbStamp(period));
    if (currentView === "leaderboard" && lbPeriod === period && $("#lbBody"))
      lbRender(cached);
  }
  /* مزامنة هادئة بعد الكسب لالتقاط تقدم باقي الناس، مجمّعة لا مع كل آية */
  clearTimeout(lbSyncTimer);
  lbSyncTimer = setTimeout(() => {
    lbFetch("daily").catch(() => {});
    if (currentView === "leaderboard" && lbPeriod !== "daily")
      lbFetch(lbPeriod).catch(() => {});
  }, 4000);
}
/* جلب مسبق هادئ لبيانات الشاشات: فتح أي شاشة بعدها فوري من الكاش */
const lastPrefetch = {};
function prefetchScreens(force) {
  if (!me || !token) return;
  const nowMs = Date.now();
  if (!force && nowMs - (lastPrefetch.all || 0) < 20000) return;
  lastPrefetch.all = nowMs;
  const idle = window.requestIdleCallback || (fn => setTimeout(fn, 250));
  idle(() => {
    if (!me || !token) return;
    lbFetch("daily").catch(() => {});
    fetchProofs().catch(() => {});
    fetchMyWithdrawals().catch(() => {});
    fetchBroadcasts().catch(() => {});
    if (me.is_admin) prefetchAdmin();
  });
}

function egpText(gems) {
  const per = (config && config.settings.gems_per_egp) || 5000;
  const piasters = Math.floor(gems * 100 / per);
  const pounds = Math.floor(piasters / 100), rest = piasters % 100;
  if (pounds && rest) return `${fmt(pounds)} جنيه و${rest} قرش`;
  if (pounds) return `${fmt(pounds)} جنيه`;
  return `${rest} قرش`;
}

function applySettings() {
  if (!me) return;
  document.documentElement.dataset.theme = me.settings.theme || "dark";
  $("#adBanner").style.display = (config && config.settings.ads_enabled === false) ? "none" : "";
}

function renderHeader() {
  $("#gemsCount").textContent = fmt(me ? me.gems : 0);
  const per = me ? me.level_gems : 10000;
  $("#levelNum").textContent = fmt(me ? me.level : 0);
  $("#levelFill").style.width = (me ? Math.min(100, me.level_progress_gems * 100 / per) : 0) + "%";
  /* جوه الشريط رقم بس: فاضل كام جوهرة لليفل اللي بعده بالفواصل */
  $("#levelRemain").textContent = fmt(per - (me ? me.level_progress_gems : 0));
  $("#bellBtn").classList.toggle("hidden", !me);
}

const TABS = [
  ["reading", "book", "إقرأ"],
  ["leaderboard", "trophy", "الترتيب"],
  ["wallet", "wallet", "حسابي"],
  ["settings", "settings", "الإعدادات"],
];
function renderTabs() {
  const nav = $("#mainTabs");
  if (!me) { nav.classList.add("hidden"); return; }
  nav.classList.remove("hidden");
  const tabs = TABS; // الأدمن داخل الإعدادات للمشرفين فقط
  nav.innerHTML = tabs.map(([id, ic, label]) =>
    `<button data-view="${id}" class="${currentView === id ? "active" : ""}">${icon(ic)}<span>${label}</span>${id === "settings" ? adminBadgeHtml() : ""}</button>`).join("");
  nav.querySelectorAll("button").forEach(b => {
    b.onclick = () => show(b.dataset.view);
    /* لمس/مرور على التبويب يجهّز بياناته بالخلفية فالفتح فوري */
    const warm = () => {
      if (!me) return;
      if (b.dataset.view === "leaderboard") lbFetch(lbPeriod).catch(() => {});
      else if (b.dataset.view === "proofs") fetchProofs().catch(() => {});
      else if (b.dataset.view === "wallet") fetchMyWithdrawals().catch(() => {});
      else if (b.dataset.view === "admin" && me.is_admin) prefetchAdmin();
    };
    b.addEventListener("pointerenter", warm);
    b.addEventListener("touchstart", warm, { passive: true });
  });
}

async function refreshMe() {
  /* نزامن المعلقة الأول فيشمل عدد الخادم كسبها، ولو كسب حصل أثناء
     طلب /api/me فالرد أقدم منه ولا ينقص المعروض أبدًا. النقص
     المشروع (سحب/خصم) يصل في تحديث هادئ فيُطبق كما هو. */
  const uname = me && me.username;
  if (uname && pendingQueue(uname).length)
    await flushPending(uname).catch(() => {});
  const versionAtStart = gemsVersion;
  const fresh = await api("/api/me");
  /* موضع الخادم يُدمج للأمام فقط: لو المحلي أبعد (قراءة لم تُزامَن بعد)
     يفضل المحلي هو مكاننا، والقائمة المحفوظة ترفع الخادم إليه بالخلفية */
  const merged = mergePos(fresh.username, fresh.position);
  if (merged) fresh.position = merged;
  displayedFromServer(fresh, fresh.username);
  /* المحلي يُقرأ وقت التطبيق لا وقت الطلب: كسب حصل أثناء الطلب
     موجود في me الآن، والرد الأقدم لا يمحوه. */
  if (gemsVersion !== versionAtStart && me &&
      me.username === fresh.username) {
    fresh.gems = Math.max(fresh.gems, me.gems);
    fresh.total_gems = Math.max(fresh.total_gems, me.total_gems);
    recomputeLevel(fresh);
  }
  me = fresh;
  cacheSet("me", me);
  applySettings(); renderHeader(); renderTabs();
  refreshBell();
  flushPending(me.username).catch(() => {});
}

/* فحص دوري سريع وخفيف كل 10 ثواني: الجرس + /api/me، عشان إضافة
   أو خصم جواهر أو ليفل أو رسالة خاصة أو موافقة سحب من الأدمن تبان
   لحظيًا في الرصيد والليفل وحسابي من غير خروج ودخول. طلبين صغيرين
   بس، وبيقفوا والصفحة مستخبية، ومفيش تداخل لو طلب لسه شغال */
let periodicBusy = false;
function syncWalletDom() {
  if (currentView !== "wallet" || !me || !$("#pfBalance")) return;
  const per = me.level_gems || 10000;
  const prog = me.level_progress_gems != null
    ? me.level_progress_gems : (me.total_gems || 0) % per;
  const remain = Math.max(0, per - prog);
  $("#pfBalance").innerHTML = `${fmt(me.gems)} <span>جوهرة</span>`;
  const egp = $("#pfVaultEgp");
  if (egp) egp.innerHTML = `يعني <b>${egpText(me.gems)}</b>`;
  const setTxt = (id, v) => { const el = $(id); if (el) el.textContent = v; };
  setTxt("#pfStatTotal", fmt(me.total_gems));
  setTxt("#pfStatLevel", fmt(me.level));
  setTxt("#pfLevelNum", fmt(me.level));
  setTxt("#pfLevelRemain", fmt(remain));
  setTxt("#pfLevelCap", `فاضل ${fmt(remain)} جوهرة وتطلع ليفل ${fmt((me.level || 0) + 1)}`);
  const fill = $("#pfLevelFill");
  if (fill) fill.style.width = Math.min(100, prog * 100 / per) + "%";
  const img = document.querySelector(".profile-avatar-wrap img");
  if (img && me.avatar_url && img.getAttribute("src") !== me.avatar_url)
    img.src = me.avatar_url;
}
async function periodicRefresh() {
  if (typeof me === "undefined" || !me || !token || periodicBusy) return;
  if (document.hidden) return;
  periodicBusy = true;
  const before = { gems: me.gems, total: me.total_gems,
    level: me.level, avatar: me.avatar_url };
  try {
    await Promise.allSettled([refreshMe(), refreshBell(), refreshConfigWeb()]);
    if (me.is_admin) { fetchAdminStats().catch(() => {}); fetchAdminWd("pending").catch(() => {}); }
    const changed = me && (me.gems !== before.gems || me.total_gems !== before.total
      || me.level !== before.level || me.avatar_url !== before.avatar);
    if (changed && currentView === "wallet") {
      const st = (config && config.settings) || {};
      const perEgp = st.gems_per_egp || 5000, minWd = st.min_withdraw_gems || 25000;
      const couldBefore = Math.floor((before.gems || 0) / perEgp) * perEgp >= minWd;
      const canNow = Math.floor((me.gems || 0) / perEgp) * perEgp >= minWd;
      const bar = $("#avatarBar");
      const uploading = bar && !bar.classList.contains("hidden")
        && !bar.classList.contains("is-done") && !bar.classList.contains("is-error");
      if (couldBefore !== canNow && !uploading) {
        /* عبرنا حد السحب: إعادة رسم هادئة مع الحفاظ على رقم الموبايل */
        const phone = $("#wdPhone") ? $("#wdPhone").value : "";
        viewWallet();
        if (phone && $("#wdPhone")) $("#wdPhone").value = phone;
      } else syncWalletDom();
      loadMyWithdrawals().catch(() => {});
    }
  } catch (e) { /* شبكة متعثرة: الفحص الجاي بعد 10 ثواني يكمل */ }
  finally { periodicBusy = false; }
}
async function refreshConfigWeb() {
  try {
    const c = await api("/api/config");
    config = c; cacheSet("config", c); installAppTexts(c);
  } catch (e) { /* الافتراضي/آخر كلمات محفوظة تفضل شغالة */ }
}
setInterval(periodicRefresh, 10000);
setInterval(() => { if (!me && !document.hidden) refreshConfigWeb(); }, 15000);
document.addEventListener("visibilitychange", () => {
  if (!document.hidden) periodicRefresh();
});
window.addEventListener("focus", periodicRefresh);
function fetchBroadcasts() {
  return fetchOnce("broadcasts", async () => {
    const data = await api("/api/broadcasts");
    /* إشعارات موجهة منتهية (زي موافقة سحب بعد 24 ساعة) ما تظهرش
       ولا تتحسب في الجرس، حتى لو الكاش أو الخادم اتأخر */
    if (data && Array.isArray(data.items)) {
      const nowMs = Date.now();
      data.items = data.items.filter(b =>
        !b.expires_at || new Date(b.expires_at).getTime() > nowMs);
      data.unread = data.items.filter(b => !b.read).length;
    }
    writeDataCache("broadcasts", data);
    const badge = $("#bellBadge");
    if (badge) {
      badge.textContent = data.unread;
      badge.classList.toggle("hidden", !data.unread);
    }
    if (currentView === "broadcasts" && $("#bcBody")) bcRender(data);
    return data;
  });
}
async function refreshBell() {
  if (!me) return;
  try { await fetchBroadcasts(); } catch (e) {}
}

/* ---------- تسجيل الدخول ---------- */
function viewAuth() {
  const per = (config && config.settings.gems_per_egp) || 5000;
  const minWd = (config && config.settings.min_withdraw_gems) || 25000;
  $("#view").innerHTML = `
  <div class="auth-hero">
    <img class="auth-hero-img" src="/static/login-hero.webp" alt="إقرأ — القرآن الكريم" width="720" height="720" onerror="this.remove()">
    <h1>إقرأ</h1>
    <div class="tag">القرآن الكريم</div>
    <p>اقرأ القرآن من الفاتحة للناس آية آية، وكل حرف تقرأه صح يبقى جوهرة.
    كل ${fmt(per)} جوهرة بجنيه، والسحب من ${fmt(minWd)} جوهرة على فودافون كاش، تشجيعًا ليك على القراءة.</p>
  </div>
  <div class="card auth-card">
    <div class="seg" style="margin-bottom:8px">
      <button id="segLogin" class="active">تسجيل دخول</button>
      <button id="segRegister">حساب جديد</button>
    </div>
    <div id="authError"></div>
    <label>اسم المستخدم</label>
    <input id="authUser" autocomplete="username" placeholder="مثال: ahmed123">
    <label>كلمة السر</label>
    <input id="authPass" type="password" autocomplete="current-password" placeholder="••••••••">
    <div style="height:16px"></div>
    <button class="btn btn-primary btn-block" id="authBtn">دخول</button>
    <p class="small muted center" style="margin-top:14px">الفلوس دي تشجيع على قراءة القرآن فقط، وربنا يتقبل منك.</p>
  </div>
  <div class="auth-feats">
    <div class="auth-feat">${icon("book")}<div><b>ختمة بالترتيب</b><span>من الفاتحة للناس، آية ورا آية من غير تخطي</span></div></div>
    <div class="auth-feat">${icon("mic")}<div><b>ضغطة واحدة</b><span>ابدأ القراءة والكلمات تتلون وانت بتقرأ</span></div></div>
    <div class="auth-feat">${icon("gem")}<div><b>جواهر وفلوس</b><span>كل حرف صح بجوهرة، والسحب فودافون كاش</span></div></div>
  </div>`;
  let mode = "login";
  const setMode = m => {
    mode = m;
    $("#segLogin").classList.toggle("active", m === "login");
    $("#segRegister").classList.toggle("active", m === "register");
    $("#authBtn").textContent = m === "login" ? "دخول" : "اعمل حسابي وابدأ";
  };
  $("#segLogin").onclick = () => setMode("login");
  $("#segRegister").onclick = () => setMode("register");
  const submit = async () => {
    const username = $("#authUser").value.trim(), password = $("#authPass").value;
    $("#authError").innerHTML = "";
    try {
      const data = await api("/api/auth/" + mode, { method: "POST", body: { username, password, device_id: deviceId() } });
      token = data.token; localStorage.setItem("iqra_token", token);
      me = displayedFromServer(data.user, data.user.username);
      const merged = mergePos(me.username, me.position);
      if (merged) me.position = merged;
      cacheSet("me", me);
      applySettings(); renderHeader(); renderTabs(); refreshBell();
      flushPending(me.username).catch(() => {});
      maybeOnboarding();
      show("reading");
      prefetchScreens(true);
    } catch (e) {
      $("#authError").innerHTML = `<div class="error">${esc(e.message)}</div>`;
    }
  };
  $("#authBtn").onclick = submit;
  $("#authPass").addEventListener("keydown", e => { if (e.key === "Enter") submit(); });
}

function maybeOnboarding() {
  if (localStorage.getItem("iqra_onboarded") || $("#obSkip")) return;
  const per = (config && config.settings.gems_per_egp) || 5000;
  const minWd = (config && config.settings.min_withdraw_gems) || 25000;
  const steps = [
    `هتبدأ من <b>سورة الفاتحة</b> وتكمّل آية آية بالترتيب لحد سورة الناس، وبعدها ختمة جديدة. مفيش اختيار سورة ولا تخطي، عشان تختم بجد.`,
    `الصفحة كلها قدامك والكلمات واضحة بألوان التجويد. دوس زرار <b>الميكروفون مرة واحدة</b> واقرأ، وكل كلمة تقولها صح هتبهت بهدوء واللي لسه جاي يفضل واضح قدامك، وهنكمّل معاك آية ورا آية لوحدنا من غير ما تدوس تاني.`,
    `لو مش بتعرف تقرأ، دوس <b>اسمع الآية</b> وهيقرأ لك من الكلمة اللي قبل اللي واقف عندها، ثم اللي واقف عندها ويكمل لحد آخر الآية بصوت العفاسي، وتقدر توقفه بإيدك وقت ما تحب وتقرأ أنت.`,
    `كل حرف صح بجوهرة بتتضاف بعد ما تخلّص الآية كاملة. كل <b>${fmt(per)} جوهرة = جنيه</b>، وتقدر تسحب من ${fmt(minWd)} جوهرة (${egpText(minWd)}) على فودافون كاش.`,
    `كل 10,000 جوهرة هتطلع <b>ليفل</b> جديد. شد حيلك يا بطل!`,
  ];
  let step = 0;
  $("#modalRoot").innerHTML = `
  <div class="modal-bg"><div class="modal ob-modal">
    <button class="ob-skip" id="obSkip">تخطي الشرح</button>
    <h2>إزاي إقرأ بيشتغل؟</h2>
    <div class="ob-step" id="obStep"></div>
    <div class="ob-dots" id="obDots">${steps.map(() => "<i></i>").join("")}</div>
    <p class="muted small">الفلوس دي تشجيع ليك على قراءة القرآن بس.</p>
    <button class="btn btn-primary btn-block" id="obStart">التالي</button>
  </div></div>`;
  const close = () => { localStorage.setItem("iqra_onboarded", "1"); $("#modalRoot").innerHTML = ""; };
  const renderStep = () => {
    $("#obStep").innerHTML = steps[step];
    $("#obDots").querySelectorAll("i").forEach((d, i) =>
      d.classList.toggle("on", i === step));
  };
  renderStep();
  $("#obStart").onclick = () => {
    if (step < steps.length - 1) { step++; renderStep(); }
    else close();
  };
  $("#obSkip").onclick = close;
}

/* ---------- القراءة: صفحة كاملة + جلسة مستمرة بضغطة واحدة ---------- */
const SHAPE_NAMES = { classic: "أخضر الجامع", emerald: "القاهرة الفيروزية", gold: "ذهبي القلعة", paper: "أبيض نقي", scheherazade: "خط شهرزاد", lateef: "خط لطيف",
  sky: "سماء النيل", rose: "وردي باب الخلق", violet: "بنفسجي مملوكي", night: "ليل القاهرة", sand: "رمل النيل", minimal: "بسيط",
  blossom: "زهور بينك", ruby: "أحمر ياقوتي", peach: "خوخي الشروق", mint: "نعناع النيل", lilac: "ليلك الربيع" };

/* صورة بروفايل + إطار ترتيب حقيقي: صورة إطار أصلية بمركز شفاف
   (static/frames/) تركب فوق صورة الشخص، مش رسم CSS/SVG.
   1 ذهبي بأجنحة، 2 فضي، 3 برونزي، وكل عشرة بعدها لون مختلف.
   لو صورة الإطار مش موجودة/فشلت تتشال ويفضل بديل لوني بسيط. */
function frameClass(rank) {
  if (rank === 1) return "frame-1";
  if (rank === 2) return "frame-2";
  if (rank === 3) return "frame-3";
  if (rank >= 4 && rank <= 10) return "frame-4-10";
  if (rank >= 11 && rank <= 20) return "frame-11-20";
  if (rank >= 21 && rank <= 30) return "frame-21-30";
  if (rank >= 31 && rank <= 40) return "frame-31-40";
  if (rank >= 41 && rank <= 50) return "frame-41-50";
  return "frame-plain";
}
const FRAME_IMGS = {
  "frame-1": "frame-gold", "frame-2": "frame-silver",
  "frame-3": "frame-bronze", "frame-4-10": "frame-teal",
  "frame-11-20": "frame-purple", "frame-21-30": "frame-blue",
  "frame-31-40": "frame-pink", "frame-41-50": "frame-orange",
};
function avatarHtml(username, avatarUrl, rank, cls) {
  const initial = esc((username || "؟").slice(0, 1).toUpperCase());
  const inner = avatarUrl
    ? `<img src="${esc(avatarUrl)}" alt="" loading="lazy" onerror="this.remove()">`
    : `<span>${initial}</span>`;
  const fc = frameClass(rank);
  const frame = FRAME_IMGS[fc]
    ? `<img class="avatar-frame" src="/static/frames/${FRAME_IMGS[fc]}.webp" alt="" loading="lazy" draggable="false" onerror="this.parentNode.classList.add('frame-missing');this.remove()">`
    : "";
  return `<span class="avatar-wrap ${fc} ${cls || ""}"><span class="avatar-core">${inner}</span>${frame}</span>`;
}
function currentReciter() {
  return (config.reciters || []).find(x =>
    x.id === me.settings.reciter || x.folder === me.settings.reciter ||
    x.hq === me.settings.reciter) || (config.reciters || [])[0] || {};
}
/* روابط صوت الآية مرتبة من الأسرع/الأخف للأبدل، محسوبة محليًا بلا API
   (دراسة 04): EveryAyah خفيف 64/40 ← عالٍ ← مرآة verses.quran.com
   ← Islamic Network 64 برقم الآية العالمي */
function ayahAudioUrls(surah, ayahNo) {
  const r = currentReciter();
  const code = String(surah).padStart(3, "0") + String(ayahNo).padStart(3, "0");
  const base = config.everyayah_base || "https://everyayah.com/data/";
  const urls = [`${base}${r.folder}/${code}.mp3`];
  if (r.hq) urls.push(`${base}${r.hq}/${code}.mp3`);
  if (r.mirror) urls.push(`https://verses.quran.com/${r.mirror}/mp3/${code}.mp3`);
  if (r.islamic && Array.isArray(config.ayah_counts)) {
    let g = ayahNo;
    for (let i = 0; i < surah - 1; i++) g += config.ayah_counts[i] || 0;
    if (g >= 1 && g <= 6236)
      urls.push(`https://cdn.islamic.network/quran/audio/64/${r.islamic}/${g}.mp3`);
  }
  return urls;
}
function ayahAudioUrl(surah, ayahNo) { return ayahAudioUrls(surah, ayahNo)[0]; }

/* كاش صوت صغير في الذاكرة: الآية الحالية والتالية تتحضّر بالخلفية
   (ملف خفيف ~50KB) فالسماع يبدأ لحظيًا، وسقف 12 آية */
const audioBlobCache = new Map();
function prefetchAyahAudio(surah, ayahNo) {
  if (!surah || !ayahNo) return;
  const url = ayahAudioUrl(surah, ayahNo);
  if (audioBlobCache.has(url)) return;
  audioBlobCache.set(url, null);
  fetch(url).then(r => { if (!r.ok) throw new Error("audio"); return r.blob(); })
    .then(b => {
      audioBlobCache.set(url, URL.createObjectURL(b));
      while (audioBlobCache.size > 12) {
        const [k, v] = audioBlobCache.entries().next().value;
        if (v) URL.revokeObjectURL(v);
        audioBlobCache.delete(k);
      }
    }).catch(() => audioBlobCache.delete(url));
}
function prefetchCurrentAndNextAudio() {
  const cur = session.passage[session.ayahIdx];
  const nxt = session.passage[session.ayahIdx + 1];
  if (cur) prefetchAyahAudio(cur.surah, cur.ayah);
  if (nxt) prefetchAyahAudio(nxt.surah, nxt.ayah);
}

/*TRACKER-START*/
/* بوابة كلمة كلمة صارمة بلا مقاطعة مكتوبة: التقدم بالترتيب فقط،
   والقفز أو الغلط الواضح يرجّع الآية بصريًا بلا جواهر وبلا اهتزاز. */
function normalizeArabic(s) {
  return (s || "")
    .replace(/[ً-ٰٟۖ-ۭـ]/g, "")
    .replace(/[ٱإأآ]/g, "ا").replace(/ى/g, "ي").replace(/ة/g, "ه")
    .replace(/ؤ/g, "و").replace(/ئ/g, "ي").replace(/ء/g, "")
    .replace(/[^ء-ي\s]/g, " ").replace(/\s+/g, " ").trim();
}
/* طي صوتي للمقارنة فقط: التعرف العامي يخلط حروفًا متقاربة المخرج */
function soundFold(w) {
  return w.replace(/[ذزظ]/g, "ز").replace(/[ثسص]/g, "س").replace(/[ضد]/g, "د")
    .replace(/ط/g, "ت").replace(/ق/g, "ك").replace(/ح/g, "ه").replace(/ع/g, "ا")
    .replace(/غ/g, "خ").replace(/(.)\1+/g, "$1");
}
function lev(a, b) {
  if (Math.abs(a.length - b.length) > 2) return 9;
  const dp = Array.from({ length: a.length + 1 }, (_, i) => [i, ...Array(b.length).fill(0)]);
  for (let j = 0; j <= b.length; j++) dp[0][j] = j;
  for (let i = 1; i <= a.length; i++)
    for (let j = 1; j <= b.length; j++)
      dp[i][j] = Math.min(dp[i-1][j] + 1, dp[i][j-1] + 1, dp[i-1][j-1] + (a[i-1] === b[j-1] ? 0 : 1));
  return dp[a.length][b.length];
}
/* فرق حرف واحد سببه حرف علّة (ا/و/ي) فقط: اختلاف رسم عثماني/إملائي
   مثل الصلاة/الصلوة والرحمان/الرحمن، لا كلمة مختلفة مثل يؤمنون/يوقنون */
function oneWeakEdit(a, b) {
  const weak = c => c === "ا" || c === "و" || c === "ي";
  if (a.length === b.length) {
    let diffs = 0;
    for (let i = 0; i < a.length; i++) {
      if (a[i] === b[i]) continue;
      if (++diffs > 1 || !(weak(a[i]) || weak(b[i]))) return false;
    }
    return diffs === 1;
  }
  if (Math.abs(a.length - b.length) !== 1) return false;
  const long = a.length > b.length ? a : b, short = a.length > b.length ? b : a;
  for (let i = 0; i < long.length; i++)
    if (weak(long[i]) && long.slice(0, i) + long.slice(i + 1) === short) return true;
  return false;
}
function wordMatch(spoken, expected) {
  if (!spoken || !expected) return false;
  if (spoken === expected) return true;
  const a = soundFold(spoken), b = soundFold(expected);
  if (a === b) return true;
  const strip = w => w.startsWith("ال") && w.length > 3 ? w.slice(2) : w;
  if (strip(a) === strip(b)) return true;
  if (a.length <= 2) return false; // تشويش قصير (اه/امم) ما يطابقش كلمات بالغلط
  if (oneWeakEdit(a, b) || oneWeakEdit(strip(a), strip(b))) return true;
  /* كلمة طويلة وغلطة حرف واحد من التعرف: تسامح، بس الكلمات القصيرة
     والمتوسطة بحروفها — يؤمنون لا تمر مكان يوقنون */
  if (b.length >= 8 && a[0] === b[0] && lev(a, b) <= 1) return true;
  /* نطق ناقص حرف أخير واحد في كلمة طويلة نسبيًا */
  if (Math.min(a.length, b.length) >= 5 && Math.abs(a.length - b.length) === 1 &&
      (b.startsWith(a) || a.startsWith(b))) return true;
  return false;
}
/* مطابقة قوية لكشف القفز فقط: الكلام اللي قدامنا فعلًا يطابق النص اللي
   قدام بالحروف (بعد طي الحروف المتقاربة)، لا بمطابقة ضبابية */
const strongMatch = (spoken, expected) =>
  !!spoken && !!expected && soundFold(spoken) === soundFold(expected);

class ReadingTracker {
  /* بوابة كلمة كلمة صارمة (أحمد): لا تقدم إلا بقول الكلمة الحالية صحيحة
     بالترتيب. الصرامة في الكلمة لا في التجويد: مطابقة صوتية متسامحة
     (همزات/حروف متقاربة/رسم) بلا تشكيل أو غنة.
     ثغرة أُصلحت: تخطي عبارة ثم قراءة ما بعدها كان يمرّ لما كلمة لاحقة
     تطابق المتخطاة بالصدفة (هم في الآية التالية، ويؤمنون مكان يوقنون).
     دلوقتي: تتابع كلمتين من النص اللي قدام = قفز واضح؛ الكلام اللي قدام
     يترمي ولا يكسب، ولو المتخطى عبارة (كلمتين+) ترجع الآية لأولها
     بصريًا، ولا تقدم بعدها إلا بإعادة مزامنة: العبارة المتخطاة وما بعدها
     بالترتيب، أو الآية من أولها. بلا كلام مكتوب وبلا اهتزاز. */
  constructor(words, startAyahIdx) {
    this.words = words; // {norm, letters, ayahIdx}
    this.ayahIdx = startAyahIdx || 0;
    const sw = words.findIndex(w => w.ayahIdx === this.ayahIdx);
    this.pointer = sw >= 0 ? sw : words.length;
    this.ayahWords = {};
    words.forEach((w, i) => { (this.ayahWords[w.ayahIdx] = this.ayahWords[w.ayahIdx] || []).push(i); });
    this.stray = [];        // كلمات متتالية لم تطابق الكلمة الحالية
    this.blocked = false;   // بعد قفز واضح: لا تقدم إلا بإعادة مزامنة
    this.resync = null;     // {fromPointer: n, fromHead: n} تقدم إعادة المزامنة
    this.basmalaIdx = 0;    // تقدم قول البسملة قبل أول آية سورة
  }
  /* الآية لا تكتمل إلا بكل كلماتها بالترتيب، فجواهرها كاملة بعد المراجعة */
  completeEvent(ai) { return { ayahIdx: ai, accuracy: 1 }; }
  ayahStart(ai) {
    const idxs = this.ayahWords[ai === undefined ? this.ayahIdx : ai] || [];
    return idxs.length ? idxs[0] : this.pointer;
  }
  /* إعادة الآية الحالية بهدوء بصري فقط: كلماتها ترجع باهتة، بلا جواهر
     عن المحاولة الغلط وبلا كلام مكتوب وبلا اهتزاز */
  resetAyah() {
    this.pointer = this.ayahStart();
    this.stray = [];
  }
  /* هل الشارد تتابع من النص اللي قدام؟ يرجع {start, run, skipped} أو null.
     نبحث في باقي الآية الحالية والآية التالية: القفز لما بعدهما يلتقطه
     تراكم الشارد الواضح. */
  detectAhead() {
    if (this.stray.length < 2) return null;
    const nextIdxs = this.ayahWords[this.ayahIdx + 1] || [];
    const limit = nextIdxs.length ? nextIdxs[nextIdxs.length - 1] : this.words.length - 1;
    let best = null;
    for (let s = this.pointer + 1; s <= limit; s++) {
      let run = 0;
      for (let len = Math.min(this.stray.length, limit - s + 1); len >= 2; len--) {
        const seg = this.stray.slice(-len);
        if (seg.every((t, k) => strongMatch(t, this.words[s + k].norm))) { run = len; break; }
      }
      if (run >= 2 && (!best || run > best.run))
        best = { start: s, run, skipped: s - this.pointer };
    }
    return best;
  }
  /* هل الشارد بداية الآية من أولها تاني (إعادة اختيارية)؟ */
  detectRestart() {
    const head = this.ayahStart();
    if (this.pointer <= head || this.stray.length < 3) return 0;
    for (let len = Math.min(this.stray.length, 6); len >= 3; len--) {
      const seg = this.stray.slice(-len);
      if (seg.every((t, k) => this.words[head + k] &&
          this.words[head + k].ayahIdx === this.ayahIdx &&
          wordMatch(t, this.words[head + k].norm))) return len;
    }
    return 0;
  }
  blockAfterJump(skipped) {
    /* تخطي عبارة (كلمتين+) أو دخول الآية التالية: الآية ترجع لأولها.
       تخطي كلمة واحدة (قد يكون سقوط تعرّف): المؤشر يقف عندها بلا إعادة،
       بس الكلام اللي قدام يترمي ولا يمرّرها بالصدفة. */
    if (skipped >= 2) this.resetAyah();
    this.stray = [];
    this.blocked = true;
    this.resync = { fromPointer: 0, fromHead: 0 };
  }
  /* أثناء الحجز: لا يقبل إلا تتابع إعادة مزامنة كامل — من الكلمة الحالية
     وما بعدها، أو من أول الآية — ثلاث كلمات بالترتيب (أو الآية كلها لو
     أقصر). كلمة واحدة مطابقة وسط كلام قدام (هم) لا تمرّر شيئًا. */
  feedBlocked(t, events) {
    const head = this.ayahStart();
    const needFrom = start => {
      const idxs = this.ayahWords[this.words[start] ? this.words[start].ayahIdx : this.ayahIdx] || [];
      return Math.max(1, Math.min(3, this.words.length - start,
        start === head ? idxs.length : 3));
    };
    const trySeq = (start, prog) => {
      const idx = start + prog;
      if (idx < this.words.length && wordMatch(t, this.words[idx].norm)) return prog + 1;
      if (start < this.words.length && wordMatch(t, this.words[start].norm)) return 1;
      return 0;
    };
    this.resync.fromPointer = trySeq(this.pointer, this.resync.fromPointer);
    this.resync.fromHead = head === this.pointer ? this.resync.fromPointer
                                                 : trySeq(head, this.resync.fromHead);
    let start = -1, prog = 0;
    if (this.resync.fromPointer >= needFrom(this.pointer)) {
      start = this.pointer; prog = this.resync.fromPointer;
    } else if (head !== this.pointer && this.resync.fromHead >= needFrom(head)) {
      start = head; prog = this.resync.fromHead;
    }
    if (start < 0) return;
    this.blocked = false; this.resync = null; this.stray = [];
    this.pointer = start;
    for (let k = 0; k < prog; k++) this.advance(events);
  }
  advance(events) {
    const cur = this.words[this.pointer];
    if (!cur) return;
    this.pointer++;
    const idxs = this.ayahWords[this.ayahIdx] || [];
    if (idxs.length && this.pointer > idxs[idxs.length - 1]) {
      events.push(this.completeEvent(this.ayahIdx));
      this.ayahIdx++;
    }
  }
  feed(tokens) {
    const events = [];
    const BASMALA = ["بسم", "الله", "الرحمن", "الرحيم"];
    for (const t of tokens) {
      if (this.pointer >= this.words.length) break;
      /* البسملة قبل أول آية سورة (غير الفاتحة والتوبة) لا تحجز البوابة
         ولا تُعد غلطًا ولا تكسب: تُبتلع بالترتيب ثم القراءة تبدأ */
      const cur0 = this.words[this.pointer];
      if (cur0 && cur0.ayah === 1 && cur0.surah !== 1 && cur0.surah !== 9 &&
          this.pointer === this.ayahStart()) {
        if (wordMatch(t, BASMALA[this.basmalaIdx])) {
          this.basmalaIdx = (this.basmalaIdx + 1) % BASMALA.length;
          continue;
        }
        if (this.basmalaIdx > 0 && wordMatch(t, BASMALA[0])) {
          this.basmalaIdx = 1;
          continue;
        }
        this.basmalaIdx = 0;
      }
      if (this.blocked) { this.feedBlocked(t, events); continue; }
      const cur = this.words[this.pointer];
      if (wordMatch(t, cur.norm)) {
        this.stray = [];
        this.advance(events);
        continue;
      }
      this.stray.push(t);
      const restart = this.detectRestart();
      if (restart) {
        this.pointer = this.ayahStart();
        this.stray = [];
        for (let k = 0; k < restart; k++) this.advance(events);
        continue;
      }
      const ahead = this.detectAhead();
      if (ahead) { this.blockAfterJump(ahead.skipped); continue; }
      /* كلام واضح غلط متراكم: أربع كلمات مفهومة متتالية لا تطابق الحالية
         ولا ما قدامها — ترجع الآية لأولها بصريًا ويُحجز التقدم للمزامنة.
         التشويش القصير وكلمة/كلمتين انتظار بلا عقاب. */
      const real = this.stray.filter(x => x.length >= 3);
      if (real.length >= 4) this.blockAfterJump(2);
    }
    return events;
  }
  /* للتوافق مع أي مستدعٍ قديم: الكلام الواضح الغلط صار يُكتشف داخل feed
     نفسه عبر الشارد المتراكم، فلا فحص منفصل على مستوى القطعة */
  isClearWrong() { return false; }
  isRestart() { return false; }
  /* محاكاة نتائج مؤقتة للتلوين واختيار بديل التعرف دون تغيير الحالة */
  simulate(tokens) {
    const c = new ReadingTracker(this.words, this.ayahIdx);
    c.pointer = this.pointer;
    c.stray = [...this.stray];
    c.blocked = this.blocked;
    c.basmalaIdx = this.basmalaIdx;
    c.resync = this.resync ? { ...this.resync } : null;
    const events = c.feed(tokens);
    return { pointer: c.pointer, events };
  }
}
/*TRACKER-END*/

/* تحليل علامات التجويد من AlQuran Cloud: [h[..] أو [h:11[..]
   يرجع كلمات، كل كلمة قائمة مقاطع {t: نص, r: قاعدة تجويد أو ""} */
function parseTajweed(markup) {
  /* محلل بمكدّس: الوسم قد يحتوي مسافة تفصل كلمتين أو وسمًا متداخلًا،
     والأقواس لا تصل للعرض أبدًا (مختبر على 6,236 آية: صفر تسرب) */
  const segments = [], stack = [];
  let buf = "";
  const flush = () => { if (buf) { segments.push({ r: stack[stack.length - 1] || "", t: buf }); buf = ""; } };
  for (let i = 0; i < markup.length; i++) {
    const c = markup[i];
    const tag = c === "[" ? /^\[([a-z])(?::\d+)?\[/.exec(markup.slice(i, i + 10)) : null;
    if (tag) {
      flush(); stack.push(tag[1]); i += tag[0].length - 1; continue;
    }
    if (c === "]") { flush(); stack.pop(); continue; }
    if (c !== "[") buf += c;
  }
  flush();
  const words = [];
  let cur = [];
  for (const seg of segments) {
    const parts = seg.t.split(/(\s+)/);
    for (const part of parts) {
      if (!part) continue;
      if (/^\s+$/.test(part)) { if (cur.length) { words.push(cur); cur = []; } }
      else cur.push({ r: seg.r, t: part });
    }
  }
  if (cur.length) words.push(cur);
  return words;
}
const wordPlain = runs => runs.map(x => x.t).join("");
const isBaseLetter = c => (c >= "\u0621" && c <= "\u064A") || c === "\u0671";
const isAllahWord = w => ["الله","لله","بالله","والله","فالله","تالله","اللهم","فلله","ولله"]
  .includes([...w].filter(isBaseLetter).join("").replace(/\u0671/g, "\u0627"));
/* اللون على الحرف الأساسي فقط وعلامات التشكيل بلون الحبر، ولفظ الجلالة أحمر */
const wordHtml = runs => {
  const plain = wordPlain(runs);
  if (isAllahWord(plain)) return `<span class="tj-allah">${esc(plain)}</span>`;
  return runs.map(x => [...x.t].map(c =>
    x.r && isBaseLetter(c) ? `<span class="tj tj-${x.r}">${esc(c)}</span>` : esc(c)
  ).join("")).join("");
};

/* حالة محرك المصحف معرّفة قبل أول عرض: init يعرض القراءة من الكاش
   تزامنيًا أثناء تحميل السكربت، فلا يجوز أن تكون بعدها (TDZ) */
const eng = { engine: null, page: null, renderer: null, hl: null, wordMap: [],
              tajweed: new Map(), applied: new Set(), dim: new Map(), loading: null, pageNo: null,
              cache: new Map() }; // صفحات محلّلة جاهزة: سابقة/حالية/تالية

const session = {
  active: false, recognition: null, passage: [], words: [], // words: {norm, letters, ayahIdx, el}
  pointer: 0, ayahIdx: 0, ayahStartAt: 0, nonceInfo: null, submitting: false,
  sessionGems: 0, matchedLetters: {}, heardTail: "", restartTimer: null, wantRestart: false,
  tracker: null, submitChain: Promise.resolve(), ayahStartedAt: {},
  listeningPaused: false, SR: null,
};

/* ---------- مزامنة الإتمامات المحفوظة: للأمام فقط، بلا فقدان ---------- */
let pendingFlush = null;
const lastServerPos = {};
const prefetchedPages = new Set();

function advancePos(pos, n) {
  let p = normPos(pos);
  for (let i = 0; i < n; i++) p = nextPosOf(p);
  return p;
}
function posDistance(a, b) { // عدد الآيات من a إلى b (تقريبي بالختمات)
  const rank = p => (p.khatma - 1) * 6236 +
    AYAH_COUNTS.slice(0, p.surah - 1).reduce((x, y) => x + y, 0) + p.ayah - 1;
  return rank(normPos(b)) - rank(normPos(a));
}
async function syncPositionToServer(username, pos) {
  // الخادم يقبل قفزة 100 آية كحد أقصى في الطلب؛ المزامنة الشرعية
  // الطويلة تتم على دفعات متتالية حتى الهدف
  let target = normPos(pos);
  for (let step = 0; step < 80; step++) {
    const known = lastServerPos[username];
    let chunk = target;
    if (known && posDistance(known, target) > 100)
      chunk = advancePos(known, 100);
    try {
      const data = await api("/api/reading/sync-position",
        { method: "POST", body: chunk });
      if (!validPos(data.position)) return null;
      lastServerPos[username] = normPos(data.position);
      mergePos(username, data.position);
      if (cmpPos(data.position, target) >= 0) return normPos(data.position);
      if (known && cmpPos(data.position, known) <= 0) return normPos(data.position);
    } catch (e) {
      if (e.status === 409 && !known) {
        // منعرفش موضع الخادم: نجيبه ونعيد على دفعات
        try {
          const n = await api("/api/reading/next");
          lastServerPos[username] = { surah: n.surah, ayah: n.ayah, khatma: n.khatma || 1 };
          continue;
        } catch (e2) { return null; }
      }
      return null; // بلا نت: الموضع المحلي محفوظ والمحاولة تتكرر
    }
  }
  return lastServerPos[username] || null;
}

/* إرسال قائمة الإتمامات بالترتيب. العنصر لا يُحذف إلا بعد تأكيد الخادم
   أو ثبوت أن الخادم عدّاه. لو الخادم ورا العنصر (إتمامات ضاعت قبل كده)
   يُزامَن موضعه للأمام لحد العنصر بلا جواهر عن الفجوة، ثم يُرسل العنصر. */
function flushPending(username) {
  username = username || (me && me.username);
  if (!username || !token) return Promise.resolve();
  if (pendingFlush) return pendingFlush;
  const genAtStart = pendingGen;
  pendingFlush = (async () => {
    let conflicts = 0;
    while (true) {
      const q = pendingQueue(username);
      if (!q.length) break;
      const entry = q[0];
      let n;
      try { n = await api("/api/reading/next"); }
      catch (e) { break; } // بلا نت: القائمة تفضل محفوظة
      const serverPos = { surah: n.surah, ayah: n.ayah, khatma: n.khatma || 1 };
      lastServerPos[username] = serverPos;
      mergePos(username, serverPos);
      if (cmpPos(serverPos, entry) > 0) {
        savePending(username, pendingQueue(username).slice(1)); // اتحسبت خلاص
        conflicts = 0;
        continue;
      }
      if (cmpPos(serverPos, entry) < 0) {
        const synced = await syncPositionToServer(username, entry);
        if (!synced || cmpPos(synced, entry) < 0) break;
        continue;
      }
      try {
        const data = await api("/api/reading/complete", { method: "POST", body: {
          nonce: n.nonce, surah: entry.surah, ayah: entry.ayah,
          accuracy: Math.round((entry.accuracy ?? 1) * 1000) / 1000,
          duration_ms: entry.duration_ms,
          correct_letters: entry.correct_letters,
          idempotency_key: entry.id,
          device_id: deviceId(),
        }});
        savePending(username, pendingQueue(username).slice(1));
        conflicts = 0;
        if (validPos(data.next)) {
          lastServerPos[username] = normPos(data.next);
          savePositionNow(username, data.next);
        }
        if (me && me.username === username) {
          const oldLevel = me.level;
          session.sessionGems += data.awarded || 0;
          const sg = $("#sessionGems"); if (sg) sg.textContent = fmt(session.sessionGems);
          /* المعروض = مؤكد الخادم + معلقة باقية، فتأكيد آية لا ينقص
             العدد ولسه آيات بعدها بتتزامن. العد التصاعدي عند وصول
             الجواهر يبدأ من قبل مكافأة الآية دي بصريًا فقط. */
          const displayedBefore = me.gems;
          me.gems = data.gems + pendingDelta(username);
          me.total_gems = data.total_gems + pendingDelta(username);
          me._gemsInclPending = true;
          recomputeLevel(me);
          gemsVersion++;
          const oldGems = Math.max(0, displayedBefore - (data.awarded || 0));
          const lp = localPos(username);
          if (lp) me.position = lp;
          cacheSet("me", me);
          if (data.awarded > 0 && currentView === "reading") {
            const ai = session.passage.findIndex(a => a.surah === entry.surah &&
              a.ayah === entry.ayah && (a.khatma || entry.khatma) === entry.khatma);
            const endEl = ai >= 0 ? document.querySelector(`[data-end="${ai}"]`) : null;
            flyGems(data.awarded, endEl && document.contains(endEl) ? endEl : null, () => {
              renderHeader(); const gc = $("#gemsCount"); if (gc) gc.textContent = fmt(oldGems);
              countUpGems(oldGems, me.gems);
              if (me.level > oldLevel) {
                const badge = $("#levelBadge");
                if (badge) { badge.classList.remove("level-up"); void badge.offsetWidth; badge.classList.add("level-up"); levelUpBurst(badge); }
              }
            });
          } else renderHeader();
        }
      } catch (e) {
        if (e.status === 409 && ++conflicts <= 3) continue; // nonce اتبدل: إعادة بموضع الخادم الحالي
        break;
      }
    }
    /* موضع محلي أبعد من الخادم بلا إتمامات معلقة (فجوة قديمة): مزامنة للأمام */
    const lp = localPos(username);
    const known = lastServerPos[username];
    if (lp && (!known || cmpPos(lp, known) > 0) && !pendingQueue(username).length)
      await syncPositionToServer(username, lp);
  })().finally(() => {
    pendingFlush = null;
    if (pendingGen !== genAtStart && pendingQueue(username).length)
      setTimeout(() => flushPending(username).catch(() => {}), 300);
  });
  return pendingFlush;
}

function passageCandidates(username) {
  return [cacheGet("passage"), cacheGet("passage_next")]
    .filter(p => p && Array.isArray(p.items) && p.items.length &&
                 (!p._username || p._username === username));
}
/* اختيار صفحة مخزنة تحتوي موضعنا المدمج، أو آخر صفحة قبل موضعنا (كلها
   مقروءة) — أبدًا صفحة ورا موضعنا ترجعنا للخلف */
function choosePassage(candidates, pos) {
  if (!pos) {
    const p = candidates[0];
    return p ? { p, startIndex: Math.min(p.start_index || 0, p.items.length) } : null;
  }
  for (const p of candidates) {
    const idx = p.items.findIndex(a => a.surah === pos.surah && a.ayah === pos.ayah &&
      (a.khatma || pos.khatma) === pos.khatma);
    if (idx >= 0) return { p, startIndex: idx };
  }
  let best = null;
  for (const p of candidates) {
    const implied = passageImpliedPos(p);
    if (implied && cmpPos(pos, implied) >= 0 &&
        (!best || cmpPos(implied, best.implied) > 0))
      best = { p, startIndex: p.items.length, implied };
  }
  return best;
}
/* تجهيز الصفحة التالية بالخلفية عشان قلب الصفحة والفتح بلا نت يكملوا */
function prefetchNextPassage(items, username) {
  if (!items || !items.length || !username || !token) return;
  const last = items[items.length - 1];
  const after = nextPosOf({ surah: last.surah, ayah: last.ayah, khatma: last.khatma || 1 });
  const key = username + ":" + after.khatma + ":" + after.surah + ":" + after.ayah;
  if (prefetchedPages.has(key)) return;
  const existing = cacheGet("passage_next");
  if (existing && existing._username === username &&
      choosePassage([existing], after)) { prefetchedPages.add(key); return; }
  prefetchedPages.add(key);
  api(`/api/reading/passage?surah=${after.surah}&ayah=${after.ayah}&khatma=${after.khatma}`)
    .then(p => cachePassage({ ...p, _prefetch: true }, username, "passage_next"))
    .catch(() => prefetchedPages.delete(key));
}

async function viewReading(fromCacheOnly, opts) {
  opts = opts || {};
  if (!opts.keepSession) stopSession();
  eng.gen = (eng.gen || 0) + 1; eng.page = null; eng.hl = null;
  const username = me.username;
  /* الموضع المدمج أحادي الاتجاه: المحلي، وموضع me، وموضع الصفحة
     المخزنة الأساسية — الأبعد للأمام هو مكاننا، حتى بلا نت */
  let merged = mergePos(username, me.position);
  const mainCached = cacheGet("passage");
  if (mainCached && !mainCached._prefetch &&
      (!mainCached._username || mainCached._username === username)) {
    const implied = passageImpliedPos(mainCached);
    if (implied) merged = mergePos(username, implied);
  }
  if (merged) { me.position = merged; cacheSet("me", me); }
  let passage, pageNo = null, startIndex = 0;
  const chosen = opts.fresh ? null : choosePassage(passageCandidates(username), merged);
  if (chosen) {
    passage = chosen.p.items; pageNo = chosen.p.page; startIndex = chosen.startIndex;
    if (!fromCacheOnly) {
      /* تحديث بالخلفية: نرفع الإتمامات المعلقة أولًا ثم نجيب صفحة الخادم.
         لو الخادم ورا موضعنا المحلي لا نخزن صفحته ولا نعيد العرض للخلف. */
      (async () => {
        await flushPending(username).catch(() => {});
        const p = await api("/api/reading/passage");
        const nowMerged = mergePos(username, p.position) || merged;
        if (nowMerged) me.position = nowMerged;
        const idx = p.items.findIndex(a => a.surah === nowMerged.surah &&
          a.ayah === nowMerged.ayah && (a.khatma || nowMerged.khatma) === nowMerged.khatma);
        if (idx < 0 && cmpPos(p.position, nowMerged) < 0) return;
        cachePassage(p, username);
        const changed = JSON.stringify(p.items.map(i => i.surah + ":" + i.ayah)) !==
                        JSON.stringify(passage.map(i => i.surah + ":" + i.ayah)) ||
                        (idx >= 0 && idx !== startIndex);
        if (changed && currentView === "reading") {
          if (!session.active) viewReading(true);
          else if (startIndex >= passage.length) flipPageKeepSession();
        } else prefetchNextPassage(p.items, username);
      })().catch(() => {});
    }
  } else {
    if (!opts.keepSession)
      $("#view").innerHTML = `<div class="card center muted"></div>`;
    try {
      await flushPending(username).catch(() => {});
      const p = await api("/api/reading/passage");
      const nowMerged = mergePos(username, p.position) || merged;
      if (nowMerged) me.position = nowMerged;
      const idx = p.items.findIndex(a => a.surah === nowMerged.surah &&
        a.ayah === nowMerged.ayah && (a.khatma || nowMerged.khatma) === nowMerged.khatma);
      if (idx >= 0 || cmpPos(p.position, nowMerged) >= 0) {
        passage = p.items; pageNo = p.page;
        startIndex = idx >= 0 ? idx : Math.min(p.start_index || 0, p.items.length);
        cachePassage(p, username);
      } else {
        /* الخادم ورا المحلي والمزامنة لم تتم: نعرض المخزن عند موضعنا،
           أو صفحة الخادم كلها مقروءة — لا رجوع للخلف أبدًا */
        const fb = choosePassage(passageCandidates(username), nowMerged);
        if (fb) { passage = fb.p.items; pageNo = fb.p.page; startIndex = fb.startIndex; }
        else { passage = p.items; pageNo = p.page; startIndex = p.items.length; }
      }
      merged = nowMerged;
    } catch (e) {
      const fb = choosePassage(passageCandidates(username), merged);
      if (fb && opts.keepSession) {
        passage = fb.p.items; pageNo = fb.p.page; startIndex = fb.startIndex;
      } else {
        if (!opts.keepSession)
          $("#view").innerHTML = `<div class="card"><div class="error">${esc(e.message)}</div></div>`;
        throw e;
      }
    }
  }
  session.passage = passage;
  session.ayahIdx = startIndex;
  if (!opts.keepSession) session.sessionGems = 0;
  session.matchedLetters = {}; session.heardTail = ""; session.ayahStartedAt = {};
  const shape = me.settings.shape || "emerald";
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  /* first قد تكون null لو الصفحة المخزنة كلها مقروءة وموضعنا في التالية:
     مكاننا المعروض هو الموضع المدمج نفسه، لا أول الصفحة */
  const first = passage[startIndex] || null;
  const head = passage[0];
  const posMeta = first
    ? { name: plainName(first.surah_name), ayah: first.ayah, khatma: first.khatma }
    : { name: merged && merged.surah === passage[passage.length - 1].surah
          ? plainName(passage[passage.length - 1].surah_name)
          : String(merged ? merged.surah : head.surah),
        ayah: merged ? merged.ayah : head.ayah,
        khatma: merged ? merged.khatma : head.khatma };
  prefetchNextPassage(passage, username);
  prefetchCurrentAndNextAudio();

  // كلمات كل آية بمقاطع التجويد الملوّنة (أو النص العادي لو التجويد غايب)
  const ayahWords = passage.map(a => a.tajweed
    ? parseTajweed(a.tajweed)
    : a.text.split(/\s+/).filter(Boolean).map(w => [{ r: "", t: w }]));

  let pageHtml = "", lastSurah = null;
  passage.forEach((a, ai) => {
    if (a.surah !== lastSurah) {
      lastSurah = a.surah;
      if (a.ayah === 1) {
        pageHtml += `<div class="surah-banner"><span class="cartouche">سُورَةُ ${esc(a.surah_name)}</span><span class="sub">آياتها ${fmt(a.ayahs_in_surah)} • الختمة ${fmt(a.khatma)}</span></div>`;
        if (a.surah !== 1 && a.surah !== 9)
          pageHtml += `<div class="bismillah">بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ</div>`;
      }
    }
    let wi = 0;
    const words = ayahWords[ai]
      .map(runs => normalizeArabic(wordPlain(runs))
        ? `<span class="w" data-a="${ai}" data-w="${wi++}">${wordHtml(runs)}</span>`
        : `<span class="mark">${wordHtml(runs)}</span>`).join(" ");
    const doneCls = ai < startIndex ? " ayah-done" : "";
    pageHtml += `<span class="ayah${doneCls}" data-ayah="${ai}">${words} <span class="ayah-end${ai < startIndex ? " done" : ""}" data-end="${ai}"><span>${arNum(a.ayah)}</span></span></span> `;
  });

  $("#view").innerHTML = `
  <div class="mushaf shape-${shape}${me.settings.mushaf_dark ? " mushaf-dark" : ""}" id="mushafCard">
    <div class="page-head">
      <span>${esc(plainName(head.surah_name))}</span>
      <span class="page-head-orn" aria-hidden="true">۞</span>
      <span>${head.juz ? "الجزء " + arNum(head.juz) : ""}</span>
    </div>
    <div class="page-text" id="pageText">${pageHtml}</div>
    <div class="tj-legend" aria-label="مفتاح ألوان التجويد">
      <span><i style="background:#c2189b"></i>مدّ ٦ حركات لزوماً</span>
      <span><i style="background:#ec1c7c"></i>مدّ واجب ٤ أو ٥ حركات</span>
      <span><i style="background:#f57c00"></i>مدّ ٢ أو ٤ أو ٦ جوازاً</span>
      <span><i style="background:#dd9a00"></i>مدّ حركتان</span>
      <span><i style="background:#1a9e4b"></i>إخفاء، ومواقع الغنّة (حركتان)</span>
      <span><i style="background:#a8a8a8"></i>إدغام، وما لا يُلفظ</span>
      <span><i style="background:#1e9be0"></i>قلقلة</span>
      <span><i style="background:#c62828"></i>لفظ الجلالة</span>
    </div>
    <div class="page-foot">
      <span class="pf-surah">سورة ${esc(plainName(head.surah_name))}</span>
      ${pageNo ? `<span class="pf-page">${pageNo}</span>` : "<span></span>"}
      <span class="pf-juz">${head.juz ? "جزء " + head.juz : ""}${head.hizb ? "، " + ["", "¼ ", "½ ", "¾ ", ""][(head.hizb_quarter - 1) % 4 + 1] + "الحزب " + head.hizb : ""}</span>
    </div>
    <div class="page-meta">${icon("book")} مكانك: سورة ${esc(posMeta.name)} آية ${fmt(posMeta.ayah)} • ${icon("flame")} الختمة رقم ${fmt(posMeta.khatma)}</div>
  </div>
  <div class="ad-banner ad-in-reading" ${config.settings.ads_enabled === false ? 'style="display:none"' : ""}><span class="ad-tag">إعلان</span>مساحة إعلانية</div>
  <div class="session-bar" id="sessionBar">
    <div class="session-top">
      ${SR ? `<button class="mic-main" id="micBtn" title="ابدأ القراءة" aria-label="ابدأ القراءة">${icon("mic")}</button>`
           : `<button class="mic-main" id="micBtn" disabled title="غير متاح في المتصفح ده">${icon("mic")}</button>`}
      <div class="session-info">
        <div class="t" id="sessionTitle">${SR ? "دوس مرة واحدة وابدأ القراءة" : "القراءة بالصوت من التطبيق"}</div>
        <div class="s" id="sessionSub">${SR
          ? "الكلمات واضحة قدامك، واللي تقوله صح يبهت بهدوء واللي جاي يفضل واضح. هنكمّل آية ورا آية لوحدنا والجواهر هتتضاف تلقائيًا."
          : "المتصفح ده مش بيدعم التعرف على الصوت، فكسب الجواهر بالقراءة بيكون من تطبيق إقرأ على الموبايل. هنا تقدر تسمع وتتابع مكانك."}</div>
      </div>
      <div class="session-gems"><div class="n">${icon("gem")}<span id="sessionGems">${fmt(session.sessionGems || 0)}</span></div><div class="l">جواهر الجلسة</div></div>
    </div>
    <div class="session-tools">
      <button class="tool-btn" id="listenBtn">${icon("volume")} اسمع الآية</button>
      <select id="reciterSel" aria-label="القارئ">
        ${config.reciters.map(r => `<option value="${r.id}" ${r.id === me.settings.reciter ? "selected" : ""}>${esc(r.name)}</option>`).join("")}
      </select>
    </div>
    <div class="heard-line hidden" id="heardLine"></div>
    <div id="readMsg"></div>
  </div>`;

  // بناء قائمة الكلمات المتوقعة، والمؤشر يبدأ من آية المستخدم الحالية
  session.words = [];
  passage.forEach((a, ai) => {
    let wi = 0;
    ayahWords[ai].forEach(runs => {
      const norm = normalizeArabic(wordPlain(runs));
      if (!norm) return;
      /* شظايا علامات التجويد (حرف واحد مثل «ط» في الصراط) تلتحم بالكلمة
         قبلها، عشان البوابة الصارمة ما تعلّقش القارئ على كلمة مش موجودة */
      const prev = session.words[session.words.length - 1];
      if (norm.length === 1 && prev && prev.ayahIdx === ai) {
        prev.norm += norm; prev.letters += 1; wi++; return;
      }
      session.words.push({ norm, letters: norm.length, ayahIdx: ai,
        surah: a.surah, ayah: a.ayah, wordNo: wi + 1,
        el: document.querySelector(`.w[data-a="${ai}"][data-w="${wi++}"]`) });
    });
  });
  session.tracker = new ReadingTracker(session.words, startIndex);
  session.pointer = session.tracker.pointer;
  paintWords(session.pointer);
  if (startIndex > 0 && session.words[session.pointer] && session.words[session.pointer].el)
    setTimeout(() => session.words[session.pointer].el.scrollIntoView({ block: "center" }), 60);

  $("#listenBtn").onclick = toggleListen;
  $("#reciterSel").onchange = async e => {
    me.settings.reciter = e.target.value;
    try { await api("/api/me/settings", { method: "PUT", body: { reciter: e.target.value } }); visualCheck(); }
    catch (err) { inlineError(err.message); }
  };
  if (SR) $("#micBtn").onclick = () => session.active ? stopSession(true) : startSession(SR);
  if (opts.keepSession && session.active) {
    const btn = $("#micBtn");
    btn.classList.add("recording"); btn.innerHTML = icon("stop"); btn.title = "إيقاف الجلسة";
    const bar = $("#sessionBar"); if (bar) bar.classList.add("listening");
    const hl = $("#heardLine");
    hl.classList.remove("hidden");
    hl.innerHTML = '<span class="wave" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></span>';
    const card = $("#mushafCard");
    if (card) card.scrollIntoView({ behavior: "smooth", block: "start" });
  }
  fitPageText();
  initEnginePage(pageNo, passage, ayahWords);
}


/* خط الصفحة يتدرج ليناسب المساحة: كل آيات الصفحة ظاهرة دفعة واحدة */
function fitPageText() {
  const pt = $("#pageText"), card = $("#mushafCard");
  if (!pt || !card) return;
  let size = 34;
  pt.style.fontSize = size + "px";
  const avail = Math.max(320, window.innerHeight - 235);
  while (size > 15 && pt.scrollHeight > avail) {
    size -= 1; pt.style.fontSize = size + "px";
  }
}

function currentAyah() { return session.passage[session.ayahIdx]; }

/* سماع الآية بجيل واحد: أي callback قديم يبطل، وتشغيل واحد فقط في
   أي لحظة، وAbortError من إيقاف يدوي لا يُعامل كفشل مصدر */
let listenGen = 0;
let listenPlaying = false;
function resetListenBtn() {
  const btn = $("#listenBtn");
  if (btn) btn.innerHTML = icon("volume") + " اسمع الآية";
}
function clearListenHighlight() {
  session.listenHighlight = -1;
  document.querySelectorAll(".w.listen-current")
    .forEach(el => el.classList.remove("listen-current"));
  if (typeof enginePaint === "function") enginePaint(session.pointer);
}
function stopListen(resume) {
  listenGen++;
  listenPlaying = false;
  if (audioEl) {
    audioEl.onended = null; // تصفير قبل الإيقاف حتى لا يشتغل callback قديم
    audioEl.onerror = null;
    try { audioEl.pause(); } catch (e) {}
  }
  resetListenBtn();
  clearListenHighlight();
  if (resume) resumeAfterReciter();
  else session.listeningPaused = false;
}
function resumeAfterReciter() {
  session.listeningPaused = false;
  if (session.active && session.SR) runRecognition(session.SR);
}
function toggleListen() {
  if (listenPlaying) { stopListen(true); return; }
  const a = currentAyah();
  if (!a) return;
  const gen = ++listenGen;
  listenPlaying = true; // single-flight تزامني
  /* كتم التعرف تمامًا قبل صوت القارئ حتى لا يُحسب قراءة للمستخدم */
  session.listeningPaused = true;
  if (session.recognition) { try { session.recognition.stop(); } catch (e) {} }
  const btn = $("#listenBtn");
  if (btn) btn.innerHTML = icon("pause") + " وقّف السماع";
  const done = () => {
    if (gen !== listenGen) return;
    listenPlaying = false;
    resetListenBtn();
    clearListenHighlight();
    resumeAfterReciter();
  };
  prefetchCurrentAndNextAudio();
  const urls = ayahAudioUrls(a.surah, a.ayah);
  const cached = audioBlobCache.get(urls[0]);
  if (cached) urls.unshift(cached);
  let attempt = 0;
  const playNext = () => {
    if (gen !== listenGen) return;
    if (attempt >= urls.length) {
      if (!session.active) inlineError("مش قادر أشغّل الصوت، اتأكد من النت");
      done(); return;
    }
    if (audioEl) { audioEl.onended = null; audioEl.onerror = null; }
    audioEl = new Audio(urls[attempt++]);
    audioEl.preload = "auto";
    audioEl.onended = done;
    /* سماع أثناء الجلسة من الكلمة اللي واقف عندها لحد آخر الآية
       بالظبط، ويقدر يوقفه بإيده وقت ما يحب. لا توقيتات مرخصة
       مطابقة للتسجيل لكل القراء، فبداية الكلمة والتظليل تقريبيان
       بتقسيم مدة الآية تناسبيًا بأوزان حروف كلماتها. التعرف مكتوم
       طول صوت الشيخ، ومؤشر القراءة والجواهر لا يتحركان بالسماع. */
    if (session.active) {
      const ayahWords = session.words.filter(w => w.ayahIdx === session.ayahIdx);
      const firstIdx = session.words.findIndex(w => w.ayahIdx === session.ayahIdx);
      const curInAyah = Math.min(
        Math.max(0, session.pointer - Math.max(0, firstIdx)),
        Math.max(0, ayahWords.length - 1));
      const weights = ayahWords.map(w => Math.max(1, w.letters || 1));
      const totalW = weights.reduce((x, y) => x + y, 0) || 1;
      const bounds = [0];
      weights.forEach(w => bounds.push(bounds[bounds.length - 1] + w / totalW));
      /* طلب أحمد 1.0.20: يبدأ بالكلمة اللي قبل اللي واقف عليها بس،
         ثم اللي واقف عليها ويكمل لآخر الآية؛ ولو على أول كلمة يبدأ منها */
      const startInAyah = Math.max(0, curInAyah - 1);
      const startFrac = bounds[startInAyah] || 0;
      audioEl.onloadedmetadata = () => {
        if (gen !== listenGen || !audioEl.duration) return;
        audioEl.currentTime = Math.max(0, startFrac * audioEl.duration - 0.12);
      };
      audioEl.ontimeupdate = () => {
        if (gen !== listenGen || !audioEl.duration) return;
        const frac = audioEl.currentTime / audioEl.duration;
        let idx = startInAyah;
        while (idx < ayahWords.length - 1 && frac >= bounds[idx + 1]) idx++;
        const globalIdx = Math.max(0, firstIdx) + idx;
        if (session.listenHighlight !== globalIdx) {
          clearListenHighlight();
          session.listenHighlight = globalIdx;
          const word = session.words[globalIdx];
          if (word && word.el) word.el.classList.add("listen-current");
          enginePaint(session.pointer);
        }
      };
    }
    audioEl.onerror = () => {
      if (gen === listenGen && audioEl && audioEl.paused) playNext();
    };
    audioEl.play().catch(e => {
      if (gen !== listenGen) return;
      if (e && e.name === "AbortError") return; // إيقاف يدوي، مش فشل
      playNext();
    });
  };
  playNext();
}
/* عكس الإبهات (أحمد 1.0.10): اللي اتقال يبهت، واللي لسه هيتقال
   ظاهر واضح بألوان التجويد ولفظ الجلالة الأحمر، والحالية مميزة بهدوء.
   الغلط الواضح يرجّع المؤشر لأول الآية فترجع كلماتها ظاهرة بصريًا. */
function paintWords(tentativePointer) {
  const p = Math.max(session.pointer, tentativePointer || 0);
  session.words.forEach((w, i) => {
    if (!w.el) return;
    w.el.classList.toggle("done", i < p);
    w.el.classList.toggle("current", i === p);
  });
  const cur = session.words[p];
  if (cur && cur.el && session.active && !eng.page)
    cur.el.scrollIntoView({ behavior: "smooth", block: "center" });
  // تلوين المحرك على المؤشر المعتمد فقط؛ المؤقت لا يُطبق فيتراجع وحده
  enginePaint(session.pointer);
}

function startSession(SR) {
  stopListen(false); // إعادة ضبط زر/علم السماع عند بدء الجلسة
  session.SR = SR; session.listeningPaused = false;
  session.active = true;
  session.wantRestart = true;
  session.ayahStartAt = Date.now();
  const btn = $("#micBtn");
  btn.classList.add("recording"); btn.innerHTML = icon("stop");
  btn.title = "إيقاف الجلسة";
  const bar = $("#sessionBar"); if (bar) bar.classList.add("listening");
  const hl = $("#heardLine");
  hl.classList.remove("hidden");
  hl.innerHTML = '<span class="wave" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></span>';
  session.ayahStartedAt[session.ayahIdx] = Date.now();
  paintWords(session.pointer);
  runRecognition(SR);
}

function runRecognition(SR) {
  const rec = new SR();
  session.recognition = rec;
  rec.lang = "ar-SA";
  rec.continuous = true;
  rec.interimResults = true;
  rec.maxAlternatives = 3;
  rec.onresult = e => {
    if (session.listeningPaused) return; // صوت القارئ لا يُحسب قراءة
    let interim = "";
    for (let i = e.resultIndex; i < e.results.length; i++) {
      const r = e.results[i];
      if (r.isFinal) {
        /* جرّب البدائل واختر أكثرها تقدمًا بالمؤشر */
        let best = null;
        for (let a = 0; a < r.length; a++) {
          const toks = normalizeArabic(r[a].transcript).split(" ").filter(Boolean);
          const sim = session.tracker ? session.tracker.simulate(toks) : { pointer: 0 };
          if (!best || sim.pointer > best.pointer) best = { toks, pointer: sim.pointer };
        }
        if (best) feedTokens(best.toks, true);
      } else interim += r[0].transcript + " ";
    }
    if (interim.trim() && session.tracker) {
      const toks = normalizeArabic(interim).split(" ").filter(Boolean);
      const sim = session.tracker.simulate(toks);
      paintWords(sim.pointer); // تلوين مؤقت فقط، التقدم والجواهر من النهائية
    }
  };
  rec.onerror = e => {
    if (e.error === "not-allowed" || e.error === "service-not-allowed") {
      stopSession(true);
      $("#readMsg").innerHTML = `<div class="error">الميكروفون مقفول. اسمح للموقع باستخدام الميكروفون من إعدادات المتصفح وجرّب تاني.</div>`;
    }
    // أخطاء تانية (no-speech / network / aborted) بنعيد التشغيل فورًا في onend دون فقدان موضع
  };
  rec.onend = () => {
    if (session.active && session.wantRestart && !session.listeningPaused) {
      session.restartTimer = setTimeout(() => { if (session.active) runRecognition(SR); }, 120);
    }
  };
  try { rec.start(); } catch (e) { /* هيتعاد من onend */ }
}

function feedTokens(tokens, isFinal) {
  if (!session.tracker || !tokens.length) return;
  if (flipping) { if (isFinal) flipQueue.push(tokens); return; }
  /* كشف القفز/الغلط الواضح/الإعادة داخل المتتبع نفسه عبر الكلمات
     الشاردة المتراكمة، فلا يمر كلام قدام ولا تُعاد الآية برسالة */
  const prevPointer = session.tracker.pointer;
  const events = session.tracker.feed(tokens);
  if (session.tracker.pointer < prevPointer && !events.length)
    session.ayahStartedAt[session.ayahIdx] = Date.now();
  session.pointer = session.tracker.pointer;
  paintWords(session.pointer);
  for (const ev of events) handleAyahComplete(ev);
}

/* إتمام آية: القراءة تكمل فورًا، والإرسال في سلسلة خلفية مرتبة بإعادة محاولة صامتة.
   لا رسائل ولا إعادة ولا تعليق مهما حدث في الشبكة. */
function handleAyahComplete(ev) {
  const ai = ev.ayahIdx;
  const a = session.passage[ai];
  if (!a) return;
  const endEl = document.querySelector(`[data-end="${ai}"]`);
  if (endEl) endEl.classList.add("done");
  const ayahEl = document.querySelector(`.ayah[data-ayah="${ai}"]`);
  if (ayahEl) ayahEl.classList.add("ayah-done");
  const started = session.ayahStartedAt[ai] || session.ayahStartAt || Date.now();
  const duration = Math.max(Date.now() - started, Math.ceil(a.letters * 46));
  session.ayahIdx = ai + 1;
  session.ayahStartedAt[session.ayahIdx] = Date.now();
  session.ayahStartAt = Date.now();
  const correctLetters = Math.max(0, Math.min(a.letters, Math.round(a.letters * ev.accuracy)));
  /* الحفظ الفوري قبل أي شبكة: الموضع التالي محليًا + الإتمام في قائمة
     محفوظة، فالخروج أو قطع النت لا يرجّع القارئ ولا يضيّع الجواهر.
     الإرسال بالخلفية من القائمة بالترتيب، والقراءة تكمل فورًا. */
  queueCompletion(me.username, {
    surah: a.surah, ayah: a.ayah, khatma: a.khatma || (me.position && me.position.khatma) || 1,
    accuracy: ev.accuracy, duration_ms: duration, correct_letters: correctLetters,
  });
  session.submitChain = flushPending(me.username).catch(() => {});
  prefetchCurrentAndNextAudio();
  if (session.ayahIdx >= session.passage.length) flipPageKeepSession();
  // الرسم مرة واحدة من feedTokens بعد معالجة كل الأحداث
}

let flipping = false;
let flipQueue = [];
async function flipPageKeepSession() {
  if (flipping || !session.active) return;
  flipping = true; flipQueue = [];
  const oldPageKey = session.passage.map(a => a.surah + ":" + a.ayah).join(",");
  try {
    /* قلب فوري من كاش الصفحة التالية المجهّزة بالخلفية دون انتظار
       سلسلة الإرسال؛ الشبكة تلحق بالخلفية والقراءة لا تقف */
    const cachedNext = cacheGet("passage_next");
    if (cachedNext && Array.isArray(cachedNext.items) && cachedNext.items.length &&
        cachedNext.items.map(a => a.surah + ":" + a.ayah).join(",") !== oldPageKey) {
      await viewReading(true, { keepSession: true });
      const key = session.passage.map(a => a.surah + ":" + a.ayah).join(",");
      if (key !== oldPageKey) return;
    }
    await Promise.race([
      session.submitChain.catch(() => {}),
      new Promise(r => setTimeout(r, 4000)), // مهلة: لا حبس للقلب على شبكة بطيئة
    ]);
    for (let attempt = 0; attempt < 3; attempt++) {
      await viewReading(false, { keepSession: true, fresh: true });
      const key = session.passage.map(a => a.surah + ":" + a.ayah).join(",");
      if (key !== oldPageKey || !session.active) break;
      await new Promise(r => setTimeout(r, 700));
      await session.submitChain.catch(() => {});
    }
  } catch (e) {} finally {
    flipping = false;
    const q = flipQueue; flipQueue = [];
    for (const toks of q) feedTokens(toks, true);
    paintWords(session.pointer);
  }
}

function stopSession(manual) {
  stopListen(false); // إعادة ضبط زر/علم السماع عند الإيقاف والتنقل
  const wasActive = session.active;
  session.active = false;
  session.wantRestart = false;
  clearTimeout(session.restartTimer);
  if (session.recognition) {
    session.recognition.onend = null;
    try { session.recognition.stop(); } catch (e) {}
    session.recognition = null;
  }
  const bar = $("#sessionBar"); if (bar) bar.classList.remove("listening");
  const hl = $("#heardLine"); if (hl) { hl.classList.add("hidden"); hl.innerHTML = ""; }
  const btn = $("#micBtn");
  if (btn && wasActive) {
    btn.classList.remove("recording"); btn.innerHTML = icon("mic");
    btn.title = "ابدأ القراءة";
    const t = $("#sessionTitle"), s = $("#sessionSub");
    if (t) t.textContent = "وقّفنا الجلسة";
    if (s) s.textContent = session.sessionGems
      ? `كسبت ${fmt(session.sessionGems)} جوهرة في الجلسة دي. دوس الميكروفون لما تحب تكمّل من مكانك.`
      : "دوس الميكروفون لما تحب تكمّل من مكانك.";
    paintWords(session.pointer);
  }
}

/* جواهر تطير في منحنى من نهاية الآية لعدّاد الجواهر فوق، وعند وصولها
   العدّاد يتوهج وينبض مع لمعة، وبعدين يعدّ تصاعديًا (onArrive) */
let flyChain = Promise.resolve();
function flyGems(count, fromEl, onArrive) {
  // طابور بصري واحد: دفعات الجواهر تطير بالترتيب لا فوق بعضها
  flyChain = flyChain.then(() => new Promise(resolve => {
    flyGemsNow(count, fromEl, () => { if (onArrive) onArrive(); resolve(); });
  })).catch(() => {});
}
function flyGemsNow(count, fromEl, onArrive) {
  const pill = $("#gemsPill");
  const card = $("#mushafCard");
  if (!pill || !card) { if (onArrive) onArrive(); return; }
  /* مصدر الانطلاق مرئي دائمًا: عنصر نهاية الآية قد يكون داخل نص
     مخفي display:none لما محرك المصحف يركب، فمستطيله صفر وينطلق
     من (0,0) شمال فوق. البديل: موضع الآية داخل كانفس/بطاقة المصحف */
  let sx, sy;
  const fr = fromEl && document.contains(fromEl)
    ? fromEl.getBoundingClientRect() : null;
  if (fr && fr.width > 0 && fr.height > 0) {
    sx = fr.left + fr.width / 2; sy = fr.top + fr.height / 2;
  } else {
    const canvas = document.querySelector(".engine-canvas");
    const base = (canvas || card).getBoundingClientRect();
    const ai = fromEl && fromEl.dataset ? Number(fromEl.dataset.end) : NaN;
    const frac = Number.isFinite(ai) && session.passage.length
      ? Math.min(0.95, Math.max(0.05, (ai + 1) / session.passage.length))
      : 0.5;
    sx = base.left + base.width / 2;
    sy = base.top + base.height * frac;
  }
  const to = pill.getBoundingClientRect();
  const tx = to.left + to.width / 2, ty = to.top + to.height / 2;
  const n = Math.min(16, Math.max(6, Math.round(count / 3)));
  let arrived = false;
  for (let k = 0; k < n; k++) {
    const g = document.createElement("div");
    g.className = "fly-gem"; g.innerHTML = icon("gem");
    g.style.left = (sx - 14) + "px"; g.style.top = (sy - 14) + "px";
    document.body.appendChild(g);
    const jx = (Math.random() * 90 - 45), jy = (Math.random() * 50 - 25);
    const dx = tx - sx + jx * 0.15, dy = ty - sy;
    const arc = Math.min(190, Math.abs(dy) * 0.45 + 70);
    const anim = g.animate([
      { transform: `translate(${jx}px, ${jy}px) scale(.55) rotate(0deg)`, opacity: 0 },
      { transform: `translate(${jx * 1.5}px, ${jy - 34}px) scale(1.12) rotate(-14deg)`, opacity: 1, offset: 0.18 },
      { transform: `translate(${dx * 0.55 + jx}px, ${dy * 0.55 - arc}px) scale(.95) rotate(16deg)`, opacity: 1, offset: 0.58 },
      { transform: `translate(${dx}px, ${dy}px) scale(.32) rotate(38deg)`, opacity: 0.9 },
    ], { duration: 980, delay: k * 55, easing: "cubic-bezier(.34,.72,.32,1)", fill: "forwards" });
    anim.onfinish = () => {
      g.remove();
      if (!arrived) {
        arrived = true;
        pill.classList.remove("glow-pop"); void pill.offsetWidth; pill.classList.add("glow-pop");
        sparkleBurst(tx, ty);
        if (onArrive) onArrive();
      }
    };
  }
}
function sparkleBurst(x, y) {
  for (let k = 0; k < 8; k++) {
    const s = document.createElement("div");
    s.className = "spark"; s.innerHTML = icon("sparkle");
    s.style.left = (x - 9) + "px"; s.style.top = (y - 9) + "px";
    document.body.appendChild(s);
    const ang = (k / 8) * Math.PI * 2 + Math.random() * 0.5;
    const dist = 34 + Math.random() * 30;
    const anim = s.animate([
      { transform: "translate(0,0) scale(.5) rotate(0deg)", opacity: 1 },
      { transform: `translate(${Math.cos(ang) * dist}px, ${Math.sin(ang) * dist}px) scale(1) rotate(70deg)`, opacity: 0 },
    ], { duration: 620, easing: "cubic-bezier(.2,.8,.3,1)", fill: "forwards" });
    anim.onfinish = () => s.remove();
  }
}
function countUpGems(from, to) {
  const el = $("#gemsCount"), t0 = performance.now();
  const step = t => {
    const p = Math.min(1, (t - t0) / 900);
    el.textContent = fmt(Math.round(from + (to - from) * p));
    if (p < 1) requestAnimationFrame(step);
  };
  requestAnimationFrame(step);
}

/* ---------- المحفظة والسحب ---------- */
const STATUS_AR = {
  pending: ["clock", "بيتراجع", "st-pending"],
  approved: ["check", "اتحوّل", "st-approved"],
  rejected: ["undo", "اترفض ورجعت الجواهر", "st-rejected"],
};
const statusPill = st => {
  const [ic, label, cls] = STATUS_AR[st] || ["info", st, "st-pending"];
  return `<span class="status-pill ${cls}">${icon(ic)}${label}</span>`;
};

/* شريط تحميل صورة البروفايل: تحت الصورة بس، في مكانه،
   بيبين النسبة وفاضل قد إيه، ومفيش أي رسالة طايرة */
function setAvatarBar(pct, txt, state) {
  const bar = $("#avatarBar"), fill = $("#avatarBarFill"),
    label = $("#avatarBarTxt"), num = $("#avatarBarPct");
  if (!bar || !fill || !label || !num) return;
  bar.classList.remove("hidden", "is-done", "is-error");
  if (state) bar.classList.add(state);
  const p = Math.max(0, Math.min(100, Math.round(pct || 0)));
  fill.style.width = p + "%";
  num.textContent = p + "%";
  label.textContent = txt || "";
  clearTimeout(bar._hideTimer);
  if (state === "is-done")
    bar._hideTimer = setTimeout(() => bar.classList.add("hidden"), 4500);
}
/* الصورة الجديدة تظهر لحظيًا في الترتيب كمان: نحدّث كاش الفترات
   التلاتة في مكانها بدل انتظار جلب جديد من الخادم */
function avatarSyncLeaderboard(url) {
  for (const period of ["daily", "weekly", "monthly"]) {
    const cached = lbCached(period);
    if (!cached) continue;
    let touched = false;
    (cached.items || []).forEach(r => {
      if (r.username === me.username) { r.avatar_url = url; touched = true; }
    });
    if (cached.me) { cached.me.avatar_url = url; touched = true; }
    if (touched) writeDataCache("lb_" + period, cached, lbStamp(period));
    if (currentView === "leaderboard" && lbPeriod === period && $("#lbBody"))
      lbRender(cached);
  }
}

async function viewWallet() {
  const settings = config.settings;
  const per = settings.gems_per_egp || 5000;
  const minWd = settings.min_withdraw_gems || 25000;
  const balanceMaxWd = Math.floor((me.gems || 0) / per) * per;
  const maxWd = me.withdraw_max_gems != null
    ? Math.max(0, Number(me.withdraw_max_gems) || 0) : balanceMaxWd;
  const withdrawPending = !!me.withdraw_pending;
  const canWd = maxWd >= minWd;
  const defaultAmt = maxWd > 0 ? maxWd
    : (!withdrawPending && (me.gems || 0) > 0 && (me.gems || 0) < per ? me.gems : 0);
  const sliderMaxWd = Math.max(defaultAmt, 1);
  const levelPer = me.level_gems || 10000;
  const levelProg = me.level_progress_gems != null
    ? me.level_progress_gems : (me.total_gems || 0) % levelPer;
  const levelRemain = Math.max(0, levelPer - levelProg);
  const levelPct = Math.min(100, levelProg * 100 / levelPer);
  const toMin = Math.max(0, minWd - (me.gems || 0));
  const toMinPct = Math.min(100, (me.gems || 0) * 100 / minWd);
  $("#view").innerHTML = `
  <div class="card profile-hero pf-hero"><span class="pf-animated-bg" aria-hidden="true"></span>
    <label class="profile-photo pf-photo" title="غيّر صورة البروفايل">
      <span class="pf-halo" aria-hidden="true"></span>
      ${avatarHtml(me.username, me.avatar_url, 0, "profile-avatar-wrap pf-avatar-wrap")}
      <span class="profile-cam pf-cam">${icon("camera")}</span>
      <input id="avatarInput" type="file" accept="image/*" hidden>
    </label>
    <div id="avatarBar" class="pf-upload hidden" role="status" aria-live="polite">
      <div class="pf-upload-track"><div class="pf-upload-fill" id="avatarBarFill"></div></div>
      <div class="pf-upload-meta"><span id="avatarBarTxt"></span><b id="avatarBarPct">0%</b></div>
    </div>
    <div class="profile-name pf-name">${esc(me.username)}</div>
    <div class="pf-level-row" dir="ltr">
      <span class="profile-level pf-lv"><span class="lv">LV</span><b id="pfLevelNum">${fmt(me.level)}</b>${icon("star")}</span>
      <div class="pf-level-bar"><div class="pf-level-fill" id="pfLevelFill" style="width:${levelPct}%"></div><span class="pf-level-remain" id="pfLevelRemain">${fmt(levelRemain)}</span></div>
    </div>
    <div class="pf-level-cap" id="pfLevelCap">فاضل ${fmt(levelRemain)} جوهرة وتطلع ليفل ${fmt((me.level || 0) + 1)}</div>
    <div class="pf-vault">
      <span class="pf-vault-gem">${icon("gem")}</span>
      <div class="pf-vault-main">
        <div class="balance-big pf-balance" id="pfBalance">${fmt(me.gems)} <span>جوهرة</span></div>
        <div class="pf-vault-egp" id="pfVaultEgp">يعني <b>${egpText(me.gems)}</b></div>
      </div>
    </div>
    ${canWd ? "" : `
    <div class="pf-min-box">
      <div class="pf-min-track"><div class="pf-min-fill" style="width:${toMinPct}%"></div></div>
      <div class="pf-min-txt">فاضل <b>${fmt(toMin)} جوهرة</b> وتوصل لأقل سحب (${fmt(minWd)} جوهرة)</div>
    </div>`}
    <p class="pf-photo-hint">دوس على صورتك عشان تغيّرها مجانًا في أي وقت</p>
    <div id="avatarMsg"></div>
    <div class="profile-stats pf-stats">
      <div class="pf-stat"><span class="pf-stat-ic">${icon("gem")}</span><b id="pfStatTotal">${fmt(me.total_gems)}</b><span class="pf-stat-lbl">كل اللي جمعته</span></div>
      <div class="pf-stat"><span class="pf-stat-ic">${icon("star")}</span><b id="pfStatLevel">${fmt(me.level)}</b><span class="pf-stat-lbl">الليفل</span></div>
      <div class="pf-stat"><span class="pf-stat-ic">${icon("book")}</span><b>${fmt(me.position.khatma)}</b><span class="pf-stat-lbl">الختمة رقم</span></div>
      <div class="pf-stat"><span class="pf-stat-ic">${icon("sparkle")}</span><b>${fmt(me.position.surah)}:${fmt(me.position.ayah)}</b><span class="pf-stat-lbl">سورة:آية</span></div>
    </div>
    <p class="small pf-rate">الجواهر هي الفلوس نفسها مش حاجتين منفصلين: كل ${fmt(per)} جوهرة = جنيه واحد، يعني ${fmt(minWd)} جوهرة = ${egpText(minWd)}، وده أقل سحب.</p>
  </div>
  <div class="card pf-card pf-wd-card">
    <div class="pf-sec-head">
      <img class="vf-cash-img" src="/static/vodafone-cash.png" alt="فودافون كاش">
      <h2>اسحب على فودافون كاش</h2>
    </div>
    <div id="wdMsg"></div>
    <label for="wdPhone">رقم فودافون كاش (11 رقم ويبدأ بـ010)</label>
    <div class="pf-phone-wrap">
      <span class="pf-phone-ic">${icon("phone")}</span>
      <input id="wdPhone" inputmode="numeric" maxlength="11" placeholder="010xxxxxxxx" dir="ltr">
    </div>
    <label for="wdRange">عدد الجواهر اللي عايز تسحبها</label>
    <div class="wd-slider-box pf-slider-box">
      <div class="wd-slider-val pf-slider-val" id="wdSliderVal"></div>
      <input id="wdRange" type="range" dir="ltr" aria-label="عدد الجواهر اللي عايز تسحبها"
        min="0" max="${sliderMaxWd}" step="${per}"
        value="${defaultAmt}">
      <div class="wd-slider-labels pf-slider-labels" dir="ltr"><span>0</span><span>الكل ${fmt(sliderMaxWd)}</span></div>
      <div class="pf-quick">
        <button type="button" class="pf-chip" data-wd-quick="min">أقل سحب</button>
        <button type="button" class="pf-chip" data-wd-quick="half">النص</button>
        <button type="button" class="pf-chip" data-wd-quick="all">الكل</button>
      </div>
      <div class="pf-wd-note" id="wdNote"></div>
    </div>
    <label for="wdAmount">أو اكتب العدد بنفسك</label>
    <div class="pf-amount-row">
      <input id="wdAmount" type="number" min="0" step="${per}" value="${defaultAmt}">
      <span class="pf-amount-unit">جوهرة</span>
    </div>
    <p class="muted pf-wd-egp" id="wdEgp"></p>
    <button class="btn btn-primary btn-block pf-wd-btn" id="wdBtn" ${canWd ? "" : "disabled"}>${icon("wallet")} اطلب السحب</button>
    <div class="pf-wd-arrival">${icon("clock")} الفلوس بتوصل <b>فوريًا</b>، وبحد أقصى <b>72 ساعة</b></div>
    <p class="small muted pf-wd-fine">الجواهر هتتخصم فورًا وطلبك هيتراجع، ولو اترفض هترجع لك جواهرك كاملة. الفلوس تشجيع على قراءة القرآن فقط.</p>
  </div>
  <div class="card pf-card pf-list-card">
    <div class="pf-sec-head"><span class="pf-sec-ic">${icon("receipt")}</span><h2>طلبات سحبك</h2></div>
    <div id="myWd" class="muted">${myWdHtml(readDataCache("my_wd"))}</div>
  </div>
  <div class="card pf-card pf-list-card">
    <div class="pf-sec-head"><span class="pf-sec-ic">${icon("receipt")}</span><h2>إثباتات السحب</h2></div>
    <p class="muted pf-sec-sub">ناس قرأت وكسبت وسحبت فعلًا، عقبالك يا بطل.</p>
    <div id="proofs" class="muted">${proofsHtml(readDataCache("proofs"))}</div>
  </div>`;
  const avatarInput = $("#avatarInput");
  if (avatarInput) avatarInput.onchange = async () => {
    const file = avatarInput.files && avatarInput.files[0];
    if (!file || avatarInput.disabled) return;
    const msg = $("#avatarMsg");
    const oldUrl = me.avatar_url || "";
    const core = document.querySelector(".profile-avatar-wrap .avatar-core");
    const showPreview = src => {
      if (!core) return;
      core.innerHTML = src
        ? `<img src="${esc(src)}" alt="">`
        : `<span>${esc((me.username || "؟").slice(0, 1).toUpperCase())}</span>`;
    };
    avatarInput.disabled = true;
    if (msg) msg.innerHTML = "";
    setAvatarBar(3, "بنجهّز صورتك…");
    try {
      if (file.type && !/^image\//.test(file.type))
        throw new Error("اختار صورة من معرضك يا بطل");
      if (file.size > 25_000_000)
        throw new Error("الصورة كبيرة أوي، اختار صورة أصغر");
      /* فك الصورة: createImageBitmap أولًا، ولو المتصفح رفضها
         (صيغ معرض غريبة) نجرب عنصر صورة عادي قبل ما نستسلم */
      let bmp = null;
      const withTimeout = (promise, ms) => Promise.race([promise,
        new Promise((_, rej) => setTimeout(() => rej(new Error("timeout")), ms))]);
      try { bmp = await withTimeout(
        createImageBitmap(file, { imageOrientation: "from-image" }), 4000); }
      catch (e1) {
        try { bmp = await withTimeout(createImageBitmap(file), 4000); }
        catch (e2) {
          bmp = await new Promise((res, rej) => {
            const url = URL.createObjectURL(file);
            const img = new Image();
            img.onload = () => { URL.revokeObjectURL(url); res(img); };
            img.onerror = () => { URL.revokeObjectURL(url); rej(new Error("الصورة دي مش عارفين نفتحها، جرّب صورة JPG أو PNG")); };
            img.src = url;
          });
        }
      }
      const bw = bmp.width || bmp.naturalWidth, bh = bmp.height || bmp.naturalHeight;
      const side = Math.min(bw, bh);
      const canvas = document.createElement("canvas");
      canvas.width = canvas.height = 256;
      canvas.getContext("2d").drawImage(bmp,
        (bw - side) / 2, (bh - side) / 2, side, side, 0, 0, 256, 256);
      if (bmp.close) bmp.close();
      const dataUrl = canvas.toDataURL("image/jpeg", .84);
      /* معاينة فورية في مكانها من غير إعادة رسم الصفحة، عشان
         شريط التحميل والرسائل يفضلوا عايشين قدام عينه */
      showPreview(dataUrl);
      setAvatarBar(12, "صورتك بتتحمّل…");
      const payload = JSON.stringify({ image_base64: dataUrl.split(",")[1] });
      const data = await new Promise((resolve, reject) => {
        const xhr = new XMLHttpRequest();
        xhr.open("POST", "/api/me/avatar");
        xhr.setRequestHeader("Content-Type", "application/json");
        if (token) xhr.setRequestHeader("Authorization", "Bearer " + token);
        xhr.timeout = 30000;
        xhr.upload.onprogress = e => {
          if (!e.lengthComputable || !e.total) {
            setAvatarBar(45, "صورتك بتتحمّل…");
            return;
          }
          const pct = 12 + (e.loaded * 83 / e.total);
          const remainKB = Math.max(0, Math.ceil((e.total - e.loaded) / 1024));
          setAvatarBar(pct, remainKB
            ? `صورتك بتتحمّل… فاضل ${fmt(remainKB)} كيلوبايت`
            : "خلاص قربت تخلص…");
        };
        xhr.onload = () => {
          let body = {};
          try { body = JSON.parse(xhr.responseText || "{}"); } catch (e) {}
          if (xhr.status >= 200 && xhr.status < 300) resolve(body);
          else {
            const err = new Error(body.detail || "حصلت مشكلة، جرّب تاني");
            err.status = xhr.status;
            reject(err);
          }
        };
        xhr.onerror = () => reject(new Error("الشبكة بطيئة أو مقطوعة، جرّب تاني"));
        xhr.ontimeout = () => reject(new Error("التحميل أخد وقت طويل، جرّب تاني"));
        xhr.send(payload);
      });
      me.avatar_url = data.avatar_url || dataUrl;
      cacheSet("me", me);
      showPreview(me.avatar_url);
      avatarSyncLeaderboard(me.avatar_url);
      setAvatarBar(100, "نزلت ✓ صورتك اتحدثت", "is-done");
    } catch (e) {
      me.avatar_url = oldUrl;
      showPreview(oldUrl);
      setAvatarBar(100, e.message || "حصلت مشكلة، جرّب تاني", "is-error");
    } finally {
      avatarInput.disabled = false;
      avatarInput.value = ""; // اختيار نفس الصورة تاني يشتغل
    }
  };
  /* منزلق السحب: الحركة تغيّر المبلغ والجنيهات فورًا وتتزامن مع
     خانة الرقم، والافتراضي هو الكل القابل للسحب. بيتحرك حتى لو
     الرصيد أقل من أقل سحب، والتنفيذ بس اللي واقف مع سبب واضح */
  const range = $("#wdRange"), amountInput = $("#wdAmount");
  /* المنزلق يتحرك دايمًا حتى لو الرصيد أقل من أقل سحب (من صفر
     لحد الحد الأدنى عشان تشوف هدفك)، وزرار التنفيذ بس هو اللي
     واقف لحد ما الرصيد يوصل للحد الأدنى */
  const rangeMin = 0;
  const rangeMax = sliderMaxWd;
  const snapWd = raw => {
    const clamped = Math.min(rangeMax, Math.max(rangeMin, Number(raw) || 0));
    if (clamped >= rangeMax) return rangeMax;
    return Math.min(rangeMax, Math.max(rangeMin, Math.round(clamped / per) * per));
  };
  const halfAmt = snapWd(rangeMax / 2);
  const syncWd = (raw, writeAmount) => {
    const amt = snapWd(raw);
    if (writeAmount) amountInput.value = amt;
    range.value = amt;
    const pct = rangeMax > rangeMin
      ? (amt - rangeMin) * 100 / (rangeMax - rangeMin) : 100;
    range.style.setProperty("--fill", pct + "%");
    $("#wdSliderVal").innerHTML =
      `${icon("gem")} ${fmt(amt)} جوهرة = <b>${egpText(amt)}</b>`;
    $("#wdEgp").innerHTML = canWd
      ? `هيوصلك <b>${egpText(amt)}</b> على فودافون كاش بعد الموافقة`
      : `رصيدك <b>${fmt(me.gems)} جوهرة</b> يعني <b>${egpText(me.gems)}</b>، وفاضل <b>${fmt(toMin)} جوهرة</b> عشان توصل لأقل سحب`;
    const note = $("#wdNote");
    if (withdrawPending)
      note.textContent = "عندك طلب سحب مستني المراجعة، فالمتاح دلوقتي صفر لحد ما يخلص.";
    else if (!canWd && maxWd > 0 && maxWd < balanceMaxWd)
      note.textContent = `المتاح دلوقتي ${fmt(maxWd)} جوهرة بس بسبب حد السحب اليومي، والمنزلق واقف على الكل المتاح.`;
    else if (!canWd)
      note.textContent = `حرّك المنزلق براحتك عشان تشوف هدفك، بس زرار التنفيذ واقف لأن رصيدك ${fmt(me.gems)} جوهرة ولسه فاضل ${fmt(toMin)} جوهرة عشان توصل لأقل سحب (${fmt(minWd)} جوهرة). اقرأ واجمع يا بطل.`;
    else if (maxWd === minWd)
      note.textContent = `ده كل اللي ينفع تسحبه دلوقتي، والسحب بمضاعفات ${fmt(per)} جوهرة، عشان كده المنزلق ثابت على مبلغ واحد.`;
    else note.textContent = "";
    document.querySelectorAll("[data-wd-quick]").forEach(chip => {
      const target = chip.dataset.wdQuick === "min" ? Math.min(minWd, rangeMax)
        : chip.dataset.wdQuick === "half" ? halfAmt : rangeMax;
      chip.classList.toggle("active", amt === target);
    });
    return amt;
  };
  range.addEventListener("input", () => syncWd(range.value, true));
  range.addEventListener("change", () => syncWd(range.value, true));
  amountInput.addEventListener("input", () => syncWd(amountInput.value, false));
  amountInput.addEventListener("change", () => syncWd(amountInput.value, true));
  document.querySelectorAll("[data-wd-quick]").forEach(chip => {
    chip.onclick = () => syncWd(
      chip.dataset.wdQuick === "min" ? Math.min(minWd, rangeMax)
        : chip.dataset.wdQuick === "half" ? halfAmt : rangeMax, true);
  });
  syncWd(defaultAmt, true);
  $("#wdBtn").onclick = async () => {
    const phone = $("#wdPhone").value.trim(), amount = Number($("#wdAmount").value || 0);
    $("#wdMsg").innerHTML = "";
    if (!/^010\d{8}$/.test(phone)) { $("#wdMsg").innerHTML = `<div class="error">الرقم لازم يكون 11 رقم ويبدأ بـ010</div>`; return; }
    if (amount < minWd) { $("#wdMsg").innerHTML = `<div class="error">أقل سحب ${fmt(minWd)} جوهرة</div>`; return; }
    if (amount % per !== 0) { $("#wdMsg").innerHTML = `<div class="error">المبلغ لازم يكون مضاعف ${fmt(per)} جوهرة (جنيهات كاملة)</div>`; return; }
    await twoStep($("#wdBtn"), async () => {
    try {
      const data = await api("/api/withdraw", { method: "POST", body: { phone, amount_gems: amount } });
      $("#wdMsg").innerHTML = `<div class="success">${esc(data.message)}</div>`;
      await refreshMe(); loadMyWithdrawals();
    } catch (e) { $("#wdMsg").innerHTML = `<div class="error">${esc(e.message)}</div>`; }
    });
  };
  loadMyWithdrawals(); fetchProofs().catch(() => {});
}
function myWdHtml(data) {
  if (!data || !Array.isArray(data.items)) return "";
  return data.items.length ? data.items.slice(0, 50).map(w => `
      <div class="list-row pf-row">
        <div class="avatar pf-row-ic">${icon("wallet")}</div>
        <div class="grow"><b>${egpText(w.amount_gems)}</b><span>${fmt(w.amount_gems)} جوهرة • ${relativeTime(w.created_at)}</span></div>
        ${statusPill(w.status)}
      </div>`).join("")
      : `<div class="pf-empty">لسه ما طلبتش سحب. اقرأ واجمع جواهر يا بطل.</div>`;
}
function fetchMyWithdrawals() {
  return fetchOnce("my_wd", async () => {
    const data = await api("/api/me/withdrawals");
    writeDataCache("my_wd", data);
    if (currentView === "wallet" && $("#myWd")) $("#myWd").innerHTML = myWdHtml(data);
    return data;
  });
}
async function loadMyWithdrawals() {
  const cached = readDataCache("my_wd");
  if (cached && $("#myWd")) $("#myWd").innerHTML = myWdHtml(cached);
  try { await fetchMyWithdrawals(); }
  catch (e) {
    if (!cached && $("#myWd")) $("#myWd").innerHTML = `<div class="error">${esc(e.message)}</div>`;
  }
}

function proofsHtml(data) {
  if (!data || !Array.isArray(data.items)) return "";
  return data.items.length ? data.items.slice(0, 50).map(w => {
    const own = me && w.username === me.username && me.avatar_url;
    const pic = w.avatar_url || own;
    return `
      <div class="list-row pf-row">
        <div class="avatar pf-row-ic">${pic
          ? `<img src="${esc(pic)}" alt="" loading="lazy" onerror="this.remove()">`
          : esc((w.username || "؟").slice(0, 1).toUpperCase())}</div>
        <div class="grow"><b>${esc(w.username)}</b><span>${relativeTime(w.decided_at || w.created_at)}</span></div>
        <div class="amt pf-amt">${egpText(w.amount_gems)}<div class="small muted">${fmt(w.amount_gems)} جوهرة</div></div>
      </div>`;
  }).join("")
      : `<div class="pf-empty">لسه مفيش سحوبات اتحوّلت. ممكن تكون أول واحد!</div>`;
}
function fetchProofs() {
  return fetchOnce("proofs", async () => {
    const data = await api("/api/withdrawals/public");
    writeDataCache("proofs", data);
    if ((currentView === "proofs" || currentView === "wallet") && $("#proofs")) $("#proofs").innerHTML = proofsHtml(data);
    return data;
  });
}
async function viewProofs() {
  const cached = readDataCache("proofs");
  $("#view").innerHTML = `<div class="card"><h2>${icon("receipt")} إثباتات السحب</h2>
    <p class="muted">ناس قرأت وكسبت وسحبت فعلًا، عقبالك يا بطل.</p><div id="proofs" class="muted">${proofsHtml(cached)}</div></div>`;
  try { await fetchProofs(); }
  catch (e) {
    if (!cached && $("#proofs")) $("#proofs").innerHTML = `<div class="error">${esc(e.message)}</div>`;
  }
}

let lbPeriod = "daily";
let lbTimer = null;
let championCelebrated = false;
function launchChampionFireworks() {
  if (championCelebrated || currentView !== "leaderboard") return;
  championCelebrated = true;
  const canvas = document.createElement("canvas");
  canvas.className = "champion-fireworks";
  canvas.width = window.innerWidth; canvas.height = window.innerHeight;
  document.body.appendChild(canvas);
  const ctx = canvas.getContext("2d");
  const colors = ["#f59e0b", "#38bdf8", "#ec4899", "#22c55e", "#a78bfa", "#fde68a"];
  const bursts = Array.from({ length: 5 }, (_, i) => ({
    x: canvas.width * (0.18 + i * 0.16), y: canvas.height * (0.22 + (i % 3) * 0.13),
    start: performance.now() + i * 260,
    color: colors[i % colors.length],
  }));
  const particles = [];
  bursts.forEach((burst) => {
    for (let i = 0; i < 42; i++) {
      const angle = Math.PI * 2 * i / 42;
      const speed = 2.2 + Math.random() * 3.4;
      particles.push({ ...burst, vx: Math.cos(angle) * speed, vy: Math.sin(angle) * speed });
    }
  });
  const started = performance.now();
  const draw = (now) => {
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    let alive = false;
    for (const particle of particles) {
      const age = (now - particle.start) / 1000;
      if (age < 0) { alive = true; continue; }
      if (age > 1.55) continue;
      alive = true;
      const x = particle.x + particle.vx * age * 62;
      const y = particle.y + particle.vy * age * 62 + age * age * 92;
      ctx.globalAlpha = Math.max(0, 1 - age / 1.55);
      ctx.strokeStyle = particle.color; ctx.fillStyle = particle.color; ctx.lineWidth = 2.4;
      ctx.beginPath(); ctx.moveTo(x, y);
      ctx.lineTo(x - particle.vx * 5, y - particle.vy * 5); ctx.stroke();
      ctx.beginPath(); ctx.arc(x, y, 2.4, 0, Math.PI * 2); ctx.fill();
    }
    ctx.globalAlpha = 1;
    if (alive && now - started < 3000) requestAnimationFrame(draw);
    else canvas.remove();
  };
  requestAnimationFrame(draw);
}
function lbRender(data) {
  const body = $("#lbBody");
  if (!body || !data) return;
  const items = (data.items || []).slice(0, 50);
  const iAmListed = items.some(r => r.username === me.username);
  const top = items.slice(0, 3), rest = items.slice(3);
  const podium = top.length ? `<div class="podium">${[1, 0, 2].map(idx => {
    const r = top[idx];
    if (!r) return `<div class="podium-slot empty"></div>`;
    const medal = icon("trophy");
    return `<div class="podium-slot p${idx + 1} ${r.username === me.username ? "me" : ""}${me.is_admin ? " lb-admin-click" : ""}"${me.is_admin ? ` data-lb-user="${esc(r.username)}" title="تفاصيل ${esc(r.username)}"` : ""}>
      <div class="podium-medal">${medal}</div>
      ${avatarHtml(r.username, r.avatar_url, r.rank, "podium-avatar-wrap")} 
      <b>${esc(r.username)}${r.username === me.username ? " (أنت)" : ""}</b>
      <span class="podium-rank">${fmt(r.rank)}</span>
      <span class="podium-gems">${icon("gem")} ${fmt(r.gems)}</span>
    </div>`;
  }).join("")}</div>` : "";
  const rows = rest.map(r => `
        <div class="list-row glass-row ${r.username === me.username ? "me" : ""}${me.is_admin ? " lb-admin-click" : ""}"${me.is_admin ? ` data-lb-user="${esc(r.username)}" title="تفاصيل ${esc(r.username)}"` : ""}>
          <div class="rank-medal">${fmt(r.rank)}</div>
          ${avatarHtml(r.username, r.avatar_url, r.rank, "")}
          <div class="grow"><b>${esc(r.username)}${r.username === me.username ? " (أنت)" : ""}</b></div>
          <div class="amt">${fmt(r.gems)} جوهرة</div>
        </div>`).join("");
  const myRow = (!iAmListed && data.me && data.me.rank) ? `
        <div class="list-row glass-row me my-rank-row${me.is_admin ? " lb-admin-click" : ""}"${me.is_admin ? ` data-lb-user="${esc(me.username)}" title="تفاصيل ${esc(me.username)}"` : ""}>
          <div class="rank-medal my">${fmt(data.me.rank)}</div>
          ${avatarHtml(me.username, (data.me && data.me.avatar_url) || me.avatar_url, data.me.rank, "")}
          <div class="grow"><b>${esc(me.username)} (أنت)</b><span>ترتيبك الحالي</span></div>
          <div class="amt">${fmt(data.me.gems)} جوهرة</div>
        </div>` : "";
  body.innerHTML = `
        <p class="muted">أنت جمعت <b>${fmt(data.me.gems)} جوهرة</b>${data.me.rank ? ` وترتيبك <b>${fmt(data.me.rank)}</b>` : ""} في الفترة دي.</p>
        ${items.length ? podium + rows + myRow : "لسه محدش جمع جواهر في الفترة دي. ابدأ أنت!"}`;
  if ((items[0] && items[0].username === me.username) ||
      (data.me && Number(data.me.rank) === 1)) launchChampionFireworks();
  if (me.is_admin) body.querySelectorAll("[data-lb-user]").forEach(el => {
    el.onclick = () => {
      /* نفس تفاصيل لوحة الأدمن بالظبط: صورة ورصيد ورسالة خاصة
         وحظر وليفل، وكلها بتأكيداتها */
      show("admin");
      activateAdminTab("users");
      loadUserDetail(el.dataset.lbUser);
    };
  });
}
async function viewLeaderboard() {
  /* آخر نسخة محفوظة تظهر فورًا، والتحديث بالخلفية بهدوء:
     لا دوّار ولا شاشة تحميل أبدًا حتى لو الجلب صعب أو فشل */
  const cached = lbCached(lbPeriod);
  championCelebrated = false;
  $("#view").innerHTML = `<div class="card leaderboard-animated"><h2>${icon("trophy")} الترتيب</h2>
    <div class="seg" id="lbSeg">
      <button data-p="daily" class="${lbPeriod === "daily" ? "active" : ""}">اليوم</button><button data-p="weekly" class="${lbPeriod === "weekly" ? "active" : ""}">الأسبوع</button><button data-p="monthly" class="${lbPeriod === "monthly" ? "active" : ""}">الشهر</button>
    </div><div id="lbBody" class="muted" style="margin-top:14px"></div></div>`;
  if (cached) lbRender(cached);
  const load = period => {
    lbPeriod = period;
    const c = lbCached(period);
    if (c) lbRender(c); // بلا كاش للفترة: المعروض الحالي يفضل لحد ما يوصل الجديد
    lbFetch(period).catch(e => {
      if (!lbCached(period) && currentView === "leaderboard" && lbPeriod === period && $("#lbBody") && !$("#lbBody").innerHTML)
        $("#lbBody").innerHTML = `<div class="error">${esc(e.message)}</div>`;
    });
  };
  $("#lbSeg").querySelectorAll("button").forEach(b => b.onclick = () => {
    $("#lbSeg").querySelectorAll("button").forEach(x => x.classList.remove("active"));
    b.classList.add("active"); load(b.dataset.p);
  });
  load(lbPeriod);
  /* تجهيز باقي الفترات بالخلفية فالتبديل بينها فوري */
  for (const period of ["daily", "weekly", "monthly"])
    if (period !== lbPeriod) lbFetch(period).catch(() => {});
  clearInterval(lbTimer);
  lbTimer = setInterval(() => {
    if (currentView !== "leaderboard" || !$("#lbBody")) { clearInterval(lbTimer); return; }
    lbFetch(lbPeriod).catch(() => {});
  }, 15000);
}

/* ---------- الإعدادات ---------- */
function viewSettings() {
  $("#view").innerHTML = `<div class="settings-animated">
  <div class="card"><h2>${icon("settings")} الإعدادات</h2>
    <label>المظهر</label>
    <div class="seg" id="themeSeg">
      <button data-t="light" class="${me.settings.theme === "light" ? "active" : ""}">${icon("sun")} فاتح</button>
      <button data-t="dark" class="${me.settings.theme === "dark" ? "active" : ""}">${icon("moon")} داكن</button>
    </div>
    <label style="margin-top:18px">داكن للمصحف فقط</label>
    <div class="seg" id="mushafDarkSeg">
      <button data-md="0" class="${me.settings.mushaf_dark ? "" : "active"}">كريمية</button>
      <button data-md="1" class="${me.settings.mushaf_dark ? "active" : ""}">سودة بحروف بيضة</button>
    </div>
    <label style="margin-top:18px">شكل صفحة المصحف</label>
    <select id="setShape">${config.shapes.map(s => `<option value="${s}" ${me.settings.shape === s ? "selected" : ""}>${SHAPE_NAMES[s] || s}</option>`).join("")}</select>
    <label style="margin-top:18px">القارئ الافتراضي</label>
    <select id="setReciter">${config.reciters.map(r => `<option value="${r.id}" ${r.id === me.settings.reciter ? "selected" : ""}>${esc(r.name)}</option>`).join("")}</select>
    <p class="small muted">اختياراتك بتتحفظ في حسابك، فهتلاقيها زي ما هي كل ما تفتح.</p>
  </div>
  <div class="card"><h2>${icon("bell")} الإشعارات</h2>
    <p class="muted">فعّل إشعارات المتصفح عشان توصلك إذاعات الإدارة وتنبيهات السحب أول بأول.</p>
    <button class="btn btn-gold" id="notifBtn">${icon("bell")} فعّل الإشعارات</button>
    <span class="muted small" id="notifState"></span>
  </div>
  <div class="card"><h2>${icon("key")} كلمة السر</h2>
    <div id="pwMsg"></div>
    <label>كلمة السر الحالية</label><input id="pwCur" type="password">
    <label>كلمة السر الجديدة</label><input id="pwNew" type="password">
    <div style="height:12px"></div>
    <button class="btn btn-primary" id="pwBtn">غيّر كلمة السر</button>
  </div>
  ${me.is_admin ? `<div class="card"><h2>${icon("shield")} لوحة الأدمن</h2><p class="muted">إحصائيات ومستخدمين وسحوبات وإذاعة وإعدادات.</p><button class="btn btn-primary" id="adminBtn">افتح لوحة الأدمن ${adminBadgeHtml()}</button></div>` : ""}
  <div class="card center">
    <p class="muted">أنت داخل باسم <b>${esc(me.username)}</b> • مكانك: سورة ${fmt(me.position.surah)} آية ${fmt(me.position.ayah)} • الختمة ${fmt(me.position.khatma)}</p>
    <button class="btn btn-ghost" id="logoutBtn">${icon("logout")} تسجيل الخروج</button>
  </div></div>`;
  const adminBtn = $("#adminBtn"); if (adminBtn) adminBtn.onclick = () => show("admin");
  const save = async patch => {
    Object.assign(me.settings, patch); applySettings();
    try { await api("/api/me/settings", { method: "PUT", body: patch }); visualCheck(); }
    catch (e) { inlineError(e.message); }
  };
  $("#themeSeg").querySelectorAll("button").forEach(b => b.onclick = () => {
    $("#themeSeg").querySelectorAll("button").forEach(x => x.classList.remove("active"));
    b.classList.add("active"); save({ theme: b.dataset.t });
  });
  $("#mushafDarkSeg").querySelectorAll("button").forEach(b => b.onclick = () => {
    $("#mushafDarkSeg").querySelectorAll("button").forEach(x => x.classList.remove("active"));
    b.classList.add("active"); save({ mushaf_dark: b.dataset.md === "1" });
  });
  $("#setShape").onchange = e => save({ shape: e.target.value });
  $("#setReciter").onchange = e => save({ reciter: e.target.value });
  const notifState = () => {
    $("#notifState").textContent = !("Notification" in window) ? "المتصفح ده مش بيدعم الإشعارات"
      : Notification.permission === "granted" ? "الإشعارات مفعّلة"
      : Notification.permission === "denied" ? "الإشعارات مقفولة من إعدادات المتصفح" : "";
  };
  notifState();
  $("#notifBtn").onclick = async () => {
    if ("Notification" in window) { await Notification.requestPermission(); notifState(); }
  };
  $("#pwBtn").onclick = async () => {
    try {
      const data = await api("/api/me/change-password", { method: "POST",
        body: { current_password: $("#pwCur").value, new_password: $("#pwNew").value } });
      $("#pwMsg").innerHTML = `<div class="success">${esc(data.message)}</div>`;
      $("#pwCur").value = $("#pwNew").value = "";
    } catch (e) { $("#pwMsg").innerHTML = `<div class="error">${esc(e.message)}</div>`; }
  };
  $("#logoutBtn").onclick = () => {
    stopSession();
    token = ""; me = null; localStorage.removeItem("iqra_token");
    document.documentElement.dataset.theme = "light";
    renderHeader(); renderTabs(); viewAuth();
  };
}

/* ---------- الإشعارات / الإذاعة ---------- */
function bcRender(data) {
  const body = $("#bcBody");
  if (!body || !data || !Array.isArray(data.items)) return;
  body.innerHTML = data.items.length ? data.items.slice(0, 50).map(b => {
    /* موافقة سحب موجهة: المبلغ يبان واضح سواء جاي في حقل مخصوص
       أو مكتوب في نص الرسالة من الخادم */
    const kind = b.kind || b.type || "";
    const isWd = kind === "withdraw_approved" || kind === "gems_added"
      || kind === "balance_added" || kind === "admin_gems"
      || b.amount_gems != null || b.amount_egp != null;
    const amount = b.amount_gems != null
      ? `${egpText(b.amount_gems)} • ${fmt(b.amount_gems)} جوهرة`
      : b.amount_egp != null ? `${fmt(b.amount_egp)} جنيه` : "";
    const mine = b.target_username && me && b.target_username === me.username;
    return `
      <div class="broadcast ${b.read ? "" : "unread"}${isWd ? " bc-withdraw" : ""}" data-id="${b.id}">
        ${b.title ? `<b>${esc(b.title)}</b><br>` : ""}${esc(b.body || "")}
        ${amount ? `<br><span class="bc-amount">${icon("wallet")} ${amount}</span>` : ""}
        ${b.image_url ? `<img src="${esc(b.image_url)}" alt="">` : ""}
        ${b.link_url ? `<div style="margin-top:8px"><a href="${esc(b.link_url)}" target="_blank" rel="noopener">${icon("link")} افتح الرابط</a></div>` : ""}
        <div class="when">${b.target_username ? (mine ? "ليك أنت • " : "خاصة لـ" + esc(b.target_username) + " • ") : ""}${icon("clock")} ${relativeTime(b.created_at)}</div>
      </div>`;
  }).join("") : "مفيش إشعارات دلوقتي.";
}
async function viewBroadcasts() {
  const cached = readDataCache("broadcasts");
  $("#view").innerHTML = `<div class="card"><h2>${icon("bell")} الإشعارات</h2><div id="bcBody" class="muted"></div></div>`;
  if (cached) bcRender(cached);
  try {
    const data = await fetchBroadcasts();
    const unread = data.items.filter(b => !b.read);
    if (unread.length) {
      await Promise.all(unread.map(b =>
        api(`/api/broadcasts/${b.id}/read`, { method: "POST" }).catch(() => {})));
      data.items.forEach(b => { b.read = true; });
      data.unread = 0;
      writeDataCache("broadcasts", data);
      if (currentView === "broadcasts") bcRender(data);
      const badge = $("#bellBadge");
      if (badge) { badge.textContent = 0; badge.classList.add("hidden"); }
    }
  } catch (e) {
    if (!cached && $("#bcBody")) $("#bcBody").innerHTML = `<div class="error">${esc(e.message)}</div>`;
  }
}

/* ---------- لوحة الأدمن: عرض فوري من الكاش وطلبات متوازية ----------
   الشاشة تترسم فورًا بآخر نسخة محفوظة (أو أصفار وإعدادات config لو
   أول مرة)، وكل الأقسام تتحدث بالخلفية بالتوازي وبهدوء، بلا شاشة
   تحميل أبدًا. التحديث قسمًا قسمًا حتى لا يمسح كتابة الأدمن في النماذج. */
let adminWdStatus = "all";
let adminPending = 0;
let adminSettingsDirty = false;
/* تبويبات الأدمن: كل قسم لوحده واضح، والتنقل فوري بلا إعادة رسم
   ولا فقدان كتابة في النماذج؛ آخر تبويب يفضل زي ما هو عند الرجوع */
let adminTab = "overview";
const ADMIN_TABS = [
  ["overview", "chart", "نظرة عامة"],
  ["withdrawals", "wallet", "طلبات السحب"],
  ["users", "users", "المستخدمون"],
  ["banned", "ban", "المحظورون"],
  ["broadcast", "megaphone", "الإذاعة"],
  ["texts", "sparkle", "الكلمات"],
  ["settings", "settings", "الإعدادات"],
];
function activateAdminTab(id) {
  if (!ADMIN_TABS.some(t => t[0] === id)) id = "overview";
  adminTab = id;
  document.querySelectorAll("[data-admin-tab]").forEach(b => {
    const on = b.dataset.adminTab === id;
    b.classList.toggle("active", on);
    b.setAttribute("aria-selected", on ? "true" : "false");
  });
  document.querySelectorAll("[data-admin-panel]").forEach(p => {
    p.hidden = p.dataset.adminPanel !== id;
  });
}
const ADMIN_FLAGS = [
  ["earning_enabled", "كسب الجواهر", true], ["reading_enabled", "القراءة"],
  ["withdraw_enabled", "السحب"], ["registration_enabled", "تسجيل حسابات جديدة", true],
  ["leaderboard_enabled", "الترتيب"], ["broadcasts_enabled", "الإذاعة والإشعارات"],
  ["ads_enabled", "بانر الإعلانات"], ["maintenance_mode", "وضع الصيانة"],
];
function setAdminPending(n) {
  adminPending = Math.max(0, Number(n) || 0);
  document.querySelectorAll(".admin-badge").forEach(b => {
    b.textContent = fmt(adminPending);
    b.classList.toggle("hidden", !me || !me.is_admin || adminPending <= 0);
  });
}
function adminBadgeHtml() {
  return (me && me.is_admin && adminPending > 0)
    ? `<span class="admin-badge">${fmt(adminPending)}</span>` : `<span class="admin-badge hidden"></span>`;
}
function adminStatsHtml(stats) {
  const zero = { gems: 0, count: 0 };
  const st = stats || { transferred_today: zero, transferred_month: zero,
    transferred_total: zero, users_total: 0, users_new_today: 0, users_banned: 0,
    pending_withdrawals: 0, gems_issued_today: 0, gems_issued_week: 0,
    gems_issued_month: 0, gems_issued_total: 0 };
  const wd = (label, x) => `<div class="stat"><div class="num">${egpText(x.gems)}</div>
    <div class="lbl">${label}<br>${fmt(x.gems)} جوهرة • ${fmt(x.count)} طلب</div></div>`;
  return `
    <div class="stat-sec">الناس جمعت جواهر</div>
    <div class="stat"><div class="num">${fmt(st.gems_issued_today)}</div><div class="lbl">النهاردة</div></div>
    <div class="stat"><div class="num">${fmt(st.gems_issued_week)}</div><div class="lbl">الأسبوع ده</div></div>
    <div class="stat"><div class="num">${fmt(st.gems_issued_month)}</div><div class="lbl">الشهر ده</div></div>
    <div class="stat"><div class="num">${fmt(st.gems_issued_total)}</div><div class="lbl">الإجمالي</div></div>
    <div class="stat-sec">الناس سحبت</div>
    ${wd("سحبوا النهاردة", st.transferred_today)}
    ${wd("سحبوا الشهر ده", st.transferred_month)}
    ${wd("إجمالي السحب", st.transferred_total)}
    <div class="stat"><div class="num">${fmt(st.pending_withdrawals)}</div><div class="lbl">طلبات مستنية</div></div>
    <div class="stat-sec">الناس</div>
    <div class="stat"><div class="num">${fmt(st.users_total)}</div><div class="lbl">كل المستخدمين</div></div>
    <div class="stat"><div class="num">${fmt(st.users_new_today)}</div><div class="lbl">جدد النهاردة</div></div>
    <div class="stat"><div class="num">${fmt(st.users_banned)}</div><div class="lbl">المحظورين</div></div>`;
}
function adminWdHtml(data) {
  if (!data || !Array.isArray(data.items)) return "";
  return data.items.length ? data.items.slice(0, 50).map(w => `
        <div class="broadcast admin-wd-card ${w.status === "pending" ? "is-pending" : ""}">
          <div class="admin-wd-head"><b>${esc(w.username)}</b>${statusPill(w.status)}</div>
          <div class="admin-wd-amt">${egpText(w.amount_gems)} <span>• ${fmt(w.amount_gems)} جوهرة</span></div>
          <div class="when">${icon("clock")} ${relativeTime(w.created_at)} • الرقم ${esc(w.phone)}</div>
          <div class="admin-wd-dial"><span class="dial">${esc(w.dial_code)}</span>
          <button class="btn btn-ghost btn-sm" data-copy="${esc(w.dial_code)}">${icon("copy")} انسخ كود التحويل</button></div>
          ${w.status === "pending" ? `<div class="admin-actions">
            <button class="btn btn-primary" data-approve="${w.id}">${icon("check")} حوّلت، وافق</button>
            <button class="btn btn-danger" data-reject="${w.id}">${icon("undo")} ارفض ورجّع الجواهر</button>
            <button class="btn btn-ghost" data-detail="${esc(w.username)}">تفاصيل المستخدم</button>
          </div>` : ""}
        </div>`).join("") : `<div class="admin-empty">مفيش طلبات هنا.</div>`;
}
function adminUsersHtml(data) {
  if (!data || !Array.isArray(data.items)) return "";
  return data.items.length ? data.items.slice(0, 50).map(u => `
        <div class="list-row admin-user-row">
          ${avatarHtml(u.username, u.avatar_url, 0, "")}
          <div class="grow"><b>${esc(u.username)}${u.banned ? ` <span class="admin-tag tag-banned">محظور</span>` : ""}${u.is_admin ? ` <span class="admin-tag tag-admin">أدمن</span>` : ""}</b>
          <span>${fmt(u.gems)} جوهرة • ليفل ${fmt(u.level)} • سورة ${fmt(u.position.surah)} آية ${fmt(u.position.ayah)}</span></div>
          <button class="btn btn-ghost btn-sm" data-u="${esc(u.username)}">تفاصيل</button>
        </div>`).join("")
        : `<div class="admin-empty">مفيش مستخدمين بالاسم ده.</div>`;
}
function adminBcHtml(data) {
  if (!data || !Array.isArray(data.items)) return "";
  return data.items.length ? data.items.slice(0, 50).map(b => `
        <div class="broadcast">${b.title ? `<b>${esc(b.title)}</b><br>` : ""}${esc(b.body)}
        <div class="when">${icon("clock")} ${relativeTime(b.created_at)} • <span class="bc-remaining">${remainingTime(b.expires_at)}</span></div>
        <button class="btn btn-danger btn-sm" style="margin-top:9px" data-del="${b.id}">${icon("trash")} احذف الإذاعة</button></div>`).join("")
        : `<div class="admin-empty">لسه ما بعتش إذاعات.</div>`;
}
function bindAdminWd() {
  const box = $("#adminWd");
  if (!box) return;
  box.querySelectorAll("[data-copy]").forEach(b => b.onclick = () => {
    navigator.clipboard.writeText(b.dataset.copy).then(() => visualCheck());
  });
  const decide = (btn, action) => twoStep(btn, async () => {
    try {
      await api(`/api/admin/withdrawals/${btn.dataset[action]}/${action}`, { method: "POST" });
      visualCheck();
      /* تحديث تفاؤلي فوري: الطلب يختفي من المعلقة والعداد ينقص،
         ثم مزامنة هادئة بالخلفية بلا إعادة رسم الشاشة */
      for (const key of ["admin_wd_pending", "admin_wd_all"]) {
        const cached = readDataCache(key);
        if (cached && Array.isArray(cached.items)) {
          cached.items = cached.items.filter(w => String(w.id) !== String(btn.dataset[action]));
          writeDataCache(key, cached);
          if (key === "admin_wd_all") { box.innerHTML = adminWdHtml(cached); bindAdminWd(); }
        }
      }
      const stats = readDataCache("admin_stats");
      if (stats && stats.pending_withdrawals > 0) {
        stats.pending_withdrawals--; setAdminPending(stats.pending_withdrawals);
        writeDataCache("admin_stats", stats);
        if ($("#adminStats")) $("#adminStats").innerHTML = adminStatsHtml(stats);
      }
      fetchAdminStats().catch(() => {});
      fetchAdminWd(adminWdStatus).catch(() => {});
    } catch (e) { inlineError(e.message); }
  });
  box.querySelectorAll("[data-approve]").forEach(b => b.onclick = () => decide(b, "approve"));
  box.querySelectorAll("[data-reject]").forEach(b => b.onclick = () => decide(b, "reject"));
  box.querySelectorAll("[data-detail]").forEach(b => b.onclick = () => loadUserDetail(b.dataset.detail));
}
function bindAdminUsers() {
  const box = $("#adminUsers");
  if (!box) return;
  box.querySelectorAll("[data-u]").forEach(b => b.onclick = () => loadUserDetail(b.dataset.u));
}
function bindAdminBc() {
  const box = $("#adminBc");
  if (!box) return;
  box.querySelectorAll("[data-del]").forEach(b => b.onclick = () =>
    twoStep(b, async () => {
      try {
        await api("/api/admin/broadcasts/" + b.dataset.del, { method: "DELETE" });
        visualCheck();
        const cached = readDataCache("admin_bc");
        if (cached && Array.isArray(cached.items)) {
          cached.items = cached.items.filter(x => String(x.id) !== String(b.dataset.del));
          writeDataCache("admin_bc", cached);
          box.innerHTML = adminBcHtml(cached); bindAdminBc();
        }
        fetchAdminBc().catch(() => {});
      } catch (e) { inlineError(e.message); }
    }));
}
function fetchAdminStats() {
  return fetchOnce("admin_stats", async () => {
    const data = await api("/api/admin/stats");
    writeDataCache("admin_stats", data); setAdminPending(data.pending_withdrawals);
    if (currentView === "admin" && $("#adminStats"))
      $("#adminStats").innerHTML = adminStatsHtml(data);
    return data;
  });
}
function applyAdminSettings(s) {
  if (!s || adminSettingsDirty || currentView !== "admin") return;
  document.querySelectorAll("[data-flag]").forEach(el => {
    const v = s[el.dataset.flag];
    el.checked = v === undefined ? el.dataset.default === "1" : !!v;
  });
  const set = (id, v) => { const el = $(id); if (el && document.activeElement !== el) el.value = v; };
  set("#setAccuracy", s.min_accuracy);
  const capOn = $("#setCapOn"), capVal = $("#setCap");
  if (capOn && capVal && document.activeElement !== capVal) {
    capOn.checked = (+s.daily_gem_cap || 0) > 0;
    capVal.value = (+s.daily_gem_cap || 0) > 0 ? s.daily_gem_cap : "";
    capVal.disabled = !capOn.checked;
  }
  set("#setWdLimit", s.daily_withdraw_egp_limit ?? 50);
  set("#setPerEgp", s.gems_per_egp); set("#setMinWd", s.min_withdraw_gems);
  set("#setLevel", s.level_gems); set("#setMaintMsg", s.maintenance_message || "");
}
function fetchAdminSettings() {
  return fetchOnce("admin_settings", async () => {
    const data = await api("/api/admin/settings");
    writeDataCache("admin_settings", data.settings);
    applyAdminSettings(data.settings);
    return data;
  });
}
function fetchAdminWd(status) {
  return fetchOnce("admin_wd_" + status, async () => {
    const data = await api("/api/admin/withdrawals?status=" + status);
    writeDataCache("admin_wd_" + status, data);
    if (status === "pending" && Array.isArray(data.items)) setAdminPending(data.items.length);
    if (currentView === "admin" && adminWdStatus === status && $("#adminWd")) {
      $("#adminWd").innerHTML = adminWdHtml(data); bindAdminWd();
    }
    return data;
  });
}
function adminBannedHtml(data) {
  if (!data || !Array.isArray(data.items)) return "";
  return data.items.length ? data.items.map(u => `
        <div class="list-row admin-user-row">
          ${avatarHtml(u.username, u.avatar_url, 0, "")}
          <div class="grow"><b>${esc(u.username)} <span class="admin-tag tag-banned">محظور</span></b>
          <span>${fmt(u.gems)} جوهرة • ليفل ${fmt(u.level)}</span></div>
          <button class="btn btn-primary btn-sm" data-unban="${esc(u.username)}">إلغاء الحظر</button>
        </div>`).join("")
        : `<div class="admin-empty">مفيش ناس محظورة دلوقتي.</div>`;
}
function bindAdminBanned() {
  const box = $("#adminBanned");
  if (!box) return;
  box.querySelectorAll("[data-unban]").forEach(b => b.onclick = () => twoStep(b, async () => {
    try {
      await api(`/api/admin/users/${encodeURIComponent(b.dataset.unban)}/ban`,
        { method: "POST", body: { banned: false } });
      visualCheck(); fetchAdminBanned().catch(() => {}); fetchAdminUsers("").catch(() => {});
    } catch (e) { inlineError(e.message); }
  }));
}
function fetchAdminBanned() {
  return fetchOnce("admin_banned", async () => {
    const data = await api("/api/admin/users?banned=true");
    writeDataCache("admin_banned", data);
    if (currentView === "admin" && $("#adminBanned")) {
      $("#adminBanned").innerHTML = adminBannedHtml(data); bindAdminBanned();
    }
    return data;
  });
}
function fetchAdminUsers(q) {
  q = q || "";
  return fetchOnce("admin_users_" + q, async () => {
    const data = await api("/api/admin/users?q=" + encodeURIComponent(q));
    writeDataCache("admin_users_" + q, data);
    const search = $("#userSearch");
    if (currentView === "admin" && $("#adminUsers") &&
        (!search || search.value.trim() === q)) {
      $("#adminUsers").innerHTML = adminUsersHtml(data); bindAdminUsers();
    }
    return data;
  });
}
function fetchAdminBc() {
  return fetchOnce("admin_bc", async () => {
    const data = await api("/api/admin/broadcasts");
    writeDataCache("admin_bc", data);
    if (currentView === "admin" && $("#adminBc")) {
      $("#adminBc").innerHTML = adminBcHtml(data); bindAdminBc();
    }
    return data;
  });
}
/* كل طلبات الأدمن متوازية، لا واحد ورا التاني */
function prefetchAdmin() {
  if (!me || !me.is_admin || !token) return Promise.resolve();
  return Promise.allSettled([
    fetchAdminStats(), fetchAdminSettings(), fetchAdminWd("all"),
    fetchAdminWd("pending"), fetchAdminUsers(""), fetchAdminBanned(), fetchAdminBc(), fetchAdminTexts(),
  ]);
}

/* ===== قسم الكلمات في أدمن الموقع ===== */
let adminTextsData = null;
let adminTextsGroup = "الكل";
function adminTextsHtml() {
  const data = adminTextsData;
  if (!data || !Array.isArray(data.items))
    return `<div class="admin-empty">لسه بنجيب الكلمات…</div>`;
  const query = ($("#adminTextSearch") ? $("#adminTextSearch").value : "").trim();
  const groups = ["الكل", ...new Set(data.items.flatMap((item) => item.groups || [item.group]))];
  const filtered = data.items.filter((item) => {
    const itemGroups = item.groups || [item.group];
    if (adminTextsGroup !== "الكل" && !itemGroups.includes(adminTextsGroup)) return false;
    if (!query) return true;
    return item.default.includes(query) || item.value.includes(query) ||
      itemGroups.some((group) => group.includes(query));
  });
  let lastGroup = "";
  const visibleTexts = filtered.slice(0, 250);
  const cards = visibleTexts.map((item) => {
    const group = item.group || (item.groups || [])[0] || "عام";
    const head = group !== lastGroup
      ? `<div class="admin-text-group">${esc(group)}</div>` : "";
    lastGroup = group;
    const maxLength = Math.min(2000, Math.max(320, item.default.length * 3));
    const placeholders = (item.default.match(/\{…\}/g) || []).length;
    return `${head}
    <div class="admin-text-card" data-no-app-text data-text-key="${esc(item.key)}">
      <div class="admin-text-meta">
        <span>${esc((item.groups || [group]).join(" • "))}</span>
        ${item.edited ? `<span class="admin-text-edited">متعدل</span>` : `<span>الافتراضي</span>`}
      </div>
      <div class="admin-text-default">${esc(item.default)}</div>
      ${placeholders ? `<p class="small muted">خلي {…} مكان الرقم أو الاسم زي ما هي، وعددها ${fmt(placeholders)}.</p>` : ""}
      <textarea data-text-value maxlength="${maxLength}" rows="${item.default.length > 90 ? 4 : 2}">${esc(item.value)}</textarea>
      <div class="admin-text-meta"><span data-text-count>${fmt(item.value.length)} / ${fmt(maxLength)}</span><span data-text-state></span></div>
      <div class="admin-text-actions">
        <button class="btn btn-primary" data-text-save>${icon("check")} احفظ الكلمة</button>
        <button class="btn btn-ghost" data-text-reset ${item.edited ? "" : "disabled"}>${icon("undo")} رجوع للافتراضي</button>
      </div>
    </div>`;
  }).join("");
  return `
  <div class="admin-texts-tools">
    <input id="adminTextSearch" placeholder="ابحث في الكلمات…" value="${esc(query)}">
    <div class="admin-text-groups">${groups.map((group) =>
      `<button type="button" class="pf-chip ${group === adminTextsGroup ? "active" : ""}" data-text-group="${esc(group)}">${esc(group)}</button>`).join("")}</div>
    <p class="muted small">${fmt(data.count)} كلمة قابلة للتعديل • ${fmt(data.edited)} متعدلة • اللي بيظهر ${fmt(visibleTexts.length)} من ${fmt(filtered.length)}، ابحث أو اختار شاشة عشان توصل لأي كلمة بسرعة</p>
  </div>
  ${cards || `<div class="admin-empty">مفيش كلمات مطابقة للبحث.</div>`}`;
}
function bindAdminTexts() {
  const box = $("#adminTexts");
  if (!box) return;
  const search = $("#adminTextSearch");
  if (search) search.oninput = () => {
    const value = search.value;
    const start = search.selectionStart;
    box.innerHTML = adminTextsHtml(); bindAdminTexts();
    const next = $("#adminTextSearch");
    if (next) { next.focus(); next.setSelectionRange(start, start); next.value = value; }
  };
  box.querySelectorAll("[data-text-group]").forEach((button) => {
    button.onclick = () => {
      adminTextsGroup = button.dataset.textGroup;
      box.innerHTML = adminTextsHtml(); bindAdminTexts();
    };
  });
  box.querySelectorAll("[data-text-key]").forEach((card) => {
    const key = card.dataset.textKey;
    const area = card.querySelector("[data-text-value]");
    const count = card.querySelector("[data-text-count]");
    const state = card.querySelector("[data-text-state]");
    if (area) area.oninput = () => {
      if (count) count.textContent = `${fmt(area.value.length)} / ${fmt(area.maxLength)}`;
      if (state) state.textContent = "فيه تغيير لسه ما اتحفظش";
    };
    const save = card.querySelector("[data-text-save]");
    if (save) save.onclick = () => twoStep(save, async () => {
      try {
        await api("/api/admin/texts", { method: "PUT", body: { key, value: area.value } });
        await refreshConfigWeb();
        await fetchAdminTexts();
        visualCheck();
      } catch (e) { inlineError(e.message); }
    });
    const reset = card.querySelector("[data-text-reset]");
    if (reset) reset.onclick = () => twoStep(reset, async () => {
      try {
        await api(`/api/admin/texts/${encodeURIComponent(key)}/reset`, { method: "POST" });
        await refreshConfigWeb();
        await fetchAdminTexts();
        visualCheck();
      } catch (e) { inlineError(e.message); }
    });
  });
}
async function fetchAdminTexts() {
  const data = await api("/api/admin/texts");
  data.items = data.entries || data.items || [];
  adminTextsData = data;
  if (currentView === "admin" && $("#adminTexts")) {
    $("#adminTexts").innerHTML = adminTextsHtml(); bindAdminTexts();
  }
  return data;
}


async function fetchAdminBootPhrases() {
  const data = await api("/api/admin/boot-phrases");
  const box = $("#adminBootPhrases");
  const count = $("#bootPhraseCount");
  if (count) count.textContent = `${fmt((data.items || []).length)} عبارة`;
  if (box) {
    box.innerHTML = (data.items || []).map((phrase, index) => `
      <div class="list-row"><div class="grow"><span>${esc(phrase)}</span></div>
      <button class="btn btn-danger btn-sm" data-boot-delete="${index}" ${(data.items || []).length <= 1 ? "disabled" : ""}>${icon("trash")} احذف</button></div>`).join("");
    box.querySelectorAll("[data-boot-delete]").forEach((button) => {
      button.onclick = () => twoStep(button, async () => {
        try {
          await api(`/api/admin/boot-phrases/${button.dataset.bootDelete}`, { method: "DELETE" });
          await refreshConfigWeb(); await fetchAdminBootPhrases(); visualCheck();
        } catch (e) { inlineError(e.message); }
      });
    });
  }
  return data;
}
function bindAdminBootPhrases() {
  const add = $("#bootPhraseAdd");
  if (!add) return;
  fetchAdminBootPhrases().catch(() => {});
  add.onclick = () => {
    const draft = $("#bootPhraseDraft");
    if (!draft || !draft.value.trim()) { inlineError("اكتب العبارة الأول"); return; }
    twoStep(add, async () => {
      try {
        await api("/api/admin/boot-phrases", { method: "POST", body: { text: draft.value.trim() } });
        draft.value = "";
        await refreshConfigWeb(); await fetchAdminBootPhrases(); visualCheck();
      } catch (e) { inlineError(e.message); }
    });
  };
}

async function viewAdmin() {
  if (!me || !me.is_admin) { show("settings"); return; }
  adminSettingsDirty = false;
  const stats = readDataCache("admin_stats");
  const s = readDataCache("admin_settings") || (config && config.settings) || {};
  $("#view").innerHTML = `<div class="admin-shell">
  <div class="admin-pending-row">
    <button class="btn btn-gold admin-hero-pending" data-goto-tab="withdrawals">${icon("wallet")} طلبات مستنية ${adminBadgeHtml()}</button>
  </div>

  <nav class="admin-tabs" role="tablist" aria-label="أقسام لوحة الأدمن">
    ${ADMIN_TABS.map(([id, ic, label]) => `
    <button role="tab" data-admin-tab="${id}" class="${adminTab === id ? "active" : ""}" aria-selected="${adminTab === id}">${icon(ic)}<span>${label}</span>${id === "withdrawals" ? adminBadgeHtml() : ""}</button>`).join("")}
  </nav>

  <section class="card admin-panel" data-admin-panel="overview" ${adminTab === "overview" ? "" : "hidden"}>
    <div class="admin-panel-head"><h3>${icon("chart")} نظرة عامة وإحصائيات</h3></div>
    <div class="stat-grid" id="adminStats">${adminStatsHtml(stats)}</div>
  </section>

  <section class="card admin-panel" data-admin-panel="withdrawals" ${adminTab === "withdrawals" ? "" : "hidden"}>
    <div class="admin-panel-head"><h3>${icon("wallet")} طلبات السحب ${adminBadgeHtml()}</h3>
    <p class="muted small">أحدث 50 طلب بس، مهما كانت حالتها. اللي مستني مميز بإطار دهبي.</p></div>
    <button class="btn btn-danger btn-block" id="deleteAllWd">${icon("trash")} احذف كل طلبات السحب</button>
    <p class="muted small">المستني جواهره هترجع لأصحابها قبل الحذف.</p>
    <div id="adminWd">${adminWdHtml(readDataCache("admin_wd_" + adminWdStatus))}</div>
  </section>

  <section class="card admin-panel" data-admin-panel="users" ${adminTab === "users" ? "" : "hidden"}>
    <div class="admin-panel-head"><h3>${icon("users")} المستخدمون والجدد</h3>
    <p class="muted small">ابحث بالاسم، أو دوس «تفاصيل» على أي حد عشان تشوف حسابه وتحظره أو تعدّل جواهره.</p></div>
    <div class="admin-search"><input id="userSearch" placeholder="ابحث باسم المستخدم…">
    <button class="btn btn-primary" id="userSearchBtn">${icon("search")} ابحث</button></div>
    <div id="adminUsers">${adminUsersHtml(readDataCache("admin_users_"))}</div>
    <div id="userDetail"></div>
  </section>

  <section class="card admin-panel" data-admin-panel="banned" ${adminTab === "banned" ? "" : "hidden"}>
    <div class="admin-panel-head"><h3>${icon("ban")} الناس المحظورة</h3>
    <p class="muted small">دول اللي اتحظروا قبل كده، وتقدر تفك حظر أي حد فيهم من هنا.</p></div>
    <div id="adminBanned">${adminBannedHtml(readDataCache("admin_banned"))}</div>
  </section>

  <section class="card admin-panel" data-admin-panel="broadcast" ${adminTab === "broadcast" ? "" : "hidden"}>
    <div class="admin-panel-head"><h3>${icon("megaphone")} الإذاعة</h3>
    <p class="muted small">الإذاعة دي بتوصل لكل الناس. الرسالة الخاصة لشخص بعينه مكانها في تفاصيل المستخدم نفسه من قسم المستخدمين.</p></div>
    <div class="admin-form">
      <div class="admin-field admin-field-wide"><label>عنوان (اختياري)</label><input id="bcTitle"></div>
      <div class="admin-field admin-field-wide"><label>نص الإذاعة</label><textarea id="bcText" rows="3"></textarea></div>
      <div class="admin-field"><label>الإذاعة تقعد قد إيه؟</label>
      <select id="bcDuration"><option value="hour">ساعة</option><option value="day">يوم</option>
      <option value="month">شهر</option><option value="forever" selected>دائمًا</option></select></div>
      <div class="admin-field"><label>رابط صورة (اختياري)</label><input id="bcImage" dir="ltr"></div>
      <div class="admin-field"><label>رابط (اختياري)</label><input id="bcLink" dir="ltr"></div>
    </div>
    <button class="btn btn-gold btn-block admin-send" id="bcSend">${icon("megaphone")} <span id="bcSendLabel">ابعت الإذاعة لكل الناس</span></button>
    <div class="admin-subhead">${icon("trash")} حذف الرسائل</div>
    <div class="admin-actions">
      <button class="btn btn-danger" data-delete-bc="all">حذف الكل</button>
      <button class="btn btn-ghost" data-delete-bc="older_day">أكتر من يوم</button>
      <button class="btn btn-ghost" data-delete-bc="older_month">أكتر من شهر</button>
    </div>
    <div class="admin-subhead">${icon("receipt")} إذاعات اتبعتت قبل كده</div>
    <div id="adminBc">${adminBcHtml(readDataCache("admin_bc"))}</div>
  </section>

  <section class="card admin-panel" data-admin-panel="texts" ${adminTab === "texts" ? "" : "hidden"}>
    <div class="admin-panel-head"><h3>${icon("sparkle")} الكلمات</h3>
    <p class="muted small">كل كلمات البرنامج من هنا، مجمعة حسب الشاشة وقابلة للبحث. التعديل ينعكس فورًا في التطبيق والموقع.</p></div>
    <div class="admin-text-card" data-no-app-text>
      <div class="admin-text-meta"><b>عبارات صفحة التحميل</b><span id="bootPhraseCount"></span></div>
      <p class="muted small">ضيف عبارات تدبر براحتك وبعدد غير محدود، وهتتبدل في صفحة التحميل عند الكل.</p>
      <div id="adminBootPhrases"></div>
      <textarea id="bootPhraseDraft" maxlength="300" rows="2" placeholder="عبارة تدبر جديدة"></textarea>
      <div class="admin-text-actions"><button class="btn btn-primary" id="bootPhraseAdd">${icon("check")} ضيف العبارة</button></div>
    </div>
    <div id="adminTexts">${adminTextsHtml()}</div>
  </section>

  <section class="card admin-panel" data-admin-panel="settings" ${adminTab === "settings" ? "" : "hidden"}>
    <div class="admin-panel-head"><h3>${icon("settings")} الإعدادات والأعلام</h3>
    <p class="muted small">أي تغيير بيطلب تأكيد «هل أنت متأكد؟» قبل ما يتحفظ، والأرقام تحتها بزر الحفظ.</p></div>
    <div class="admin-subhead">${icon("sparkle")} تحكم في الميزات</div>
    <div id="featureFlags" class="admin-flags">${ADMIN_FLAGS.map(([key, label, def]) => `
      <div class="switch-row"><span>${label}</span>
      <label class="switch"><input type="checkbox" data-flag="${key}" data-default="${def ? 1 : 0}" ${(s[key] === undefined ? def : s[key]) ? "checked" : ""}><span class="track"></span></label></div>`).join("")}</div>
    <div class="admin-subhead">${icon("chart")} أرقام اللعبة والسحب</div>
    <div class="admin-form">
      <div class="admin-field"><label>حد جواهر اليوم للشخص</label>
        <div class="switch-row admin-cap-row"><span>تفعيل الحد (مقفول = بلا حد)</span>
        <label class="switch"><input type="checkbox" id="setCapOn" ${(+s.daily_gem_cap || 0) > 0 ? "checked" : ""}><span class="track"></span></label></div>
        <input id="setCap" type="number" min="0" placeholder="مثال: 20000" value="${(+s.daily_gem_cap || 0) > 0 ? s.daily_gem_cap : ""}" ${(+s.daily_gem_cap || 0) > 0 ? "" : "disabled"}></div>
      <div class="admin-field"><label>حد سحب الشخص في اليوم (جنيه)</label><input id="setWdLimit" type="number" min="0" value="${s.daily_withdraw_egp_limit ?? 50}"></div>
      <div class="admin-field"><label>سعر الجواهر للجنيه (جوهرة = جنيه)</label><input id="setPerEgp" type="number" min="1" value="${s.gems_per_egp ?? ""}"></div>
      <div class="admin-field"><label>أقل سحب (جواهر)</label><input id="setMinWd" type="number" min="0" value="${s.min_withdraw_gems ?? ""}"></div>
      <div class="admin-field"><label>جواهر الليفل</label><input id="setLevel" type="number" min="1" value="${s.level_gems ?? ""}"></div>
      <div class="admin-field"><label>الحد الأدنى للدقة (0 ل1)</label><input id="setAccuracy" type="number" step="0.01" min="0.01" max="1" value="${s.min_accuracy ?? ""}"></div>
      <div class="admin-field admin-field-wide"><label>رسالة وضع الصيانة</label><input id="setMaintMsg" placeholder="تظهر للناس وقت ما وضع الصيانة شغال" value="${esc(s.maintenance_message || "")}"></div>
    </div>
    <button class="btn btn-primary btn-block admin-send" id="saveNums">${icon("check")} احفظ الأرقام</button>
  </section>
  </div>`;

  document.querySelectorAll("[data-admin-tab]").forEach(b =>
    b.onclick = () => activateAdminTab(b.dataset.adminTab));
  document.querySelectorAll("[data-goto-tab]").forEach(b =>
    b.onclick = () => activateAdminTab(b.dataset.gotoTab));
  bindAdminWd(); bindAdminUsers(); bindAdminBc(); bindAdminBanned(); bindAdminTexts();
  bindAdminBootPhrases();
  const deleteAllWd = $("#deleteAllWd");
  if (deleteAllWd) deleteAllWd.onclick = () => twoStep(deleteAllWd, async () => {
    try {
      await api("/api/admin/withdrawals/delete-all", { method: "POST" });
      visualCheck(); setAdminPending(0);
      fetchAdminWd("all").catch(() => {}); fetchAdminWd("pending").catch(() => {});
      fetchAdminStats().catch(() => {});
    } catch (e) { inlineError(e.message); }
  });
  document.querySelectorAll("[data-delete-bc]").forEach((button) => {
    button.onclick = () => twoStep(button, async () => {
      try {
        await api("/api/admin/broadcasts/delete", {
          method: "POST", body: { scope: button.dataset.deleteBc } });
        visualCheck(); fetchAdminBc().catch(() => {}); refreshBell();
      } catch (e) { inlineError(e.message); }
    });
  });
  $("#featureFlags").querySelectorAll("[data-flag]").forEach(el => el.onchange = async () => {
    const row = el.closest(".switch-row");
    /* أول دوسة تأكيد بس: المفتاح يرجع مكانه ويظهر «هل أنت متأكد؟»
       والدوسة التانية في نفس الاتجاه هي اللي تحفظ فعليًا */
    if (el.dataset.armed !== String(el.checked)) {
      el.dataset.armed = String(el.checked);
      el.checked = !el.checked;
      if (row) {
        row.classList.add("flag-armed");
        let hint = row.querySelector(".flag-hint");
        if (!hint) {
          hint = document.createElement("span");
          hint.className = "flag-hint";
          row.appendChild(hint);
        }
        hint.textContent = "متأكد؟ نعم: دوس تاني — لا: استنى";
      }
      clearTimeout(el._armTimer);
      el._armTimer = setTimeout(() => {
        delete el.dataset.armed;
        if (row) { row.classList.remove("flag-armed");
          const hint = row.querySelector(".flag-hint"); if (hint) hint.remove(); }
      }, 4000);
      return;
    }
    clearTimeout(el._armTimer);
    delete el.dataset.armed;
    if (row) { row.classList.remove("flag-armed");
      const hint = row.querySelector(".flag-hint"); if (hint) hint.remove(); }
    adminSettingsDirty = true;
    try {
      const data = await api("/api/admin/settings", { method: "PUT", body: { settings: { [el.dataset.flag]: el.checked } } });
      if (data.settings) writeDataCache("admin_settings", data.settings);
      config = await api("/api/config"); cacheSet("config", config); installAppTexts(config); applySettings();
      visualCheck();
    } catch (e) { inlineError(e.message); el.checked = !el.checked; }
  });
  const capOnEl = $("#setCapOn"), capValEl = $("#setCap");
  if (capOnEl && capValEl) capOnEl.onchange = () => {
    adminSettingsDirty = true;
    capValEl.disabled = !capOnEl.checked;
    if (capOnEl.checked && !capValEl.value) capValEl.focus();
  };
  ["#setAccuracy", "#setCap", "#setWdLimit", "#setPerEgp", "#setMinWd", "#setLevel", "#setMaintMsg"]
    .forEach(id => { $(id).addEventListener("input", () => { adminSettingsDirty = true; }); });
  $("#saveNums").onclick = () => twoStep($("#saveNums"), async () => {
    try {
      const data = await api("/api/admin/settings", { method: "PUT", body: { settings: {
        min_accuracy: Number($("#setAccuracy").value),
        daily_gem_cap: $("#setCapOn").checked ? Number($("#setCap").value || 0) : 0,
        daily_withdraw_egp_limit: Number($("#setWdLimit").value || 0),
        gems_per_egp: Number($("#setPerEgp").value), min_withdraw_gems: Number($("#setMinWd").value),
        level_gems: Number($("#setLevel").value), maintenance_message: $("#setMaintMsg").value,
      }}});
      if (data.settings) writeDataCache("admin_settings", data.settings);
      adminSettingsDirty = false;
      config = await api("/api/config"); cacheSet("config", config); installAppTexts(config); visualCheck();
    } catch (e) { inlineError(e.message); }
  });
  const loadUsers = q => {
    const cached = readDataCache("admin_users_" + (q || ""));
    if (cached) { $("#adminUsers").innerHTML = adminUsersHtml(cached); bindAdminUsers(); }
    fetchAdminUsers(q).catch(e => {
      if (!cached && $("#adminUsers") && !$("#adminUsers").innerHTML)
        $("#adminUsers").innerHTML = `<div class="error">${esc(e.message)}</div>`;
    });
  };
  $("#userSearchBtn").onclick = () => loadUsers($("#userSearch").value.trim());
  $("#userSearch").addEventListener("keydown", e => { if (e.key === "Enter") loadUsers(e.target.value.trim()); });
  $("#bcSend").onclick = () => twoStep($("#bcSend"), async () => {
    try {
      await api("/api/admin/broadcasts", { method: "POST", body: {
        title: $("#bcTitle").value, body: $("#bcText").value,
        image_url: $("#bcImage").value, link_url: $("#bcLink").value,
        duration: $("#bcDuration").value,
        target_username: "" } });
      visualCheck();
      $("#bcTitle").value = $("#bcText").value = $("#bcImage").value = $("#bcLink").value = "";
      fetchAdminBc().catch(() => {}); refreshBell();
    } catch (e) { inlineError(e.message); }
  });
  /* تحديث كل الأقسام بالتوازي في الخلفية فوق المعروض فورًا */
  prefetchAdmin();
}

function userDetailHtml(u) {
  return `<div class="card">
      <div class="admin-detail-head">
        ${avatarHtml(u.username, u.avatar_url, 0, "admin-detail-avatar")}
        <h2>${icon("users")} ${esc(u.username)} ${u.banned ? "— محظور" : ""}</h2>
      </div>
      <p class="muted">الجواهر: <b>${fmt(u.gems)}</b> (${egpText(u.gems)}) • إجمالي اللي كسبه: ${fmt(u.total_gems)} •
      ليفل ${fmt(u.level)} • مكانه: سورة ${fmt(u.position.surah)} آية ${fmt(u.position.ayah)} • الختمة ${fmt(u.position.khatma)}<br>
      سجّل: ${u.created_at ? relativeTime(u.created_at) : "-"} •
      آخر ظهور: ${u.last_seen ? relativeTime(u.last_seen) : "-"} •
      الأجهزة: ${fmt((u.device_ids || []).length)}</p>
      <div class="row">
        <button class="btn ${u.banned ? "btn-primary" : "btn-danger"}" id="banBtn">${icon("ban")} ${u.banned ? "فك الحظر" : "احظر المستخدم"}</button>
      </div>
      <label>الليفل (منفصل عن الجواهر)</label>
      <div class="row admin-level-row">
        <span class="admin-level-now">${icon("star")} الليفل الحالي: <b id="userLevelNow">${fmt(u.level)}</b></span>
        <button class="btn btn-gold" id="levelUpBtn">${icon("star")} زوّد ليفل</button>
        <button class="btn btn-ghost" id="levelDownBtn" ${(+u.level || 0) <= 0 ? "disabled" : ""}>رجّع ليفل</button>
      </div>
      <label>الليفل بالظبط</label>
      <div class="row"><input id="levelExact" type="number" min="0" max="100000" value="${fmt(u.level)}">
      <button class="btn btn-gold" id="levelSetBtn" style="flex:none">خليه ليفل كده</button></div>
      <label>ضيف أو اخصم جواهر (رقم سالب للخصم)</label>
      <div class="row"><input id="gemDelta" type="number" placeholder="مثال: 1000 أو -500">
      <input id="gemReason" placeholder="السبب (اختياري)">
      <button class="btn btn-gold" id="gemBtn" style="flex:none">نفّذ</button></div>
      <label>رسالة خاصة لـ${esc(u.username)} (توصله هو بس في الجرس)</label>
      <div class="admin-form">
        <div class="admin-field admin-field-wide"><input id="privTitle" placeholder="عنوان (اختياري)"></div>
        <div class="admin-field admin-field-wide"><textarea id="privText" rows="3" placeholder="اكتب رسالتك ليه هنا"></textarea></div>
        <div class="admin-field"><label>الرسالة تقعد قد إيه؟</label>
        <select id="privDuration"><option value="hour">ساعة</option><option value="day">يوم</option>
        <option value="month">شهر</option><option value="forever" selected>دائمًا</option></select></div>
        <div class="admin-field"><label>&nbsp;</label>
        <button class="btn btn-gold btn-block" id="privSendBtn">${icon("megaphone")} ابعت الرسالة الخاصة</button></div>
      </div>
      <h3>${icon("chart")} آخر حركاته</h3>
      ${u.ledger.length ? `<div class="admin-table-wrap"><table><tr><th>التاريخ</th><th>النوع</th><th>الجواهر</th></tr>
        ${u.ledger.map(r => `<tr><td>${relativeTime(r.created_at)}</td>
        <td>${esc(r.type)}${r.surah ? ` سورة ${fmt(r.surah)} آية ${fmt(r.ayah)}` : ""}${r.reason ? " — " + esc(r.reason) : ""}</td>
        <td>${r.delta > 0 ? "+" : ""}${fmt(r.delta)}</td></tr>`).join("")}</table></div>` : "مفيش حركات لسه."}
    </div>`;
}
async function loadUserDetail(username) {
  const box = $("#userDetail");
  if (!box) return;
  activateAdminTab("users");
  const cached = readDataCache("admin_user_" + username);
  box.innerHTML = cached ? userDetailHtml(cached)
    : `<div class="card"><h2>${icon("users")} ${esc(username)}</h2></div>`;
  box.scrollIntoView({ behavior: "smooth" });
  const bind = u => {
    const banBtn = $("#banBtn"), gemBtn = $("#gemBtn");
    if (!banBtn || !gemBtn) return;
    const levelStep = (btn, delta) => {
      if (!btn) return;
      btn.onclick = () => twoStep(btn, async () => {
        try {
          const data = await api(`/api/admin/users/${encodeURIComponent(username)}/level`,
            { method: "POST", body: { delta } });
          const newLevel = data && data.level != null
            ? data.level : Math.max(0, (+u.level || 0) + delta);
          const now = $("#userLevelNow");
          if (now) now.textContent = fmt(newLevel);
          const cachedU = readDataCache("admin_user_" + username);
          if (cachedU) { cachedU.level = newLevel;
            writeDataCache("admin_user_" + username, cachedU); }
          visualCheck(); loadUserDetail(username); fetchAdminUsers("").catch(() => {});
        } catch (e) { inlineError(e.message); }
      });
    };
    levelStep($("#levelUpBtn"), 1);
    levelStep($("#levelDownBtn"), -1);
    const levelSetBtn = $("#levelSetBtn");
    if (levelSetBtn) levelSetBtn.onclick = () => twoStep(levelSetBtn, async () => {
      try {
        const level = Math.max(0, Math.min(100000, Number($("#levelExact").value || 0)));
        const data = await api(`/api/admin/users/${encodeURIComponent(username)}/level/set`,
          { method: "POST", body: { level } });
        const now = $("#userLevelNow");
        if (now && data.level != null) now.textContent = fmt(data.level);
        visualCheck(); loadUserDetail(username); fetchAdminUsers("").catch(() => {});
      } catch (e) { inlineError(e.message); }
    });
    const privBtn = $("#privSendBtn");
    if (privBtn) privBtn.onclick = () => {
      if (!$("#privText").value.trim()) { inlineError("اكتب نص الرسالة الأول"); return; }
      twoStep(privBtn, async () => {
        try {
          await api("/api/admin/broadcasts", { method: "POST", body: {
            title: $("#privTitle").value, body: $("#privText").value,
            image_url: "", link_url: "",
            duration: $("#privDuration").value,
            target_username: username.trim().toLowerCase() } });
          visualCheck();
          $("#privTitle").value = $("#privText").value = "";
          refreshBell();
        } catch (e) { inlineError(e.message); }
      });
    };
    banBtn.onclick = () => twoStep(banBtn, async () => {
      try { await api(`/api/admin/users/${encodeURIComponent(username)}/ban`, { method: "POST", body: { banned: !u.banned } });
        visualCheck(); loadUserDetail(username); fetchAdminUsers("").catch(() => {}); }
      catch (e) { inlineError(e.message); }
    });
    gemBtn.onclick = async () => {
      const delta = Number($("#gemDelta").value || 0);
      if (!delta) { inlineError("اكتب عدد الجواهر الأول"); return; }
      await twoStep(gemBtn, async () => {
        try { await api(`/api/admin/users/${encodeURIComponent(username)}/gems`, { method: "POST",
            body: { delta, reason: $("#gemReason").value } });
          visualCheck(); loadUserDetail(username); fetchAdminUsers("").catch(() => {}); }
        catch (e) { inlineError(e.message); }
      });
    };
  };
  if (cached) bind(cached);
  try {
    const u = await fetchOnce("admin_user_" + username, async () => {
      const data = await api("/api/admin/users/" + encodeURIComponent(username));
      writeDataCache("admin_user_" + username, data);
      return data;
    });
    if (currentView === "admin" && $("#userDetail")) {
      $("#userDetail").innerHTML = userDetailHtml(u);
      bind(u);
    }
  } catch (e) {
    if (!cached && $("#userDetail"))
      $("#userDetail").innerHTML = `<div class="card"><div class="error">${esc(e.message)}</div></div>`;
  }
}

/* ---------- التنقل والبداية ---------- */
function show(view) {
  if (view === "admin" && (!me || !me.is_admin)) view = "settings";
  currentView = view;
  stopListen(false);
  stopSession();
  // إعلان القراءة موجود داخل شاشة القراءة تحت المصحف، فبنخفي العام هناك
  $("#adBanner").style.display = view === "reading" ? "none"
    : (config && config.settings.ads_enabled === false) ? "none" : "";
  renderTabs();
  ({ reading: viewReading, wallet: viewWallet, proofs: viewProofs,
     leaderboard: viewLeaderboard, settings: viewSettings,
     broadcasts: viewBroadcasts, admin: viewAdmin }[view] || viewReading)();
  window.scrollTo({ top: 0, behavior: "smooth" });
}
$("#bellBtn").onclick = () => show("broadcasts");
/* الضغط على عدّاد الجواهر فوق يحوّل لشاشة السحب مباشرة
   (خارج جلسة القراءة حتى لا نقاطع القارئ) */
$("#gemsPill").style.cursor = "pointer";
$("#gemsPill").onclick = () => { if (me && !session.active) show("wallet"); };

/* عودة النت: نرفع الإتمامات المعلقة ونكمل من مكاننا بلا أي رسالة */
window.addEventListener("online", () => {
  if (!me || !token) return;
  flushPending(me.username).then(() => {
    if (currentView === "reading" && !session.active) show("reading");
    else if (session.active && session.ayahIdx >= session.passage.length)
      flipPageKeepSession();
  }).catch(() => {});
});

(async function init() {
  const bootStartedAt = Date.now();
  setBootProgress(8, "بنجهّز المصحف…");
  if ("serviceWorker" in navigator) {
    // /sw.js ملف تحقق Monetag فقط ولا يُسجَّل؛ عامل خدمة إقرأ في /iqra-sw.js
    navigator.serviceWorker.getRegistrations()
      .then(regs => Promise.all(regs
        .filter(r => [r.active, r.waiting, r.installing]
          .some(w => w && new URL(w.scriptURL).pathname === "/sw.js"))
        .map(r => r.unregister())))
      .catch(() => {})
      .finally(() => navigator.serviceWorker.register("/iqra-sw.js").catch(() => {}));
  }
  config = cacheGet("config") || { settings: {}, reciters: [], shapes: [] };
  installAppTexts(config);
  const configP = api("/api/config").then(c => {
    config = c; cacheSet("config", c); installAppTexts(c);
    setBootProgress(52, "بنجهّز محرك التلاوة…");
  }).catch(() => {});
  const bootPrep = Promise.allSettled([
    configP,
    loadEngineScript().catch(() => {}),
    document.fonts && document.fonts.ready ? document.fonts.ready.catch(() => {}) : Promise.resolve(),
  ]);
  const defaultBootPhrases = [
    "تدبّر القرآن… ما تقراش وخلاص",
    "نيتك تقرأ لربنا، والمكافأة دعم وتحفيز ليك على الاستمرار",
    "كل حرف بتقراه بصدق له أجر، فخلي قلبك حاضر مع كل آية",
    "القرآن نور وهداية، اقرأ على مهلك وافهم المعنى",
    "آية واحدة بتدبر ممكن تغيّر يومك كله",
    "خلي نيتك رضا ربنا، وكل حاجة تانية تيجي بعده",
    "اقرأ وكأن الآيات بتكلمك أنت، لأنها فعلًا رسالة ليك",
    "الاستمرار القليل بصدق أحسن من الكتير من غير حضور قلب",
    "ربنا بيحب اللي يداوم على كتابه ولو بآيات قليلة كل يوم",
    "قبل ما تبدأ، جدد نيتك وخلي القراءة لربنا وحده",
  ];
  let bootPhraseIndex = 0;
  const rotateBootPhrase = () => {
    const el = $("#bootPhrase");
    if (!el || bootFinished) return;
    const phrases = (config && Array.isArray(config.boot_phrases) && config.boot_phrases.length)
      ? config.boot_phrases : defaultBootPhrases;
    el.style.opacity = "0";
    setTimeout(() => {
      el.textContent = phrases[bootPhraseIndex % phrases.length];
      bootPhraseIndex++;
      el.style.opacity = "1";
    }, 180);
  };
  rotateBootPhrase();
  const bootPhraseTimer = setInterval(rotateBootPhrase, 3800);
  bootDonePromise.then(() => clearInterval(bootPhraseTimer));
  const bootPaceTimer = setInterval(() => {
    const elapsed = Date.now() - bootStartedAt;
    setBootProgress(Math.min(96, elapsed * 96 / 6500),
      elapsed < 2200 ? "بنجهّز المصحف…" : "بنجهّز محرك التلاوة…");
  }, 100);
  bootDonePromise.then(() => clearInterval(bootPaceTimer));
  Promise.race([
    bootPrep,
    new Promise((resolve) => setTimeout(resolve, 8000)),
  ]).then(async () => {
    const wait = Math.max(0, 6500 - (Date.now() - bootStartedAt));
    if (wait) await new Promise((resolve) => setTimeout(resolve, wait));
    setBootProgress(94, "بنجهّز محرك التلاوة…");
    await finishBootScreen();
  });
  if (token) {
    const cachedMe = cacheGet("me");
    if (cachedMe) { // عرض فوري من غير أي انتظار شبكة، حتى بلا نت
      me = cachedMe;
      /* كاش من نسخة قديمة قد لا يشمل جواهر المعلقة: تُضاف مرة واحدة
         وتُعلّم النسخة حتى لا تتضاعف عند الفتح التالي. */
      if (!me._gemsInclPending) {
        displayedFromServer(me, me.username);
        cacheSet("me", me);
      }
      const merged = mergePos(me.username, me.position);
      if (merged) me.position = merged;
      applySettings(); renderHeader(); renderTabs();
      show("reading");
      bootDonePromise.then(() => maybeOnboarding()); // الشرح بعد صفحة التحميل، لا يستنى الشبكة
      prefetchScreens(true);
      configP.then(() => { if (currentView === "reading" && !session.active) show("reading"); });
      refreshMe().then(() => bootDonePromise.then(() => maybeOnboarding())).catch(e => {
        /* فشل شبكة لا يخرّج القارئ ولا يضيّع مكانه؛ الخروج فقط لو
           الخادم رفض الدخول فعلًا */
        if (e.status !== 401) return;
        token = ""; localStorage.removeItem("iqra_token"); me = null;
        renderHeader(); renderTabs(); viewAuth();
      });
      return;
    }
    try {
      await Promise.all([configP, refreshMe()]);
      bootDonePromise.then(() => maybeOnboarding());
      show("reading");
      prefetchScreens(true);
      return;
    } catch (e) {
      if (e.status === 401) { token = ""; localStorage.removeItem("iqra_token"); }
    }
  }
  await configP;
  renderHeader();
  viewAuth();
})();

/* ===== محرك المصحف quran.ws: صفحة مدنية 15 سطرًا فيكتور + إبهات المقروء/تظليل كلمة
   الكود MIT، وبيانات الصفحات من CDN quran.ws بشروط مصدرها (مجمع الملك فهد).
   النص العادي يظهر فورًا، والمحرك يركب فوقه لما يجهز؛ أي فشل يبقي النص. ===== */
const TJ_COLORS = { m: "#c2189b", o: "#ec1c7c", p: "#f57c00", n: "#dd9a00",
  f: "#1a9e4b", c: "#1a9e4b", g: "#1a9e4b", a: "#1a9e4b", i: "#1a9e4b",
  u: "#a8a8a8", w: "#a8a8a8", d: "#a8a8a8", b: "#a8a8a8",
  h: "#a8a8a8", s: "#a8a8a8", l: "#a8a8a8", q: "#1e9be0" };
const CDN_QVP = "https://cdn.quran.ws/qvp/v0.8.0/";

function loadEngineScript() {
  if (window.QVP) return Promise.resolve();
  if (!eng.loading) eng.loading = new Promise((res, rej) => {
    const sc = document.createElement("script");
    sc.src = "/static/engine/qvp.js?v=20";
    sc.onload = res; sc.onerror = rej;
    document.head.appendChild(sc);
  });
  return eng.loading;
}

/* جلب + تحليل صفحة محرك وربط حروفها، وحفظها جاهزة في كاش صغير.
   ملفات الصفحات من CDN بإصدار ثابت، والـService Worker يكاشها في
   كاش منفصل لا يُمسح مع تحديث الواجهة */
async function prepareEnginePage(pageNo) {
  const hit = eng.cache.get(pageNo);
  if (hit) { eng.cache.delete(pageNo); eng.cache.set(pageNo, hit); return hit; }
  const pad = String(pageNo).padStart(3, "0");
  const [pageBytes, letterBytes] = await Promise.all([
    fetch(CDN_QVP + pad + ".qvp").then(r => { if (!r.ok) throw new Error("page"); return r.arrayBuffer(); }),
    fetch(CDN_QVP + pad + ".qvl").then(r => r.ok ? r.arrayBuffer() : null).catch(() => null),
  ]);
  const page = eng.engine.loadPage(new Uint8Array(pageBytes));
  if (letterBytes) { try { page.attachLetters(new Uint8Array(letterBytes)); } catch (e) {} }
  eng.cache.set(pageNo, page);
  while (eng.cache.size > 3) {
    const [oldNo, oldPage] = eng.cache.entries().next().value;
    if (oldPage === eng.page) break;
    eng.cache.delete(oldNo);
    try { oldPage.free(); } catch (e) {}
  }
  return page;
}

async function initEnginePage(pageNo, passage, ayahWords) {
  if (!pageNo) return;
  const gen = eng.gen;
  try {
    await loadEngineScript();
    if (!eng.engine) {
      const wasm = await fetch("/static/engine/qvp_ffi.wasm?v=20").then(r => r.arrayBuffer());
      eng.engine = await QVP.QvpEngine.init(new Uint8Array(wasm));
    }
    /* صفحة مجهّزة من قبل (سابقة/تالية حُضّرت بالخلفية): تركيب فوري.
       وإلا تُجلب وتُحلَّل الآن، وتُحفظ في كاش 3 صفحات (دراسة 06) */
    let prepared = eng.cache.get(pageNo);
    if (!prepared) {
      prepared = await prepareEnginePage(pageNo);
      if (!prepared) throw new Error("page");
    }
    if (gen !== eng.gen || currentView !== "reading" || !$("#pageText")) return;
    eng.page = prepared;
    eng.pageNo = pageNo; eng.hl = null; eng.applied = new Set(); eng.dim = new Map();
    /* صفحة من الكاش قد تحمل أنماط عرض سابق: تنظيف كامل قبل الرسم
       حتى لا يفضل مقروء باهتًا أو العكس من جلسة فاتت */
    try { eng.page.revealStop(); } catch (e) {}
    try { eng.page.clearStyles(); } catch (e) {}
    try { eng.page.clearHighlights(); } catch (e) {}
    try { eng.page.setDefaultColor(me.settings.mushaf_dark ? "#ffffff" : "#17150f"); } catch (e) {}
    // ربط كلمات الجلسة بكلمات المحرك + مقاطع التجويد لكل كلمة
    eng.wordMap = session.words.map(w => eng.page.findWord(w.surah, w.ayah, w.wordNo));
    eng.tajweed = new Map();
    let sIdx = 0;
    passage.forEach((a, ai) => {
      ayahWords[ai].forEach(runs => {
        const norm = normalizeArabic(wordPlain(runs));
        if (!norm) return;
        const letters = [];
        runs.forEach(r => {
          [...r.t].forEach(c => {
            if (isBaseLetter(c)) letters.push({ c, color: r.r ? TJ_COLORS[r.r] : null });
          });
        });
        /* محاذاة بدمج الشظايا: شظية حرف واحد تلتحم بالكلمة قبلها
           كما في بناء session.words، فلا تنزاح ألوان باقي الصفحة */
        const prev = eng.tajweed.get(sIdx - 1);
        if (norm.length === 1 && prev && prev.ayahIdx === ai) {
          prev.letters.push(...letters);
          return;
        }
        eng.tajweed.set(sIdx, { letters, allah: isAllahWord(wordPlain(runs)), ayahIdx: ai });
        sIdx++;
      });
    });
    // كانفس داخل إطار المصحف بدل النص
    const textEl = $("#pageText");
    const wrap = document.createElement("div");
    wrap.className = "engine-wrap";
    const canvas = document.createElement("canvas");
    canvas.className = "engine-canvas";
    canvas.setAttribute("aria-label", "صفحة المصحف " + pageNo);
    wrap.appendChild(canvas);
    textEl.before(wrap);
    textEl.style.display = "none";
    const card = $("#mushafCard");
    const w = Math.min(card.clientWidth - 26, window.innerWidth >= 1024 ? 720 : 600);
    const h = Math.round(w * 550 / 345);
    const dpr = Math.max(2, Math.min(3, window.devicePixelRatio || 1));
    canvas.style.width = w + "px"; canvas.style.height = h + "px";
    canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr);
    eng.page.layout({ viewportW: w, viewportH: h, padLeft: 4, padRight: 4,
                      padTop: 4, padBottom: 4, fillHeight: true });
    eng.renderer = new QVP.CanvasRenderer(canvas);
    eng.dpr = dpr;
    eng.canvas = canvas;
    enginePaint(session.pointer, true);
    // تحضير السابقة والتالية محلّلة في الخلفية لقلب لحظي بلا انتظار
    const idle = window.requestIdleCallback || (fn => setTimeout(fn, 300));
    idle(() => {
      if (pageNo > 1) prepareEnginePage(pageNo - 1).catch(() => {});
      if (pageNo < 604) prepareEnginePage(pageNo + 1).catch(() => {});
    });
  } catch (e) { /* النص العادي يفضل شغال */ eng.page = null; }
}

function enginePaint(pointer, force) {
  if (!eng.page || !eng.renderer) return;
  const total = session.words.length;
  const p = Math.max(0, Math.min(pointer, total));
  try {
    /* عكس الإبهات (أحمد 1.0.10) في محرك الصفحة كما في النص الاحتياطي:
       اللي لسه هيتقال ظاهر واضح بألوان التجويد ولفظ الجلالة الأحمر،
       واللي اتقال يبهت بطبقة رمادية فوق ألوانه. الغلط الواضح يرجّع
       المؤشر لأول الآية فتتشال الطبقة وترجع الآية ظاهرة بصريًا. */
    if (!eng.dim) eng.dim = new Map();
    for (let i = 0; i < total; i++) {
      const wi = eng.wordMap[i];
      if (wi == null || wi < 0) continue;
      if (i < p) {
        if (!eng.dim.has(i)) {
          const handle = eng.page.style(QVP.Sel.word(wi), me.settings.mushaf_dark ? "#9ca3af" : "#a89e88",
            { ms: 250, layer: 10 });
          eng.dim.set(i, handle);
        }
        continue;
      }
      if (eng.dim.has(i)) {
        try { eng.page.removeStyle(eng.dim.get(i)); } catch (e) {}
        eng.dim.delete(i);
      }
      if (eng.applied.has(i)) continue;
      const info = eng.tajweed.get(i);
      if (info) {
        if (info.allah) {
          try { eng.page.style(QVP.Sel.word(wi), me.settings.mushaf_dark ? "#ff5252" : "#c62828", { ms: 250 }); } catch (e) {}
        } else {
          const norm = c => ({ "\u0671":"\u0627","\u0622":"\u0627","\u0623":"\u0627","\u0625":"\u0627",
            "\u0629":"\u0647","\u0649":"\u064A","\u0624":"\u0648","\u0626":"\u064A" }[c] || c);
          let engLetters = [];
          try { engLetters = eng.page.letters(wi); } catch (e) {}
          if (engLetters.length === info.letters.length &&
              engLetters.every((L, k) => norm([...L.text].find(isBaseLetter) || "") === norm(info.letters[k].c))) {
            info.letters.forEach((L, k) => {
              if (L.color && !me.settings.mushaf_dark) try {
                eng.page.style(QVP.Sel.letter(wi, k, "bodyAndDots"), L.color, { ms: 250 });
              } catch (e) {}
            });
          }
        }
      }
      eng.applied.add(i);
    }
    /* الكلمة الحالية مميزة بهدوء دائمًا؛ وأثناء سماع الشيخ التظليل
       يمشي مع كلمته فقط، بينما الإبهات يفضل على مؤشر القراءة. */
    const highlightPointer = session.listenHighlight >= 0 ? session.listenHighlight : p;
    const engIdx = highlightPointer < total ? eng.wordMap[highlightPointer] : null;
    if (engIdx != null && engIdx >= 0) {
      if (eng.hl == null)
        eng.hl = eng.page.highlight(QVP.T.word(engIdx),
          { mode: "both", ink: me.settings.mushaf_dark ? "#ffffff" : "#0d5c46", band: me.settings.mushaf_dark ? "#dcbd7655" : "#dcbd7633", ms: 200 });
      else eng.page.moveHighlight(eng.hl, QVP.T.word(engIdx));
    } else if (eng.hl != null) {
      try { eng.page.clearHighlights(); } catch (e) {}
      eng.hl = null;
    }
    const draw = () => {
      const moving = eng.page.tick(performance.now());
      eng.renderer.draw(eng.page, { scale: 1, offsetX: 0, offsetY: 0 }, eng.dpr);
      if (moving) requestAnimationFrame(draw);
    };
    draw();
  } catch (e) {}
}

/* إعادة مقاس الكانفس والنص عند تدوير/تغيير مقاس الشاشة */
let resizeTimer = null;
function handleResize() {
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => {
    if (currentView !== "reading") return;
    fitPageText();
    const canvas = eng.canvas, card = $("#mushafCard");
    if (!canvas || !card || !eng.page || !document.contains(canvas)) return;
    const w = Math.min(card.clientWidth - 26, window.innerWidth >= 1024 ? 720 : 600);
    const h = Math.round(w * 550 / 345);
    const dpr = Math.max(2, Math.min(3, window.devicePixelRatio || 1));
    canvas.style.width = w + "px"; canvas.style.height = h + "px";
    canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr);
    eng.dpr = dpr;
    try {
      eng.page.layout({ viewportW: w, viewportH: h, padLeft: 4, padRight: 4,
                        padTop: 4, padBottom: 4, fillHeight: true });
      eng.renderer = new QVP.CanvasRenderer(canvas);
    } catch (e) {}
    enginePaint(session.pointer, true);
  }, 180);
}
window.addEventListener("resize", handleResize);
window.addEventListener("orientationchange", handleResize);


/* فرقعة شماريخ عند صعود ليفل — جسيمات فقط، بلا كلام وبلا اهتزاز (تنفيذنا) */
function levelUpBurst(anchor) {
  const r = anchor.getBoundingClientRect();
  const cx = r.left + r.width / 2, cy = r.top + r.height / 2;
  const colors = ["#f59e0b", "#22d3ee", "#ec4899", "#34d399", "#fde68a", "#a78bfa"];
  for (let i = 0; i < 46; i++) {
    const el = document.createElement("div");
    el.className = "confetti-bit";
    el.style.background = colors[i % colors.length];
    el.style.left = cx + "px"; el.style.top = cy + "px";
    document.body.appendChild(el);
    const angle = i * 2.39996, dist = 70 + (i % 7) * 26;
    el.animate([
      { transform: "translate(-50%,-50%) scale(1)", opacity: 1 },
      { transform: `translate(${Math.cos(angle) * dist - 4}px, ${Math.sin(angle) * dist + 90}px) rotate(${i * 37}deg) scale(.4)`, opacity: 0 },
    ], { duration: 1300, easing: "cubic-bezier(.15,.8,.3,1)" }).onfinish = () => el.remove();
  }
}

/* تفاعل بصري عند اللمس: نجوم وقلوب صغيرة ولمعة، خفيف وبلا رسائل */
(function touchSparkles(){
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  const shapes = [
    '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 1l2.6 7.2L22 9l-5.6 4.6L18 21l-6-4-6 4 1.6-7.4L2 9l7.4-.8z"/></svg>',
    '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 21s-7.5-4.7-10-9C.4 8.9 2.3 5 5.8 5c2 0 3.4 1.1 4.2 2.3h4C14.8 6.1 16.2 5 18.2 5c3.5 0 5.4 3.9 3.8 7-2.5 4.3-10 9-10 9z" transform="scale(.92) translate(1,0)"/></svg>',
    '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 0l1.8 8.2L22 12l-8.2 3.8L12 24l-1.8-8.2L2 12l8.2-3.8z"/></svg>'
  ];
  const colors = ["#f5c542","#ff6b9d","#2dd4bf","#7dd3fc","#c084fc"];
  let last = 0;
  addEventListener("pointerdown", e => {
    const now = performance.now();
    if (now - last < 90) return;
    last = now;
    for (let i = 0; i < 7; i++) {
      const el = document.createElement("span");
      el.className = "touch-spark";
      el.innerHTML = shapes[i % shapes.length];
      el.style.left = e.clientX + "px";
      el.style.top = e.clientY + "px";
      el.style.color = colors[(i + (now|0)) % colors.length];
      document.body.appendChild(el);
      const a = (Math.PI * 2 * i) / 7 + Math.random() * .5;
      const d = 34 + Math.random() * 30;
      el.animate([
        { transform: "translate(0,0) scale(.4) rotate(0deg)", opacity: 1 },
        { transform: `translate(${Math.cos(a)*d}px,${Math.sin(a)*d - 18}px) scale(1.05) rotate(${140 + i*40}deg)`, opacity: 0 }
      ], { duration: 620 + Math.random()*220, easing: "cubic-bezier(.15,.8,.3,1)" }).onfinish = () => el.remove();
    }
  }, { passive: true });
})();
