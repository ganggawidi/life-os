import { b64ToBytes, bytesToB64, decryptLov2Bytes, encryptLov2Bytes } from "./crypto.js";

const CONFIG_KEY = "lifeos_vault_cloud_config";
const SESSION_KEY = "lifeos_vault_session";
const LOCK_ALARM = "lifeos_vault_autolock";
const AUTOLOCK_MINUTES = 15;

function cleanBaseUrl(raw) {
  return String(raw || "")
    .trim()
    .replace(/\/+$/, "")
    .replace(/\/rest\/v1$/i, "")
    .replace(/\/+$/, "");
}

async function getConfig() {
  const res = await chrome.storage.local.get(CONFIG_KEY);
  return res[CONFIG_KEY] || { url: "", anonKey: "", email: "", password: "" };
}

async function saveConfig(cfg) {
  const clean = {
    url: cleanBaseUrl(cfg.url),
    anonKey: String(cfg.anonKey || "").trim(),
    email: String(cfg.email || "").trim(),
    password: String(cfg.password || "")
  };
  await chrome.storage.local.set({ [CONFIG_KEY]: clean });
  return clean;
}

async function getSession() {
  const res = await chrome.storage.session.get(SESSION_KEY);
  return res[SESSION_KEY] || null;
}

async function setSession(session) {
  if (!session) {
    await chrome.storage.session.remove(SESSION_KEY);
    await chrome.alarms.clear(LOCK_ALARM);
    return;
  }
  await chrome.storage.session.set({ [SESSION_KEY]: session });
  await chrome.alarms.create(LOCK_ALARM, { delayInMinutes: AUTOLOCK_MINUTES });
}

chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === LOCK_ALARM) {
    chrome.storage.session.remove(SESSION_KEY);
  }
});

async function supabaseLogin(cfg) {
  const base = cleanBaseUrl(cfg.url);
  if (!base || !cfg.anonKey || !cfg.email || !cfg.password) {
    throw new Error("Konfigurasi Supabase Cloud belum lengkap.");
  }
  const resp = await fetch(`${base}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: {
      apikey: cfg.anonKey,
      "Content-Type": "application/json"
    },
    body: JSON.stringify({ email: cfg.email, password: cfg.password })
  });
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok || !data.access_token) {
    throw new Error(data.error_description || data.msg || `Login Supabase gagal (${resp.status}).`);
  }
  return { base, token: data.access_token };
}

async function pullFromCloud(masterPassword, secretKey) {
  const cfg = await getConfig();
  const { base, token } = await supabaseLogin(cfg);
  const resp = await fetch(`${base}/rest/v1/vault_blobs?id=eq.primary&select=*`, {
    headers: {
      apikey: cfg.anonKey,
      Authorization: `Bearer ${token}`
    }
  });
  const rows = await resp.json().catch(() => []);
  if (!resp.ok) {
    throw new Error(`Gagal memuat Vault dari Cloud (${resp.status}).`);
  }
  if (!Array.isArray(rows) || rows.length === 0) {
    throw new Error("Belum ada Vault terenkripsi di Cloud. Unggah dari HP terlebih dahulu.");
  }
  const bytes = b64ToBytes(rows[0].ciphertext_b64);
  const items = await decryptLov2Bytes(bytes, masterPassword, secretKey);
  const session = {
    items,
    masterPassword,
    secretKey,
    lastUpdatedMs: Number(rows[0].updated_at || Date.now()),
    source: "cloud"
  };
  await setSession(session);
  return session;
}

async function pushToCloud(items, masterPassword, secretKey) {
  const cfg = await getConfig();
  const { base, token } = await supabaseLogin(cfg);
  const bytes = await encryptLov2Bytes(items, masterPassword, secretKey);
  const now = Date.now();
  const resp = await fetch(`${base}/rest/v1/vault_blobs?on_conflict=id`, {
    method: "POST",
    headers: {
      apikey: cfg.anonKey,
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
      Prefer: "resolution=merge-duplicates,return=minimal"
    },
    body: JSON.stringify({
      id: "primary",
      ciphertext_b64: bytesToB64(bytes),
      format_version: 2,
      item_count: items.length,
      updated_at: now,
      device_label: "Chrome Extension"
    })
  });
  if (!resp.ok) {
    throw new Error(`Gagal mengunggah ke Cloud (${resp.status}).`);
  }
  const session = {
    items,
    masterPassword,
    secretKey,
    lastUpdatedMs: now,
    source: "cloud"
  };
  await setSession(session);
  return session;
}

chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
  (async () => {
    try {
      if (msg.type === "GET_STATE") {
        const [config, session] = await Promise.all([getConfig(), getSession()]);
        if (session) {
          // Refresh auto-lock timer on user activity
          await chrome.alarms.create(LOCK_ALARM, { delayInMinutes: AUTOLOCK_MINUTES });
        }
        sendResponse({
          ok: true,
          config,
          unlocked: Boolean(session),
          items: session ? session.items : [],
          lastUpdatedMs: session ? session.lastUpdatedMs : 0,
          source: session ? session.source : ""
        });
        return;
      }

      if (msg.type === "SAVE_CONFIG") {
        const saved = await saveConfig(msg.config);
        sendResponse({ ok: true, config: saved });
        return;
      }

      if (msg.type === "UNLOCK_CLOUD") {
        const session = await pullFromCloud(msg.masterPassword, msg.secretKey);
        sendResponse({
          ok: true,
          items: session.items,
          lastUpdatedMs: session.lastUpdatedMs,
          source: session.source
        });
        return;
      }

      if (msg.type === "UNLOCK_LOCAL") {
        const bytes = b64ToBytes(msg.fileB64);
        const items = await decryptLov2Bytes(bytes, msg.masterPassword, msg.secretKey);
        const session = {
          items,
          masterPassword: msg.masterPassword,
          secretKey: msg.secretKey,
          lastUpdatedMs: Date.now(),
          source: "local"
        };
        await setSession(session);
        sendResponse({
          ok: true,
          items: session.items,
          lastUpdatedMs: session.lastUpdatedMs,
          source: session.source
        });
        return;
      }

      if (msg.type === "SYNC_PULL") {
        const cur = await getSession();
        if (!cur) throw new Error("Vault terkunci.");
        const session = await pullFromCloud(cur.masterPassword, cur.secretKey);
        sendResponse({
          ok: true,
          items: session.items,
          lastUpdatedMs: session.lastUpdatedMs
        });
        return;
      }

      if (msg.type === "UPDATE_ITEMS") {
        const cur = await getSession();
        if (!cur) throw new Error("Vault terkunci.");
        const updatedSession = { ...cur, items: msg.items, lastUpdatedMs: Date.now() };
        if (msg.pushCloud) {
          const synced = await pushToCloud(msg.items, cur.masterPassword, cur.secretKey);
          sendResponse({ ok: true, items: synced.items, lastUpdatedMs: synced.lastUpdatedMs });
        } else {
          await setSession(updatedSession);
          sendResponse({ ok: true, items: updatedSession.items, lastUpdatedMs: updatedSession.lastUpdatedMs });
        }
        return;
      }

      if (msg.type === "LOCK_VAULT") {
        await setSession(null);
        sendResponse({ ok: true });
        return;
      }

      sendResponse({ ok: false, error: "Perintah tidak dikenal." });
    } catch (err) {
      sendResponse({ ok: false, error: err?.message || "Terjadi kesalahan." });
    }
  })();
  return true;
});
