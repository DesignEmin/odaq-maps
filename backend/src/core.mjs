/**
 * ODAQ MAPS — Secure Server-Side Core Engine (Web Crypto + RFC 6238 TOTP + TomTom Orbis Proxy)
 * Runs identically on Cloudflare Workers (Free Tier: 100k req/day, $0/mo) and Node.js 22+.
 *
 * Security guarantees:
 * - TomTom API key encrypted at rest with AES-256-GCM; NEVER exposed to clients or returned unmasked.
 * - Admin routes verified server-side via HMAC-SHA256 signed session tokens + PBKDF2 password + TOTP 2FA.
 * - Per-device/IP sliding-window rate limiting + daily/monthly free quota hard caps (50/75/90/100% alerts).
 * - Zero user GPS location history stored on server.
 */

const enc = new TextEncoder();
const dec = new TextDecoder();

// --- Base32 & RFC 6238 TOTP (Google Authenticator / Authy compatible) ---
const BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

export function base32Encode(bytes) {
  let bits = 0, value = 0, output = "";
  for (let i = 0; i < bytes.length; i++) {
    value = (value << 8) | bytes[i];
    bits += 8;
    while (bits >= 5) {
      output += BASE32_ALPHABET[(value >>> (bits - 5)) & 31];
      bits -= 5;
    }
  }
  if (bits > 0) output += BASE32_ALPHABET[(value << (5 - bits)) & 31];
  return output;
}

export function base32Decode(str) {
  const clean = str.toUpperCase().replace(/[^A-Z2-7]/g, "");
  let bits = 0, value = 0;
  const out = [];
  for (let i = 0; i < clean.length; i++) {
    const idx = BASE32_ALPHABET.indexOf(clean[i]);
    if (idx === -1) continue;
    value = (value << 5) | idx;
    bits += 5;
    if (bits >= 8) {
      out.push((value >>> (bits - 8)) & 255);
      bits -= 8;
    }
  }
  return new Uint8Array(out);
}

export async function generateTotpCode(secretBase32, timeStepOffset = 0, nowMs = Date.now()) {
  const keyBytes = base32Decode(secretBase32);
  const counter = Math.floor(nowMs / 1000 / 30) + timeStepOffset;
  const buf = new ArrayBuffer(8);
  const view = new DataView(buf);
  view.setUint32(0, Math.floor(counter / 0x100000000), false);
  view.setUint32(4, counter >>> 0, false);

  const cryptoKey = await crypto.subtle.importKey(
    "raw", keyBytes, { name: "HMAC", hash: "SHA-1" }, false, ["sign"]
  );
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", cryptoKey, buf));
  const offset = sig[sig.length - 1] & 0x0f;
  const code = (
    ((sig[offset] & 0x7f) << 24) |
    ((sig[offset + 1] & 0xff) << 16) |
    ((sig[offset + 2] & 0xff) << 8) |
    (sig[offset + 3] & 0xff)
  ) % 1000000;
  return String(code).padStart(6, "0");
}

export async function verifyTotp(secretBase32, codeInput) {
  const clean = String(codeInput || "").replace(/\s+/g, "");
  if (!/^\d{6}$/.test(clean)) return false;
  for (const offset of [-1, 0, 1]) {
    const expected = await generateTotpCode(secretBase32, offset);
    if (timingSafeEqualStr(clean, expected)) return true;
  }
  return false;
}

// --- Web Crypto Helpers (AES-256-GCM, PBKDF2-SHA256, HMAC-SHA256) ---
function toHex(buf) {
  return Array.from(new Uint8Array(buf)).map(b => b.toString(16).padStart(2, "0")).join("");
}

function fromHex(hex) {
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(hex.substr(i * 2, 2), 16);
  return out;
}

function toBase64Url(bytes) {
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function fromBase64Url(str) {
  const b64 = str.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((str.length + 3) % 4);
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes;
}

function timingSafeEqualStr(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export async function sha256Hex(text) {
  const hash = await crypto.subtle.digest("SHA-256", enc.encode(text));
  return toHex(hash);
}

export async function hashPassword(password, saltHex = null) {
  const salt = saltHex ? fromHex(saltHex) : crypto.getRandomValues(new Uint8Array(16));
  const keyMaterial = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const derived = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
    keyMaterial,
    256
  );
  return `${toHex(salt)}:${toHex(derived)}`;
}

export async function verifyPassword(password, storedHash) {
  const [saltHex, expectedHex] = String(storedHash || "").split(":");
  if (!saltHex || !expectedHex) return false;
  const computed = await hashPassword(password, saltHex);
  return timingSafeEqualStr(computed, storedHash);
}

async function deriveAesKey(masterSecret) {
  const digest = await crypto.subtle.digest("SHA-256", enc.encode(masterSecret));
  return crypto.subtle.importKey("raw", digest, { name: "AES-GCM" }, false, ["encrypt", "decrypt"]);
}

export async function encryptSecret(plaintext, masterSecret) {
  if (!plaintext) return "";
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const key = await deriveAesKey(masterSecret);
  const cipher = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, enc.encode(plaintext));
  return `${toHex(iv)}:${toHex(cipher)}`;
}

export async function decryptSecret(encoded, masterSecret) {
  if (!encoded || !encoded.includes(":")) return "";
  const [ivHex, cipherHex] = encoded.split(":");
  const key = await deriveAesKey(masterSecret);
  const plain = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: fromHex(ivHex) },
    key,
    fromHex(cipherHex)
  );
  return dec.decode(plain);
}

export function maskApiKey(rawKey) {
  if (!rawKey) return "";
  if (rawKey.length <= 8) return "••••••••";
  return `${rawKey.slice(0, 4)}••••••••••••${rawKey.slice(-4)}`;
}

async function signSessionToken(payloadObj, sessionSecret) {
  const payloadB64 = toBase64Url(enc.encode(JSON.stringify(payloadObj)));
  const key = await crypto.subtle.importKey(
    "raw", enc.encode(sessionSecret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", key, enc.encode(payloadB64)));
  return `${payloadB64}.${toBase64Url(sig)}`;
}

async function verifySessionToken(token, sessionSecret) {
  if (!token || !token.includes(".")) return null;
  const [payloadB64, sigB64] = token.split(".");
  const key = await crypto.subtle.importKey(
    "raw", enc.encode(sessionSecret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  const expectedSig = toBase64Url(new Uint8Array(await crypto.subtle.sign("HMAC", key, enc.encode(payloadB64))));
  if (!timingSafeEqualStr(sigB64, expectedSig)) return null;
  try {
    const payload = JSON.parse(dec.decode(fromBase64Url(payloadB64)));
    if (!payload.exp || Date.now() > payload.exp) return null;
    return payload;
  } catch {
    return null;
  }
}

// --- Default Initial State Factory ---
export function createDefaultState() {
  const today = new Date().toISOString().slice(0, 10);
  const month = today.slice(0, 7);
  return {
    admin: {
      username: "admin",
      passwordHash: "",
      totpSecret: "",
      sessionVersion: 1,
      failedLogins: 0,
      lockedUntil: 0
    },
    secrets: {
      tomtomApiKeyEnc: "",
      tomtomKeyMasked: "",
      tomtomKeyUpdatedAt: null,
      googlePlacesApiKeyEnc: "",
      googlePlacesKeyMasked: "",
      googlePlacesKeyUpdatedAt: null
    },
    limits: {
      dailyNonTileCap: 2000,
      monthlyNonTileCap: 20000,
      dailyTileCap: 40000,
      monthlyTileCap: 200000,
      perUserPerMinute: 45
    },
    usage: {
      dayKey: today,
      monthKey: month,
      dailyNonTile: 0,
      monthlyNonTile: 0,
      dailyTiles: 0,
      monthlyTiles: 0,
      cacheHits: 0,
      byService: { traffic: 0, routing: 0, search: 0, nearby: 0, tiles: 0 },
      alertsSentThresholds: []
    },
    features: {
      liveTrafficEnabled: true,
      orbisRoutingEnabled: true,
      orbisSearchEnabled: true,
      satelliteEnabled: true,
      offlineMapsEnabled: true,
      maintenanceMode: false,
      maintenanceMessageTr: "ODAQ MAPS sistem bakımı yapılmaktadır. Çevrim dışı haritalar ve temel GPS kullanılabilir.",
      maintenanceMessageEn: "ODAQ MAPS is undergoing maintenance. Offline maps and basic GPS remain available."
    },
    release: {
      versionCode: 30001,
      versionName: "3.0.1",
      apkUrl: "https://github.com/DesignEmin/odaq-maps/releases/download/v3.0.1/ODAQ-Maps-v3.0.1-release.apk",
      sizeLabel: "50.4 MB",
      sha256: "022188f6dc869793fa192b8dd0768ed0c9214590301c4b9346c28f8ac7ef4954",
      releaseDate: today,
      minAndroidSdk: 26,
      releaseNotesTr: "v3.0.1: 1,90 Milyon Türkiye İşletme İndeksi, 120 sonuç kesme düzeltmesi, il/ilçe akıllı parça seçimi, Kazan ↔ Kahramankazan eşleşmesi ve sunucu taraflı Google Places/TomTom proxy.",
      releaseNotesEn: "v3.0.1: 1.90M Türkiye Business Index, full-shard scan fix, business-first shard selection, Kazan ↔ Kahramankazan matching, and server-side Google Places/TomTom proxy."
    },
    stats: {
      totalDownloads: 0,
      downloadsByVersion: {},
      dailyActiveDevices: [],
      monthlyActiveDevices: [],
      deviceTypes: { phone: 0, tablet: 0, unknown: 0 }
    },
    alerts: [],
    errorLogs: []
  };
}

// --- In-Memory Short-TTL Cache & Per-Device Rate Limiter ---
const responseCache = new Map();
const rateWindows = new Map();

function getCached(key) {
  const entry = responseCache.get(key);
  if (!entry) return null;
  if (Date.now() > entry.expiresAt) {
    responseCache.delete(key);
    return null;
  }
  return entry;
}

function setCached(key, data, contentType, ttlMs) {
  if (responseCache.size > 800) {
    const firstKey = responseCache.keys().next().value;
    responseCache.delete(firstKey);
  }
  const now = Date.now();
  responseCache.set(key, { data, contentType, cachedAt: now, expiresAt: now + ttlMs });
}

function checkRateLimit(clientKey, maxPerMinute) {
  const now = Date.now();
  const windowMs = 60_000;
  let arr = rateWindows.get(clientKey) || [];
  arr = arr.filter(ts => now - ts < windowMs);
  if (arr.length >= maxPerMinute) {
    rateWindows.set(clientKey, arr);
    return false;
  }
  arr.push(now);
  rateWindows.set(clientKey, arr);
  return true;
}

function rollUsagePeriods(state) {
  const today = new Date().toISOString().slice(0, 10);
  const month = today.slice(0, 7);
  let changed = false;
  if (state.usage.dayKey !== today) {
    state.usage.dayKey = today;
    state.usage.dailyNonTile = 0;
    state.usage.dailyTiles = 0;
    state.usage.alertsSentThresholds = [];
    state.stats.dailyActiveDevices = [];
    changed = true;
  }
  if (state.usage.monthKey !== month) {
    state.usage.monthKey = month;
    state.usage.monthlyNonTile = 0;
    state.usage.monthlyTiles = 0;
    state.stats.monthlyActiveDevices = [];
    changed = true;
  }
  return changed;
}

function pushAlert(state, severity, code, messageTr, messageEn) {
  state.alerts.unshift({
    id: `al_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
    severity,
    code,
    messageTr,
    messageEn,
    timestamp: new Date().toISOString()
  });
  if (state.alerts.length > 60) state.alerts.length = 60;
}

function pushErrorLog(state, service, statusCode, message) {
  state.errorLogs.unshift({
    id: `err_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
    service,
    statusCode,
    message: String(message || "").slice(0, 260),
    timestamp: new Date().toISOString()
  });
  if (state.errorLogs.length > 100) state.errorLogs.length = 100;
}

function recordQuotaUsage(state, isTile, serviceName) {
  rollUsagePeriods(state);
  if (isTile) {
    state.usage.dailyTiles++;
    state.usage.monthlyTiles++;
  } else {
    state.usage.dailyNonTile++;
    state.usage.monthlyNonTile++;
  }
  state.usage.byService[serviceName] = (state.usage.byService[serviceName] || 0) + 1;

  // Compute highest quota utilization across daily & monthly caps
  const ratios = [
    state.usage.dailyNonTile / Math.max(1, state.limits.dailyNonTileCap),
    state.usage.monthlyNonTile / Math.max(1, state.limits.monthlyNonTileCap),
    state.usage.dailyTiles / Math.max(1, state.limits.dailyTileCap),
    state.usage.monthlyTiles / Math.max(1, state.limits.monthlyTileCap)
  ];
  const pct = Math.round(Math.max(...ratios) * 100);

  for (const threshold of [50, 75, 90, 100]) {
    if (pct >= threshold && !state.usage.alertsSentThresholds.includes(threshold)) {
      state.usage.alertsSentThresholds.push(threshold);
      const sev = threshold >= 90 ? "critical" : threshold >= 75 ? "warning" : "info";
      pushAlert(
        state,
        sev,
        `QUOTA_${threshold}`,
        `Ücretsiz TomTom API kotası %${threshold} seviyesine ulaştı. Ücretli kullanıma otomatik geçiş kapalıdır.`,
        `Free TomTom API quota reached ${threshold}%. Auto-upgrade to paid billing is disabled.`
      );
    }
  }
}

function hasQuota(state, isTile) {
  rollUsagePeriods(state);
  if (isTile) {
    return state.usage.dailyTiles < state.limits.dailyTileCap &&
      state.usage.monthlyTiles < state.limits.monthlyTileCap;
  }
  return state.usage.dailyNonTile < state.limits.dailyNonTileCap &&
    state.usage.monthlyNonTile < state.limits.monthlyNonTileCap;
}

function nextResetTimes() {
  const now = new Date();
  const nextDay = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + 1, 0, 0, 0));
  const nextMonth = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() + 1, 1, 0, 0, 0));
  return {
    dailyResetUtc: nextDay.toISOString(),
    monthlyResetUtc: nextMonth.toISOString()
  };
}

function corsHeaders(origin, allowedOrigins) {
  const allow = !allowedOrigins || allowedOrigins === "*"
    ? (origin || "*")
    : (allowedOrigins.split(",").map(s => s.trim()).includes(origin) ? origin : allowedOrigins.split(",")[0].trim());
  return {
    "Access-Control-Allow-Origin": allow,
    "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization, X-ODAQ-Device-ID, X-ODAQ-Device-Type",
    "Access-Control-Allow-Credentials": "true",
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Referrer-Policy": "no-referrer"
  };
}

function jsonResp(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...extraHeaders }
  });
}

function getBearerOrCookieToken(request) {
  const auth = request.headers.get("Authorization") || "";
  if (auth.startsWith("Bearer ")) return auth.slice(7).trim();
  const cookie = request.headers.get("Cookie") || "";
  const match = cookie.match(/odaq_admin_session=([^;]+)/);
  return match ? match[1] : null;
}

async function trackAnonymousDevice(state, request) {
  const rawDev = request.headers.get("X-ODAQ-Device-ID");
  if (!rawDev) return false;
  const salt = state.usage.monthKey;
  const anonHash = (await sha256Hex(`${rawDev}:${salt}`)).slice(0, 16);
  let dirty = false;
  if (!state.stats.dailyActiveDevices.includes(anonHash)) {
    state.stats.dailyActiveDevices.push(anonHash);
    if (state.stats.dailyActiveDevices.length > 5000) state.stats.dailyActiveDevices.shift();
    dirty = true;
  }
  if (!state.stats.monthlyActiveDevices.includes(anonHash)) {
    state.stats.monthlyActiveDevices.push(anonHash);
    if (state.stats.monthlyActiveDevices.length > 20000) state.stats.monthlyActiveDevices.shift();
    const dtype = (request.headers.get("X-ODAQ-Device-Type") || "unknown").toLowerCase();
    if (dtype === "phone" || dtype === "tablet") {
      state.stats.deviceTypes[dtype] = (state.stats.deviceTypes[dtype] || 0) + 1;
    } else {
      state.stats.deviceTypes.unknown = (state.stats.deviceTypes.unknown || 0) + 1;
    }
    dirty = true;
  }
  return dirty;
}

// --- Upstream TomTom Orbis Maps Helpers (with graceful fallback to Classic v1/v2/v4 if Orbis preview differs) ---
async function fetchTomTomWithFallback(urls, apiKey, acceptBinary = false) {
  let lastError = null;
  for (const url of urls) {
    try {
      const sep = url.includes("?") ? "&" : "?";
      const fullUrl = `${url}${sep}key=${encodeURIComponent(apiKey)}`;
      const res = await fetch(fullUrl, {
        headers: {
          "TomTom-Api-Key": apiKey,
          "Accept": acceptBinary ? "image/png,*/*" : "application/json",
          "User-Agent": "ODAQMaps-Proxy/3.0.0"
        }
      });
      if (res.ok) {
        return {
          ok: true,
          status: res.status,
          contentType: res.headers.get("content-type") || (acceptBinary ? "image/png" : "application/json"),
          body: acceptBinary ? await res.arrayBuffer() : await res.text(),
          endpointUsed: url.replace(/\?.*$/, "")
        };
      }
      lastError = { status: res.status, text: (await res.text()).slice(0, 220), url };
      if (res.status === 401 || res.status === 403 || res.status === 429) {
        return { ok: false, status: res.status, error: lastError.text, endpointUsed: url };
      }
    } catch (err) {
      lastError = { status: 502, text: String(err.message || err), url };
    }
  }
  return { ok: false, status: lastError?.status || 502, error: lastError?.text || "Upstream unavailable" };
}

// --- Optional Google Places API (New) Helper (strictly server-side, free-quota capped) ---
async function fetchGooglePlacesTextSearch(query, lat, lon, lang, limit, apiKey) {
  try {
    const body = {
      textQuery: query,
      languageCode: (lang || "tr-TR").split("-")[0],
      regionCode: "TR",
      pageSize: Math.min(20, Math.max(1, Number(limit) || 12))
    };
    if (lat && lon && Number.isFinite(Number(lat)) && Number.isFinite(Number(lon))) {
      body.locationBias = {
        circle: {
          center: { latitude: Number(lat), longitude: Number(lon) },
          radius: 35000.0
        }
      };
    }
    const res = await fetch("https://places.googleapis.com/v1/places:searchText", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Goog-Api-Key": apiKey,
        "X-Goog-FieldMask": "places.id,places.displayName,places.formattedAddress,places.location,places.primaryTypeDisplayName,places.internationalPhoneNumber,places.websiteUri"
      },
      body: JSON.stringify(body)
    });
    if (!res.ok) {
      return { ok: false, status: res.status, error: (await res.text()).slice(0, 220), results: [] };
    }
    const data = await res.json();
    const places = Array.isArray(data.places) ? data.places : [];
    const results = places.map(p => ({
      id: `gp_${p.id || ""}`,
      type: "POI",
      position: {
        lat: p.location?.latitude,
        lon: p.location?.longitude
      },
      poi: {
        name: p.displayName?.text || "",
        phone: p.internationalPhoneNumber || undefined,
        url: p.websiteUri || undefined,
        categories: p.primaryTypeDisplayName?.text ? [p.primaryTypeDisplayName.text] : []
      },
      address: {
        freeformAddress: p.formattedAddress || ""
      }
    })).filter(r => Number.isFinite(r.position.lat) && Number.isFinite(r.position.lon) && r.poi.name);
    return { ok: true, status: 200, results };
  } catch (err) {
    return { ok: false, status: 502, error: String(err.message || err), results: [] };
  }
}

// --- Main HTTP Request Handler ---
export async function handleOdaqRequest(request, env, storage) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const origin = request.headers.get("Origin") || "";
  const cors = corsHeaders(origin, env.ALLOWED_ORIGINS || "*");

  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: cors });
  }

  const masterSecret = env.MASTER_ENCRYPTION_KEY || "odaq-dev-master-key-change-in-prod-32b";
  const sessionSecret = env.SESSION_SECRET || "odaq-dev-session-secret-change-in-prod";

  const state = await storage.load();
  let stateDirty = rollUsagePeriods(state);

  // Bootstrap initial admin credentials from env on first boot
  if (!state.admin.passwordHash) {
    const initUser = env.ADMIN_USERNAME || "odaq_owner";
    const initPass = env.ADMIN_INITIAL_PASSWORD || "OdaqAdmin2026!";
    const initTotp = env.ADMIN_TOTP_SECRET || base32Encode(crypto.getRandomValues(new Uint8Array(20)));
    state.admin.username = initUser;
    state.admin.passwordHash = await hashPassword(initPass);
    state.admin.totpSecret = initTotp;
    if (env.INITIAL_TOMTOM_API_KEY) {
      state.secrets.tomtomApiKeyEnc = await encryptSecret(env.INITIAL_TOMTOM_API_KEY, masterSecret);
      state.secrets.tomtomKeyMasked = maskApiKey(env.INITIAL_TOMTOM_API_KEY);
      state.secrets.tomtomKeyUpdatedAt = new Date().toISOString();
    }
    if (env.INITIAL_GOOGLE_PLACES_API_KEY) {
      state.secrets.googlePlacesApiKeyEnc = await encryptSecret(env.INITIAL_GOOGLE_PLACES_API_KEY, masterSecret);
      state.secrets.googlePlacesKeyMasked = maskApiKey(env.INITIAL_GOOGLE_PLACES_API_KEY);
      state.secrets.googlePlacesKeyUpdatedAt = new Date().toISOString();
    }
    stateDirty = true;
  }

  const clientIp = request.headers.get("CF-Connecting-IP") || request.headers.get("X-Forwarded-For") || "local";
  const deviceId = request.headers.get("X-ODAQ-Device-ID") || clientIp;

  try {
    // =========================================================================
    // 1. PUBLIC CLIENT APP ENDPOINTS (/v1/*) — ZERO SECRETS, ZERO ADMIN DATA
    // =========================================================================

    if (path === "/v1/health" && request.method === "GET") {
      return jsonResp({ status: "ok", service: "ODAQ MAPS API Proxy", version: "3.0.0", time: new Date().toISOString() }, 200, cors);
    }

    if (path === "/v1/config" && request.method === "GET") {
      if (await trackAnonymousDevice(state, request)) stateDirty = true;
      const hasTomTom = Boolean(state.secrets.tomtomApiKeyEnc);
      const hasGooglePlaces = Boolean(state.secrets.googlePlacesApiKeyEnc);
      const quotaOk = hasQuota(state, false);
      const tileQuotaOk = hasQuota(state, true);
      if (stateDirty) await storage.save(state);
      return jsonResp({
        maintenanceMode: state.features.maintenanceMode,
        maintenanceMessageTr: state.features.maintenanceMessageTr,
        maintenanceMessageEn: state.features.maintenanceMessageEn,
        features: {
          liveTraffic: state.features.liveTrafficEnabled && hasTomTom && quotaOk,
          liveTrafficTiles: state.features.liveTrafficEnabled && hasTomTom && tileQuotaOk,
          orbisRouting: state.features.orbisRoutingEnabled && hasTomTom && quotaOk,
          orbisSearch: state.features.orbisSearchEnabled && (hasTomTom || hasGooglePlaces) && quotaOk,
          satellite: state.features.satelliteEnabled,
          offlineMaps: state.features.offlineMapsEnabled
        },
        trafficStatus: !state.features.liveTrafficEnabled
          ? "DISABLED"
          : !hasTomTom
            ? "UNCONFIGURED"
            : !quotaOk
              ? "QUOTA_EXCEEDED"
              : "ACTIVE",
        release: {
          versionCode: state.release.versionCode,
          versionName: state.release.versionName,
          apkUrl: state.release.apkUrl,
          sizeLabel: state.release.sizeLabel,
          sha256: state.release.sha256,
          releaseDate: state.release.releaseDate,
          minAndroidSdk: state.release.minAndroidSdk,
          releaseNotesTr: state.release.releaseNotesTr,
          releaseNotesEn: state.release.releaseNotesEn
        }
      }, 200, cors);
    }

    if (path === "/v1/download" && request.method === "GET") {
      const ver = state.release.versionName || "3.0.1";
      state.stats.totalDownloads++;
      state.stats.downloadsByVersion[ver] = (state.stats.downloadsByVersion[ver] || 0) + 1;
      await storage.save(state);
      return Response.redirect(state.release.apkUrl, 302);
    }

    // Rate-limit all proxied TomTom Orbis & Google Places endpoints
    if (path.startsWith("/v1/orbis/")) {
      if (await trackAnonymousDevice(state, request)) stateDirty = true;

      if (state.features.maintenanceMode) {
        if (stateDirty) await storage.save(state);
        return jsonResp({ error: "MAINTENANCE_MODE", message: state.features.maintenanceMessageTr }, 503, cors);
      }

      if (!checkRateLimit(`dev:${deviceId}`, state.limits.perUserPerMinute)) {
        pushAlert(state, "warning", "RATE_LIMIT", `Cihaz/IP istek sınırı aşıldı (${clientIp}).`, `Per-client rate limit exceeded (${clientIp}).`);
        await storage.save(state);
        return jsonResp({ error: "RATE_LIMITED", message: "Too many requests" }, 429, cors);
      }

      const isSearchRoute = path === "/v1/orbis/search";
      if (!state.secrets.tomtomApiKeyEnc && !(isSearchRoute && state.secrets.googlePlacesApiKeyEnc)) {
        if (stateDirty) await storage.save(state);
        return jsonResp({ error: "TOMTOM_NOT_CONFIGURED", fallback: true }, 503, cors);
      }

      const apiKey = state.secrets.tomtomApiKeyEnc
        ? await decryptSecret(state.secrets.tomtomApiKeyEnc, masterSecret)
        : "";
      const googlePlacesKey = state.secrets.googlePlacesApiKeyEnc
        ? await decryptSecret(state.secrets.googlePlacesApiKeyEnc, masterSecret)
        : "";

      // 1a. TomTom Orbis Traffic Flow Tiles (/v1/orbis/traffic/tile/{z}/{x}/{y}.png)
      const tileMatch = path.match(/^\/v1\/orbis\/traffic\/tile\/(\d+)\/(\d+)\/(\d+)\.png$/);
      if (tileMatch && request.method === "GET") {
        if (!state.features.liveTrafficEnabled) return jsonResp({ error: "FEATURE_DISABLED" }, 503, cors);
        const [, z, x, y] = tileMatch;
        const style = url.searchParams.get("style") || "relative0";
        const cacheKey = `tile:${style}:${z}:${x}:${y}`;
        const cached = getCached(cacheKey);
        if (cached) {
          state.usage.cacheHits++;
          if (stateDirty) await storage.save(state);
          return new Response(cached.data, {
            status: 200,
            headers: { ...cors, "Content-Type": cached.contentType, "Cache-Control": "public, max-age=90", "X-ODAQ-Cache": "HIT" }
          });
        }
        if (!hasQuota(state, true)) {
          await storage.save(state);
          return jsonResp({ error: "QUOTA_EXCEEDED", fallback: true }, 429, cors);
        }
        const up = await fetchTomTomWithFallback([
          `https://api.tomtom.com/maps/orbis/traffic/flow/raster/tile/${z}/${x}/${y}?apiVersion=2&style=${encodeURIComponent(style)}&tileSize=256`,
          `https://api.tomtom.com/traffic/map/4/tile/flow/${encodeURIComponent(style)}/${z}/${x}/${y}.png?tileSize=256&thickness=5`
        ], apiKey, true);
        recordQuotaUsage(state, true, "tiles");
        if (!up.ok) {
          pushErrorLog(state, "traffic_tiles", up.status, up.error);
          await storage.save(state);
          return jsonResp({ error: "UPSTREAM_ERROR", status: up.status, fallback: true }, up.status === 429 ? 429 : 502, cors);
        }
        setCached(cacheKey, up.body, up.contentType, 90_000);
        await storage.save(state);
        return new Response(up.body, {
          status: 200,
          headers: { ...cors, "Content-Type": up.contentType, "Cache-Control": "public, max-age=90", "X-ODAQ-Cache": "MISS" }
        });
      }

      // 1b. TomTom Orbis Traffic Incidents (/v1/orbis/traffic/incidents)
      if (path === "/v1/orbis/traffic/incidents" && request.method === "GET") {
        if (!state.features.liveTrafficEnabled) return jsonResp({ error: "FEATURE_DISABLED", fallback: true }, 503, cors);
        const bbox = url.searchParams.get("bbox") || "";
        const lang = url.searchParams.get("lang") || "tr-TR";
        if (!bbox) return jsonResp({ error: "MISSING_BBOX" }, 400, cors);

        // Quantize bbox to improve compliant 2-minute cache hit ratio
        const parts = bbox.split(",").map(Number);
        if (parts.length !== 4 || parts.some(Number.isNaN)) return jsonResp({ error: "INVALID_BBOX" }, 400, cors);
        const qBbox = parts.map((v, i) => (i < 2 ? Math.floor(v * 20) / 20 : Math.ceil(v * 20) / 20).toFixed(2)).join(",");
        const cacheKey = `inc:${qBbox}:${lang}`;
        const cached = getCached(cacheKey);
        if (cached) {
          state.usage.cacheHits++;
          if (stateDirty) await storage.save(state);
          return new Response(cached.data, {
            status: 200,
            headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "HIT", "X-ODAQ-Updated-At": String(cached.cachedAt) }
          });
        }
        if (!hasQuota(state, false)) {
          await storage.save(state);
          return jsonResp({ error: "QUOTA_EXCEEDED", fallback: true }, 429, cors);
        }
        const fields = encodeURIComponent("{incidents{type,geometry{type,coordinates},properties{id,iconCategory,magnitudeOfDelay,events{description},from,to,delay,roadNumbers}}}");
        const up = await fetchTomTomWithFallback([
          `https://api.tomtom.com/maps/orbis/traffic/incidentDetails?apiVersion=1&bbox=${encodeURIComponent(qBbox)}&fields=${fields}&language=${encodeURIComponent(lang)}&timeValidityFilter=present`,
          `https://api.tomtom.com/traffic/services/5/incidentDetails?bbox=${encodeURIComponent(qBbox)}&fields=${fields}&language=${encodeURIComponent(lang)}&timeValidityFilter=present`
        ], apiKey, false);
        recordQuotaUsage(state, false, "traffic");
        if (!up.ok) {
          pushErrorLog(state, "traffic_incidents", up.status, up.error);
          await storage.save(state);
          return jsonResp({ error: "UPSTREAM_ERROR", status: up.status, fallback: true }, up.status === 429 ? 429 : 502, cors);
        }
        const now = Date.now();
        setCached(cacheKey, up.body, "application/json", 120_000);
        await storage.save(state);
        return new Response(up.body, {
          status: 200,
          headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "MISS", "X-ODAQ-Updated-At": String(now) }
        });
      }

      // 1c. TomTom Orbis Traffic-Aware Routing (/v1/orbis/route)
      if (path === "/v1/orbis/route" && request.method === "GET") {
        if (!state.features.orbisRoutingEnabled) return jsonResp({ error: "FEATURE_DISABLED", fallback: true }, 503, cors);
        const locations = url.searchParams.get("locations") || "";
        const mode = url.searchParams.get("mode") || "car";
        const lang = url.searchParams.get("lang") || "tr-TR";
        const avoidTolls = url.searchParams.get("avoidTolls") === "true";
        const avoidHighways = url.searchParams.get("avoidHighways") === "true";
        const avoidFerries = url.searchParams.get("avoidFerries") === "true";
        if (!locations.includes(":")) return jsonResp({ error: "INVALID_LOCATIONS" }, 400, cors);

        const cacheKey = `route:${locations}:${mode}:${lang}:${avoidTolls}:${avoidHighways}:${avoidFerries}`;
        const cached = getCached(cacheKey);
        if (cached) {
          state.usage.cacheHits++;
          if (stateDirty) await storage.save(state);
          return new Response(cached.data, {
            status: 200,
            headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "HIT" }
          });
        }
        if (!hasQuota(state, false)) {
          await storage.save(state);
          return jsonResp({ error: "QUOTA_EXCEEDED", fallback: true }, 429, cors);
        }

        const avoidParams = [
          avoidTolls ? "&avoid=tollRoads" : "",
          avoidHighways ? "&avoid=motorways" : "",
          avoidFerries ? "&avoid=ferries" : ""
        ].join("");
        const commonParams = `traffic=true&travelMode=${encodeURIComponent(mode)}&routeType=fastest&maxAlternatives=2&instructionsType=text&language=${encodeURIComponent(lang)}&sectionType=traffic&sectionType=tollRoad&sectionType=ferry&computeTravelTimeFor=all${avoidParams}`;

        const up = await fetchTomTomWithFallback([
          `https://api.tomtom.com/maps/orbis/routing/calculateRoute/${locations}/json?apiVersion=2&${commonParams}`,
          `https://api.tomtom.com/routing/1/calculateRoute/${locations}/json?${commonParams}`
        ], apiKey, false);
        recordQuotaUsage(state, false, "routing");
        if (!up.ok) {
          pushErrorLog(state, "routing", up.status, up.error);
          await storage.save(state);
          return jsonResp({ error: "UPSTREAM_ERROR", status: up.status, fallback: true }, up.status === 429 ? 429 : 502, cors);
        }
        setCached(cacheKey, up.body, "application/json", 60_000);
        await storage.save(state);
        return new Response(up.body, {
          status: 200,
          headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "MISS" }
        });
      }

      // 1d. TomTom Orbis Places / Fuzzy Search (/v1/orbis/search)
      if (path === "/v1/orbis/search" && request.method === "GET") {
        if (!state.features.orbisSearchEnabled) return jsonResp({ error: "FEATURE_DISABLED", fallback: true }, 503, cors);
        const q = (url.searchParams.get("q") || "").trim();
        const lat = url.searchParams.get("lat") || "";
        const lon = url.searchParams.get("lon") || "";
        const lang = url.searchParams.get("lang") || "tr-TR";
        const limit = url.searchParams.get("limit") || "10";
        if (q.length < 2) return jsonResp({ results: [] }, 200, cors);

        const qLat = lat ? Number(lat).toFixed(2) : "";
        const qLon = lon ? Number(lon).toFixed(2) : "";
        const cacheKey = `search:${q.toLowerCase()}:${qLat}:${qLon}:${lang}`;
        const cached = getCached(cacheKey);
        if (cached) {
          state.usage.cacheHits++;
          if (stateDirty) await storage.save(state);
          return new Response(cached.data, {
            status: 200,
            headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "HIT" }
          });
        }
        if (!hasQuota(state, false)) {
          await storage.save(state);
          return jsonResp({ error: "QUOTA_EXCEEDED", fallback: true }, 429, cors);
        }
        const mergedResults = [];
        let lastErr = null;
        if (googlePlacesKey) {
          const gp = await fetchGooglePlacesTextSearch(q, lat, lon, lang, limit, googlePlacesKey);
          recordQuotaUsage(state, false, "search");
          if (gp.ok) {
            mergedResults.push(...gp.results);
          } else {
            lastErr = gp;
            pushErrorLog(state, "google_places_search", gp.status, gp.error);
          }
        }
        if (apiKey) {
          const inTr = (!lat || !lon) || (Number(lat) >= 35.5 && Number(lat) <= 42.5 && Number(lon) >= 25.5 && Number(lon) <= 45.0);
          const geo = (lat && lon) ? `&lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}` : "";
          const countryBias = inTr ? "&countrySet=TR" : "";
          const encQ = encodeURIComponent(q);
          const up = await fetchTomTomWithFallback([
            `https://api.tomtom.com/maps/orbis/places/search/${encQ}.json?apiVersion=1&typeahead=true&limit=${limit}&language=${encodeURIComponent(lang)}${geo}${countryBias}`,
            `https://api.tomtom.com/search/2/search/${encQ}.json?typeahead=true&limit=${limit}&maxFuzzyLevel=3&idxSet=POI,PAD,Addr,Str,Geo&language=${encodeURIComponent(lang)}${geo}${countryBias}`
          ], apiKey, false);
          recordQuotaUsage(state, false, "search");
          if (up.ok) {
            try {
              const parsed = JSON.parse(up.body);
              if (Array.isArray(parsed.results)) mergedResults.push(...parsed.results);
            } catch {}
          } else {
            lastErr = up;
            pushErrorLog(state, "search", up.status, up.error);
          }
        }
        if (mergedResults.length === 0 && lastErr && !lastErr.ok) {
          await storage.save(state);
          return jsonResp({ error: "UPSTREAM_ERROR", status: lastErr.status, fallback: true }, lastErr.status === 429 ? 429 : 502, cors);
        }
        const outJson = JSON.stringify({ results: mergedResults });
        setCached(cacheKey, outJson, "application/json", 300_000);
        await storage.save(state);
        return new Response(outJson, {
          status: 200,
          headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "MISS" }
        });
      }

      // 1e. TomTom Orbis Nearby Category Search (/v1/orbis/nearby)
      if (path === "/v1/orbis/nearby" && request.method === "GET") {
        if (!state.features.orbisSearchEnabled) return jsonResp({ error: "FEATURE_DISABLED", fallback: true }, 503, cors);
        const category = (url.searchParams.get("category") || "restaurant").trim();
        const lat = url.searchParams.get("lat") || "";
        const lon = url.searchParams.get("lon") || "";
        const radius = url.searchParams.get("radius") || "3000";
        const lang = url.searchParams.get("lang") || "tr-TR";
        if (!lat || !lon) return jsonResp({ error: "MISSING_COORDS" }, 400, cors);

        const cacheKey = `nearby:${category}:${Number(lat).toFixed(2)}:${Number(lon).toFixed(2)}:${lang}`;
        const cached = getCached(cacheKey);
        if (cached) {
          state.usage.cacheHits++;
          if (stateDirty) await storage.save(state);
          return new Response(cached.data, {
            status: 200,
            headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "HIT" }
          });
        }
        if (!hasQuota(state, false)) {
          await storage.save(state);
          return jsonResp({ error: "QUOTA_EXCEEDED", fallback: true }, 429, cors);
        }
        const encCat = encodeURIComponent(category);
        const up = await fetchTomTomWithFallback([
          `https://api.tomtom.com/maps/orbis/places/categorySearch/${encCat}.json?apiVersion=1&lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}&radius=${encodeURIComponent(radius)}&limit=15&language=${encodeURIComponent(lang)}`,
          `https://api.tomtom.com/search/2/categorySearch/${encCat}.json?lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}&radius=${encodeURIComponent(radius)}&limit=15&language=${encodeURIComponent(lang)}`
        ], apiKey, false);
        recordQuotaUsage(state, false, "nearby");
        if (!up.ok) {
          pushErrorLog(state, "nearby", up.status, up.error);
          await storage.save(state);
          return jsonResp({ error: "UPSTREAM_ERROR", status: up.status, fallback: true }, up.status === 429 ? 429 : 502, cors);
        }
        setCached(cacheKey, up.body, "application/json", 300_000);
        await storage.save(state);
        return new Response(up.body, {
          status: 200,
          headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "X-ODAQ-Cache": "MISS" }
        });
      }
    }

    // =========================================================================
    // 2. ODAQ ADMIN AUTHENTICATION (/admin/auth/*)
    // =========================================================================

    if (path === "/admin/auth/login" && request.method === "POST") {
      if (state.admin.lockedUntil && Date.now() < state.admin.lockedUntil) {
        const waitSec = Math.ceil((state.admin.lockedUntil - Date.now()) / 1000);
        return jsonResp({ error: "ACCOUNT_LOCKED", retryAfterSeconds: waitSec }, 429, cors);
      }
      const body = await request.json().catch(() => ({}));
      const userOk = timingSafeEqualStr(String(body.username || ""), state.admin.username);
      const passOk = await verifyPassword(String(body.password || ""), state.admin.passwordHash);
      const totpOk = await verifyTotp(state.admin.totpSecret, body.totpCode);

      if (!userOk || !passOk || !totpOk) {
        state.admin.failedLogins++;
        pushAlert(
          state,
          "critical",
          "UNAUTHORIZED_ADMIN_LOGIN",
          `Başarısız yönetici giriş denemesi (${clientIp}) — ${!totpOk && userOk && passOk ? "2FA kodu hatalı" : "kimlik bilgisi hatalı"}.`,
          `Failed admin login attempt from ${clientIp}.`
        );
        if (state.admin.failedLogins >= 5) {
          state.admin.lockedUntil = Date.now() + 15 * 60 * 1000;
          state.admin.failedLogins = 0;
        }
        await storage.save(state);
        return jsonResp({ error: "INVALID_CREDENTIALS_OR_2FA" }, 401, cors);
      }

      state.admin.failedLogins = 0;
      state.admin.lockedUntil = 0;
      const exp = Date.now() + 2 * 60 * 60 * 1000; // 2 hours
      const token = await signSessionToken({
        sub: state.admin.username,
        role: "owner",
        sv: state.admin.sessionVersion,
        exp
      }, sessionSecret);
      await storage.save(state);

      return jsonResp({
        ok: true,
        token,
        expiresAt: new Date(exp).toISOString(),
        username: state.admin.username
      }, 200, {
        ...cors,
        "Set-Cookie": `odaq_admin_session=${token}; HttpOnly; Secure; SameSite=Strict; Path=/; Max-Age=7200`
      });
    }

    // =========================================================================
    // 3. PROTECTED ODAQ ADMIN ENDPOINTS (/admin/*) — STRICT SERVER-SIDE AUTH
    // =========================================================================

    if (path.startsWith("/admin/")) {
      const token = getBearerOrCookieToken(request);
      const session = await verifySessionToken(token, sessionSecret);
      if (!session || session.role !== "owner" || session.sv !== state.admin.sessionVersion) {
        pushAlert(
          state,
          "warning",
          "UNAUTHORIZED_ADMIN_API",
          `Yetkisiz yönetici API erişimi engellendi: ${path} (${clientIp})`,
          `Blocked unauthorized admin API access: ${path} (${clientIp})`
        );
        await storage.save(state);
        return jsonResp({ error: "UNAUTHORIZED" }, 401, cors);
      }

      if (path === "/admin/auth/logout" && request.method === "POST") {
        state.admin.sessionVersion++;
        await storage.save(state);
        return jsonResp({ ok: true }, 200, {
          ...cors,
          "Set-Cookie": "odaq_admin_session=; HttpOnly; Secure; SameSite=Strict; Path=/; Max-Age=0"
        });
      }

      if (path === "/admin/overview" && request.method === "GET") {
        const resets = nextResetTimes();
        const dailyNonTileRemaining = Math.max(0, state.limits.dailyNonTileCap - state.usage.dailyNonTile);
        const monthlyNonTileRemaining = Math.max(0, state.limits.monthlyNonTileCap - state.usage.monthlyNonTile);
        const dailyTilesRemaining = Math.max(0, state.limits.dailyTileCap - state.usage.dailyTiles);
        const monthlyTilesRemaining = Math.max(0, state.limits.monthlyTileCap - state.usage.monthlyTiles);
        return jsonResp({
          admin: {
            username: state.admin.username,
            twoFactorEnabled: true,
            totpProvisioningUri: `otpauth://totp/ODAQ%20ADMIN:${encodeURIComponent(state.admin.username)}?secret=${state.admin.totpSecret}&issuer=ODAQ%20MAPS`
          },
          tomtom: {
            configured: Boolean(state.secrets.tomtomApiKeyEnc),
            maskedKey: state.secrets.tomtomKeyMasked || "",
            updatedAt: state.secrets.tomtomKeyUpdatedAt
          },
          googlePlaces: {
            configured: Boolean(state.secrets.googlePlacesApiKeyEnc),
            maskedKey: state.secrets.googlePlacesKeyMasked || "",
            updatedAt: state.secrets.googlePlacesKeyUpdatedAt
          },
          limits: state.limits,
          usage: {
            ...state.usage,
            dailyNonTileRemaining,
            monthlyNonTileRemaining,
            dailyTilesRemaining,
            monthlyTilesRemaining,
            dailyResetUtc: resets.dailyResetUtc,
            monthlyResetUtc: resets.monthlyResetUtc
          },
          features: state.features,
          release: state.release,
          stats: {
            totalDownloads: state.stats.totalDownloads,
            downloadsByVersion: state.stats.downloadsByVersion,
            dailyActiveDevices: state.stats.dailyActiveDevices.length,
            monthlyActiveDevices: state.stats.monthlyActiveDevices.length,
            deviceTypes: state.stats.deviceTypes
          },
          alerts: state.alerts,
          errorLogs: state.errorLogs
        }, 200, cors);
      }

      // Add or Replace TomTom API Key (encrypted immediately; active instantly for all users)
      if (path === "/admin/api-key" && request.method === "PUT") {
        const body = await request.json().catch(() => ({}));
        const rawKey = String(body.apiKey || "").trim();
        if (rawKey.length < 10) return jsonResp({ error: "INVALID_API_KEY_FORMAT" }, 400, cors);

        state.secrets.tomtomApiKeyEnc = await encryptSecret(rawKey, masterSecret);
        state.secrets.tomtomKeyMasked = maskApiKey(rawKey);
        state.secrets.tomtomKeyUpdatedAt = new Date().toISOString();
        responseCache.clear(); // Flush cache so new key takes effect immediately
        pushAlert(state, "info", "API_KEY_ROTATED", "TomTom API anahtarı güncellendi ve tüm kullanıcılar için anında etkinleştirildi.", "TomTom API key updated and immediately active for all clients.");
        await storage.save(state);
        return jsonResp({ ok: true, maskedKey: state.secrets.tomtomKeyMasked, updatedAt: state.secrets.tomtomKeyUpdatedAt }, 200, cors);
      }

      // Remove TomTom API Key
      if (path === "/admin/api-key" && request.method === "DELETE") {
        state.secrets.tomtomApiKeyEnc = "";
        state.secrets.tomtomKeyMasked = "";
        state.secrets.tomtomKeyUpdatedAt = new Date().toISOString();
        responseCache.clear();
        pushAlert(state, "warning", "API_KEY_REMOVED", "TomTom API anahtarı kaldırıldı. Uygulamalar açık kaynak yedek motorlarla çalışmaya devam eder.", "TomTom API key removed. Clients fall back to open-source routing.");
        await storage.save(state);
        return jsonResp({ ok: true }, 200, cors);
      }

      // Add or Replace Google Places API (New) Key (encrypted immediately; active instantly for all users)
      if (path === "/admin/google-places-key" && request.method === "PUT") {
        const body = await request.json().catch(() => ({}));
        const rawKey = String(body.apiKey || "").trim();
        if (rawKey.length < 10) return jsonResp({ error: "INVALID_API_KEY_FORMAT" }, 400, cors);

        state.secrets.googlePlacesApiKeyEnc = await encryptSecret(rawKey, masterSecret);
        state.secrets.googlePlacesKeyMasked = maskApiKey(rawKey);
        state.secrets.googlePlacesKeyUpdatedAt = new Date().toISOString();
        responseCache.clear();
        pushAlert(state, "info", "GOOGLE_PLACES_KEY_ROTATED", "Google Places API anahtarı güncellendi ve tüm kullanıcılar için anında etkinleştirildi.", "Google Places API key updated and immediately active for all clients.");
        await storage.save(state);
        return jsonResp({ ok: true, maskedKey: state.secrets.googlePlacesKeyMasked, updatedAt: state.secrets.googlePlacesKeyUpdatedAt }, 200, cors);
      }

      // Remove Google Places API Key
      if (path === "/admin/google-places-key" && request.method === "DELETE") {
        state.secrets.googlePlacesApiKeyEnc = "";
        state.secrets.googlePlacesKeyMasked = "";
        state.secrets.googlePlacesKeyUpdatedAt = new Date().toISOString();
        responseCache.clear();
        pushAlert(state, "warning", "GOOGLE_PLACES_KEY_REMOVED", "Google Places API anahtarı kaldırıldı. Uygulamalar Overture 1.9M + OSM + ArcGIS ile çalışmaya devam eder.", "Google Places API key removed.");
        await storage.save(state);
        return jsonResp({ ok: true }, 200, cors);
      }

      // Live Connection Test (TomTom Orbis + OpenFreeMap + Valhalla + Nominatim)
      if (path === "/admin/test-services" && request.method === "POST") {
        const results = {};
        const t0 = Date.now();
        // Test OpenFreeMap
        try {
          const r = await fetch("https://tiles.openfreemap.org/planet");
          results.openfreemap = { ok: r.ok, status: r.status, latencyMs: Date.now() - t0 };
        } catch (e) { results.openfreemap = { ok: false, error: String(e.message || e) }; }

        // Test Valhalla (Ankara route)
        const t1 = Date.now();
        try {
          const r = await fetch("https://valhalla1.openstreetmap.de/route", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
              locations: [{ lat: 39.92077, lon: 32.85411 }, { lat: 39.92505, lon: 32.83694 }],
              costing: "auto",
              directions_options: { units: "kilometers", language: "tr-TR" }
            })
          });
          results.valhalla = { ok: r.ok, status: r.status, latencyMs: Date.now() - t1 };
        } catch (e) { results.valhalla = { ok: false, error: String(e.message || e) }; }

        // Test TomTom Orbis (if configured)
        if (!state.secrets.tomtomApiKeyEnc) {
          results.tomtomOrbis = { ok: false, configured: false, message: "TomTom API anahtarı henüz eklenmemiş." };
        } else {
          const apiKey = await decryptSecret(state.secrets.tomtomApiKeyEnc, masterSecret);
          const t2 = Date.now();
          const ttRoute = await fetchTomTomWithFallback([
            "https://api.tomtom.com/maps/orbis/routing/calculateRoute/39.92077,32.85411:39.92505,32.83694/json?apiVersion=2&traffic=true&language=tr-TR",
            "https://api.tomtom.com/routing/1/calculateRoute/39.92077,32.85411:39.92505,32.83694/json?traffic=true&language=tr-TR"
          ], apiKey, false);
          results.tomtomOrbis = {
            ok: ttRoute.ok,
            configured: true,
            status: ttRoute.status,
            latencyMs: Date.now() - t2,
            endpointUsed: ttRoute.endpointUsed || "",
            error: ttRoute.ok ? null : ttRoute.error
          };
        }
        return jsonResp({ ok: true, checkedAt: new Date().toISOString(), services: results }, 200, cors);
      }

      // Update Feature Flags & Maintenance Mode
      if (path === "/admin/features" && request.method === "PUT") {
        const body = await request.json().catch(() => ({}));
        for (const k of ["liveTrafficEnabled", "orbisRoutingEnabled", "orbisSearchEnabled", "satelliteEnabled", "offlineMapsEnabled", "maintenanceMode"]) {
          if (typeof body[k] === "boolean") state.features[k] = body[k];
        }
        if (typeof body.maintenanceMessageTr === "string") state.features.maintenanceMessageTr = body.maintenanceMessageTr.slice(0, 300);
        if (typeof body.maintenanceMessageEn === "string") state.features.maintenanceMessageEn = body.maintenanceMessageEn.slice(0, 300);
        await storage.save(state);
        return jsonResp({ ok: true, features: state.features }, 200, cors);
      }

      // Update Quota & Rate Limits
      if (path === "/admin/limits" && request.method === "PUT") {
        const body = await request.json().catch(() => ({}));
        if (Number.isFinite(body.dailyNonTileCap)) state.limits.dailyNonTileCap = Math.max(50, Math.min(25000, Math.floor(body.dailyNonTileCap)));
        if (Number.isFinite(body.monthlyNonTileCap)) state.limits.monthlyNonTileCap = Math.max(500, Math.min(500000, Math.floor(body.monthlyNonTileCap)));
        if (Number.isFinite(body.dailyTileCap)) state.limits.dailyTileCap = Math.max(500, Math.min(200000, Math.floor(body.dailyTileCap)));
        if (Number.isFinite(body.monthlyTileCap)) state.limits.monthlyTileCap = Math.max(5000, Math.min(2000000, Math.floor(body.monthlyTileCap)));
        if (Number.isFinite(body.perUserPerMinute)) state.limits.perUserPerMinute = Math.max(5, Math.min(300, Math.floor(body.perUserPerMinute)));
        await storage.save(state);
        return jsonResp({ ok: true, limits: state.limits }, 200, cors);
      }

      // Update App Version & Release Manifest
      if (path === "/admin/release" && request.method === "PUT") {
        const body = await request.json().catch(() => ({}));
        if (Number.isFinite(body.versionCode)) state.release.versionCode = Math.floor(body.versionCode);
        if (typeof body.versionName === "string" && body.versionName.trim()) state.release.versionName = body.versionName.trim();
        if (typeof body.apkUrl === "string" && body.apkUrl.startsWith("https://")) state.release.apkUrl = body.apkUrl.trim();
        if (typeof body.sha256 === "string") state.release.sha256 = body.sha256.trim();
        if (typeof body.sizeLabel === "string") state.release.sizeLabel = body.sizeLabel.trim();
        if (typeof body.releaseNotesTr === "string") state.release.releaseNotesTr = body.releaseNotesTr.trim();
        if (typeof body.releaseNotesEn === "string") state.release.releaseNotesEn = body.releaseNotesEn.trim();
        state.release.releaseDate = new Date().toISOString().slice(0, 10);
        await storage.save(state);
        return jsonResp({ ok: true, release: state.release }, 200, cors);
      }

      // Rotate Admin Password (requires current password + valid 2FA)
      if (path === "/admin/security/password" && request.method === "PUT") {
        const body = await request.json().catch(() => ({}));
        const curOk = await verifyPassword(String(body.currentPassword || ""), state.admin.passwordHash);
        const totpOk = await verifyTotp(state.admin.totpSecret, body.totpCode);
        const nextPass = String(body.newPassword || "");
        if (!curOk || !totpOk) return jsonResp({ error: "INVALID_CURRENT_PASSWORD_OR_2FA" }, 401, cors);
        if (nextPass.length < 12) return jsonResp({ error: "PASSWORD_TOO_SHORT_MIN_12" }, 400, cors);
        state.admin.passwordHash = await hashPassword(nextPass);
        state.admin.sessionVersion++;
        pushAlert(state, "info", "PASSWORD_CHANGED", "Yönetici şifresi değiştirildi ve eski oturumlar sonlandırıldı.", "Admin password rotated and previous sessions invalidated.");
        await storage.save(state);
        return jsonResp({ ok: true }, 200, cors);
      }

      if (path === "/admin/logs" && request.method === "DELETE") {
        state.errorLogs = [];
        state.alerts = [];
        await storage.save(state);
        return jsonResp({ ok: true }, 200, cors);
      }

      return jsonResp({ error: "NOT_FOUND" }, 404, cors);
    }

    if (stateDirty) await storage.save(state);
    return jsonResp({ error: "NOT_FOUND" }, 404, cors);
  } catch (err) {
    pushErrorLog(state, "proxy_internal", 500, err.message || String(err));
    await storage.save(state).catch(() => {});
    return jsonResp({ error: "INTERNAL_ERROR" }, 500, cors);
  }
}
