// Zero-Knowledge E2EE .lov3 (Password-Only Bitwarden-Style) & .lov2 Crypto + TOTP Engine
const LOV2_HEADER = new Uint8Array([76, 79, 86, 2]); // "LOV" + version 2 (legacy Master Password + Secret Key)
const LOV3_HEADER = new Uint8Array([76, 79, 86, 3]); // "LOV" + version 3 (Password-Only)
const SECRET_KEY_ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

export function normalizeSecretKey(raw) {
  return String(raw || "")
    .toUpperCase()
    .split("")
    .filter((c) => SECRET_KEY_ALPHA.includes(c))
    .join("");
}

export function b64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function bytesToB64(bytes) {
  let bin = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
  }
  return btoa(bin);
}

async function deriveLov2AesKey(masterPassword, secretKey, saltBytes) {
  const cleanSk = normalizeSecretKey(secretKey);
  if (!masterPassword || masterPassword.length < 8) {
    throw new Error("Master Password minimal 8 karakter.");
  }
  if (cleanSk.length < 32) {
    throw new Error("Secret Key tidak valid (minimal 32 karakter).");
  }
  const enc = new TextEncoder();
  const baseKey = await crypto.subtle.importKey(
    "raw",
    enc.encode(`${masterPassword}::${cleanSk}`),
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

async function deriveLov3PasswordOnlyAesKey(masterPassword, saltBytes) {
  if (!masterPassword || masterPassword.length < 8) {
    throw new Error("Password Vault minimal 8 karakter.");
  }
  const enc = new TextEncoder();
  const baseKey = await crypto.subtle.importKey(
    "raw",
    enc.encode(masterPassword),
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

export async function decryptLov2Bytes(bytes, masterPassword, secretKey = "") {
  if (bytes.length >= 48 && bytes[0] === 76 && bytes[1] === 79 && bytes[2] === 86 && bytes[3] === 3) {
    const aad = bytes.slice(0, 20);
    const salt = bytes.slice(4, 20);
    const iv = bytes.slice(20, 32);
    const ct = bytes.slice(32);
    const key = await deriveLov3PasswordOnlyAesKey(masterPassword, salt);
    const plainBuf = await crypto.subtle.decrypt(
      { name: "AES-GCM", iv, additionalData: aad },
      key,
      ct
    );
    const parsed = JSON.parse(new TextDecoder().decode(plainBuf));
    return Array.isArray(parsed) ? parsed : [];
  }
  if (
    bytes.length < 48 ||
    bytes[0] !== 76 ||
    bytes[1] !== 79 ||
    bytes[2] !== 86 ||
    bytes[3] !== 2
  ) {
    throw new Error("Format berkas Vault tidak valid.");
  }
  if (!secretKey || normalizeSecretKey(secretKey).length < 32) {
    throw new Error("NEED_LEGACY_SECRET_KEY::Data Cloud masih format lama. Klik 'Sinkronkan' sekali dari menu Vault → Pengaturan di HP agar selanjutnya cukup Password saja, atau isi Secret Key lama.");
  }
  const aad = bytes.slice(0, 20);
  const salt = bytes.slice(4, 20);
  const iv = bytes.slice(20, 32);
  const ct = bytes.slice(32);
  const key = await deriveLov2AesKey(masterPassword, secretKey, salt);
  const plainBuf = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv, additionalData: aad },
    key,
    ct
  );
  const parsed = JSON.parse(new TextDecoder().decode(plainBuf));
  return Array.isArray(parsed) ? parsed : [];
}

export async function encryptLov2Bytes(items, masterPassword) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const aad = new Uint8Array(20);
  aad.set(LOV3_HEADER, 0);
  aad.set(salt, 4);
  const key = await deriveLov3PasswordOnlyAesKey(masterPassword, salt);
  const plain = new TextEncoder().encode(JSON.stringify(items));
  const ctBuf = await crypto.subtle.encrypt(
    { name: "AES-GCM", iv, additionalData: aad },
    key,
    plain
  );
  const ct = new Uint8Array(ctBuf);
  const out = new Uint8Array(32 + ct.length);
  out.set(aad, 0);
  out.set(iv, 20);
  out.set(ct, 32);
  return out;
}

export async function computeTotp(base32Seed) {
  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  const clean = String(base32Seed || "")
    .toUpperCase()
    .replace(/[^A-Z2-7]/g, "");
  const epoch = Math.floor(Date.now() / 1000);
  const remainingSec = 30 - (epoch % 30);
  if (!clean) return { code: "------", remainingSec };

  let bits = 0;
  let value = 0;
  const keyBytes = [];
  for (let i = 0; i < clean.length; i++) {
    value = (value << 5) | alphabet.indexOf(clean[i]);
    bits += 5;
    if (bits >= 8) {
      keyBytes.push((value >>> (bits - 8)) & 0xff);
      bits -= 8;
    }
  }
  const counter = Math.floor(epoch / 30);
  const msg = new Uint8Array(8);
  let tmp = counter;
  for (let i = 7; i >= 0; i--) {
    msg[i] = tmp & 0xff;
    tmp = Math.floor(tmp / 256);
  }
  const hmacKey = await crypto.subtle.importKey(
    "raw",
    new Uint8Array(keyBytes),
    { name: "HMAC", hash: "SHA-1" },
    false,
    ["sign"]
  );
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", hmacKey, msg));
  const offset = sig[sig.length - 1] & 0x0f;
  const bin =
    ((sig[offset] & 0x7f) << 24) |
    ((sig[offset + 1] & 0xff) << 16) |
    ((sig[offset + 2] & 0xff) << 8) |
    (sig[offset + 3] & 0xff);
  return {
    code: String(bin % 1000000).padStart(6, "0"),
    remainingSec
  };
}

export function generateStrongPassword(length = 18, opts = {}) {
  const { upper = true, lower = true, digits = true, symbols = true } = opts;
  let pool = "";
  const required = [];
  if (upper) { pool += "ABCDEFGHJKLMNPQRSTUVWXYZ"; required.push("ABCDEFGHJKLMNPQRSTUVWXYZ"); }
  if (lower) { pool += "abcdefghijkmnopqrstuvwxyz"; required.push("abcdefghijkmnopqrstuvwxyz"); }
  if (digits) { pool += "23456789"; required.push("23456789"); }
  if (symbols) { pool += "!@#$%^&*-_=+?"; required.push("!@#$%^&*-_=+?"); }
  if (!pool) pool = "abcdefghijkmnopqrstuvwxyz23456789";

  const bytes = crypto.getRandomValues(new Uint32Array(length));
  const chars = [];
  for (let i = 0; i < length; i++) {
    const src = i < required.length ? required[i] : pool;
    chars.push(src[bytes[i] % src.length]);
  }
  // Fisher-Yates shuffle
  const shuf = crypto.getRandomValues(new Uint32Array(chars.length));
  for (let i = chars.length - 1; i > 0; i--) {
    const j = shuf[i] % (i + 1);
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join("");
}

export function normalizeHost(raw) {
  if (!raw) return "";
  try {
    const withProto = raw.includes("://") ? raw : `https://${raw}`;
    return new URL(withProto).hostname.toLowerCase().replace(/^www\./, "");
  } catch {
    return String(raw)
      .toLowerCase()
      .replace(/^https?:\/\//, "")
      .replace(/^www\./, "")
      .split("/")[0]
      .split(":")[0];
  }
}

export function matchesDomain(itemUrl, tabHost) {
  const a = normalizeHost(itemUrl);
  const b = normalizeHost(tabHost);
  if (!a || !b) return false;
  if (a === b) return true;
  const baseA = a.split(".").slice(-2).join(".");
  const baseB = b.split(".").slice(-2).join(".");
  return baseA.length >= 4 && baseA === baseB;
}
