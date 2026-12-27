"use strict";

const LOCKED_BACKEND_URL = "https://subtropical-chimingly-edwin.ngrok-free.dev";
const ADMIN_REQUEST_EMAIL = "evansonmarechu@gmail.com";
const MSISDN_REGEX = /^254(7|1)\d{8}$/;

const KEYS = {
  backendUrl: "xmk_backend_url",
  receipts: "xmk_receipts_v1",
  splits: "xmk_bill_splits_v1",
  reminders: "xmk_reminders_v1",
  lockActive: "xmk_integrity_lock_v1",
  lockReasons: "xmk_integrity_reasons_v1",
  screenSeconds: "xmk_screen_seconds_v1",
  idToken: "xmk_id_token_session",
};

const TAB_META = {
  pay: ["Pay & Transfer", "Two-step M-Pesa fee-on-top & USD → KES calculator"],
  split: ["Split & Reminders", "Smart Bill Split builder & scheduled payment reminders"],
  settings: ["Settings & Security", "Locked backend status, Callback URL request & install"],
  help: ["FAQs, Terms & Contact", "Answers, policies & official XMARKETS support"],
};

let deferredInstallPrompt = null;
const sessionStartMs = Date.now();
let splitModeEven = true;
let draftNextId = 2;
let draftParticipants = [
  { id: 0, name: "", phone: "", amount: "" },
  { id: 1, name: "", phone: "", amount: "" },
];

function $(id) {
  return document.getElementById(id);
}

function readJson(key, fallback) {
  try {
    const raw = localStorage.getItem(key);
    return raw ? JSON.parse(raw) : fallback;
  } catch {
    return fallback;
  }
}

function writeJson(key, value) {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    /* ignore quota errors */
  }
}

function setNotice(el, message, kind = "") {
  if (!el) return;
  el.textContent = message;
  el.className = "notice" + (kind ? ` notice-${kind}` : "");
  el.hidden = !message;
}

function normalizePhone(raw) {
  const digits = String(raw || "").replace(/\D/g, "");
  if (digits.startsWith("0") && digits.length === 10) return "254" + digits.slice(1);
  if ((digits.startsWith("7") || digits.startsWith("1")) && digits.length === 9) return "254" + digits;
  return digits;
}

function computeTieredSplit(amountInput) {
  const net = Math.max(0, Math.round(Number(amountInput) || 0));
  let percent = 0.05;
  let label = "5%";
  if (net < 100) {
    percent = 0.001;
    label = "0.1%";
  } else if (net <= 1000) {
    percent = 0.01;
    label = "1%";
  } else if (net <= 10000) {
    percent = 0.02;
    label = "2%";
  }
  const exactFee = net * percent;
  const fee = Math.round(exactFee);
  return { net, fee, gross: net + fee, label, exactFee };
}

function sanitizeNote(raw) {
  return String(raw || "")
    .replace(/[^\x20-\x7E]/g, "")
    .replace(/[<>&"'`]/g, "")
    .trim()
    .slice(0, 64);
}

function formatMpesaPromptRef(note) {
  const clean = String(note || "")
    .replace(/[^A-Za-z0-9 ]/g, "")
    .trim()
    .slice(0, 12);
  return clean || "XMARKETS";
}

function getBackendUrl() {
  return LOCKED_BACKEND_URL;
}

function getSessionToken() {
  return (sessionStorage.getItem(KEYS.idToken) || "").trim();
}

function getAuthHeaders() {
  const token = getSessionToken();
  const headers = {
    "Content-Type": "application/json",
    Accept: "application/json",
    "ngrok-skip-browser-warning": "true",
  };
  if (token) headers.Authorization = `Bearer ${token}`;
  return headers;
}

function formatDuration(totalSec) {
  const s = Math.max(0, Math.floor(totalSec));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  if (h > 0) return `${h}h ${m}m`;
  if (m > 0) return `${m}m ${rem}s`;
  return `${rem}s`;
}

function getTotalScreenSeconds() {
  const stored = Number(localStorage.getItem(KEYS.screenSeconds) || 0);
  return stored + Math.floor((Date.now() - sessionStartMs) / 1000);
}

/* ---------- Navigation ---------- */
function switchTab(tab) {
  const meta = TAB_META[tab] || TAB_META.pay;
  $("page-title").textContent = meta[0];
  $("page-sub").textContent = meta[1];
  ["pay", "split", "settings", "help"].forEach((name) => {
    const panel = $(`panel-${name}`);
    if (panel) panel.hidden = name !== tab;
  });
  document.querySelectorAll("[data-tab]").forEach((btn) => {
    if (btn.dataset.tab === tab) btn.setAttribute("aria-current", "page");
    else btn.removeAttribute("aria-current");
  });
}

function prefillPayForm(toPhone, amountKes, note) {
  switchTab("pay");
  $("pay-sub-transfer").click();
  $("tx-to").value = toPhone || "";
  if (amountKes > 0) $("tx-amount").value = String(amountKes);
  $("tx-note").value = sanitizeNote(note || "");
  updateTransferBreakdown();
  updateNotePreview();
  setNotice(
    $("tx-status"),
    `Pre-filled KES ${Number(amountKes || 0).toLocaleString()} → ${toPhone}. Enter From phone and submit.`,
    "ok"
  );
  $("tx-from").focus();
}

/* ---------- Pay & Converter ---------- */
function updateNotePreview() {
  const note = sanitizeNote($("tx-note").value);
  const ref = formatMpesaPromptRef(note);
  $("tx-note-preview").textContent =
    `M-Pesa Ref: "${ref}" · Receipt: ${note.length}/64 (first 12 alphanumeric chars sent as AccountReference; full note saved on receipt & confirmation).`;
  document.querySelectorAll("[data-note-preset]").forEach((chip) => {
    chip.classList.toggle(
      "active",
      note.toLowerCase() === String(chip.dataset.notePreset || "").toLowerCase()
    );
  });
}

function updateTransferBreakdown() {
  const amount = Number($("tx-amount").value) || 0;
  const split = computeTieredSplit(amount);
  const testMode = $("tx-test-mode").checked;
  $("bd-net").textContent = `KES ${split.net.toLocaleString()}`;
  $("bd-fee-label").textContent = `${split.label} Fee (added)`;
  $("bd-fee").textContent = `KES ${split.fee.toLocaleString()}`;
  $("bd-total").textContent = `KES ${split.gross.toLocaleString()}`;
  $("tx-submit-btn").textContent = testMode
    ? `Run Test Transfer · KES ${split.gross.toLocaleString()}`
    : `Send STK Push · KES ${split.gross.toLocaleString()}`;
  $("sidebar-mode-badge").textContent = testMode ? "TEST MODE" : "LIVE BACKEND";
  $("sidebar-mode-badge").className = testMode ? "badge badge-subtle" : "badge badge-emerald";

  document.querySelectorAll("[data-amount-preset]").forEach((chip) => {
    chip.classList.toggle("active", split.net === Number(chip.dataset.amountPreset));
  });
}

function renderReceipts() {
  const list = $("tx-receipt-list");
  list.replaceChildren();
  const receipts = readJson(KEYS.receipts, []);
  if (!receipts.length) {
    const empty = document.createElement("div");
    empty.className = "list-item muted";
    empty.textContent = "No transfer receipts yet. Run a Test Mode transfer or connect your live backend.";
    list.appendChild(empty);
    return;
  }
  receipts.slice(0, 20).forEach((item) => {
    const row = document.createElement("div");
    row.className = "list-item";
    const head = document.createElement("div");
    head.className = "list-head";
    const title = document.createElement("strong");
    title.textContent = `KES ${Number(item.netAmountKes || 0).toLocaleString()} → ${item.toPhone || "—"}`;
    const badge = document.createElement("span");
    badge.className = item.simulated ? "badge badge-amber" : "badge badge-emerald";
    badge.textContent = item.simulated ? "TEST MODE" : item.status || "LIVE";
    head.append(title, badge);

    const meta = document.createElement("div");
    meta.className = "small";
    meta.textContent = `Total KES ${Number(item.grossAmountKes || 0).toLocaleString()} · Fee → XMARKETS (KES ${Number(item.feeAmountKes || 0).toLocaleString()}) · ${new Date(item.createdAt || Date.now()).toLocaleString()}`;
    row.append(head, meta);

    if (item.mpesaReceiptNumber) {
      const code = document.createElement("span");
      code.className = "code-pill";
      code.textContent = `Receipt: ${item.mpesaReceiptNumber}`;
      row.appendChild(code);
    }
    if (item.note) {
      const note = document.createElement("div");
      note.className = "small";
      note.textContent = `Note: ${item.note}`;
      row.appendChild(note);
    }
    list.appendChild(row);
  });
}

async function handleTransferSubmit(event) {
  event.preventDefault();
  const statusEl = $("tx-status");
  const fromPhone = normalizePhone($("tx-from").value);
  const toPhone = normalizePhone($("tx-to").value);
  const amount = Math.round(Number($("tx-amount").value) || 0);
  const note = sanitizeNote($("tx-note").value);
  const testMode = $("tx-test-mode").checked;

  if (!MSISDN_REGEX.test(fromPhone) || !MSISDN_REGEX.test(toPhone)) {
    setNotice(statusEl, "Enter valid Kenyan M-Pesa phone numbers (e.g. 07XXXXXXXX or 2547XXXXXXXX).", "err");
    return;
  }
  if (amount < 1 || amount > 238095) {
    setNotice(statusEl, "Amount must be between KES 1 and KES 238,095.", "err");
    return;
  }

  const split = computeTieredSplit(amount);

  if (testMode) {
    const noteSuffix = note ? ` · Note: ${note}` : "";
    const receipts = readJson(KEYS.receipts, []);
    receipts.unshift({
      checkoutRequestId: `SIM-${Date.now()}`,
      fromPhone,
      toPhone,
      netAmountKes: split.net,
      feeAmountKes: split.fee,
      grossAmountKes: split.gross,
      note,
      status: "COMPLETED",
      fromConfirmationMessage: `Transfer successful: KES ${split.net} confirmed for ${toPhone} from ${fromPhone}.${noteSuffix}`,
      mpesaReceiptNumber: `SIM${Math.random().toString(36).slice(2, 10).toUpperCase()}`,
      simulated: true,
      createdAt: new Date().toISOString(),
    });
    writeJson(KEYS.receipts, receipts.slice(0, 50));
    renderReceipts();
    setNotice(
      statusEl,
      `TEST MODE: Step 1 STK Push sent to ${fromPhone} for KES ${split.gross.toLocaleString()} → Step 2 settlement STK fired to locked XMARKETS desk for KES ${split.net.toLocaleString()} (fee KES ${split.fee.toLocaleString()} excluded)${noteSuffix} → Confirmation sent to ${fromPhone}. No real money moved.`,
      "warn"
    );
    return;
  }

  if (!getSessionToken()) {
    setNotice(statusEl, "Paste a Firebase ID Token in Settings to authorize live backend transfers.", "err");
    return;
  }

  const btn = $("tx-submit-btn");
  btn.disabled = true;
  setNotice(statusEl, "Sending Step 1 STK Push request to locked backend…", "");
  try {
    const res = await fetch(`${getBackendUrl()}/api/transfer`, {
      method: "POST",
      headers: getAuthHeaders(),
      body: JSON.stringify({ from_phone: fromPhone, to_phone: toPhone, amount, note }),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error(data.error || `Backend returned HTTP ${res.status}.`);
    }
    const receipts = readJson(KEYS.receipts, []);
    receipts.unshift({
      checkoutRequestId: data.checkoutRequestId || `LIVE-${Date.now()}`,
      fromPhone,
      toPhone,
      netAmountKes: split.net,
      feeAmountKes: split.fee,
      grossAmountKes: split.gross,
      note,
      status: data.status || "STK_PROMPT_SENT",
      fromConfirmationMessage: data.fromConfirmationMessage || "",
      mpesaReceiptNumber: data.mpesaReceiptNumber || "",
      simulated: false,
      createdAt: new Date().toISOString(),
    });
    writeJson(KEYS.receipts, receipts.slice(0, 50));
    renderReceipts();
    setNotice(
      statusEl,
      data.customerMessage ||
        `Step 1 STK Push sent to ${fromPhone} for KES ${split.gross.toLocaleString()}. Once approved, Step 2 automatically prompts the locked XMARKETS desk for KES ${split.net.toLocaleString()} (minus fee).`,
      "ok"
    );
  } catch (err) {
    setNotice(statusEl, err.message || "Transfer request failed.", "err");
  } finally {
    btn.disabled = false;
  }
}

async function refreshLiveReceipts() {
  const statusEl = $("tx-status");
  if (!getSessionToken()) {
    renderReceipts();
    return;
  }
  try {
    const res = await fetch(`${getBackendUrl()}/api/transfers`, { headers: getAuthHeaders() });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    const list = Array.isArray(data.transfers) ? data.transfers : [];
    const localSim = readJson(KEYS.receipts, []).filter((r) => r.simulated);
    writeJson(KEYS.receipts, [...list, ...localSim].slice(0, 50));
    renderReceipts();
    setNotice(statusEl, "Receipts refreshed from locked backend.", "ok");
  } catch (err) {
    setNotice(statusEl, `Could not refresh live receipts: ${err.message}`, "warn");
  }
}

function updateConverter() {
  const usd = Math.max(0, Number($("conv-usd").value) || 0);
  const rate = Math.max(0, Number($("conv-rate").value) || 0);
  const fee = usd > 0 ? Math.max(0.1, usd * 0.02) : 0;
  const netUsd = Math.max(0, usd - fee);
  const kes = Math.round(netUsd * rate);
  $("conv-gross-usd").textContent = `$${usd.toFixed(2)}`;
  $("conv-fee-usd").textContent = `$${fee.toFixed(2)}`;
  $("conv-net-usd").textContent = `$${netUsd.toFixed(2)}`;
  $("conv-kes-out").textContent = `KES ${kes.toLocaleString()}`;
}

/* ---------- Smart Bill Split & Reminders ---------- */
function renderDraftParticipants() {
  const container = $("sp-draft-list");
  container.replaceChildren();

  draftParticipants.forEach((p, idx) => {
    const wrap = document.createElement("div");
    wrap.className = "participant-draft";

    const top = document.createElement("div");
    top.className = "row-inline";

    const nameInput = document.createElement("input");
    nameInput.className = "input";
    nameInput.type = "text";
    nameInput.maxLength = 40;
    nameInput.placeholder = `Name #${idx + 1}`;
    nameInput.value = p.name;
    nameInput.addEventListener("input", () => {
      draftParticipants[idx].name = nameInput.value;
      updateSplitSummary();
    });
    top.appendChild(nameInput);

    if (draftParticipants.length > 1) {
      const rmBtn = document.createElement("button");
      rmBtn.className = "btn btn-outline btn-icon";
      rmBtn.type = "button";
      rmBtn.setAttribute("aria-label", "Remove participant");
      rmBtn.textContent = "✕";
      rmBtn.addEventListener("click", () => {
        draftParticipants = draftParticipants.filter((row) => row.id !== p.id);
        renderDraftParticipants();
        updateSplitSummary();
      });
      top.appendChild(rmBtn);
    }

    const bottom = document.createElement("div");
    bottom.className = "row-inline";

    const phoneInput = document.createElement("input");
    phoneInput.className = "input";
    phoneInput.type = "tel";
    phoneInput.inputMode = "numeric";
    phoneInput.placeholder = "07XXXXXXXX or 2547XXXXXXXX";
    phoneInput.value = p.phone;
    phoneInput.addEventListener("input", () => {
      draftParticipants[idx].phone = phoneInput.value;
      updateSplitSummary();
    });
    bottom.appendChild(phoneInput);

    if (!splitModeEven) {
      const amtInput = document.createElement("input");
      amtInput.className = "input";
      amtInput.type = "number";
      amtInput.min = "1";
      amtInput.max = "238095";
      amtInput.placeholder = "KES";
      amtInput.value = p.amount;
      amtInput.addEventListener("input", () => {
        draftParticipants[idx].amount = amtInput.value;
        updateSplitSummary();
      });
      bottom.appendChild(amtInput);
    }

    wrap.append(top, bottom);
    container.appendChild(wrap);
  });

  updateSplitSummary();
}

function getSplitCalculation() {
  const title = $("sp-title").value.trim();
  const note = sanitizeNote($("sp-note").value);
  const totalInput = Math.round(Number($("sp-total").value) || 0);
  const hasInvalidPhone = draftParticipants.some(
    (p) => p.phone.trim() && !MSISDN_REGEX.test(normalizePhone(p.phone))
  );
  const validRows = draftParticipants
    .map((p) => ({
      name: p.name.trim(),
      phone: normalizePhone(p.phone),
      customAmt: Math.round(Number(p.amount) || 0),
    }))
    .filter((p) => MSISDN_REGEX.test(p.phone))
    .map((p) => ({ ...p, name: p.name || p.phone.slice(-9) }));

  if (!title) return { ok: false, error: "Enter a bill title." };
  if (hasInvalidPhone) return { ok: false, error: "Fix invalid phone number(s) (use 07XXXXXXXX or 2547XXXXXXXX)." };
  if (!validRows.length) return { ok: false, error: "Add at least one person with a valid M-Pesa number." };

  if (splitModeEven) {
    if (totalInput < validRows.length || totalInput > 238095) {
      return { ok: false, error: `Enter a total bill between KES ${validRows.length} and KES 238,095.` };
    }
    const base = Math.floor(totalInput / validRows.length);
    const rem = totalInput % validRows.length;
    const people = validRows.map((row, idx) => ({
      name: row.name,
      phone: row.phone,
      amountKes: base + (idx < rem ? 1 : 0),
      paid: false,
    }));
    return {
      ok: true,
      title,
      note,
      totalAmountKes: totalInput,
      people,
      summary: `Each pays ~KES ${base.toLocaleString()} · Total KES ${totalInput.toLocaleString()}${rem ? ` (+KES 1 for first ${rem})` : ""}`,
    };
  }

  const missingAmt = validRows.some((r) => r.customAmt < 1);
  if (missingAmt) return { ok: false, error: "Enter a KES amount for every person in Custom mode." };
  const customTotal = validRows.reduce((sum, r) => sum + r.customAmt, 0);
  if (customTotal < 1 || customTotal > 238095) {
    return { ok: false, error: "Custom total must be between KES 1 and KES 238,095." };
  }
  const people = validRows.map((row) => ({
    name: row.name,
    phone: row.phone,
    amountKes: row.customAmt,
    paid: false,
  }));
  return {
    ok: true,
    title,
    note,
    totalAmountKes: customTotal,
    people,
    summary: `Custom total: KES ${customTotal.toLocaleString()} across ${people.length} participant(s).`,
  };
}

function updateSplitSummary() {
  const res = getSplitCalculation();
  const el = $("sp-summary");
  if (res.ok) {
    setNotice(el, res.summary, "ok");
  } else {
    setNotice(el, res.error, "");
  }
  $("sp-create-btn").disabled = !res.ok;
}

function renderSavedSplits() {
  const container = $("sp-saved-list");
  container.replaceChildren();
  const splits = readJson(KEYS.splits, []);
  if (!splits.length) {
    const empty = document.createElement("div");
    empty.className = "list-item muted";
    empty.textContent = "No saved bill splits yet. Create one on the left to track who has paid.";
    container.appendChild(empty);
    return;
  }

  splits.forEach((sp) => {
    const card = document.createElement("div");
    card.className = "list-item";
    const paidTotal = sp.people.filter((p) => p.paid).reduce((s, p) => s + Number(p.amountKes || 0), 0);
    const paidCount = sp.people.filter((p) => p.paid).length;
    const pct = sp.totalAmountKes > 0 ? Math.min(100, Math.round((paidTotal / sp.totalAmountKes) * 100)) : 0;

    const head = document.createElement("div");
    head.className = "list-head";
    const titleWrap = document.createElement("div");
    const title = document.createElement("strong");
    title.textContent = sp.title;
    const sub = document.createElement("div");
    sub.className = "small";
    sub.textContent = `KES ${sp.totalAmountKes.toLocaleString()} total · ${paidCount}/${sp.people.length} paid (KES ${paidTotal.toLocaleString()})`;
    titleWrap.append(title, sub);

    const actions = document.createElement("div");
    actions.className = "btn-row";
    const shareBtn = document.createElement("button");
    shareBtn.className = "btn btn-outline btn-sm";
    shareBtn.type = "button";
    shareBtn.textContent = "Share";
    shareBtn.addEventListener("click", () => {
      const lines = [
        `XMARKETS Bill Split: ${sp.title}`,
        `Total: KES ${sp.totalAmountKes.toLocaleString()}`,
        ...sp.people.map(
          (p) => `• ${p.name} (${p.phone}): KES ${p.amountKes.toLocaleString()} [${p.paid ? "PAID" : "PENDING"}]`
        ),
      ];
      if (sp.note) lines.push(`Note: ${sp.note}`);
      lines.push("www.x-markets.co.ke");
      const text = lines.join("\n");
      if (navigator.share) {
        navigator.share({ title: sp.title, text }).catch(() => {});
      } else if (navigator.clipboard) {
        navigator.clipboard.writeText(text).then(() => {
          setNotice($("sp-summary"), "Bill split copied to clipboard.", "ok");
        });
      }
    });

    const delBtn = document.createElement("button");
    delBtn.className = "btn btn-danger btn-sm";
    delBtn.type = "button";
    delBtn.textContent = "Delete";
    delBtn.addEventListener("click", () => {
      const next = readJson(KEYS.splits, []).filter((x) => x.id !== sp.id);
      writeJson(KEYS.splits, next);
      renderSavedSplits();
    });
    actions.append(shareBtn, delBtn);
    head.append(titleWrap, actions);
    card.appendChild(head);

    if (sp.note) {
      const noteEl = document.createElement("div");
      noteEl.className = "small";
      noteEl.textContent = `Note: ${sp.note}`;
      card.appendChild(noteEl);
    }

    const track = document.createElement("div");
    track.className = "progress-track";
    const fill = document.createElement("div");
    fill.className = "progress-fill";
    fill.style.width = `${pct}%`;
    track.appendChild(fill);
    card.appendChild(track);

    sp.people.forEach((p, pIdx) => {
      const pRow = document.createElement("div");
      pRow.className = "participant-row";
      const info = document.createElement("div");
      const nm = document.createElement("strong");
      nm.textContent = p.name;
      const meta = document.createElement("div");
      meta.className = "small";
      meta.textContent = `${p.phone} · KES ${Number(p.amountKes).toLocaleString()}`;
      info.append(nm, meta);

      const pBtns = document.createElement("div");
      pBtns.className = "btn-row";

      const toggleBtn = document.createElement("button");
      toggleBtn.className = p.paid ? "btn btn-outline btn-sm" : "btn btn-outline btn-sm";
      toggleBtn.type = "button";
      toggleBtn.textContent = p.paid ? "✓ Paid" : "Mark Paid";
      toggleBtn.addEventListener("click", () => {
        const all = readJson(KEYS.splits, []);
        const target = all.find((x) => x.id === sp.id);
        if (target && target.people[pIdx]) {
          target.people[pIdx].paid = !target.people[pIdx].paid;
          writeJson(KEYS.splits, all);
          renderSavedSplits();
        }
      });
      pBtns.appendChild(toggleBtn);

      if (!p.paid) {
        const payBtn = document.createElement("button");
        payBtn.className = "btn btn-primary btn-sm";
        payBtn.type = "button";
        payBtn.textContent = "Pay";
        payBtn.addEventListener("click", () => {
          prefillPayForm(p.phone, p.amountKes, sp.note || sp.title);
        });
        pBtns.appendChild(payBtn);
      }

      pRow.append(info, pBtns);
      card.appendChild(pRow);
    });

    container.appendChild(card);
  });
}

function handleSplitSubmit(event) {
  event.preventDefault();
  const res = getSplitCalculation();
  if (!res.ok) {
    setNotice($("sp-summary"), res.error, "err");
    return;
  }
  const splits = readJson(KEYS.splits, []);
  splits.unshift({
    id: `SP-${Date.now()}`,
    title: res.title,
    note: res.note,
    totalAmountKes: res.totalAmountKes,
    people: res.people,
    createdAt: new Date().toISOString(),
  });
  writeJson(KEYS.splits, splits.slice(0, 40));
  $("sp-title").value = "";
  $("sp-total").value = "";
  $("sp-note").value = "";
  draftParticipants = [
    { id: draftNextId++, name: "", phone: "", amount: "" },
    { id: draftNextId++, name: "", phone: "", amount: "" },
  ];
  renderDraftParticipants();
  renderSavedSplits();
  setNotice($("sp-summary"), `Created bill split "${res.title}".`, "ok");
}

function renderSavedReminders() {
  const container = $("rem-saved-list");
  container.replaceChildren();
  const items = readJson(KEYS.reminders, []).sort((a, b) => a.dueMs - b.dueMs);
  if (!items.length) {
    const empty = document.createElement("div");
    empty.className = "list-item muted";
    empty.textContent = "No payment reminders yet. Add recurring bills like Wi-Fi or rent on the left.";
    container.appendChild(empty);
    return;
  }

  const now = Date.now();
  items.forEach((rem) => {
    const days = Math.floor((rem.dueMs - now) / 86400000);
    const statusText = !rem.active
      ? "Completed"
      : days < 0
      ? `Overdue (${new Date(rem.dueMs).toLocaleDateString()})`
      : days === 0
      ? "Due Today"
      : `Due in ${days}d (${new Date(rem.dueMs).toLocaleDateString()})`;

    const card = document.createElement("div");
    card.className = "list-item";
    const head = document.createElement("div");
    head.className = "list-head";
    const title = document.createElement("strong");
    title.textContent = rem.title;
    const badge = document.createElement("span");
    badge.className = !rem.active ? "badge badge-subtle" : days <= 0 ? "badge badge-danger" : "badge badge-emerald";
    badge.textContent = rem.cadence;
    head.append(title, badge);

    const meta = document.createElement("div");
    meta.className = "small";
    meta.textContent = `KES ${Number(rem.amountKes).toLocaleString()} → ${rem.toPhone} · ${statusText}`;
    card.append(head, meta);

    if (rem.note) {
      const noteEl = document.createElement("div");
      noteEl.className = "small";
      noteEl.textContent = `Note: ${rem.note}`;
      card.appendChild(noteEl);
    }

    const row = document.createElement("div");
    row.className = "btn-row";
    const payBtn = document.createElement("button");
    payBtn.className = "btn btn-primary btn-sm";
    payBtn.type = "button";
    payBtn.textContent = "Pay Now";
    payBtn.addEventListener("click", () => {
      prefillPayForm(rem.toPhone, rem.amountKes, rem.note || rem.title);
    });

    const markBtn = document.createElement("button");
    markBtn.className = "btn btn-outline btn-sm";
    markBtn.type = "button";
    markBtn.textContent = "Mark Paid";
    markBtn.addEventListener("click", () => {
      const all = readJson(KEYS.reminders, []);
      const target = all.find((x) => x.id === rem.id);
      if (target) {
        if (target.cadence === "ONCE") {
          target.active = false;
        } else {
          const base = Math.max(target.dueMs, Date.now());
          const addMs = target.cadence === "WEEKLY" ? 7 * 86400000 : 30 * 86400000;
          target.dueMs = base + addMs;
        }
        writeJson(KEYS.reminders, all);
        renderSavedReminders();
      }
    });

    const delBtn = document.createElement("button");
    delBtn.className = "btn btn-danger btn-sm";
    delBtn.type = "button";
    delBtn.textContent = "Delete";
    delBtn.addEventListener("click", () => {
      const next = readJson(KEYS.reminders, []).filter((x) => x.id !== rem.id);
      writeJson(KEYS.reminders, next);
      renderSavedReminders();
    });
    row.append(payBtn, markBtn, delBtn);
    card.appendChild(row);
    container.appendChild(card);
  });
}

function handleReminderSubmit(event) {
  event.preventDefault();
  const statusEl = $("rem-status");
  const title = $("rem-title").value.trim();
  const toPhone = normalizePhone($("rem-phone").value);
  const amountKes = Math.round(Number($("rem-amount").value) || 0);
  const days = Math.max(0, Math.min(365, Math.round(Number($("rem-days").value) || 0)));
  const cadence = $("rem-cadence").value;
  const note = sanitizeNote($("rem-note").value);

  if (!title) return setNotice(statusEl, "Enter a bill name.", "err");
  if (!MSISDN_REGEX.test(toPhone)) return setNotice(statusEl, "Enter a valid recipient M-Pesa phone.", "err");
  if (amountKes < 1 || amountKes > 238095) return setNotice(statusEl, "Amount must be between KES 1 and KES 238,095.", "err");

  const items = readJson(KEYS.reminders, []);
  items.push({
    id: `REM-${Date.now()}`,
    title,
    toPhone,
    amountKes,
    cadence,
    note,
    dueMs: Date.now() + days * 86400000,
    active: true,
  });
  writeJson(KEYS.reminders, items.slice(0, 50));
  $("rem-title").value = "";
  $("rem-phone").value = "";
  $("rem-amount").value = "";
  $("rem-note").value = "";
  renderSavedReminders();
  setNotice(statusEl, `Saved reminder "${title}".`, "ok");
}

/* ---------- Settings ---------- */
async function testBackendHealth(silent = false) {
  const statusEl = $("cfg-status");
  $("cfg-backend-url").value = LOCKED_BACKEND_URL;
  if (!silent) {
    const token = $("cfg-id-token").value.trim();
    if (token) sessionStorage.setItem(KEYS.idToken, token);
    else sessionStorage.removeItem(KEYS.idToken);
    setNotice(statusEl, "Checking locked backend /health…", "");
  }
  localStorage.setItem(KEYS.backendUrl, LOCKED_BACKEND_URL);
  try {
    const res = await fetch(`${LOCKED_BACKEND_URL}/health`, {
      method: "GET",
      headers: { "ngrok-skip-browser-warning": "true" },
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const badge = $("header-backend-badge");
    badge.textContent = data.stkConfigured ? `Backend: ${data.env || "Online"}` : "Backend: Env needed";
    badge.className = data.stkConfigured ? "badge badge-emerald" : "badge badge-amber";
    if (!silent) {
      setNotice(
        statusEl,
        `Connected! Env: ${data.env || "unknown"} · STK ready: ${data.stkConfigured ? "Yes" : "Env vars required"} · B2C: ${data.b2cConfigured ? "Yes" : "Not configured"}.`,
        "ok"
      );
    }
  } catch (err) {
    const badge = $("header-backend-badge");
    badge.textContent = "Backend: Offline";
    badge.className = "badge badge-amber";
    if (!silent) {
      setNotice(
        statusEl,
        `Locked URL /health check failed (${err.message}). Make sure your latest mpesa-backend is running behind ngrok.`,
        "warn"
      );
    }
  }
}

function openCallbackRequestEmail() {
  const statusEl = $("cb-status");
  const name = $("cb-name").value.trim() || "XMARKETS User";
  const email = $("cb-email").value.trim();
  const path = $("cb-path").value;
  const note = sanitizeNote($("cb-note").value);
  const receipts = readJson(KEYS.receipts, []);
  const screenText = formatDuration(getTotalScreenSeconds());
  const subject = encodeURIComponent(`XMARKETS Callback URL Request — ${name}`);
  const lines = [
    "Hello XMARKETS Admin,",
    "",
    "Please assign a live Callback URL for my account.",
    "",
    `Account Name: ${name}`,
    `Signed-in Gmail: ${email || "(not entered)"}`,
    `Setup Path: ${path}`,
    `In-App Screen Time: ${screenText}`,
    `Transaction History Summary: ${receipts.length} transfer(s) logged`,
    note ? `Notes: ${note}` : "",
    "",
    "Security notice: My password/PIN is intentionally NOT included.",
  ].filter(Boolean);
  const mailto = `mailto:${ADMIN_REQUEST_EMAIL}?subject=${subject}&body=${encodeURIComponent(lines.join("\n"))}`;
  window.location.href = mailto;
  setNotice(statusEl, `Opening email draft to ${ADMIN_REQUEST_EMAIL} (no passwords or PINs included).`, "ok");
}

/* ---------- Browser Runtime Integrity Guard ---------- */
function evaluateBrowserIntegrity() {
  const reasons = [];
  const host = location.hostname.toLowerCase();
  const isLocal = host === "localhost" || host === "127.0.0.1" || host === "";
  if (!window.isSecureContext && !isLocal) {
    reasons.push("Insecure connection detected (HTTPS required).");
  }
  try {
    if (window.self !== window.top) {
      reasons.push("App is embedded inside an unauthorized frame (clickjacking risk).");
    }
  } catch {
    reasons.push("Cross-origin frame embedding detected.");
  }
  return reasons;
}

function showLock(reasons, noteText = "") {
  const overlay = $("lock-overlay");
  const list = $("lock-reasons");
  list.replaceChildren();
  reasons.forEach((reason) => {
    const item = document.createElement("div");
    item.className = "list-item";
    item.textContent = `• ${reason}`;
    list.appendChild(item);
  });
  const noteEl = $("lock-note");
  noteEl.textContent = noteText;
  noteEl.hidden = !noteText;
  overlay.hidden = false;
  $("sidebar-security-badge").textContent = "⛔ Security lock active";
  $("sidebar-security-badge").className = "badge badge-danger";
}

function runIntegrityCheck(silent = false) {
  const reasons = evaluateBrowserIntegrity();
  const secEl = $("sec-summary");
  if (reasons.length > 0) {
    localStorage.setItem(KEYS.lockActive, "1");
    writeJson(KEYS.lockReasons, reasons);
    showLock(reasons);
    secEl.textContent = `${reasons.length} issue(s) found — app locked.`;
    secEl.className = "notice notice-err";
    return false;
  }
  localStorage.removeItem(KEYS.lockActive);
  localStorage.removeItem(KEYS.lockReasons);
  $("lock-overlay").hidden = true;
  $("sidebar-security-badge").textContent = "🛡️ Live integrity check";
  $("sidebar-security-badge").className = "badge badge-emerald";
  if (!silent) {
    secEl.textContent = `Environment verified (${new Date().toLocaleTimeString()}): HTTPS/local context clean, no frame injection.`;
    secEl.className = "notice notice-ok";
  }
  return true;
}

async function clearAllCachesAndRecheck() {
  if ("caches" in window) {
    const keys = await caches.keys();
    await Promise.all(keys.map((k) => caches.delete(k)));
  }
  sessionStorage.removeItem(KEYS.idToken);
  const ok = runIntegrityCheck(false);
  if (!ok) {
    $("lock-note").textContent =
      "This browser environment is still unsafe (for example, non-HTTPS or framed). Open the app directly over HTTPS, then tap Option A again.";
    $("lock-note").hidden = false;
  }
}

/* ---------- Init ---------- */
function init() {
  $("cfg-backend-url").value = getBackendUrl();

  document.querySelectorAll("[data-tab]").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  // Pay sub-tabs
  $("pay-sub-transfer").addEventListener("click", () => {
    $("pay-sub-transfer").setAttribute("aria-pressed", "true");
    $("pay-sub-converter").setAttribute("aria-pressed", "false");
    $("pay-transfer-view").hidden = false;
    $("pay-converter-view").hidden = true;
  });
  $("pay-sub-converter").addEventListener("click", () => {
    $("pay-sub-converter").setAttribute("aria-pressed", "true");
    $("pay-sub-transfer").setAttribute("aria-pressed", "false");
    $("pay-converter-view").hidden = false;
    $("pay-transfer-view").hidden = true;
  });

  // Split sub-tabs
  $("split-sub-bills").addEventListener("click", () => {
    $("split-sub-bills").setAttribute("aria-pressed", "true");
    $("split-sub-reminders").setAttribute("aria-pressed", "false");
    $("split-bills-view").hidden = false;
    $("split-reminders-view").hidden = true;
  });
  $("split-sub-reminders").addEventListener("click", () => {
    $("split-sub-reminders").setAttribute("aria-pressed", "true");
    $("split-sub-bills").setAttribute("aria-pressed", "false");
    $("split-reminders-view").hidden = false;
    $("split-bills-view").hidden = true;
  });

  // Split mode toggle
  $("sp-mode-even").addEventListener("click", () => {
    splitModeEven = true;
    $("sp-mode-even").setAttribute("aria-pressed", "true");
    $("sp-mode-custom").setAttribute("aria-pressed", "false");
    $("sp-total-field").hidden = false;
    renderDraftParticipants();
  });
  $("sp-mode-custom").addEventListener("click", () => {
    splitModeEven = false;
    $("sp-mode-custom").setAttribute("aria-pressed", "true");
    $("sp-mode-even").setAttribute("aria-pressed", "false");
    $("sp-total-field").hidden = true;
    renderDraftParticipants();
  });
  $("sp-add-person-btn").addEventListener("click", () => {
    if (draftParticipants.length >= 20) return;
    draftParticipants.push({ id: draftNextId++, name: "", phone: "", amount: "" });
    renderDraftParticipants();
  });
  $("sp-title").addEventListener("input", updateSplitSummary);
  $("sp-total").addEventListener("input", updateSplitSummary);
  $("sp-note").addEventListener("input", updateSplitSummary);
  $("split-form").addEventListener("submit", handleSplitSubmit);
  $("reminder-form").addEventListener("submit", handleReminderSubmit);

  // Help sub-tabs
  document.querySelectorAll("[data-help]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.dataset.help;
      document.querySelectorAll("[data-help]").forEach((b) =>
        b.setAttribute("aria-pressed", String(b.dataset.help === target))
      );
      ["faqs", "terms", "contact"].forEach((id) => {
        $(`help-${id}`).hidden = id !== target;
      });
    });
  });

  // Amount & Note preset chips
  document.querySelectorAll("[data-amount-preset]").forEach((chip) => {
    chip.addEventListener("click", () => {
      $("tx-amount").value = chip.dataset.amountPreset;
      updateTransferBreakdown();
    });
  });
  document.querySelectorAll("[data-note-preset]").forEach((chip) => {
    chip.addEventListener("click", () => {
      const val = chip.dataset.notePreset;
      $("tx-note").value = $("tx-note").value.trim().toLowerCase() === val.toLowerCase() ? "" : val;
      updateNotePreview();
    });
  });

  // Live bindings
  $("tx-amount").addEventListener("input", updateTransferBreakdown);
  $("tx-note").addEventListener("input", updateNotePreview);
  $("tx-test-mode").addEventListener("change", updateTransferBreakdown);
  $("transfer-form").addEventListener("submit", handleTransferSubmit);
  $("tx-refresh-btn").addEventListener("click", refreshLiveReceipts);
  $("conv-usd").addEventListener("input", updateConverter);
  $("conv-rate").addEventListener("input", updateConverter);
  $("cfg-save-btn").addEventListener("click", () => testBackendHealth(false));
  $("cb-send-btn").addEventListener("click", openCallbackRequestEmail);
  $("sec-rescan-btn").addEventListener("click", () => runIntegrityCheck(false));
  $("sec-wipe-btn").addEventListener("click", clearAllCachesAndRecheck);

  $("lock-opt-a").addEventListener("click", clearAllCachesAndRecheck);
  $("lock-opt-b").addEventListener("click", () => {
    localStorage.setItem(KEYS.lockActive, "1");
    $("lock-note").textContent =
      "Lock saved. Close this tab and reopen over a secure HTTPS URL directly once the issue is resolved.";
    $("lock-note").hidden = false;
    window.close();
  });

  // Initial renders
  updateTransferBreakdown();
  updateNotePreview();
  updateConverter();
  renderReceipts();
  renderDraftParticipants();
  renderSavedSplits();
  renderSavedReminders();

  // Auto-probe locked backend health silently on load
  testBackendHealth(true);

  if (localStorage.getItem(KEYS.lockActive) === "1") {
    const savedReasons = readJson(KEYS.lockReasons, ["Locked during the previous session."]);
    showLock(savedReasons, "Locked from your last session until integrity checks pass.");
  }
  runIntegrityCheck(false);
  setInterval(() => {
    if (!document.hidden) runIntegrityCheck(true);
  }, 4000);

  window.addEventListener("beforeunload", () => {
    localStorage.setItem(KEYS.screenSeconds, String(getTotalScreenSeconds()));
  });

  const installBtns = [$("install-pwa-btn"), $("install-pwa-top-btn"), $("install-pwa-card-btn")];
  window.addEventListener("beforeinstallprompt", (event) => {
    event.preventDefault();
    deferredInstallPrompt = event;
    installBtns.forEach((b) => { if (b) b.hidden = false; });
  });
  installBtns.forEach((btn) => {
    if (!btn) return;
    btn.addEventListener("click", async () => {
      if (!deferredInstallPrompt) return;
      deferredInstallPrompt.prompt();
      await deferredInstallPrompt.userChoice;
      deferredInstallPrompt = null;
      installBtns.forEach((b) => { if (b) b.hidden = true; });
    });
  });

  if ("serviceWorker" in navigator && window.isSecureContext) {
    navigator.serviceWorker.register("./sw.js").catch(() => {
      /* ignore SW registration failure in restricted environments */
    });
  }
}

init();
