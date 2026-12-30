/* Personal Life OS — Companion Web Dashboard (2-Way Synced via Supabase + Gemini AI) */
(function () {
  "use strict";

  const STORAGE_KEYS = {
    CFG: "life_os_web_config_v1",
    THEME: "life_os_web_theme_v1",
    PRIVACY: "life_os_web_privacy_v1",
    AI_CHAT: "life_os_web_ai_chat_v1"
  };

  const state = {
    tab: "overview",
    themeMode: localStorage.getItem(STORAGE_KEYS.THEME) || "auto", // auto | light | dark
    hideBalances: localStorage.getItem(STORAGE_KEYS.PRIVACY) === "1",
    config: loadConfig(),
    accessToken: "",
    tokenExpiresAtSec: 0,
    isConnected: false,
    isLoading: false,

    // Synced Data
    wallets: [],
    categories: [],
    transactions: [],
    receiptItems: [],
    todos: [],
    notes: [],
    receivables: [],
    reminders: [],
    workoutTemplates: [],
    workoutSessions: [],
    workoutSets: [],
    bodyMetrics: [],
    gymGoals: [],
    dailyHealth: [],
    wearableActivities: [],
    weeklyLimit: 500000,
    monthlyLimit: 2000000,

    // UI Filters
    txTypeFilter: "ALL",
    txWalletFilter: "ALL",
    txSearch: "",
    todoFilter: "ACTIVE",
    noteFolderFilter: "ALL",
    noteSearch: "",
    // Zero-Knowledge Web Vault (Hanya di RAM — tidak pernah disimpan ke localStorage!)
    vaultItems: null,
    vaultMasterPassword: "",
    vaultSecretKey: "",
    vaultSearch: "",
    vaultTypeFilter: "ALL",
    vaultLastUpdatedMs: 0,
    aiMessages: loadAiChat(),
    aiSending: false
  };

  function loadConfig() {
    try {
      const raw = localStorage.getItem(STORAGE_KEYS.CFG);
      if (!raw) return { url: "", anonKey: "", email: "", password: "", geminiKey: "" };
      return Object.assign({ url: "", anonKey: "", email: "", password: "", geminiKey: "" }, JSON.parse(raw));
    } catch (_) {
      return { url: "", anonKey: "", email: "", password: "", geminiKey: "" };
    }
  }

  function saveConfig(next) {
    state.config = Object.assign({}, state.config, next);
    state.config.url = (state.config.url || "").trim().replace(/\/+$/, "");
    state.config.anonKey = (state.config.anonKey || "").trim();
    state.config.email = (state.config.email || "").trim();
    state.config.geminiKey = (state.config.geminiKey || "").trim();
    state.accessToken = "";
    state.tokenExpiresAtSec = 0;
    localStorage.setItem(STORAGE_KEYS.CFG, JSON.stringify(state.config));
  }

  function loadAiChat() {
    try {
      return JSON.parse(localStorage.getItem(STORAGE_KEYS.AI_CHAT) || "[]");
    } catch (_) {
      return [];
    }
  }

  function saveAiChat() {
    localStorage.setItem(STORAGE_KEYS.AI_CHAT, JSON.stringify(state.aiMessages.slice(-30)));
  }

  // Theme & Formatting
  function applyTheme() {
    const prefersDark = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches;
    const isDark = state.themeMode === "dark" || (state.themeMode === "auto" && prefersDark);
    document.documentElement.setAttribute("data-theme", isDark ? "dark" : "light");
    const btn = document.getElementById("btnToggleTheme");
    if (btn) {
      const label = state.themeMode === "auto" ? "Auto" : state.themeMode === "dark" ? "Gelap" : "Terang";
      btn.textContent = "Tema: " + label;
    }
  }

  function rupiah(amount, allowMask) {
    if (allowMask !== false && state.hideBalances) return "Rp •••••••";
    const n = Number(amount || 0);
    const sign = n < 0 ? "-" : "";
    return sign + "Rp " + Math.abs(Math.round(n)).toLocaleString("id-ID");
  }

  function fmtDateTime(ms) {
    if (!ms) return "-";
    return new Date(Number(ms)).toLocaleString("id-ID", {
      day: "2-digit",
      month: "short",
      year: "numeric",
      hour: "2-digit",
      minute: "2-digit"
    });
  }

  function fmtDateShort(ms) {
    if (!ms) return "-";
    return new Date(Number(ms)).toLocaleDateString("id-ID", {
      weekday: "short",
      day: "2-digit",
      month: "short"
    });
  }

  function esc(str) {
    return String(str == null ? "" : str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function uuid() {
    if (window.crypto && crypto.randomUUID) return crypto.randomUUID();
    return "id_" + Date.now().toString(36) + "_" + Math.random().toString(36).slice(2, 10);
  }

  let toastTimer = null;
  function showToast(msg) {
    const el = document.getElementById("toastBanner");
    if (!el) return;
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.add("hidden"), 3200);
  }

  // Time Boundaries (Local Time, Monday = Start of Week)
  function getTimeBoundaries() {
    const now = new Date();
    const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
    const endOfToday = startOfToday + 86400000 - 1;
    const endOfTomorrow = endOfToday + 86400000;
    const dayOfWeek = (now.getDay() + 6) % 7; // 0 = Senin .. 6 = Minggu
    const startOfWeek = startOfToday - dayOfWeek * 86400000;
    const startOfMonth = new Date(now.getFullYear(), now.getMonth(), 1).getTime();
    return { startOfToday, endOfToday, endOfTomorrow, startOfWeek, startOfMonth };
  }

  // Supabase REST + Auth Client
  function isSupabaseConfigured() {
    return Boolean(state.config.url && state.config.anonKey);
  }

  async function resolveBearer() {
    const { url, anonKey, email, password } = state.config;
    if (!email || !password) return anonKey;
    const nowSec = Math.floor(Date.now() / 1000);
    if (state.accessToken && state.tokenExpiresAtSec > nowSec + 60) {
      return state.accessToken;
    }
    const resp = await fetch(url + "/auth/v1/token?grant_type=password", {
      method: "POST",
      headers: {
        apikey: anonKey,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({ email, password })
    });
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok || !data.access_token) {
      throw new Error(data.error_description || data.msg || ("Login Supabase gagal (" + resp.status + ")"));
    }
    state.accessToken = data.access_token;
    state.tokenExpiresAtSec = nowSec + Number(data.expires_in || 3600);
    return state.accessToken;
  }

  async function sbFetch(path, options) {
    if (!isSupabaseConfigured()) throw new Error("Supabase belum dikonfigurasi.");
    const token = await resolveBearer();
    const opts = Object.assign({ method: "GET" }, options || {});
    opts.headers = Object.assign(
      {
        apikey: state.config.anonKey,
        Authorization: "Bearer " + token,
        "Content-Type": "application/json"
      },
      opts.headers || {}
    );
    const resp = await fetch(state.config.url + path, opts);
    if (!resp.ok) {
      const errText = await resp.text().catch(() => "");
      throw new Error("Supabase " + resp.status + ": " + errText.slice(0, 180));
    }
    if (resp.status === 204) return null;
    const text = await resp.text();
    return text ? JSON.parse(text) : null;
  }

  async function sbUpsert(table, conflictCol, rows) {
    const payload = Array.isArray(rows) ? rows : [rows];
    return sbFetch("/rest/v1/" + table + "?on_conflict=" + conflictCol, {
      method: "POST",
      headers: { Prefer: "resolution=merge-duplicates,return=minimal" },
      body: JSON.stringify(payload)
    });
  }

  async function sbSoftDelete(table, id) {
    const now = Date.now();
    try {
      await sbFetch("/rest/v1/rpc/soft_delete_record", {
        method: "POST",
        body: JSON.stringify({ p_table: table, p_id: id, p_deleted_at: now })
      });
    } catch (_) {
      await sbFetch("/rest/v1/" + table + "?id=eq." + encodeURIComponent(id), {
        method: "PATCH",
        headers: { Prefer: "return=minimal" },
        body: JSON.stringify({ is_deleted: true, updated_at: now })
      });
    }
  }

  async function refreshAllFromCloud(silent) {
    const pill = document.getElementById("syncStatusPill");
    if (!isSupabaseConfigured()) {
      state.isConnected = false;
      if (pill) {
        pill.textContent = "Belum Terhubung";
        pill.className = "sync-pill";
      }
      render();
      return;
    }

    state.isLoading = true;
    if (pill) pill.textContent = "Sinkronisasi...";
    try {
      const [
        wallets,
        categories,
        transactions,
        receiptItems,
        todos,
        reminders,
        templates,
        sessions,
        sets,
        metrics,
        goals,
        health,
        wearables,
        prefs,
        notes,
        receivables
      ] = await Promise.all([
        sbFetch("/rest/v1/wallets?select=*&order=sort_order.asc,name.asc"),
        sbFetch("/rest/v1/categories?select=*&order=sort_order.asc,name.asc"),
        sbFetch("/rest/v1/transactions?select=*&is_deleted=eq.false&order=occurred_at.desc,created_at.desc&limit=3000"),
        sbFetch("/rest/v1/receipt_line_items?select=*&limit=3000"),
        sbFetch("/rest/v1/todos?select=*&is_deleted=eq.false&order=is_completed.asc,priority.desc,created_at.desc"),
        sbFetch("/rest/v1/reminders?select=*&is_deleted=eq.false&order=is_completed.asc,trigger_at_epoch_ms.asc"),
        sbFetch("/rest/v1/workout_templates?select=*&is_deleted=eq.false&order=sort_order.asc"),
        sbFetch("/rest/v1/workout_sessions?select=*&is_deleted=eq.false&order=performed_at_epoch_ms.desc"),
        sbFetch("/rest/v1/workout_sets?select=*&order=performed_at_epoch_ms.asc,set_number.asc&limit=3000"),
        sbFetch("/rest/v1/body_metrics?select=*&is_deleted=eq.false&order=recorded_at_epoch_ms.desc"),
        sbFetch("/rest/v1/gym_goals?select=*&is_deleted=eq.false&order=is_achieved.asc,created_at.desc"),
        sbFetch("/rest/v1/daily_health_summaries?select=*&order=date_iso.desc&limit=30"),
        sbFetch("/rest/v1/wearable_activities?select=*&order=started_at_epoch_ms.desc&limit=100"),
        sbFetch("/rest/v1/user_preferences?select=*").catch(() => []),
        sbFetch("/rest/v1/notes?select=*&is_deleted=eq.false&order=is_pinned.desc,updated_at.desc").catch(() => []),
        sbFetch("/rest/v1/receivables?select=*&is_deleted=eq.false&order=is_settled.asc,created_at_epoch_ms.desc").catch(() => [])
      ]);

      state.wallets = wallets || [];
      state.categories = categories || [];
      state.transactions = transactions || [];
      state.receiptItems = receiptItems || [];
      state.todos = todos || [];
      state.notes = notes || [];
      state.receivables = receivables || [];
      state.reminders = reminders || [];
      state.workoutTemplates = templates || [];
      state.workoutSessions = sessions || [];
      state.workoutSets = sets || [];
      state.bodyMetrics = metrics || [];
      state.gymGoals = goals || [];
      state.dailyHealth = health || [];
      state.wearableActivities = wearables || [];

      (prefs || []).forEach((p) => {
        if (p.key === "weekly_expense_limit" && Number(p.value_text) > 0) state.weeklyLimit = Number(p.value_text);
        if (p.key === "monthly_expense_limit" && Number(p.value_text) > 0) state.monthlyLimit = Number(p.value_text);
      });

      state.isConnected = true;
      if (pill) {
        pill.textContent = "Cloud Aktif";
        pill.className = "sync-pill online";
      }
      if (!silent) showToast("Data berhasil disinkronkan dari Supabase Cloud.");
    } catch (err) {
      state.isConnected = false;
      if (pill) {
        pill.textContent = "Error Cloud";
        pill.className = "sync-pill";
      }
      showToast(err.message);
    } finally {
      state.isLoading = false;
      render();
    }
  }

  // Atomic Wallet Balance Helpers (mirrors FinanceDao on Android)
  function computeWalletChangesForTx(tx, sign) {
    const map = {};
    const amt = Number(tx.amount || 0) * sign;
    if (tx.type === "EXPENSE" || tx.type === "RECEIVABLE") {
      map[tx.wallet_id] = (map[tx.wallet_id] || 0) - amt;
    } else if (tx.type === "INCOME" || tx.type === "REIMBURSE") {
      map[tx.wallet_id] = (map[tx.wallet_id] || 0) + amt;
    } else if (tx.type === "TRANSFER") {
      map[tx.wallet_id] = (map[tx.wallet_id] || 0) - amt;
      if (tx.target_wallet_id) {
        map[tx.target_wallet_id] = (map[tx.target_wallet_id] || 0) + amt;
      }
    }
    return map;
  }

  async function applyWalletDeltasToCloud(deltaMap) {
    const now = Date.now();
    const updatedWallets = [];
    Object.keys(deltaMap).forEach((wId) => {
      const delta = deltaMap[wId];
      if (!delta) return;
      const w = state.wallets.find((item) => item.id === wId);
      if (w) {
        w.balance = Number(w.balance || 0) + delta;
        w.updated_at = now;
        updatedWallets.push(w);
      }
    });
    if (updatedWallets.length > 0) {
      await sbUpsert("wallets", "id", updatedWallets);
    }
  }

  async function saveTransactionWeb(existingTx, formValues) {
    const now = Date.now();
    const deltaMap = {};
    if (existingTx) {
      const rev = computeWalletChangesForTx(existingTx, -1);
      Object.keys(rev).forEach((k) => { deltaMap[k] = (deltaMap[k] || 0) + rev[k]; });
    }
    const row = {
      id: existingTx ? existingTx.id : uuid(),
      wallet_id: formValues.wallet_id,
      target_wallet_id: formValues.type === "TRANSFER" ? formValues.target_wallet_id : null,
      category_id: formValues.type === "TRANSFER" ? "cat_transfer" : formValues.category_id,
      amount: Number(formValues.amount),
      type: formValues.type,
      merchant: formValues.merchant.trim() || "Transaksi",
      note: formValues.note.trim(),
      source: existingTx ? existingTx.source : "WEB",
      raw_notification: existingTx ? existingTx.raw_notification : null,
      occurred_at: formValues.occurred_at || now,
      created_at: existingTx ? existingTx.created_at : now,
      updated_at: now,
      is_deleted: false
    };
    const fwd = computeWalletChangesForTx(row, 1);
    Object.keys(fwd).forEach((k) => { deltaMap[k] = (deltaMap[k] || 0) + fwd[k]; });

    await applyWalletDeltasToCloud(deltaMap);
    await sbUpsert("transactions", "id", row);
    await refreshAllFromCloud(true);
    showToast(existingTx ? "Transaksi diperbarui." : "Transaksi disimpan & saldo diperbarui.");
  }

  async function deleteTransactionWeb(tx) {
    const rev = computeWalletChangesForTx(tx, -1);
    await applyWalletDeltasToCloud(rev);
    await sbSoftDelete("transactions", tx.id);
    await refreshAllFromCloud(true);
    showToast("Transaksi dihapus & saldo dompet dikembalikan.");
  }

  // Subtask Codec (100% compatible with Android SubtaskCodec: "0\tJudul" / "1\tJudul")
  function decodeSubtasks(raw) {
    if (!raw || raw === "[]") return [];
    return String(raw)
      .split("\n")
      .map((line) => {
        const idx = line.indexOf("\t");
        if (idx <= 0) return null;
        return { isDone: line.slice(0, idx) === "1", title: line.slice(idx + 1).trim() };
      })
      .filter((x) => x && x.title);
  }

  function encodeSubtasks(items) {
    return (items || [])
      .filter((x) => x.title && x.title.trim())
      .map((x) => (x.isDone ? "1" : "0") + "\t" + x.title.replace(/[\t\n]/g, " ").trim())
      .join("\n");
  }

  function nextOccurrenceMs(baseMs, recurrence) {
    const d = new Date(Number(baseMs));
    if (recurrence === "DAILY") d.setDate(d.getDate() + 1);
    else if (recurrence === "WEEKLY") d.setDate(d.getDate() + 7);
    else if (recurrence === "MONTHLY") d.setMonth(d.getMonth() + 1);
    else return null;
    return d.getTime();
  }

  // Helpers Lookups
  function walletName(id) {
    const w = state.wallets.find((x) => x.id === id);
    return w ? w.name : id || "-";
  }

  function categoryName(id) {
    if (id === "cat_transfer") return "Transfer Internal";
    const c = state.categories.find((x) => x.id === id);
    return c ? c.name : id || "Lainnya";
  }

  // Modal Engine
  function openModal(title, renderFn) {
    document.getElementById("modalTitle").textContent = title;
    const body = document.getElementById("modalBody");
    body.innerHTML = "";
    renderFn(body);
    document.getElementById("modalBackdrop").classList.remove("hidden");
  }

  function closeModal() {
    document.getElementById("modalBackdrop").classList.add("hidden");
  }

  // Drilldown Pengeluaran Modal (Hari Ini / Minggu Ini / Bulan Ini — sesuai permintaan Dashboard Gangga)
  function openExpenseDrilldownModal(label, txList) {
    const total = txList.reduce((acc, t) => acc + Number(t.amount || 0), 0);
    openModal(label + " (" + rupiah(total) + ")", (body) => {
      if (txList.length === 0) {
        body.innerHTML = '<p class="text-muted">Belum ada pengeluaran pada periode ini.</p>';
        return;
      }
      const wrap = document.createElement("div");
      wrap.className = "list-divide";
      txList.forEach((tx) => {
        const row = document.createElement("div");
        row.className = "row-item";
        row.innerHTML =
          '<div class="row-main">' +
            '<div class="row-title">' + esc(tx.merchant) + '</div>' +
            '<div class="row-meta">' + esc(walletName(tx.wallet_id)) + " · " + esc(categoryName(tx.category_id)) + " · " + fmtDateTime(tx.occurred_at) + '</div>' +
          '</div>' +
          '<div class="num text-neg" style="font-weight:600">-' + rupiah(tx.amount) + '</div>';
        wrap.appendChild(row);
      });
      body.appendChild(wrap);
    });
  }

  function openTransactionModal(existingTx) {
    if (state.wallets.length === 0) {
      showToast("Sinkronkan dompet dari aplikasi Android atau hubungkan Supabase lebih dulu.");
      return;
    }
    const defDate = existingTx
      ? new Date(Number(existingTx.occurred_at) - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 16)
      : new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 16);

    openModal(existingTx ? "Edit Transaksi" : "Catat Transaksi Baru", (body) => {
      const walletOptions = state.wallets
        .map((w) => '<option value="' + esc(w.id) + '"' + (existingTx && existingTx.wallet_id === w.id ? " selected" : "") + ">" + esc(w.name) + " (" + rupiah(w.balance, false) + ")</option>")
        .join("");
      const targetOptions = state.wallets
        .map((w) => '<option value="' + esc(w.id) + '"' + (existingTx && existingTx.target_wallet_id === w.id ? " selected" : "") + ">" + esc(w.name) + "</option>")
        .join("");
      const catOptions = (state.categories.length ? state.categories : [{ id: "cat_other", name: "Lainnya" }])
        .map((c) => '<option value="' + esc(c.id) + '"' + (existingTx && existingTx.category_id === c.id ? " selected" : "") + ">" + esc(c.name) + "</option>")
        .join("");

      body.innerHTML =
        '<form id="txForm" class="form-stack">' +
          '<div class="form-row">' +
            '<div><label class="field-label">Jenis Transaksi</label>' +
              '<select id="txType">' +
                '<option value="EXPENSE"' + (!existingTx || existingTx.type === "EXPENSE" ? " selected" : "") + '>Pengeluaran</option>' +
                '<option value="INCOME"' + (existingTx && existingTx.type === "INCOME" ? " selected" : "") + '>Pemasukan</option>' +
                '<option value="TRANSFER"' + (existingTx && existingTx.type === "TRANSFER" ? " selected" : "") + '>Transfer Antar Dompet</option>' +
              '</select></div>' +
            '<div><label class="field-label">Nominal (Rp)</label>' +
              '<input type="number" id="txAmount" min="1" required value="' + (existingTx ? existingTx.amount : "") + '" placeholder="25000" /></div>' +
          '</div>' +
          '<div class="form-row">' +
            '<div><label class="field-label">Dompet Sumber</label><select id="txWallet">' + walletOptions + '</select></div>' +
            '<div id="targetWalletGroup"><label class="field-label">Dompet Tujuan</label><select id="txTargetWallet">' + targetOptions + '</select></div>' +
          '</div>' +
          '<div id="catGroup"><label class="field-label">Kategori</label><select id="txCat">' + catOptions + '</select></div>' +
          '<div><label class="field-label">Merchant / Keterangan Utama</label>' +
            '<input type="text" id="txMerchant" required value="' + esc(existingTx ? existingTx.merchant : "") + '" placeholder="Contoh: Kopi Kenangan / Gaji" /></div>' +
          '<div class="form-row">' +
            '<div><label class="field-label">Waktu</label><input type="datetime-local" id="txDate" value="' + defDate + '" /></div>' +
            '<div><label class="field-label">Catatan Tambahan</label><input type="text" id="txNote" value="' + esc(existingTx ? existingTx.note : "") + '" /></div>' +
          '</div>' +
          '<div style="display:flex; gap:8px; justify-content:flex-end; margin-top:6px;">' +
            (existingTx ? '<button type="button" id="btnDelTx" class="btn btn-danger" style="margin-right:auto">Hapus</button>' : '') +
            '<button type="submit" class="btn btn-primary">Simpan</button>' +
          '</div>' +
        '</form>';

      const typeEl = body.querySelector("#txType");
      const syncVisibility = () => {
        const isTr = typeEl.value === "TRANSFER";
        body.querySelector("#targetWalletGroup").style.display = isTr ? "block" : "none";
        body.querySelector("#catGroup").style.display = isTr ? "none" : "block";
      };
      typeEl.addEventListener("change", syncVisibility);
      syncVisibility();

      if (existingTx) {
        body.querySelector("#btnDelTx").addEventListener("click", async () => {
          closeModal();
          await deleteTransactionWeb(existingTx);
        });
      }

      body.querySelector("#txForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        const type = typeEl.value;
        const w1 = body.querySelector("#txWallet").value;
        const w2 = body.querySelector("#txTargetWallet").value;
        if (type === "TRANSFER" && w1 === w2) {
          showToast("Dompet sumber dan tujuan transfer tidak boleh sama.");
          return;
        }
        const dtVal = body.querySelector("#txDate").value;
        closeModal();
        await saveTransactionWeb(existingTx, {
          type,
          amount: Number(body.querySelector("#txAmount").value),
          wallet_id: w1,
          target_wallet_id: w2,
          category_id: body.querySelector("#txCat").value,
          merchant: body.querySelector("#txMerchant").value,
          note: body.querySelector("#txNote").value,
          occurred_at: dtVal ? new Date(dtVal).getTime() : Date.now()
        });
      });
    });
  }

  function openTodoModal(existing) {
    const subtasksText = existing
      ? decodeSubtasks(existing.subtasks_json).map((s) => s.title).join("\n")
      : "";
    const dueIso = existing && existing.due_date_epoch_ms
      ? new Date(Number(existing.due_date_epoch_ms) - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10)
      : "";

    openModal(existing ? "Edit Tugas" : "Tambah Tugas Baru", (body) => {
      body.innerHTML =
        '<form id="todoForm" class="form-stack">' +
          '<div><label class="field-label">Judul Tugas</label><input type="text" id="tdTitle" required value="' + esc(existing ? existing.title : "") + '" placeholder="Contoh: Siapkan dokumen rapat" /></div>' +
          '<div class="form-row">' +
            '<div><label class="field-label">Proyek / Area</label><input type="text" id="tdProj" value="' + esc(existing ? existing.project : "Pribadi") + '" /></div>' +
            '<div><label class="field-label">Prioritas</label>' +
              '<select id="tdPrio">' +
                '<option value="0"' + (!existing || existing.priority === 0 ? " selected" : "") + '>Normal</option>' +
                '<option value="1"' + (existing && existing.priority === 1 ? " selected" : "") + '>Tinggi</option>' +
                '<option value="2"' + (existing && existing.priority === 2 ? " selected" : "") + '>Mendesak</option>' +
              '</select></div>' +
          '</div>' +
          '<div class="form-row">' +
            '<div><label class="field-label">Tenggat Tanggal (Opsional)</label><input type="date" id="tdDue" value="' + dueIso + '" /></div>' +
            '<div><label class="field-label">Pengulangan</label>' +
              '<select id="tdRec">' +
                '<option value="NONE"' + (!existing || existing.recurrence === "NONE" ? " selected" : "") + '>Sekali Saja</option>' +
                '<option value="DAILY"' + (existing && existing.recurrence === "DAILY" ? " selected" : "") + '>Harian</option>' +
                '<option value="WEEKLY"' + (existing && existing.recurrence === "WEEKLY" ? " selected" : "") + '>Mingguan</option>' +
                '<option value="MONTHLY"' + (existing && existing.recurrence === "MONTHLY" ? " selected" : "") + '>Bulanan</option>' +
              '</select></div>' +
          '</div>' +
          '<div><label class="field-label">Sub-Tugas (1 baris per item)</label><textarea id="tdSubs" rows="3" placeholder="Sub-tugas 1\nSub-tugas 2">' + esc(subtasksText) + '</textarea></div>' +
          '<div><label class="field-label">Catatan</label><input type="text" id="tdNotes" value="' + esc(existing ? existing.notes : "") + '" /></div>' +
          '<div style="display:flex; gap:8px; justify-content:flex-end;">' +
            (existing ? '<button type="button" id="btnDelTodo" class="btn btn-danger" style="margin-right:auto">Hapus</button>' : '') +
            '<button type="submit" class="btn btn-primary">Simpan Tugas</button>' +
          '</div>' +
        '</form>';

      if (existing) {
        body.querySelector("#btnDelTodo").addEventListener("click", async () => {
          closeModal();
          await sbSoftDelete("todos", existing.id);
          await refreshAllFromCloud(true);
          showToast("Tugas dihapus.");
        });
      }

      body.querySelector("#todoForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        const now = Date.now();
        const prevSubs = existing ? decodeSubtasks(existing.subtasks_json) : [];
        const newSubItems = body.querySelector("#tdSubs").value
          .split("\n")
          .map((t) => t.trim())
          .filter(Boolean)
          .map((title) => {
            const old = prevSubs.find((p) => p.title === title);
            return { title, isDone: old ? old.isDone : false };
          });
        const dueStr = body.querySelector("#tdDue").value;
        const row = {
          id: existing ? existing.id : uuid(),
          title: body.querySelector("#tdTitle").value.trim(),
          notes: body.querySelector("#tdNotes").value.trim(),
          project: body.querySelector("#tdProj").value.trim() || "Pribadi",
          priority: Number(body.querySelector("#tdPrio").value),
          due_date_epoch_ms: dueStr ? new Date(dueStr + "T09:00:00").getTime() : null,
          time_block_start_epoch_ms: existing ? existing.time_block_start_epoch_ms : null,
          time_block_duration_minutes: existing ? existing.time_block_duration_minutes : 60,
          subtasks_json: encodeSubtasks(newSubItems),
          recurrence: body.querySelector("#tdRec").value,
          is_completed: existing ? existing.is_completed : false,
          completed_at: existing ? existing.completed_at : null,
          created_at: existing ? existing.created_at : now,
          updated_at: now,
          is_deleted: false
        };
        closeModal();
        await sbUpsert("todos", "id", row);
        await refreshAllFromCloud(true);
        showToast("Tugas disimpan.");
      });
    });
  }

  function openReminderModal() {
    const defDt = new Date(Date.now() + 3600000 - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 16);
    const walletOpts = '<option value="">- Pilih Dompet -</option>' + state.wallets
      .map((w) => '<option value="' + esc(w.id) + '">' + esc(w.name) + '</option>')
      .join("");

    openModal("Tambah Reminder / Bill Radar", (body) => {
      body.innerHTML =
        '<form id="remForm" class="form-stack">' +
          '<div><label class="field-label">Judul Pengingat / Tagihan</label><input type="text" id="rmTitle" required placeholder="Contoh: Bayar Tagihan Wi-Fi / Rapat Pagi" /></div>' +
          '<div class="form-row">' +
            '<div><label class="field-label">Waktu Pengingat</label><input type="datetime-local" id="rmTime" required value="' + defDt + '" /></div>' +
            '<div><label class="field-label">Pengulangan</label>' +
              '<select id="rmRec">' +
                '<option value="NONE">Sekali Saja</option>' +
                '<option value="DAILY">Harian</option>' +
                '<option value="WEEKLY">Mingguan</option>' +
                '<option value="MONTHLY">Bulanan</option>' +
              '</select></div>' +
          '</div>' +
          '<div class="form-row">' +
            '<label style="display:flex;align-items:center;gap:8px;cursor:pointer;"><input type="checkbox" id="rmAlarm" style="width:auto" /> Mode Alarm Penting di HP</label>' +
            '<label style="display:flex;align-items:center;gap:8px;cursor:pointer;"><input type="checkbox" id="rmBill" style="width:auto" /> Ini Tagihan (Bill Radar)</label>' +
          '</div>' +
          '<div id="billFields" class="form-row hidden">' +
            '<div><label class="field-label">Nominal Tagihan (Rp)</label><input type="number" id="rmAmt" min="0" placeholder="350000" /></div>' +
            '<div><label class="field-label">Dompet Pembayar</label><select id="rmWallet">' + walletOpts + '</select></div>' +
          '</div>' +
          '<div style="display:flex; justify-content:flex-end;">' +
            '<button type="submit" class="btn btn-primary">Simpan Reminder</button>' +
          '</div>' +
        '</form>';

      const billChk = body.querySelector("#rmBill");
      billChk.addEventListener("change", () => {
        body.querySelector("#billFields").classList.toggle("hidden", !billChk.checked);
      });

      body.querySelector("#remForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        const now = Date.now();
        const isBill = billChk.checked;
        const row = {
          id: uuid(),
          title: body.querySelector("#rmTitle").value.trim(),
          notes: "",
          trigger_at_epoch_ms: new Date(body.querySelector("#rmTime").value).getTime(),
          recurrence: body.querySelector("#rmRec").value,
          is_high_priority_alarm: body.querySelector("#rmAlarm").checked,
          is_bill: isBill,
          bill_amount: isBill ? Number(body.querySelector("#rmAmt").value || 0) : null,
          bill_wallet_id: isBill ? (body.querySelector("#rmWallet").value || null) : null,
          is_completed: false,
          created_at: now,
          updated_at: now,
          is_deleted: false
        };
        closeModal();
        await sbUpsert("reminders", "id", row);
        await refreshAllFromCloud(true);
        showToast("Reminder disimpan (otomatis dijadwalkan saat HP sinkron).");
      });
    });
  }

  // Rendering Tabs
  function render() {
    document.querySelectorAll("#mainNav .nav-btn").forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.tab === state.tab);
    });
    const privBtn = document.getElementById("btnTogglePrivacy");
    if (privBtn) privBtn.textContent = state.hideBalances ? "Tampilkan Rp" : "Sembunyikan Rp";

    const titles = {
      overview: ["Ringkasan", "Saldo terkini, kontrol pengeluaran mingguan/bulanan, agenda & tugas aktif"],
      finance: ["Keuangan", "Mutasi lengkap, 9 dompet, talangan & target pengeluaran"],
      todos: ["To-Do List", "Tugas terstruktur, prioritas, sub-tugas & pengulangan"],
      notes: ["Quick Notes", "Catatan rapat, ide, dan data penting yang tersinkron 2 arah dengan HP"],
      schedule: ["Jadwal & Bill Radar", "Pengingat, alarm penting, time-blocking & kecukupan saldo tagihan"],
      gym: ["Gym & Huawei Health", "Progres latihan, PR 1RM, berat badan & aktivitas Watch Fit 4"],
      vault: ["Password Manager (Web Vault E2EE)", "Dekripsi 100% lokal di browser (PBKDF2 + Secret Key 256-bit + AES-256-GCM)"],
      ai: ["Personal AI", "Asisten Gemini cepat (streaming) terhubung langsung ke data Cloud Anda"],
      settings: ["Sistem & Cloud", "Konfigurasi koneksi Supabase Cloud, Gemini API Key & ekspor backup"]
    };
    const [t, sub] = titles[state.tab] || titles.overview;
    document.getElementById("pageTitle").textContent = t;
    document.getElementById("pageSubtitle").textContent = sub;

    const actions = document.getElementById("topbarActions");
    actions.innerHTML = "";
    const container = document.getElementById("viewContainer");
    container.innerHTML = "";

    if (!isSupabaseConfigured() && state.tab !== "settings" && state.tab !== "vault") {
      container.innerHTML =
        '<div class="card">' +
          '<h3 class="section-title">Hubungkan Supabase Cloud Anda</h3>' +
          '<p class="text-muted" style="margin:6px 0 14px">Masukkan Project URL, Anon Key, serta Email &amp; Password akun Supabase yang sama dengan di HP Android Anda agar seluruh data langsung tampil dan sinkron 2 arah.</p>' +
          '<button class="btn btn-primary" id="btnGoSetup">Buka Pengaturan Cloud</button>' +
        '</div>';
      container.querySelector("#btnGoSetup").addEventListener("click", () => {
        state.tab = "settings";
        render();
      });
      return;
    }

    if (state.tab === "overview") renderOverview(container, actions);
    else if (state.tab === "finance") renderFinance(container, actions);
    else if (state.tab === "todos") renderTodos(container, actions);
    else if (state.tab === "notes") renderNotes(container, actions);
    else if (state.tab === "schedule") renderSchedule(container, actions);
    else if (state.tab === "gym") renderGym(container, actions);
    else if (state.tab === "vault") renderVault(container, actions);
    else if (state.tab === "ai") renderAi(container, actions);
    else if (state.tab === "settings") renderSettings(container);
  }

  function renderOverview(container, actions) {
    const addBtn = document.createElement("button");
    addBtn.className = "btn btn-primary";
    addBtn.textContent = "+ Catat Transaksi";
    addBtn.addEventListener("click", () => openTransactionModal(null));
    actions.appendChild(addBtn);

    const { startOfToday, endOfTomorrow, startOfWeek, startOfMonth } = getTimeBoundaries();
    const totalBalance = state.wallets.reduce((s, w) => s + Number(w.balance || 0), 0);

    const expenses = state.transactions.filter((t) => t.type === "EXPENSE");
    const incomesMonth = state.transactions
      .filter((t) => t.type === "INCOME" && Number(t.occurred_at) >= startOfMonth)
      .reduce((s, t) => s + Number(t.amount || 0), 0);

    const txToday = expenses.filter((t) => Number(t.occurred_at) >= startOfToday);
    const txWeek = expenses.filter((t) => Number(t.occurred_at) >= startOfWeek);
    const txMonth = expenses.filter((t) => Number(t.occurred_at) >= startOfMonth);

    const sumToday = txToday.reduce((s, t) => s + Number(t.amount || 0), 0);
    const sumWeek = txWeek.reduce((s, t) => s + Number(t.amount || 0), 0);
    const sumMonth = txMonth.reduce((s, t) => s + Number(t.amount || 0), 0);

    const remWeek = state.weeklyLimit - sumWeek;
    const remMonth = state.monthlyLimit - sumMonth;
    const pctWeek = Math.min(100, Math.round((sumWeek / Math.max(1, state.weeklyLimit)) * 100));
    const pctMonth = Math.min(100, Math.round((sumMonth / Math.max(1, state.monthlyLimit)) * 100));

    const last3Expenses = expenses.slice(0, 3);
    const activeTodos = state.todos.filter((t) => !t.is_completed).slice(0, 5);
    const upcomingReminders = state.reminders
      .filter((r) => !r.is_completed && Number(r.trigger_at_epoch_ms) <= endOfTomorrow + 5 * 86400000)
      .slice(0, 5);
    const todayHealth = state.dailyHealth[0];

    container.innerHTML =
      // 1. Saldo Terkini Utama
      '<div class="card hero-balance-card">' +
        '<div>' +
          '<div class="hero-label">Saldo Terkini (' + state.wallets.length + ' Dompet)</div>' +
          '<div class="hero-amount num">' + rupiah(totalBalance) + '</div>' +
        '</div>' +
        '<div style="text-align:right">' +
          '<div class="stat-label">Pemasukan Bulan Ini</div>' +
          '<div class="stat-value num text-pos">+' + rupiah(incomesMonth) + '</div>' +
        '</div>' +
      '</div>' +

      // 2. Kotak Ringkas Pengeluaran (Klik untuk rincian daftar pengeluarannya)
      '<div class="grid-3">' +
        '<div class="card card-clickable" id="cardExpToday">' +
          '<div class="stat-label">Pengeluaran Hari Ini (Klik rincian)</div>' +
          '<div class="stat-value num text-neg">' + rupiah(sumToday) + '</div>' +
          '<div class="stat-sub">' + txToday.length + ' transaksi hari ini</div>' +
        '</div>' +
        '<div class="card card-clickable" id="cardExpWeek">' +
          '<div class="stat-label">Pengeluaran Minggu Ini (Maks ' + rupiah(state.weeklyLimit) + ')</div>' +
          '<div class="stat-value num ' + (remWeek < 0 ? "text-neg" : "") + '">' + rupiah(sumWeek) + '</div>' +
          '<div class="progress-track"><div class="progress-fill ' + (remWeek < 0 ? "danger" : "") + '" style="width:' + pctWeek + '%"></div></div>' +
          '<div class="stat-sub num">Sisa minggu ini: <strong>' + rupiah(remWeek) + '</strong></div>' +
        '</div>' +
        '<div class="card card-clickable" id="cardExpMonth">' +
          '<div class="stat-label">Pengeluaran Bulan Ini (Maks ' + rupiah(state.monthlyLimit) + ')</div>' +
          '<div class="stat-value num ' + (remMonth < 0 ? "text-neg" : "") + '">' + rupiah(sumMonth) + '</div>' +
          '<div class="progress-track"><div class="progress-fill ' + (remMonth < 0 ? "danger" : "") + '" style="width:' + pctMonth + '%"></div></div>' +
          '<div class="stat-sub num">Sisa bulan ini: <strong>' + rupiah(remMonth) + '</strong></div>' +
        '</div>' +
      '</div>' +

      // 3. 3 Pengeluaran Terakhir + Ringkasan Dompet
      '<div class="grid-2">' +
        '<div class="card">' +
          '<div class="section-header">' +
            '<span class="section-title">3 Pengeluaran Terakhir</span>' +
            '<button class="btn btn-sm" id="btnAllTx">Lihat Semua</button>' +
          '</div>' +
          '<div class="list-divide" id="last3Container"></div>' +
        '</div>' +
        '<div class="card">' +
          '<div class="section-header">' +
            '<span class="section-title">Rincian Saldo Dompet</span>' +
            '<button class="btn btn-sm" id="btnManageWallets">Kelola</button>' +
          '</div>' +
          '<div class="list-divide" id="walletsMiniContainer"></div>' +
        '</div>' +
      '</div>' +

      // 4. Ringkasan To-Do, Agenda/Reminder & Kebugaran
      '<div class="grid-2">' +
        '<div class="card">' +
          '<div class="section-header">' +
            '<span class="section-title">Ringkasan To-Do Aktif</span>' +
            '<button class="btn btn-sm" id="btnOpenTodos">Buka To-Do</button>' +
          '</div>' +
          '<div class="list-divide" id="overviewTodos"></div>' +
        '</div>' +
        '<div class="card">' +
          '<div class="section-header">' +
            '<span class="section-title">Pengingat, Agenda &amp; Kebugaran</span>' +
            '<button class="btn btn-sm" id="btnOpenSched">Buka Jadwal</button>' +
          '</div>' +
          '<div id="overviewSchedule"></div>' +
        '</div>' +
      '</div>';

    container.querySelector("#cardExpToday").addEventListener("click", () => openExpenseDrilldownModal("Pengeluaran Hari Ini", txToday));
    container.querySelector("#cardExpWeek").addEventListener("click", () => openExpenseDrilldownModal("Pengeluaran Minggu Ini", txWeek));
    container.querySelector("#cardExpMonth").addEventListener("click", () => openExpenseDrilldownModal("Pengeluaran Bulan Ini", txMonth));
    container.querySelector("#btnAllTx").addEventListener("click", () => { state.tab = "finance"; render(); });
    container.querySelector("#btnManageWallets").addEventListener("click", () => { state.tab = "finance"; render(); });
    container.querySelector("#btnOpenTodos").addEventListener("click", () => { state.tab = "todos"; render(); });
    container.querySelector("#btnOpenSched").addEventListener("click", () => { state.tab = "schedule"; render(); });

    const last3El = container.querySelector("#last3Container");
    if (last3Expenses.length === 0) {
      last3El.innerHTML = '<p class="text-muted">Belum ada data pengeluaran.</p>';
    } else {
      last3Expenses.forEach((tx) => {
        const row = document.createElement("div");
        row.className = "row-item";
        row.innerHTML =
          '<div class="row-main">' +
            '<div class="row-title">' + esc(tx.merchant) + '</div>' +
            '<div class="row-meta">' + esc(walletName(tx.wallet_id)) + " · " + esc(categoryName(tx.category_id)) + " · " + fmtDateTime(tx.occurred_at) + '</div>' +
          '</div>' +
          '<div class="num text-neg" style="font-weight:600">-' + rupiah(tx.amount) + '</div>';
        last3El.appendChild(row);
      });
    }

    const wMini = container.querySelector("#walletsMiniContainer");
    state.wallets.slice(0, 6).forEach((w) => {
      const row = document.createElement("div");
      row.className = "row-item";
      row.innerHTML =
        '<div class="row-main"><div class="row-title">' + esc(w.name) + '</div><div class="row-meta">' + esc(w.type) + '</div></div>' +
        '<div class="num" style="font-weight:600">' + rupiah(w.balance) + '</div>';
      wMini.appendChild(row);
    });

    const tdEl = container.querySelector("#overviewTodos");
    if (activeTodos.length === 0) {
      tdEl.innerHTML = '<p class="text-muted">Semua tugas selesai.</p>';
    } else {
      activeTodos.forEach((td) => {
        const row = document.createElement("div");
        row.className = "row-item";
        row.innerHTML =
          '<label style="display:flex;align-items:center;gap:9px;cursor:pointer;flex:1;min-width:0">' +
            '<input type="checkbox" style="width:auto" />' +
            '<span class="row-title">' + esc(td.title) + '</span>' +
          '</label>' +
          '<span class="badge">' + esc(td.project) + '</span>';
        row.querySelector("input").addEventListener("change", async () => {
          await toggleTodoWeb(td);
        });
        tdEl.appendChild(row);
      });
    }

    const scEl = container.querySelector("#overviewSchedule");
    let schedHtml = "";
    if (todayHealth) {
      schedHtml +=
        '<div class="row-item" style="border-bottom:1px solid var(--border); margin-bottom:6px">' +
          '<div class="row-main"><div class="row-title">Huawei Health (' + esc(todayHealth.date_iso) + ')</div>' +
          '<div class="row-meta">' + Number(todayHealth.steps).toLocaleString("id-ID") + ' langkah · ' + todayHealth.calories_kcal + ' kkal</div></div>' +
          '<span class="badge pos">' + todayHealth.goal_percent + '%</span>' +
        '</div>';
    }
    if (upcomingReminders.length === 0) {
      schedHtml += '<p class="text-muted">Tidak ada pengingat/tagihan dalam waktu dekat.</p>';
    } else {
      upcomingReminders.forEach((r) => {
        schedHtml +=
          '<div class="row-item">' +
            '<div class="row-main">' +
              '<div class="row-title">' + esc(r.title) + '</div>' +
              '<div class="row-meta">' + fmtDateTime(r.trigger_at_epoch_ms) + (r.is_bill ? " · Tagihan " + rupiah(r.bill_amount) : "") + '</div>' +
            '</div>' +
            '<span class="badge ' + (r.is_bill ? "warn" : "") + '">' + (r.is_bill ? "Bill" : "Reminder") + '</span>' +
          '</div>';
      });
    }
    scEl.innerHTML = schedHtml;
  }

  function renderFinance(container, actions) {
    const btnLimits = document.createElement("button");
    btnLimits.className = "btn";
    btnLimits.textContent = "Atur Target Mingguan/Bulanan";
    btnLimits.addEventListener("click", () => {
      openModal("Atur Target Pengeluaran", (body) => {
        body.innerHTML =
          '<form id="limForm" class="form-stack">' +
            '<div><label class="field-label">Target Maksimal Mingguan (Rp)</label><input type="number" id="inWLim" value="' + state.weeklyLimit + '" min="10000" required /></div>' +
            '<div><label class="field-label">Target Maksimal Bulanan (Rp)</label><input type="number" id="inMLim" value="' + state.monthlyLimit + '" min="10000" required /></div>' +
            '<div style="display:flex;justify-content:flex-end"><button type="submit" class="btn btn-primary">Simpan Target</button></div>' +
          '</form>';
        body.querySelector("#limForm").addEventListener("submit", async (e) => {
          e.preventDefault();
          const w = Number(body.querySelector("#inWLim").value);
          const m = Number(body.querySelector("#inMLim").value);
          const now = Date.now();
          closeModal();
          await sbUpsert("user_preferences", "key", [
            { key: "weekly_expense_limit", value_text: String(w), updated_at: now },
            { key: "monthly_expense_limit", value_text: String(m), updated_at: now }
          ]);
          state.weeklyLimit = w;
          state.monthlyLimit = m;
          render();
          showToast("Target pengeluaran disimpan.");
        });
      });
    });

    const btnAdd = document.createElement("button");
    btnAdd.className = "btn btn-primary";
    btnAdd.textContent = "+ Catat Transaksi";
    btnAdd.addEventListener("click", () => openTransactionModal(null));
    actions.appendChild(btnLimits);
    actions.appendChild(btnAdd);

    // Wallets Grid (Click to adjust exact balance)
    let walletsHtml = '<div class="grid-3">';
    state.wallets.forEach((w) => {
      walletsHtml +=
        '<div class="card card-clickable wallet-edit-card" data-wid="' + esc(w.id) + '">' +
          '<div class="stat-label">' + esc(w.type) + ' · Klik untuk atur saldo</div>' +
          '<div class="section-title" style="margin-top:2px">' + esc(w.name) + '</div>' +
          '<div class="stat-value num">' + rupiah(w.balance) + '</div>' +
        '</div>';
    });
    walletsHtml += '</div>';

    // Filters + Ledger
    const filtered = state.transactions.filter((tx) => {
      if (state.txTypeFilter !== "ALL" && tx.type !== state.txTypeFilter) return false;
      if (state.txWalletFilter !== "ALL" && tx.wallet_id !== state.txWalletFilter && tx.target_wallet_id !== state.txWalletFilter) return false;
      if (state.txSearch) {
        const q = state.txSearch.toLowerCase();
        const hay = (tx.merchant + " " + tx.note + " " + categoryName(tx.category_id)).toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });

    const walletChips = ['<button class="chip ' + (state.txWalletFilter === "ALL" ? "active" : "") + '" data-wchip="ALL">Semua Dompet</button>']
      .concat(state.wallets.map((w) => '<button class="chip ' + (state.txWalletFilter === w.id ? "active" : "") + '" data-wchip="' + esc(w.id) + '">' + esc(w.name) + '</button>'))
      .join("");

    container.innerHTML =
      walletsHtml +
      '<div class="card">' +
        '<div class="section-header">' +
          '<span class="section-title">Mutasi Keuangan (' + filtered.length + ')</span>' +
          '<input type="search" id="txSearchInput" placeholder="Cari merchant atau catatan..." value="' + esc(state.txSearch) + '" style="max-width:260px" />' +
        '</div>' +
        '<div class="filter-bar">' +
          '<button class="chip ' + (state.txTypeFilter === "ALL" ? "active" : "") + '" data-tchip="ALL">Semua</button>' +
          '<button class="chip ' + (state.txTypeFilter === "EXPENSE" ? "active" : "") + '" data-tchip="EXPENSE">Keluar</button>' +
          '<button class="chip ' + (state.txTypeFilter === "INCOME" ? "active" : "") + '" data-tchip="INCOME">Masuk</button>' +
          '<button class="chip ' + (state.txTypeFilter === "TRANSFER" ? "active" : "") + '" data-tchip="TRANSFER">Transfer</button>' +
        '</div>' +
        '<div class="filter-bar">' + walletChips + '</div>' +
        '<div class="list-divide" id="ledgerList"></div>' +
      '</div>';

    container.querySelectorAll(".wallet-edit-card").forEach((el) => {
      el.addEventListener("click", () => {
        const w = state.wallets.find((x) => x.id === el.dataset.wid);
        if (!w) return;
        openModal("Atur Saldo Eksak — " + w.name, (body) => {
          body.innerHTML =
            '<form id="wForm" class="form-stack">' +
              '<div><label class="field-label">Saldo Saat Ini (Rp)</label><input type="number" id="wBal" value="' + w.balance + '" required /></div>' +
              '<div style="display:flex;justify-content:flex-end"><button type="submit" class="btn btn-primary">Simpan Saldo</button></div>' +
            '</form>';
          body.querySelector("#wForm").addEventListener("submit", async (e) => {
            e.preventDefault();
            w.balance = Number(body.querySelector("#wBal").value);
            w.updated_at = Date.now();
            closeModal();
            await sbUpsert("wallets", "id", w);
            await refreshAllFromCloud(true);
            showToast("Saldo " + w.name + " diperbarui.");
          });
        });
      });
    });

    container.querySelectorAll("[data-tchip]").forEach((b) => {
      b.addEventListener("click", () => { state.txTypeFilter = b.dataset.tchip; render(); });
    });
    container.querySelectorAll("[data-wchip]").forEach((b) => {
      b.addEventListener("click", () => { state.txWalletFilter = b.dataset.wchip; render(); });
    });
    const searchEl = container.querySelector("#txSearchInput");
    searchEl.addEventListener("change", () => { state.txSearch = searchEl.value.trim(); render(); });

    const listEl = container.querySelector("#ledgerList");
    if (filtered.length === 0) {
      listEl.innerHTML = '<p class="text-muted">Tidak ada transaksi yang cocok.</p>';
      return;
    }

    filtered.slice(0, 150).forEach((tx) => {
      const items = state.receiptItems.filter((ri) => ri.transaction_id === tx.id);
      const amtClass = tx.type === "INCOME" ? "text-pos" : tx.type === "EXPENSE" ? "text-neg" : "";
      const prefix = tx.type === "INCOME" ? "+" : tx.type === "EXPENSE" ? "-" : "⇄ ";
      const walletLabel = tx.type === "TRANSFER"
        ? walletName(tx.wallet_id) + " -> " + walletName(tx.target_wallet_id)
        : walletName(tx.wallet_id);

      const row = document.createElement("div");
      row.className = "row-item card-clickable";
      row.innerHTML =
        '<div class="row-main">' +
          '<div class="row-title">' + esc(tx.merchant) + (items.length ? ' <span class="badge">' + items.length + ' item struk</span>' : '') + '</div>' +
          '<div class="row-meta">' + esc(walletLabel) + " · " + esc(categoryName(tx.category_id)) + " · " + esc(tx.source) + " · " + fmtDateTime(tx.occurred_at) + (tx.note ? " · " + esc(tx.note) : "") + '</div>' +
        '</div>' +
        '<div class="num ' + amtClass + '" style="font-weight:700">' + prefix + rupiah(tx.amount) + '</div>';
      row.addEventListener("click", () => openTransactionModal(tx));
      listEl.appendChild(row);
    });
  }

  async function toggleTodoWeb(td) {
    const now = Date.now();
    const nextDone = !td.is_completed;
    const updated = Object.assign({}, td, {
      is_completed: nextDone,
      completed_at: nextDone ? now : null,
      updated_at: now
    });
    const rows = [updated];
    if (nextDone && td.recurrence && td.recurrence !== "NONE") {
      const nextDue = nextOccurrenceMs(td.due_date_epoch_ms || now, td.recurrence);
      if (nextDue) {
        const resetSubs = decodeSubtasks(td.subtasks_json).map((s) => ({ title: s.title, isDone: false }));
        rows.push({
          id: uuid(),
          title: td.title,
          notes: td.notes,
          project: td.project,
          priority: td.priority,
          due_date_epoch_ms: nextDue,
          time_block_start_epoch_ms: td.time_block_start_epoch_ms ? nextOccurrenceMs(td.time_block_start_epoch_ms, td.recurrence) : null,
          time_block_duration_minutes: td.time_block_duration_minutes || 60,
          subtasks_json: encodeSubtasks(resetSubs),
          recurrence: td.recurrence,
          is_completed: false,
          completed_at: null,
          created_at: now,
          updated_at: now,
          is_deleted: false
        });
      }
    }
    await sbUpsert("todos", "id", rows);
    await refreshAllFromCloud(true);
  }

  function renderTodos(container, actions) {
    const btnAdd = document.createElement("button");
    btnAdd.className = "btn btn-primary";
    btnAdd.textContent = "+ Tambah Tugas";
    btnAdd.addEventListener("click", () => openTodoModal(null));
    actions.appendChild(btnAdd);

    const { endOfToday } = getTimeBoundaries();
    const list = state.todos.filter((t) => {
      if (state.todoFilter === "ACTIVE") return !t.is_completed;
      if (state.todoFilter === "TODAY") return !t.is_completed && t.due_date_epoch_ms && Number(t.due_date_epoch_ms) <= endOfToday;
      if (state.todoFilter === "DONE") return t.is_completed;
      return true;
    });

    container.innerHTML =
      '<div class="card">' +
        '<div class="filter-bar">' +
          '<button class="chip ' + (state.todoFilter === "ACTIVE" ? "active" : "") + '" data-tdchip="ACTIVE">Aktif</button>' +
          '<button class="chip ' + (state.todoFilter === "TODAY" ? "active" : "") + '" data-tdchip="TODAY">Hari Ini</button>' +
          '<button class="chip ' + (state.todoFilter === "DONE" ? "active" : "") + '" data-tdchip="DONE">Selesai</button>' +
        '</div>' +
        '<div class="list-divide" id="todoListEl"></div>' +
      '</div>';

    container.querySelectorAll("[data-tdchip]").forEach((b) => {
      b.addEventListener("click", () => { state.todoFilter = b.dataset.tdchip; render(); });
    });

    const listEl = container.querySelector("#todoListEl");
    if (list.length === 0) {
      listEl.innerHTML = '<p class="text-muted">Tidak ada tugas pada filter ini.</p>';
      return;
    }

    list.forEach((td) => {
      const subs = decodeSubtasks(td.subtasks_json);
      const prioBadge = td.priority === 2 ? '<span class="badge neg">Mendesak</span>' : td.priority === 1 ? '<span class="badge warn">Tinggi</span>' : '';
      const row = document.createElement("div");
      row.className = "row-item";
      row.innerHTML =
        '<div style="display:flex;align-items:flex-start;gap:10px;flex:1;min-width:0">' +
          '<input type="checkbox" class="td-check" style="width:auto;margin-top:4px" ' + (td.is_completed ? "checked" : "") + ' />' +
          '<div class="row-main">' +
            '<div class="row-title" style="' + (td.is_completed ? "text-decoration:line-through;opacity:0.6" : "") + '">' + esc(td.title) + '</div>' +
            '<div class="row-meta">' + esc(td.project) +
              (td.due_date_epoch_ms ? " · Tenggat: " + fmtDateShort(td.due_date_epoch_ms) : "") +
              (subs.length ? " · Sub-tugas: " + subs.filter((s) => s.isDone).length + "/" + subs.length : "") +
              (td.recurrence !== "NONE" ? " · " + td.recurrence : "") +
            '</div>' +
          '</div>' +
        '</div>' +
        '<div style="display:flex;align-items:center;gap:6px">' + prioBadge + '<button class="btn btn-sm btn-edit-td">Edit</button></div>';

      row.querySelector(".td-check").addEventListener("change", () => toggleTodoWeb(td));
      row.querySelector(".btn-edit-td").addEventListener("click", () => openTodoModal(td));
      listEl.appendChild(row);
    });
  }

  function openNoteModal(existing) {
    const folders = ["Pribadi", "Kerjaan", "Rapat", "Ide", "Data Penting"];
    openModal(existing ? "Edit Catatan" : "Tambah Catatan Baru", (body) => {
      const folderOpts = folders
        .map((f) => '<option value="' + esc(f) + '"' + (existing && existing.folder === f ? " selected" : "") + ">" + esc(f) + "</option>")
        .join("");
      body.innerHTML =
        '<form id="noteForm" class="form-stack">' +
          '<div><label class="field-label">Judul Catatan</label><input type="text" id="ntTitle" required value="' + esc(existing ? existing.title : "") + '" placeholder="Notulen Rapat / Ide / Nomor Dokumen" /></div>' +
          '<div class="form-row">' +
            '<div><label class="field-label">Folder</label><select id="ntFolder">' + folderOpts + '</select></div>' +
            '<label style="display:flex;align-items:center;gap:8px;cursor:pointer;margin-top:20px"><input type="checkbox" id="ntPin" style="width:auto" ' + (existing && existing.is_pinned ? "checked" : "") + ' /> Sematkan di atas (Pin)</label>' +
          '</div>' +
          '<div><label class="field-label">Isi Catatan</label><textarea id="ntContent" rows="8" placeholder="Tulis catatan lengkap di sini...">' + esc(existing ? existing.content : "") + '</textarea></div>' +
          '<div style="display:flex;gap:8px;justify-content:flex-end">' +
            (existing ? '<button type="button" id="btnDelNote" class="btn btn-danger" style="margin-right:auto">Hapus</button>' : '') +
            '<button type="submit" class="btn btn-primary">Simpan Catatan</button>' +
          '</div>' +
        '</form>';

      if (existing) {
        body.querySelector("#btnDelNote").addEventListener("click", async () => {
          closeModal();
          await sbSoftDelete("notes", existing.id);
          await refreshAllFromCloud(true);
          showToast("Catatan dihapus.");
        });
      }

      body.querySelector("#noteForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        const now = Date.now();
        const row = {
          id: existing ? existing.id : uuid(),
          title: body.querySelector("#ntTitle").value.trim(),
          content: body.querySelector("#ntContent").value.trim(),
          folder: body.querySelector("#ntFolder").value,
          is_pinned: body.querySelector("#ntPin").checked,
          created_at: existing ? existing.created_at : now,
          updated_at: now,
          is_deleted: false
        };
        closeModal();
        await sbUpsert("notes", "id", row);
        await refreshAllFromCloud(true);
        showToast("Catatan disimpan.");
      });
    });
  }

  function renderNotes(container, actions) {
    const btnAdd = document.createElement("button");
    btnAdd.className = "btn btn-primary";
    btnAdd.textContent = "+ Catatan Baru";
    btnAdd.addEventListener("click", () => openNoteModal(null));
    actions.appendChild(btnAdd);

    const folders = ["ALL", "PINNED", "Pribadi", "Kerjaan", "Rapat", "Ide", "Data Penting"];
    const filtered = state.notes.filter((n) => {
      if (state.noteFolderFilter === "PINNED" && !n.is_pinned) return false;
      if (state.noteFolderFilter !== "ALL" && state.noteFolderFilter !== "PINNED" && n.folder !== state.noteFolderFilter) return false;
      if (state.noteSearch) {
        const q = state.noteSearch.toLowerCase();
        if (!(n.title + " " + n.content + " " + n.folder).toLowerCase().includes(q)) return false;
      }
      return true;
    });

    const chips = folders
      .map((f) => '<button class="chip ' + (state.noteFolderFilter === f ? "active" : "") + '" data-nf="' + esc(f) + '">' + (f === "ALL" ? "Semua" : f === "PINNED" ? "Dipin" : esc(f)) + '</button>')
      .join("");

    container.innerHTML =
      '<div class="card">' +
        '<div class="section-header">' +
          '<span class="section-title">Catatan (' + filtered.length + ')</span>' +
          '<input type="search" id="noteSearchInp" placeholder="Cari catatan..." value="' + esc(state.noteSearch) + '" style="max-width:240px" />' +
        '</div>' +
        '<div class="filter-bar">' + chips + '</div>' +
        '<div class="grid-2" id="notesGrid"></div>' +
      '</div>';

    container.querySelectorAll("[data-nf]").forEach((b) => {
      b.addEventListener("click", () => { state.noteFolderFilter = b.dataset.nf; render(); });
    });
    const sInp = container.querySelector("#noteSearchInp");
    sInp.addEventListener("change", () => { state.noteSearch = sInp.value.trim(); render(); });

    const grid = container.querySelector("#notesGrid");
    if (filtered.length === 0) {
      grid.innerHTML = '<p class="text-muted">Belum ada catatan pada filter ini.</p>';
      return;
    }
    filtered.forEach((n) => {
      const card = document.createElement("div");
      card.className = "card card-clickable";
      card.innerHTML =
        '<div class="section-header" style="margin-bottom:6px">' +
          '<span class="row-title">' + (n.is_pinned ? "[Pin] " : "") + esc(n.title) + '</span>' +
          '<span class="badge">' + esc(n.folder) + '</span>' +
        '</div>' +
        '<p class="text-muted" style="white-space:pre-wrap; max-height:84px; overflow:hidden; margin-bottom:8px">' + esc(n.content || "-") + '</p>' +
        '<div class="row-meta">' + fmtDateTime(n.updated_at) + '</div>';
      card.addEventListener("click", () => openNoteModal(n));
      grid.appendChild(card);
    });
  }

  function renderSchedule(container, actions) {
    const btnAdd = document.createElement("button");
    btnAdd.className = "btn btn-primary";
    btnAdd.textContent = "+ Tambah Reminder / Tagihan";
    btnAdd.addEventListener("click", () => openReminderModal());
    actions.appendChild(btnAdd);

    const bills = state.reminders.filter((r) => r.is_bill && !r.is_completed);
    const regular = state.reminders.filter((r) => !r.is_bill);

    container.innerHTML =
      '<div class="grid-2">' +
        '<div class="card">' +
          '<div class="section-header"><span class="section-title">Bill Radar (Kecukupan Saldo Tagihan)</span></div>' +
          '<div class="list-divide" id="billRadarList"></div>' +
        '</div>' +
        '<div class="card">' +
          '<div class="section-header"><span class="section-title">Daftar Pengingat &amp; Alarm</span></div>' +
          '<div class="list-divide" id="reminderList"></div>' +
        '</div>' +
      '</div>';

    const billEl = container.querySelector("#billRadarList");
    if (bills.length === 0) {
      billEl.innerHTML = '<p class="text-muted">Belum ada pengingat tagihan aktif.</p>';
    } else {
      bills.forEach((b) => {
        const w = state.wallets.find((x) => x.id === b.bill_wallet_id);
        const enough = !w || !b.bill_amount || Number(w.balance) >= Number(b.bill_amount);
        const row = document.createElement("div");
        row.className = "row-item";
        row.innerHTML =
          '<div class="row-main">' +
            '<div class="row-title">' + esc(b.title) + ' — <span class="num">' + rupiah(b.bill_amount || 0) + '</span></div>' +
            '<div class="row-meta">' + fmtDateTime(b.trigger_at_epoch_ms) + " · Dompet: " + esc(w ? w.name : "Belum dipilih") + '</div>' +
          '</div>' +
          '<div style="display:flex;gap:6px;align-items:center">' +
            '<span class="badge ' + (enough ? "pos" : "neg") + '">' + (enough ? "Saldo Cukup" : "Saldo Kurang") + '</span>' +
            '<button class="btn btn-sm btn-done-rem">Selesai</button>' +
          '</div>';
        row.querySelector(".btn-done-rem").addEventListener("click", () => completeReminderWeb(b));
        billEl.appendChild(row);
      });
    }

    const remEl = container.querySelector("#reminderList");
    if (regular.length === 0) {
      remEl.innerHTML = '<p class="text-muted">Belum ada pengingat.</p>';
    } else {
      regular.forEach((r) => {
        const row = document.createElement("div");
        row.className = "row-item";
        row.innerHTML =
          '<div class="row-main">' +
            '<div class="row-title" style="' + (r.is_completed ? "text-decoration:line-through;opacity:0.6" : "") + '">' + esc(r.title) + '</div>' +
            '<div class="row-meta">' + fmtDateTime(r.trigger_at_epoch_ms) + (r.is_high_priority_alarm ? " · Alarm Penting" : "") + '</div>' +
          '</div>' +
          '<div style="display:flex;gap:6px">' +
            (!r.is_completed ? '<button class="btn btn-sm btn-done">Selesai</button>' : '') +
            '<button class="btn btn-sm btn-danger btn-del">Hapus</button>' +
          '</div>';
        if (!r.is_completed) {
          row.querySelector(".btn-done").addEventListener("click", () => completeReminderWeb(r));
        }
        row.querySelector(".btn-del").addEventListener("click", async () => {
          await sbSoftDelete("reminders", r.id);
          await refreshAllFromCloud(true);
        });
        remEl.appendChild(row);
      });
    }
  }

  async function completeReminderWeb(r) {
    const now = Date.now();
    const nextMs = nextOccurrenceMs(r.trigger_at_epoch_ms, r.recurrence);
    const updated = nextMs
      ? Object.assign({}, r, { trigger_at_epoch_ms: nextMs, is_completed: false, updated_at: now })
      : Object.assign({}, r, { is_completed: true, updated_at: now });
    await sbUpsert("reminders", "id", updated);
    await refreshAllFromCloud(true);
    showToast(nextMs ? "Pengingat berulang dimajukan ke jadwal berikutnya." : "Pengingat diselesaikan.");
  }

  function renderGym(container, actions) {
    const btnWeight = document.createElement("button");
    btnWeight.className = "btn btn-primary";
    btnWeight.textContent = "+ Catat Berat Badan";
    btnWeight.addEventListener("click", () => {
      openModal("Catat Berat Badan", (body) => {
        body.innerHTML =
          '<form id="bmForm" class="form-stack">' +
            '<div class="form-row">' +
              '<div><label class="field-label">Berat Badan (kg)</label><input type="number" step="0.1" id="bmW" required placeholder="72.5" /></div>' +
              '<div><label class="field-label">Body Fat % (Opsional)</label><input type="number" step="0.1" id="bmFat" placeholder="18.0" /></div>' +
            '</div>' +
            '<div><label class="field-label">Catatan</label><input type="text" id="bmNote" /></div>' +
            '<div style="display:flex;justify-content:flex-end"><button type="submit" class="btn btn-primary">Simpan</button></div>' +
          '</form>';
        body.querySelector("#bmForm").addEventListener("submit", async (e) => {
          e.preventDefault();
          const now = Date.now();
          const fatVal = body.querySelector("#bmFat").value;
          const row = {
            id: uuid(),
            weight_kg: Number(body.querySelector("#bmW").value),
            body_fat_percent: fatVal ? Number(fatVal) : null,
            notes: body.querySelector("#bmNote").value.trim(),
            recorded_at_epoch_ms: now,
            updated_at: now,
            is_deleted: false
          };
          closeModal();
          await sbUpsert("body_metrics", "id", row);
          await refreshAllFromCloud(true);
          showToast("Berat badan tercatat.");
        });
      });
    });
    actions.appendChild(btnWeight);

    const latestHealth = state.dailyHealth[0];
    const latestWeight = state.bodyMetrics[0];
    const totalVolume = state.workoutSessions.reduce((s, x) => s + Number(x.total_volume_kg || 0), 0);

    container.innerHTML =
      '<div class="grid-4">' +
        '<div class="card"><div class="stat-label">Langkah Hari Ini (Huawei Health)</div><div class="stat-value num">' + (latestHealth ? Number(latestHealth.steps).toLocaleString("id-ID") : "0") + '</div><div class="stat-sub">' + (latestHealth ? latestHealth.calories_kcal + " kkal · " + latestHealth.date_iso : "Sinkron dari notifikasi HP") + '</div></div>' +
        '<div class="card"><div class="stat-label">Total Sesi Gym</div><div class="stat-value num">' + state.workoutSessions.length + '</div><div class="stat-sub">Total volume: ' + Math.round(totalVolume).toLocaleString("id-ID") + ' kg</div></div>' +
        '<div class="card"><div class="stat-label">Berat Badan Terkini</div><div class="stat-value num">' + (latestWeight ? latestWeight.weight_kg + " kg" : "-") + '</div><div class="stat-sub">' + (latestWeight ? fmtDateShort(latestWeight.recorded_at_epoch_ms) : "Belum ada log") + '</div></div>' +
        '<div class="card"><div class="stat-label">Aktivitas Watch Fit 4</div><div class="stat-value num">' + state.wearableActivities.length + '</div><div class="stat-sub">Tersinkron dari HP</div></div>' +
      '</div>' +
      '<div class="grid-2">' +
        '<div class="card"><div class="section-header"><span class="section-title">Gym Goals</span></div><div class="list-divide" id="gymGoalsEl"></div></div>' +
        '<div class="card"><div class="section-header"><span class="section-title">Riwayat Sesi Gym &amp; Watch Fit 4</span></div><div class="list-divide" id="gymSessionsEl"></div></div>' +
      '</div>';

    const goalsEl = container.querySelector("#gymGoalsEl");
    if (state.gymGoals.length === 0) {
      goalsEl.innerHTML = '<p class="text-muted">Belum ada target Gym.</p>';
    } else {
      state.gymGoals.forEach((g) => {
        const span = g.target_value - g.start_value;
        const pct = Math.abs(span) < 0.001 ? 100 : Math.max(0, Math.min(100, Math.round(((g.current_value - g.start_value) / span) * 100)));
        const row = document.createElement("div");
        row.className = "row-item";
        row.innerHTML =
          '<div class="row-main">' +
            '<div class="row-title">' + esc(g.title) + ' (' + g.current_value + ' / ' + g.target_value + ' ' + esc(g.unit) + ')</div>' +
            '<div class="progress-track"><div class="progress-fill ok" style="width:' + pct + '%"></div></div>' +
          '</div>' +
          '<span class="badge ' + (g.is_achieved ? "pos" : "") + '">' + pct + '%</span>';
        goalsEl.appendChild(row);
      });
    }

    const sessEl = container.querySelector("#gymSessionsEl");
    const combined = []
      .concat(state.workoutSessions.map((s) => ({ kind: "GYM", ts: s.performed_at_epoch_ms, title: s.routine_name, sub: s.duration_minutes + " mnt · " + s.total_sets + " set · Volume " + Math.round(s.total_volume_kg) + " kg · PR: " + s.pr_count })))
      .concat(state.wearableActivities.map((w) => ({ kind: "WATCH", ts: w.started_at_epoch_ms, title: w.title, sub: w.sport_type + " · " + Math.round(w.duration_seconds / 60) + " mnt · " + w.calories_kcal + " kkal" + (w.avg_heart_rate_bpm ? " · HR " + w.avg_heart_rate_bpm + " bpm" : "") })))
      .sort((a, b) => Number(b.ts) - Number(a.ts))
      .slice(0, 12);

    if (combined.length === 0) {
      sessEl.innerHTML = '<p class="text-muted">Belum ada sesi latihan.</p>';
    } else {
      combined.forEach((item) => {
        const row = document.createElement("div");
        row.className = "row-item";
        row.innerHTML =
          '<div class="row-main"><div class="row-title">' + esc(item.title) + '</div><div class="row-meta">' + esc(item.sub) + " · " + fmtDateTime(item.ts) + '</div></div>' +
          '<span class="badge">' + item.kind + '</span>';
        sessEl.appendChild(row);
      });
    }
  }

  // Personal AI on Web (Gemini 2.5 Flash-Lite + SSE Streaming + Live Cloud Snapshot)
  function buildWebContextSnapshot() {
    const { startOfToday, startOfWeek, startOfMonth } = getTimeBoundaries();
    const totalBal = state.wallets.reduce((s, w) => s + Number(w.balance || 0), 0);
    const walletLines = state.wallets.map((w) => w.name + ": " + rupiah(w.balance, false)).join(", ");
    const exp = state.transactions.filter((t) => t.type === "EXPENSE");
    const todayExp = exp.filter((t) => Number(t.occurred_at) >= startOfToday).reduce((s, t) => s + Number(t.amount || 0), 0);
    const weekExp = exp.filter((t) => Number(t.occurred_at) >= startOfWeek).reduce((s, t) => s + Number(t.amount || 0), 0);
    const monthExp = exp.filter((t) => Number(t.occurred_at) >= startOfMonth).reduce((s, t) => s + Number(t.amount || 0), 0);
    const recentTx = state.transactions.slice(0, 8).map((t) => "- " + t.type + " " + rupiah(t.amount, false) + " (" + t.merchant + ", " + walletName(t.wallet_id) + ")").join("\n");
    const activeTd = state.todos.filter((t) => !t.is_completed).slice(0, 8).map((t) => "- " + t.title + " [" + t.project + "]").join("\n");
    const activeRem = state.reminders.filter((r) => !r.is_completed).slice(0, 8).map((r) => "- " + r.title + " (" + fmtDateTime(r.trigger_at_epoch_ms) + ")").join("\n");

    return [
      "RINGKASAN DATA LIFE OS CLOUD:",
      "Total Saldo: " + rupiah(totalBal, false) + " (" + walletLines + ")",
      "Pengeluaran Hari Ini: " + rupiah(todayExp, false),
      "Pengeluaran Minggu Ini: " + rupiah(weekExp, false) + " dari target " + rupiah(state.weeklyLimit, false) + " (Sisa: " + rupiah(state.weeklyLimit - weekExp, false) + ")",
      "Pengeluaran Bulan Ini: " + rupiah(monthExp, false) + " dari target " + rupiah(state.monthlyLimit, false) + " (Sisa: " + rupiah(state.monthlyLimit - monthExp, false) + ")",
      "Transaksi Terakhir:\n" + (recentTx || "(kosong)"),
      "To-Do Aktif:\n" + (activeTd || "(kosong)"),
      "Reminder Aktif:\n" + (activeRem || "(kosong)")
    ].join("\n");
  }

  async function streamGeminiWeb(promptText, onChunk) {
    const key = state.config.geminiKey;
    if (!key) throw new Error("Isi Gemini API Key lebih dulu di menu Sistem & Cloud.");

    const models = ["gemini-2.5-flash-lite", "gemini-flash-latest"];
    const sys = "Kamu adalah Personal AI aplikasi Life OS di Web Dashboard milik pengguna di Indonesia. Jawab ringkas, jelas, langsung ke poin dalam Bahasa Indonesia tanpa emoji berlebihan.\nWaktu saat ini: " + new Date().toLocaleString("id-ID") + "\n\n" + buildWebContextSnapshot();

    const contents = state.aiMessages
      .slice(-4)
      .map((m) => ({ role: m.isUser ? "user" : "model", parts: [{ text: m.text }] }));
    contents.push({ role: "user", parts: [{ text: promptText }] });

    let lastErr = "Gagal menghubungi Gemini API.";
    for (const model of models) {
      const genConfig = { maxOutputTokens: 512 };
      if (model.startsWith("gemini-2.5")) {
        genConfig.thinkingConfig = { thinkingBudget: 0 };
      }
      try {
        const resp = await fetch(
          "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":streamGenerateContent?alt=sse&key=" + encodeURIComponent(key),
          {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
              systemInstruction: { parts: [{ text: sys }] },
              contents,
              generationConfig: genConfig
            })
          }
        );
        if (!resp.ok) {
          const t = await resp.text();
          lastErr = "Gemini " + resp.status + " (" + model + "): " + t.slice(0, 140);
          continue;
        }
        const reader = resp.body.getReader();
        const decoder = new TextDecoder("utf-8");
        let buffer = "";
        let fullText = "";
        while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });
          const lines = buffer.split("\n");
          buffer = lines.pop() || "";
          for (const line of lines) {
            if (!line.startsWith("data:")) continue;
            const jsonStr = line.slice(5).trim();
            if (!jsonStr || jsonStr === "[DONE]") continue;
            try {
              const obj = JSON.parse(jsonStr);
              const parts = (((obj.candidates || [])[0] || {}).content || {}).parts || [];
              parts.forEach((p) => { if (p.text) fullText += p.text; });
              onChunk(fullText);
            } catch (_) {}
          }
        }
        if (fullText.trim()) return fullText.trim();
      } catch (e) {
        lastErr = e.message;
      }
    }
    throw new Error(lastErr);
  }

  function renderAi(container, actions) {
    const btnClear = document.createElement("button");
    btnClear.className = "btn";
    btnClear.textContent = "Bersihkan Chat";
    btnClear.addEventListener("click", () => {
      state.aiMessages = [];
      saveAiChat();
      render();
    });
    actions.appendChild(btnClear);

    container.innerHTML =
      '<div class="card chat-box" style="padding:0;overflow:hidden">' +
        '<div class="chat-messages" id="webChatMessages"></div>' +
        '<form class="chat-input-row" id="webChatForm">' +
          '<input type="text" id="webChatInput" placeholder="Tanya saldo, evaluasi pengeluaran, atau agenda Anda..." autocomplete="off" />' +
          '<button type="submit" class="btn btn-primary" ' + (state.aiSending ? "disabled" : "") + '>Kirim</button>' +
        '</form>' +
      '</div>';

    const msgBox = container.querySelector("#webChatMessages");
    if (state.aiMessages.length === 0) {
      msgBox.innerHTML = '<p class="text-muted">Tanyakan apa saja tentang saldo dompet, sisa budget minggu/bulan ini, To-Do, atau pengingat tagihan Anda.</p>';
    } else {
      state.aiMessages.forEach((m) => {
        const b = document.createElement("div");
        b.className = "chat-bubble " + (m.isUser ? "user" : "ai");
        b.textContent = m.text;
        msgBox.appendChild(b);
      });
      msgBox.scrollTop = msgBox.scrollHeight;
    }

    container.querySelector("#webChatForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const inp = container.querySelector("#webChatInput");
      const prompt = inp.value.trim();
      if (!prompt || state.aiSending) return;
      inp.value = "";

      state.aiMessages.push({ isUser: true, text: prompt });
      saveAiChat();
      state.aiSending = true;

      const userEl = document.createElement("div");
      userEl.className = "chat-bubble user";
      userEl.textContent = prompt;
      msgBox.appendChild(userEl);

      const streamEl = document.createElement("div");
      streamEl.className = "chat-bubble ai";
      streamEl.textContent = "...";
      msgBox.appendChild(streamEl);
      msgBox.scrollTop = msgBox.scrollHeight;

      try {
        const reply = await streamGeminiWeb(prompt, (partial) => {
          streamEl.textContent = partial;
          msgBox.scrollTop = msgBox.scrollHeight;
        });
        state.aiMessages.push({ isUser: false, text: reply });
        saveAiChat();
      } catch (err) {
        streamEl.textContent = err.message;
        state.aiMessages.push({ isUser: false, text: err.message });
        saveAiChat();
      } finally {
        state.aiSending = false;
      }
    });
  }

  // =========================================================================
  // ZERO-KNOWLEDGE WEB VAULT (Web Crypto PBKDF2-SHA256 600k + AES-256-GCM)
  // =========================================================================
  const LOV2_HEADER = new Uint8Array([76, 79, 86, 2]);
  const LOV3_HEADER = new Uint8Array([76, 79, 86, 3]);
  const SECRET_KEY_ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

  function normalizeVaultSecretKey(raw) {
    return String(raw || "").toUpperCase().split("").filter((c) => SECRET_KEY_ALPHA.includes(c)).join("");
  }

  function b64ToBytes(b64) {
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }

  function bytesToB64(bytes) {
    let bin = "";
    const chunk = 0x8000;
    for (let i = 0; i < bytes.length; i += chunk) {
      bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
    }
    return btoa(bin);
  }

  async function deriveLov2AesKey(masterPassword, secretKey, saltBytes) {
    const cleanSk = normalizeVaultSecretKey(secretKey);
    if (masterPassword.length < 8) throw new Error("Master Password minimal 8 karakter.");
    if (cleanSk.length < 32) throw new Error("Secret Key tidak valid.");
    const enc = new TextEncoder();
    const baseKey = await crypto.subtle.importKey(
      "raw",
      enc.encode(masterPassword + "::" + cleanSk),
      "PBKDF2",
      false,
      ["deriveKey"]
    );
    return crypto.subtle.deriveKey(
      { name: "PBKDF2", salt: saltBytes, iterations: 600000, hash: "SHA-256" },
      baseKey,
      { name: "AES-GCM", length: 256 },
      false,
      ["encrypt", "decrypt"]
    );
  }

  async function deriveLov3PasswordOnlyKey(masterPassword, saltBytes) {
    if (!masterPassword || masterPassword.length < 8) throw new Error("Password Vault minimal 8 karakter.");
    const enc = new TextEncoder();
    const baseKey = await crypto.subtle.importKey("raw", enc.encode(masterPassword), "PBKDF2", false, ["deriveKey"]);
    return crypto.subtle.deriveKey(
      { name: "PBKDF2", salt: saltBytes, iterations: 600000, hash: "SHA-256" },
      baseKey,
      { name: "AES-GCM", length: 256 },
      false,
      ["encrypt", "decrypt"]
    );
  }

  async function decryptLov2Bytes(bytes, masterPassword, secretKey = "") {
    if (bytes.length >= 48 && bytes[0] === 76 && bytes[1] === 79 && bytes[2] === 86 && bytes[3] === 3) {
      const aad = bytes.slice(0, 20);
      const salt = bytes.slice(4, 20);
      const iv = bytes.slice(20, 32);
      const ct = bytes.slice(32);
      const key = await deriveLov3PasswordOnlyKey(masterPassword, salt);
      const plainBuf = await crypto.subtle.decrypt({ name: "AES-GCM", iv: iv, additionalData: aad }, key, ct);
      const parsed = JSON.parse(new TextDecoder().decode(plainBuf));
      return Array.isArray(parsed) ? parsed : [];
    }
    if (bytes.length < 48 || bytes[0] !== 76 || bytes[1] !== 79 || bytes[2] !== 86 || bytes[3] !== 2) {
      throw new Error("Format berkas Vault tidak valid.");
    }
    if (!secretKey || normalizeVaultSecretKey(secretKey).length < 32) {
      throw new Error("Data Cloud masih format lama (.lov2). Klik 'Sinkronkan' sekali dari menu Vault → Pengaturan di HP agar selanjutnya cukup Password saja.");
    }
    const aad = bytes.slice(0, 20);
    const salt = bytes.slice(4, 20);
    const iv = bytes.slice(20, 32);
    const ct = bytes.slice(32);
    const key = await deriveLov2AesKey(masterPassword, secretKey, salt);
    const plainBuf = await crypto.subtle.decrypt({ name: "AES-GCM", iv: iv, additionalData: aad }, key, ct);
    const text = new TextDecoder().decode(plainBuf);
    const parsed = JSON.parse(text);
    return Array.isArray(parsed) ? parsed : [];
  }

  async function encryptLov2Bytes(items, masterPassword) {
    const salt = crypto.getRandomValues(new Uint8Array(16));
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const aad = new Uint8Array(20);
    aad.set(LOV3_HEADER, 0);
    aad.set(salt, 4);
    const key = await deriveLov3PasswordOnlyKey(masterPassword, salt);
    const plain = new TextEncoder().encode(JSON.stringify(items));
    const ctBuf = await crypto.subtle.encrypt({ name: "AES-GCM", iv: iv, additionalData: aad }, key, plain);
    const ct = new Uint8Array(ctBuf);
    const out = new Uint8Array(32 + ct.length);
    out.set(aad, 0);
    out.set(iv, 20);
    out.set(ct, 32);
    return out;
  }

  function decodeWebVcClaims(item) {
    const t = item.itemType || "LOGIN";
    if ((t === "CARD" || t === "IDENTITY") && item.notes && String(item.notes).trim().startsWith("{")) {
      try {
        const obj = JSON.parse(item.notes);
        if (obj && obj.credentialSubject && Array.isArray(obj.credentialSubject.claims)) {
          return obj;
        }
      } catch (_e) {}
    }
    return null;
  }

  async function computeWebTotp(base32Seed) {
    const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    const clean = String(base32Seed || "").toUpperCase().replace(/[^A-Z2-7]/g, "");
    if (!clean) return "------";
    let bits = 0, value = 0;
    const keyBytes = [];
    for (let i = 0; i < clean.length; i++) {
      value = (value << 5) | alphabet.indexOf(clean[i]);
      bits += 5;
      if (bits >= 8) {
        keyBytes.push((value >>> (bits - 8)) & 0xff);
        bits -= 8;
      }
    }
    const counter = Math.floor(Date.now() / 1000 / 30);
    const msg = new Uint8Array(8);
    let tmp = counter;
    for (let i = 7; i >= 0; i--) { msg[i] = tmp & 0xff; tmp = Math.floor(tmp / 256); }
    const hmacKey = await crypto.subtle.importKey("raw", new Uint8Array(keyBytes), { name: "HMAC", hash: "SHA-1" }, false, ["sign"]);
    const sig = new Uint8Array(await crypto.subtle.sign("HMAC", hmacKey, msg));
    const offset = sig[sig.length - 1] & 0x0f;
    const bin = ((sig[offset] & 0x7f) << 24) | ((sig[offset + 1] & 0xff) << 16) | ((sig[offset + 2] & 0xff) << 8) | (sig[offset + 3] & 0xff);
    return String(bin % 1000000).padStart(6, "0");
  }

  function lockWebVault() {
    state.vaultItems = null;
    state.vaultMasterPassword = "";
    state.vaultSecretKey = "";
    state.vaultSearch = "";
    state.vaultTypeFilter = "ALL";
    render();
  }

  function renderVault(container, actions) {
    if (state.vaultItems === null) {
      container.innerHTML =
        '<div class="card" style="max-width:520px">' +
          '<h3 class="section-title" style="margin-bottom:6px">Buka Vault &amp; Dompet Kartu</h3>' +
          '<p class="text-muted" style="margin-bottom:14px">Masukkan Password Vault Anda untuk membuka seluruh sandi, 2FA, Kartu Identitas, dan Kartu Bank yang tersinkron dengan HP.</p>' +
          '<form id="vaultUnlockForm" class="form-stack">' +
            '<div><label class="field-label">Password Vault</label><input type="password" id="vMp" required placeholder="Masukkan Password Vault" /></div>' +
            '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
              '<button type="submit" class="btn btn-primary" ' + (isSupabaseConfigured() ? "" : "disabled") + '>Buka Vault</button>' +
              '<label class="btn" style="cursor:pointer">Buka File Lokal<input type="file" id="vLocalFile" accept=".lov2,.lov3,application/octet-stream" style="display:none" /></label>' +
            '</div>' +
          '</form>' +
        '</div>';

      container.querySelector("#vaultUnlockForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        const mp = container.querySelector("#vMp").value;
        try {
          showToast("Membuka Vault...");
          const rows = await sbFetch("/rest/v1/vault_blobs?id=eq.primary&select=*");
          if (!rows || rows.length === 0) throw new Error("Belum ada Vault di Cloud. Klik Sinkronkan dari HP terlebih dahulu.");
          const bytes = b64ToBytes(rows[0].ciphertext_b64);
          const decrypted = await decryptLov2Bytes(bytes, mp, "");
          state.vaultItems = decrypted;
          state.vaultMasterPassword = mp;
          state.vaultSecretKey = "";
          state.vaultLastUpdatedMs = Number(rows[0].updated_at || 0);
          showToast("Vault terbuka (" + decrypted.length + " item).");
          render();
        } catch (err) {
          showToast(err.message || "Gagal membuka Vault. Periksa Password Vault.");
        }
      });

      container.querySelector("#vLocalFile").addEventListener("change", async (e) => {
        const file = e.target.files && e.target.files[0];
        if (!file) return;
        const mp = container.querySelector("#vMp").value;
        if (mp.length < 8) {
          showToast("Isi Password Vault terlebih dahulu sebelum memilih file.");
          return;
        }
        try {
          const buf = await file.arrayBuffer();
          const decrypted = await decryptLov2Bytes(new Uint8Array(buf), mp, "");
          state.vaultItems = decrypted;
          state.vaultMasterPassword = mp;
          state.vaultSecretKey = "";
          showToast("Vault terbuka (" + decrypted.length + " item).");
          render();
        } catch (err) {
          showToast(err.message || "Gagal membuka file cadangan.");
        }
      });
      return;
    }

    // Topbar Actions saat Web Vault terbuka
    const addBtn = document.createElement("button");
    addBtn.className = "btn btn-primary";
    addBtn.textContent = "+ Tambah";
    addBtn.addEventListener("click", () => openVaultItemModal(-1));
    actions.appendChild(addBtn);

    if (isSupabaseConfigured()) {
      const pushBtn = document.createElement("button");
      pushBtn.className = "btn";
      pushBtn.textContent = "Sinkronkan ke HP & Cloud";
      pushBtn.addEventListener("click", async () => {
        try {
          showToast("Menyinkronkan ke Cloud...");
          const bytes = await encryptLov2Bytes(state.vaultItems, state.vaultMasterPassword);
          await sbUpsert("vault_blobs", "id", [{
            id: "primary",
            ciphertext_b64: bytesToB64(bytes),
            format_version: 3,
            item_count: state.vaultItems.length,
            updated_at: Date.now(),
            device_label: "Web Vault PC"
          }]);
          state.vaultLastUpdatedMs = Date.now();
          showToast("Vault tersinkron ke Cloud & HP.");
          render();
        } catch (err) {
          showToast("Gagal sinkron: " + err.message);
        }
      });
      actions.appendChild(pushBtn);
    }

    const lockBtn = document.createElement("button");
    lockBtn.className = "btn";
    lockBtn.textContent = "Kunci Vault";
    lockBtn.addEventListener("click", lockWebVault);
    actions.appendChild(lockBtn);

    const q = state.vaultSearch.trim().toLowerCase();
    const filtered = state.vaultItems
      .map((item, idx) => ({ item, idx }))
      .filter(({ item }) => {
        const type = item.itemType || "LOGIN";
        const matchType = state.vaultTypeFilter === "ALL" ||
          (state.vaultTypeFilter === "FAVORITE" && item.isFavorite) ||
          type === state.vaultTypeFilter;
        const matchQ = !q ||
          String(item.label || "").toLowerCase().includes(q) ||
          String(item.username || "").toLowerCase().includes(q) ||
          String(item.url || "").toLowerCase().includes(q) ||
          String(item.folder || "").toLowerCase().includes(q);
        return matchType && matchQ;
      })
      .sort((a, b) => (b.item.isFavorite ? 1 : 0) - (a.item.isFavorite ? 1 : 0));

    const typeChips = [
      ["ALL", "Semua (" + state.vaultItems.length + ")"],
      ["FAVORITE", "Favorit"],
      ["LOGIN", "Login"],
      ["CARD", "Kartu"],
      ["NOTE", "Catatan"],
      ["IDENTITY", "Identitas"],
      ["WIFI", "Wi-Fi"]
    ];

    container.innerHTML =
      '<div class="card" style="margin-bottom:14px">' +
        '<div style="display:flex;gap:10px;flex-wrap:wrap;align-items:center;margin-bottom:10px">' +
          '<input id="vaultSearchInput" type="search" value="' + esc(state.vaultSearch) + '" placeholder="Cari layanan, username, URL, atau folder..." style="flex:1;min-width:220px" />' +
          '<span class="text-muted" style="font-size:12px">' + (state.vaultLastUpdatedMs ? "Sinkron: " + fmtDateTime(state.vaultLastUpdatedMs) : "Mode Offline") + '</span>' +
        '</div>' +
        '<div class="chip-row">' +
          typeChips.map(([k, lbl]) => '<button class="chip ' + (state.vaultTypeFilter === k ? "active" : "") + '" data-vtype="' + k + '">' + lbl + '</button>').join("") +
        '</div>' +
      '</div>' +
      '<div class="card">' +
        (filtered.length === 0
          ? '<p class="text-muted">Tidak ada item yang cocok.</p>'
          : '<div class="tx-list">' + filtered.map(({ item, idx }) => {
              const type = item.itemType || "LOGIN";
              const vcObj = decodeWebVcClaims(item);
              const vcClaims = vcObj ? (vcObj.credentialSubject.claims || []).filter((c) => c.key !== "linked_wallet_id" && c.value) : null;
              let linkedWalletInfo = "";
              if (vcObj && type === "CARD" && state.wallets && state.wallets.length > 0) {
                const linkClaim = (vcObj.credentialSubject.claims || []).find((c) => c.key === "linked_wallet_id");
                const bankLower = String(item.label || "").toLowerCase();
                const matchedW = (linkClaim && state.wallets.find((w) => w.id === linkClaim.value)) ||
                  state.wallets.find((w) => bankLower.includes(String(w.name || "").toLowerCase()) || String(w.name || "").toLowerCase().includes(bankLower.split(" ")[0]));
                if (matchedW) linkedWalletInfo = " · Dompet " + matchedW.name + ": " + rupiah(matchedW.balance, state.hideBalances);
              }
              const sub = vcClaims
                ? vcClaims.slice(0, 4).map((c) => c.label + ": " + c.value).join(" · ")
                : (type === "NOTE" ? String(item.notes || "").slice(0, 60) : (item.username || item.url || "-"));
              return '<div class="tx-row" data-vidx="' + idx + '">' +
                '<div style="min-width:0;flex:1">' +
                  '<div class="tx-title">' + (item.isFavorite ? "★ " : "") + esc(item.label) + '</div>' +
                  '<div class="tx-meta">' + esc(sub) + esc(linkedWalletInfo) + (item.totpSeed ? " · 2FA" : "") + '</div>' +
                '</div>' +
                '<div style="display:flex;gap:6px;flex-wrap:wrap">' +
                  (item.username ? '<button class="btn btn-sm" data-copy-user="' + idx + '">' + (vcClaims ? "Salin Nomor" : "Salin User") + '</button>' : "") +
                  (item.password ? '<button class="btn btn-sm" data-copy-pass="' + idx + '">' + (vcClaims ? "Salin CVV/PIN" : "Salin Sandi") + '</button>' : "") +
                  (item.totpSeed ? '<button class="btn btn-sm" data-copy-totp="' + idx + '">2FA OTP</button>' : "") +
                  '<button class="btn btn-sm" data-edit-v="' + idx + '">Detail</button>' +
                '</div>' +
              '</div>';
            }).join("") + '</div>') +
      '</div>';

    container.querySelector("#vaultSearchInput").addEventListener("input", (e) => {
      state.vaultSearch = e.target.value;
      render();
    });
    container.querySelectorAll("[data-vtype]").forEach((btn) => {
      btn.addEventListener("click", () => { state.vaultTypeFilter = btn.dataset.vtype; render(); });
    });
    container.querySelectorAll("[data-copy-user]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const it = state.vaultItems[Number(btn.dataset.copyUser)];
        navigator.clipboard.writeText(it.username || "");
        showToast("Username disalin.");
      });
    });
    container.querySelectorAll("[data-copy-pass]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const it = state.vaultItems[Number(btn.dataset.copyPass)];
        navigator.clipboard.writeText(it.password || "");
        showToast("Sandi disalin.");
      });
    });
    container.querySelectorAll("[data-copy-totp]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const it = state.vaultItems[Number(btn.dataset.copyTotp)];
        const code = await computeWebTotp(it.totpSeed);
        await navigator.clipboard.writeText(code);
        showToast("Kode 2FA (" + code + ") disalin.");
      });
    });
    container.querySelectorAll("[data-edit-v]").forEach((btn) => {
      btn.addEventListener("click", () => openVaultItemModal(Number(btn.dataset.editV)));
    });
  }

  function openVaultItemModal(index) {
    const existing = index >= 0 ? state.vaultItems[index] : null;
    const html =
      '<form id="vaultItemForm" class="form-stack">' +
        '<div><label class="field-label">Tipe Item</label>' +
          '<select id="viType">' +
            ["LOGIN", "CARD", "NOTE", "IDENTITY", "WIFI"].map((t) => '<option value="' + t + '" ' + ((existing?.itemType || "LOGIN") === t ? "selected" : "") + '>' + t + '</option>').join("") +
          '</select></div>' +
        '<div><label class="field-label">Nama Layanan / Judul</label><input id="viLabel" required value="' + esc(existing?.label || "") + '" /></div>' +
        '<div><label class="field-label">Username / Nomor</label><input id="viUser" value="' + esc(existing?.username || "") + '" /></div>' +
        '<div><label class="field-label">Sandi / PIN</label><input id="viPass" type="password" value="' + esc(existing?.password || "") + '" /></div>' +
        '<div><label class="field-label">URL / Jaringan</label><input id="viUrl" value="' + esc(existing?.url || "") + '" /></div>' +
        '<div><label class="field-label">Kunci 2FA Base32 (Opsional)</label><input id="viTotp" value="' + esc(existing?.totpSeed || "") + '" /></div>' +
        '<div><label class="field-label">Folder</label><input id="viFolder" value="' + esc(existing?.folder || "Pribadi") + '" /></div>' +
        '<div><label class="field-label">Catatan</label><textarea id="viNotes" rows="3">' + esc(existing?.notes || "") + '</textarea></div>' +
        '<div style="display:flex;gap:8px;justify-content:flex-end">' +
          (existing ? '<button type="button" id="viDel" class="btn">Hapus</button>' : "") +
          '<button type="submit" class="btn btn-primary">Simpan ke RAM (Lalu Unggah Cloud)</button>' +
        '</div>' +
      '</form>';
    openModal(existing ? "Edit Item Vault" : "Tambah Item Vault", html);
    const body = document.getElementById("modalBody");
    body.querySelector("#vaultItemForm").addEventListener("submit", (e) => {
      e.preventDefault();
      const next = Object.assign({}, existing || {}, {
        itemType: body.querySelector("#viType").value,
        label: body.querySelector("#viLabel").value.trim(),
        username: body.querySelector("#viUser").value.trim(),
        password: body.querySelector("#viPass").value,
        url: body.querySelector("#viUrl").value.trim(),
        totpSeed: body.querySelector("#viTotp").value.trim() || undefined,
        folder: body.querySelector("#viFolder").value.trim() || "Pribadi",
        notes: body.querySelector("#viNotes").value.trim()
      });
      if (index >= 0) state.vaultItems[index] = next;
      else state.vaultItems.push(next);
      closeModal();
      showToast("Disimpan sementara. Klik 'Unggah E2EE ke Cloud' untuk sinkron ke HP.");
      render();
    });
    const delBtn = body.querySelector("#viDel");
    if (delBtn) {
      delBtn.addEventListener("click", () => {
        state.vaultItems.splice(index, 1);
        closeModal();
        showToast("Item dihapus. Klik 'Unggah E2EE ke Cloud' untuk sinkron.");
        render();
      });
    }
  }

  function renderSettings(container) {
    container.innerHTML =
      '<div class="grid-2">' +
        '<div class="card">' +
          '<h3 class="section-title" style="margin-bottom:10px">Koneksi Supabase Cloud (2-Way Sync)</h3>' +
          '<form id="cfgForm" class="form-stack">' +
            '<div><label class="field-label">Supabase Project URL</label><input type="url" id="cfgUrl" required value="' + esc(state.config.url) + '" placeholder="https://xxxx.supabase.co" /></div>' +
            '<div><label class="field-label">Supabase Anon / Publishable Key</label><input type="password" id="cfgKey" required value="' + esc(state.config.anonKey) + '" placeholder="eyJhbGci..." /></div>' +
            '<div class="form-row">' +
              '<div><label class="field-label">Email Akun Supabase</label><input type="email" id="cfgEmail" value="' + esc(state.config.email) + '" placeholder="nama@email.com" /></div>' +
              '<div><label class="field-label">Password Akun Supabase</label><input type="password" id="cfgPass" value="' + esc(state.config.password) + '" placeholder="••••••••" /></div>' +
            '</div>' +
            '<div><label class="field-label">Gemini API Key (Opsional untuk Personal AI Web)</label><input type="password" id="cfgGemini" value="' + esc(state.config.geminiKey) + '" placeholder="AIza..." /></div>' +
            '<div style="display:flex;gap:8px">' +
              '<button type="submit" class="btn btn-primary">Simpan &amp; Hubungkan</button>' +
              '<button type="button" id="btnExportCsv" class="btn">Ekspor Mutasi CSV</button>' +
            '</div>' +
          '</form>' +
        '</div>' +
        '<div class="card">' +
          '<h3 class="section-title" style="margin-bottom:8px">Cara Setup 1x (Gratis)</h3>' +
          '<ol style="padding-left:18px; display:flex; flex-direction:column; gap:8px; color:var(--text-secondary)">' +
            '<li>Buat project gratis di <strong>supabase.com</strong>.</li>' +
            '<li>Buka menu <strong>SQL Editor</strong> di Supabase, tempel seluruh isi file <code>supabase/migrations/001_life_os_cloud_sync.sql</code> lalu klik <strong>Run</strong>.</li>' +
            '<li>Buka menu <strong>Authentication -&gt; Users -&gt; Add User -&gt; Create New User</strong>, masukkan Email &amp; Password pribadi Anda (centang <em>Auto Confirm User</em>).</li>' +
            '<li>Salin <strong>Project URL</strong> &amp; <strong>Anon Public Key</strong> dari <em>Project Settings -&gt; API</em>, lalu masukkan di <strong>HP Android (Sistem -&gt; Sinkronisasi Cloud)</strong> dan di halaman Web ini.</li>' +
          '</ol>' +
        '</div>' +
      '</div>';

    container.querySelector("#cfgForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      saveConfig({
        url: container.querySelector("#cfgUrl").value,
        anonKey: container.querySelector("#cfgKey").value,
        email: container.querySelector("#cfgEmail").value,
        password: container.querySelector("#cfgPass").value,
        geminiKey: container.querySelector("#cfgGemini").value
      });
      await refreshAllFromCloud(false);
    });

    container.querySelector("#btnExportCsv").addEventListener("click", () => {
      if (state.transactions.length === 0) {
        showToast("Belum ada transaksi untuk diekspor.");
        return;
      }
      const lines = ["Tanggal,Tipe,Dompet,Merchant,Kategori,Nominal,Catatan"];
      state.transactions.forEach((t) => {
        const row = [
          new Date(Number(t.occurred_at)).toISOString(),
          t.type,
          walletName(t.wallet_id),
          '"' + String(t.merchant || "").replace(/"/g, '""') + '"',
          categoryName(t.category_id),
          t.amount,
          '"' + String(t.note || "").replace(/"/g, '""') + '"'
        ];
        lines.push(row.join(","));
      });
      const blob = new Blob([lines.join("\n")], { type: "text/csv;charset=utf-8" });
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = "life-os-web-export.csv";
      a.click();
    });
  }

  // Init Wire-up
  function init() {
    applyTheme();

    document.querySelectorAll("#mainNav .nav-btn").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.tab = btn.dataset.tab;
        render();
      });
    });

    document.getElementById("btnCloseModal").addEventListener("click", closeModal);
    document.getElementById("modalBackdrop").addEventListener("click", (e) => {
      if (e.target.id === "modalBackdrop") closeModal();
    });

    document.getElementById("btnRefreshCloud").addEventListener("click", () => refreshAllFromCloud(false));

    document.getElementById("btnTogglePrivacy").addEventListener("click", () => {
      state.hideBalances = !state.hideBalances;
      localStorage.setItem(STORAGE_KEYS.PRIVACY, state.hideBalances ? "1" : "0");
      render();
    });

    document.getElementById("btnToggleTheme").addEventListener("click", () => {
      const order = ["auto", "light", "dark"];
      state.themeMode = order[(order.indexOf(state.themeMode) + 1) % order.length];
      localStorage.setItem(STORAGE_KEYS.THEME, state.themeMode);
      applyTheme();
    });

    if (window.matchMedia) {
      window.matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => {
        if (state.themeMode === "auto") applyTheme();
      });
    }

    render();
    if (isSupabaseConfigured()) {
      refreshAllFromCloud(true);
    }
  }

  document.addEventListener("DOMContentLoaded", init);
})();
