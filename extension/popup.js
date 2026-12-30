import {
  bytesToB64,
  computeTotp,
  generateStrongPassword,
  matchesDomain,
  normalizeHost
} from "./crypto.js";

const state = {
  view: "vault", // vault | settings | generator | edit
  config: { url: "", anonKey: "", email: "", password: "" },
  unlocked: false,
  items: [],
  lastUpdatedMs: 0,
  tabId: null,
  tabHost: "",
  search: "",
  typeFilter: "ALL",
  showLegacyKey: false,
  editIndex: -1,
  genLength: 18,
  genValue: generateStrongPassword(18)
};

let toastTimer = null;
function showToast(msg) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.remove("hidden");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.add("hidden"), 2600);
}

function esc(str) {
  return String(str || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function sendBg(payload) {
  return new Promise((resolve) => chrome.runtime.sendMessage(payload, resolve));
}

async function detectActiveTab() {
  try {
    const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
    if (tab) {
      state.tabId = tab.id;
      state.tabHost = normalizeHost(tab.url || "");
    }
  } catch {
    state.tabId = null;
    state.tabHost = "";
  }
}

async function autofillActiveTab(item) {
  if (!state.tabId) {
    showToast("Tidak ada tab web aktif.");
    return;
  }
  try {
    const resp = await chrome.tabs.sendMessage(state.tabId, {
      type: "LIFEOS_AUTOFILL",
      username: item.username || "",
      password: item.password || ""
    });
    if (resp && resp.ok) {
      showToast(`Diisi otomatis ke ${state.tabHost || "halaman"}!`);
      setTimeout(() => window.close(), 550);
    } else {
      showToast("Form login tidak ditemukan di halaman ini. Salin manual.");
    }
  } catch {
    showToast("Muat ulang halaman web lalu coba klik Isi lagi.");
  }
}

function isCloudConfigured() {
  return Boolean(state.config.url && state.config.anonKey && state.config.email && state.config.password);
}

const SVG_GEN = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M13 2 3 14h9l-1 8 10-12h-9l1-8z"/></svg>`;
const SVG_SYNC = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 12a9 9 0 0 0-9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"/><path d="M3 3v5h5"/><path d="M3 12a9 9 0 0 0 9 9 9.75 9.75 0 0 0 6.74-2.74L21 16"/><path d="M16 16h5v5"/></svg>`;
const SVG_LOCK = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="11" width="18" height="11" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>`;
const SVG_GEAR = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.77 1.02 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>`;

function decodeVcCardIfPresent(item) {
  const type = item.itemType || "LOGIN";
  if ((type === "CARD" || type === "IDENTITY") && item.notes && item.notes.trim().startsWith("{")) {
    try {
      const obj = JSON.parse(item.notes);
      if (obj && obj.credentialSubject && Array.isArray(obj.credentialSubject.claims)) {
        return obj.credentialSubject.claims;
      }
    } catch {}
  }
  return null;
}

function renderTopbar(subtitle) {
  return `
    <div class="topbar">
      <div class="brand">
        <div class="brand-icon">K</div>
        <div>
          <div class="brand-title">Life OS Vault</div>
          <div class="brand-sub">${esc(subtitle)}</div>
        </div>
      </div>
      <div class="icon-actions">
        ${state.unlocked ? `
          <button class="icon-btn" id="btnGen" title="Generator Sandi" aria-label="Generator Sandi">${SVG_GEN}</button>
          <button class="icon-btn" id="btnAdd" title="Tambah Item" aria-label="Tambah Item">+</button>
          <button class="icon-btn" id="btnSync" title="Sinkron Cloud" aria-label="Sinkron Cloud">${SVG_SYNC}</button>
          <button class="icon-btn" id="btnLock" title="Kunci Vault" aria-label="Kunci Vault">${SVG_LOCK}</button>
        ` : ""}
        <button class="icon-btn" id="btnCfg" title="Pengaturan Koneksi" aria-label="Pengaturan">${SVG_GEAR}</button>
      </div>
    </div>
  `;
}

function wireTopbar() {
  const cfg = document.getElementById("btnCfg");
  if (cfg) {
    cfg.addEventListener("click", () => {
      state.view = state.view === "settings" ? "vault" : "settings";
      render();
    });
  }
  const gen = document.getElementById("btnGen");
  if (gen) {
    gen.addEventListener("click", () => {
      state.view = state.view === "generator" ? "vault" : "generator";
      render();
    });
  }
  const add = document.getElementById("btnAdd");
  if (add) {
    add.addEventListener("click", () => {
      state.editIndex = -1;
      state.view = "edit";
      render();
    });
  }
  const sync = document.getElementById("btnSync");
  if (sync) {
    sync.addEventListener("click", async () => {
      showToast("Menyinkronkan dari Cloud...");
      const res = await sendBg({ type: "SYNC_PULL" });
      if (res?.ok) {
        state.items = res.items;
        state.lastUpdatedMs = res.lastUpdatedMs;
        showToast(`Sinkron berhasil (${res.items.length} item).`);
        render();
      } else {
        showToast(res?.error || "Gagal sinkron.");
      }
    });
  }
  const lock = document.getElementById("btnLock");
  if (lock) {
    lock.addEventListener("click", async () => {
      await sendBg({ type: "LOCK_VAULT" });
      state.unlocked = false;
      state.items = [];
      state.view = "vault";
      showToast("Vault dikunci.");
      render();
    });
  }
}

function renderSettings(app) {
  app.innerHTML =
    renderTopbar("Koneksi Supabase Cloud") +
    `<div class="content">
      <div class="card">
        <div class="card-title">Supabase Cloud (Zero-Knowledge)</div>
        <div class="muted">Masukkan kredensial Supabase yang sama dengan HP Android &amp; Web Dashboard Anda.</div>
        <form id="cfgForm" class="form-stack">
          <div>
            <label class="field-label">Supabase Project URL</label>
            <input id="cUrl" type="url" required placeholder="https://xxxx.supabase.co" value="${esc(state.config.url)}" />
          </div>
          <div>
            <label class="field-label">Anon / Publishable Key</label>
            <input id="cKey" type="password" required placeholder="sb_publishable_... / eyJ..." value="${esc(state.config.anonKey)}" />
          </div>
          <div>
            <label class="field-label">Email Akun Supabase</label>
            <input id="cEmail" type="email" required value="${esc(state.config.email)}" />
          </div>
          <div>
            <label class="field-label">Password Akun Supabase</label>
            <input id="cPass" type="password" required value="${esc(state.config.password)}" />
          </div>
          <div class="row">
            <button type="button" id="cBack" class="btn" style="flex:1">Kembali</button>
            <button type="submit" class="btn btn-primary" style="flex:1.4">Simpan</button>
          </div>
        </form>
      </div>
    </div>`;

  wireTopbar();
  document.getElementById("cBack").addEventListener("click", () => {
    state.view = "vault";
    render();
  });
  document.getElementById("cfgForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const res = await sendBg({
      type: "SAVE_CONFIG",
      config: {
        url: document.getElementById("cUrl").value,
        anonKey: document.getElementById("cKey").value,
        email: document.getElementById("cEmail").value,
        password: document.getElementById("cPass").value
      }
    });
    if (res?.ok) {
      state.config = res.config;
      state.view = "vault";
      showToast("Koneksi Cloud tersimpan.");
      render();
    }
  });
}

function renderUnlock(app) {
  const ready = isCloudConfigured();
  app.innerHTML =
    renderTopbar(state.tabHost || "Terkunci") +
    `<div class="content">
      <div class="card">
        <div class="card-title">Buka Vault</div>
        <div class="muted">Masukkan Password Vault Anda untuk membuka seluruh sandi &amp; dompet kartu.</div>
        ${!ready ? `<div class="notice-box">Hubungkan akun Life OS sekali lewat ikon pengaturan di kanan atas sebelum membuka Vault.</div>` : ""}
        <div id="unlockErr" class="error-box hidden"></div>
        <form id="unlockForm" class="form-stack">
          <div>
            <label class="field-label">Password Vault</label>
            <input id="uMp" type="password" required autofocus placeholder="Masukkan Password Vault" />
          </div>
          ${state.showLegacyKey ? `
          <div>
            <label class="field-label">Secret Key Lama (Opsional)</label>
            <input id="uSk" type="password" placeholder="LO-XXXXXX-..." />
          </div>` : ""}
          <button type="submit" id="btnUnlockCloud" class="btn btn-primary btn-full">
            ${ready ? "Buka Vault" : "Hubungkan Akun Dulu →"}
          </button>
          <label class="btn btn-full" style="cursor:pointer">
            Buka File Cadangan Lokal
            <input id="uLocal" type="file" accept=".lov2,.lov3,application/octet-stream" style="display:none" />
          </label>
        </form>
      </div>
    </div>`;

  wireTopbar();
  const errEl = document.getElementById("unlockErr");
  const showErr = (m) => {
    const clean = String(m || "").replace(/^NEED_LEGACY_SECRET_KEY::/, "");
    if (String(m || "").startsWith("NEED_LEGACY_SECRET_KEY::") && !state.showLegacyKey) {
      state.showLegacyKey = true;
      render();
      const nextErr = document.getElementById("unlockErr");
      if (nextErr) {
        nextErr.textContent = clean;
        nextErr.classList.remove("hidden");
      }
      return;
    }
    errEl.textContent = clean;
    errEl.classList.remove("hidden");
  };

  document.getElementById("unlockForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    errEl.classList.add("hidden");
    if (!ready) {
      state.view = "settings";
      render();
      showToast("Hubungkan akun Supabase sekali saja.");
      return;
    }
    const mp = document.getElementById("uMp").value;
    const sk = document.getElementById("uSk") ? document.getElementById("uSk").value.trim() : "";
    const btn = document.getElementById("btnUnlockCloud");
    btn.disabled = true;
    btn.textContent = "Membuka...";
    const res = await sendBg({ type: "UNLOCK_CLOUD", masterPassword: mp, secretKey: sk });
    if (res?.ok) {
      state.unlocked = true;
      state.items = res.items;
      state.lastUpdatedMs = res.lastUpdatedMs;
      showToast(`Vault terbuka (${res.items.length} item).`);
      render();
    } else {
      btn.disabled = false;
      btn.textContent = "Buka Vault";
      showErr(res?.error || "Password Vault salah atau koneksi gagal.");
    }
  });

  document.getElementById("uLocal").addEventListener("change", async (e) => {
    errEl.classList.add("hidden");
    const file = e.target.files?.[0];
    if (!file) return;
    const mp = document.getElementById("uMp").value;
    const sk = document.getElementById("uSk") ? document.getElementById("uSk").value.trim() : "";
    if (!mp) {
      showErr("Isi Password Vault terlebih dahulu sebelum memilih file.");
      return;
    }
    const buf = new Uint8Array(await file.arrayBuffer());
    const res = await sendBg({
      type: "UNLOCK_LOCAL",
      fileB64: bytesToB64(buf),
      masterPassword: mp,
      secretKey: sk
    });
    if (res?.ok) {
      state.unlocked = true;
      state.items = res.items;
      state.lastUpdatedMs = res.lastUpdatedMs;
      showToast(`Vault terbuka (${res.items.length} item).`);
      render();
    } else {
      showErr(res?.error || "Gagal membuka file cadangan.");
    }
  });
}

function renderGenerator(app) {
  app.innerHTML =
    renderTopbar("Generator Sandi") +
    `<div class="content">
      <div class="card">
        <div class="card-title">Sandi Acak Kuat</div>
        <div class="gen-box mono" id="genVal">${esc(state.genValue)}</div>
        <div class="form-stack">
          <div>
            <label class="field-label">Panjang: <strong id="genLenTxt">${state.genLength}</strong> karakter</label>
            <input id="genLen" type="range" min="12" max="32" value="${state.genLength}" style="width:100%" />
          </div>
          <div class="row">
            <button id="genRefresh" class="btn" style="flex:1">Acak Ulang</button>
            <button id="genCopy" class="btn btn-primary" style="flex:1">Salin Sandi</button>
          </div>
          <button id="genBack" class="btn btn-full">Kembali ke Vault</button>
        </div>
      </div>
    </div>`;

  wireTopbar();
  document.getElementById("genLen").addEventListener("input", (e) => {
    state.genLength = Number(e.target.value);
    document.getElementById("genLenTxt").textContent = String(state.genLength);
    state.genValue = generateStrongPassword(state.genLength);
    document.getElementById("genVal").textContent = state.genValue;
  });
  document.getElementById("genRefresh").addEventListener("click", () => {
    state.genValue = generateStrongPassword(state.genLength);
    document.getElementById("genVal").textContent = state.genValue;
  });
  document.getElementById("genCopy").addEventListener("click", async () => {
    await navigator.clipboard.writeText(state.genValue);
    showToast("Sandi acak disalin.");
  });
  document.getElementById("genBack").addEventListener("click", () => {
    state.view = "vault";
    render();
  });
}

function renderEdit(app) {
  const existing = state.editIndex >= 0 ? state.items[state.editIndex] : null;
  const defaultUrl = !existing && state.tabHost ? `https://${state.tabHost}` : (existing?.url || "");
  const defaultLabel = !existing && state.tabHost
    ? state.tabHost.split(".")[0].replace(/^./, (c) => c.toUpperCase())
    : (existing?.label || "");

  app.innerHTML =
    renderTopbar(existing ? "Edit Item Vault" : "Tambah Item Baru") +
    `<div class="content">
      <div class="card">
        <form id="editForm" class="form-stack" style="margin-top:0">
          <div>
            <label class="field-label">Tipe</label>
            <select id="eType">
              ${["LOGIN", "CARD", "NOTE", "IDENTITY", "WIFI"]
                .map((t) => `<option value="${t}" ${(existing?.itemType || "LOGIN") === t ? "selected" : ""}>${t}</option>`)
                .join("")}
            </select>
          </div>
          <div>
            <label class="field-label">Nama Layanan</label>
            <input id="eLabel" type="text" required value="${esc(defaultLabel)}" />
          </div>
          <div>
            <label class="field-label">Username / Email</label>
            <input id="eUser" type="text" value="${esc(existing?.username || "")}" />
          </div>
          <div>
            <label class="field-label">Kata Sandi</label>
            <div class="row">
              <input id="ePass" type="password" value="${esc(existing?.password || "")}" style="flex:1" />
              <button type="button" id="eGenPass" class="btn btn-sm">Acak</button>
            </div>
          </div>
          <div>
            <label class="field-label">URL Situs</label>
            <input id="eUrl" type="text" value="${esc(defaultUrl)}" />
          </div>
          <div>
            <label class="field-label">Kunci 2FA Base32 (Opsional)</label>
            <input id="eTotp" type="text" value="${esc(existing?.totpSeed || "")}" />
          </div>
          <div class="row">
            <button type="button" id="eCancel" class="btn" style="flex:1">Batal</button>
            ${existing ? `<button type="button" id="eDel" class="btn" style="color:var(--red)">Hapus</button>` : ""}
            <button type="submit" class="btn btn-primary" style="flex:1.4">Simpan &amp; Cloud</button>
          </div>
        </form>
      </div>
    </div>`;

  wireTopbar();
  document.getElementById("eGenPass").addEventListener("click", () => {
    const el = document.getElementById("ePass");
    el.type = "text";
    el.value = generateStrongPassword(18);
  });
  document.getElementById("eCancel").addEventListener("click", () => {
    state.view = "vault";
    render();
  });
  const delBtn = document.getElementById("eDel");
  if (delBtn) {
    delBtn.addEventListener("click", async () => {
      const next = [...state.items];
      next.splice(state.editIndex, 1);
      const res = await sendBg({ type: "UPDATE_ITEMS", items: next, pushCloud: isCloudConfigured() });
      if (res?.ok) {
        state.items = res.items;
        state.view = "vault";
        showToast("Item dihapus & disinkronkan.");
        render();
      } else {
        showToast(res?.error || "Gagal menghapus.");
      }
    });
  }
  document.getElementById("editForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const item = Object.assign({}, existing || {}, {
      itemType: document.getElementById("eType").value,
      label: document.getElementById("eLabel").value.trim(),
      username: document.getElementById("eUser").value.trim(),
      password: document.getElementById("ePass").value,
      url: document.getElementById("eUrl").value.trim(),
      totpSeed: document.getElementById("eTotp").value.trim() || undefined,
      folder: existing?.folder || "Pribadi"
    });
    const next = [...state.items];
    if (state.editIndex >= 0) next[state.editIndex] = item;
    else next.push(item);

    showToast("Mengenkripsi & menyinkronkan...");
    const res = await sendBg({ type: "UPDATE_ITEMS", items: next, pushCloud: isCloudConfigured() });
    if (res?.ok) {
      state.items = res.items;
      state.lastUpdatedMs = res.lastUpdatedMs;
      state.view = "vault";
      showToast("Tersimpan & tersinkron ke Cloud.");
      render();
    } else {
      showToast(res?.error || "Gagal menyimpan.");
    }
  });
}

function renderItemCard(item, idx, isMatched) {
  const initial = (item.label || "L").trim().charAt(0).toUpperCase() || "L";
  const vcClaims = decodeVcCardIfPresent(item);
  const sub = vcClaims
    ? vcClaims.filter((c) => c.key !== "linked_wallet_id" && c.value).slice(0, 2).map((c) => `${c.label}: ${c.value}`).join(" · ")
    : (item.username || item.url || "-");
  const isLogin = (item.itemType || "LOGIN") === "LOGIN";

  return `
    <div class="vault-item ${isMatched ? "matched" : ""}">
      <div class="item-head">
        <div class="avatar">${esc(initial)}</div>
        <div class="item-meta">
          <div class="item-name">
            ${item.isFavorite ? "★ " : ""}${esc(item.label)}
            ${item.totpSeed ? `<span class="badge">2FA</span>` : ""}
          </div>
          <div class="item-sub">${esc(sub || "-")}</div>
        </div>
      </div>
      <div class="item-actions">
        ${isLogin ? `<button class="btn btn-sm ${isMatched ? "btn-primary" : ""}" data-fill="${idx}">Isi Otomatis</button>` : ""}
        ${item.username ? `<button class="btn btn-sm" data-cuser="${idx}">${vcClaims ? "Nomor" : "User"}</button>` : ""}
        ${item.password ? `<button class="btn btn-sm" data-cpass="${idx}">${vcClaims ? "CVV/PIN" : "Sandi"}</button>` : ""}
        ${item.totpSeed ? `<button class="btn btn-sm" data-ctotp="${idx}">2FA OTP</button>` : ""}
        <button class="btn btn-sm" data-edit="${idx}">Detail</button>
      </div>
    </div>
  `;
}

function renderVault(app) {
  const q = state.search.trim().toLowerCase();
  const indexed = state.items.map((item, idx) => ({ item, idx }));

  const matched = state.tabHost
    ? indexed.filter(({ item }) => (item.itemType || "LOGIN") === "LOGIN" && matchesDomain(item.url, state.tabHost))
    : [];
  const matchedSet = new Set(matched.map((m) => m.idx));

  const filtered = indexed.filter(({ item }) => {
    const t = item.itemType || "LOGIN";
    const okType =
      state.typeFilter === "ALL" ||
      (state.typeFilter === "2FA" && Boolean(item.totpSeed)) ||
      t === state.typeFilter;
    const okQ =
      !q ||
      String(item.label || "").toLowerCase().includes(q) ||
      String(item.username || "").toLowerCase().includes(q) ||
      String(item.url || "").toLowerCase().includes(q);
    return okType && okQ;
  });

  const others = q ? filtered : filtered.filter((x) => !matchedSet.has(x.idx));

  const chips = [
    ["ALL", `Semua (${state.items.length})`],
    ["LOGIN", "Sandi"],
    ["CARD", "Kartu Bank"],
    ["IDENTITY", "Identitas"],
    ["2FA", "2FA"]
  ];

  app.innerHTML =
    renderTopbar(state.tabHost || `${state.items.length} item tersimpan`) +
    `<div class="content">
      <input id="searchInput" type="search" placeholder="Cari akun, email, atau domain..." value="${esc(state.search)}" />
      <div class="chips">
        ${chips.map(([k, lbl]) => `<button class="chip ${state.typeFilter === k ? "active" : ""}" data-ftype="${k}">${lbl}</button>`).join("")}
      </div>

      ${!q && matched.length > 0 ? `
        <div>
          <div class="section-label">Cocok untuk ${esc(state.tabHost)}</div>
          <div class="item-list">
            ${matched.map(({ item, idx }) => renderItemCard(item, idx, true)).join("")}
          </div>
        </div>
      ` : ""}

      <div>
        <div class="section-label">${!q && matched.length > 0 ? "Akun Lainnya" : "Brankas Anda"}</div>
        <div class="item-list">
          ${others.length === 0
            ? `<div class="card muted">Tidak ada item yang cocok.</div>`
            : others.map(({ item, idx }) => renderItemCard(item, idx, false)).join("")}
        </div>
      </div>
    </div>`;

  wireTopbar();
  const sEl = document.getElementById("searchInput");
  sEl.addEventListener("input", (e) => {
    state.search = e.target.value;
    const pos = sEl.selectionStart;
    render();
    const nextEl = document.getElementById("searchInput");
    if (nextEl) {
      nextEl.focus();
      nextEl.setSelectionRange(pos, pos);
    }
  });

  app.querySelectorAll("[data-ftype]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.typeFilter = btn.dataset.ftype;
      render();
    });
  });

  app.querySelectorAll("[data-fill]").forEach((btn) => {
    btn.addEventListener("click", () => autofillActiveTab(state.items[Number(btn.dataset.fill)]));
  });

  app.querySelectorAll("[data-cuser]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const it = state.items[Number(btn.dataset.cuser)];
      await navigator.clipboard.writeText(it.username || "");
      showToast("Username disalin.");
    });
  });

  app.querySelectorAll("[data-cpass]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const it = state.items[Number(btn.dataset.cpass)];
      await navigator.clipboard.writeText(it.password || "");
      showToast("Kata sandi disalin.");
    });
  });

  app.querySelectorAll("[data-ctotp]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const it = state.items[Number(btn.dataset.ctotp)];
      const { code, remainingSec } = await computeTotp(it.totpSeed);
      await navigator.clipboard.writeText(code);
      showToast(`Kode 2FA ${code} disalin (${remainingSec}d).`);
    });
  });

  app.querySelectorAll("[data-edit]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.editIndex = Number(btn.dataset.edit);
      state.view = "edit";
      render();
    });
  });
}

function render() {
  const app = document.getElementById("app");
  if (state.view === "settings") return renderSettings(app);
  if (!state.unlocked) return renderUnlock(app);
  if (state.view === "generator") return renderGenerator(app);
  if (state.view === "edit") return renderEdit(app);
  return renderVault(app);
}

async function init() {
  await detectActiveTab();
  const res = await sendBg({ type: "GET_STATE" });
  if (res?.ok) {
    state.config = res.config || state.config;
    state.unlocked = Boolean(res.unlocked);
    state.items = res.items || [];
    state.lastUpdatedMs = res.lastUpdatedMs || 0;
  }
  render();
}

init();
