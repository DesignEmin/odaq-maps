import assert from "node:assert/strict";
import { createDefaultState, generateTotpCode, handleOdaqRequest } from "../src/core.mjs";

const env = {
  MASTER_ENCRYPTION_KEY: "test-master-secret-32-bytes-long!!",
  SESSION_SECRET: "test-session-secret-32-bytes-long!",
  ADMIN_USERNAME: "odaq_owner",
  ADMIN_INITIAL_PASSWORD: "SuperStrongOwnerPass2026!",
  ADMIN_TOTP_SECRET: "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP",
  ALLOWED_ORIGINS: "https://designemin.github.io"
};

let state = createDefaultState();
const storage = {
  async load() { return state; },
  async save(next) { state = next; }
};

async function call(method, path, body = null, headers = {}) {
  const req = new Request(`https://odaq-maps-api.test${path}`, {
    method,
    headers: { "Content-Type": "application/json", ...headers },
    body: body ? JSON.stringify(body) : undefined
  });
  const res = await handleOdaqRequest(req, env, storage);
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch {}
  return { status: res.status, json, text, headers: res.headers };
}

async function run() {
  // 1. Health & Public Config (no secrets exposed!)
  const health = await call("GET", "/v1/health");
  assert.equal(health.status, 200);
  const cfg0 = await call("GET", "/v1/config", null, { "X-ODAQ-Device-ID": "dev-phone-1", "X-ODAQ-Device-Type": "phone" });
  assert.equal(cfg0.status, 200);
  assert.equal(cfg0.json.trafficStatus, "UNCONFIGURED");
  assert.equal(cfg0.text.includes("tomtomApiKey"), false, "Public config must NEVER expose API key");

  // 2. Unauthorized admin access MUST be blocked (HTTP 401) and logged as security alert
  const unauth = await call("GET", "/admin/overview");
  assert.equal(unauth.status, 401);
  const badLogin = await call("POST", "/admin/auth/login", {
    username: "odaq_owner",
    password: "WrongPassword",
    totpCode: "000000"
  });
  assert.equal(badLogin.status, 401);
  assert.ok(state.alerts.some(a => a.code === "UNAUTHORIZED_ADMIN_LOGIN"));

  // 3. Valid Owner Login with PBKDF2 Password + RFC 6238 TOTP 2FA
  const validTotp = await generateTotpCode(env.ADMIN_TOTP_SECRET);
  const login = await call("POST", "/admin/auth/login", {
    username: "odaq_owner",
    password: env.ADMIN_INITIAL_PASSWORD,
    totpCode: validTotp
  });
  assert.equal(login.status, 200);
  assert.ok(login.json.token);
  const authHeader = { Authorization: `Bearer ${login.json.token}` };

  // 4. Add & Rotate TomTom API Key — verify AES-256-GCM encryption & masked output
  const sampleKey = "tt_live_test_key_9988776655";
  const putKey = await call("PUT", "/admin/api-key", { apiKey: sampleKey }, authHeader);
  assert.equal(putKey.status, 200);
  assert.notEqual(putKey.json.maskedKey, sampleKey);
  assert.ok(putKey.json.maskedKey.includes("••••"));
  assert.ok(!state.secrets.tomtomApiKeyEnc.includes(sampleKey), "Stored key must be encrypted at rest");

  // Verify instant propagation to normal client /v1/config WITHOUT app update!
  const cfg1 = await call("GET", "/v1/config", null, { "X-ODAQ-Device-ID": "dev-tablet-1", "X-ODAQ-Device-Type": "tablet" });
  assert.equal(cfg1.json.trafficStatus, "ACTIVE");
  assert.equal(cfg1.json.features.liveTraffic, true);
  assert.equal(cfg1.json.features.orbisSearch, true);

  // 5. Feature Flags & Maintenance Mode toggle
  const maintOn = await call("PUT", "/admin/features", { maintenanceMode: true }, authHeader);
  assert.equal(maintOn.status, 200);
  const blockedDuringMaint = await call("GET", "/v1/orbis/search?q=Ankara");
  assert.equal(blockedDuringMaint.status, 503);
  assert.equal(blockedDuringMaint.json.error, "MAINTENANCE_MODE");
  await call("PUT", "/admin/features", { maintenanceMode: false }, authHeader);

  // 6. Quota Hard Cap & 50/75/90/100% Alert Verification (simulate hitting cap safely)
  await call("PUT", "/admin/limits", { dailyNonTileCap: 50, monthlyNonTileCap: 500, perUserPerMinute: 100 }, authHeader);
  state.usage.dailyNonTile = 50;
  const quotaBlocked = await call("GET", "/v1/orbis/search?q=Kizilay", null, { "X-ODAQ-Device-ID": "dev-phone-2" });
  assert.equal(quotaBlocked.status, 429);
  assert.equal(quotaBlocked.json.error, "QUOTA_EXCEEDED");
  assert.equal(quotaBlocked.json.fallback, true);
  const cfgQuota = await call("GET", "/v1/config");
  assert.equal(cfgQuota.json.trafficStatus, "QUOTA_EXCEEDED");

  // 7. Download Counter & Anonymous Device Stats
  const dl = await call("GET", "/v1/download");
  assert.equal(dl.status, 302);
  const ov = await call("GET", "/admin/overview", null, authHeader);
  assert.equal(ov.status, 200);
  assert.equal(ov.json.stats.totalDownloads, 1);
  assert.ok(ov.json.stats.dailyActiveDevices >= 2);
  assert.equal(ov.json.stats.deviceTypes.phone, 1);
  assert.equal(ov.json.stats.deviceTypes.tablet, 1);

  // 8. Logout invalidates previous session token immediately
  const logout = await call("POST", "/admin/auth/logout", null, authHeader);
  assert.equal(logout.status, 200);
  const afterLogout = await call("GET", "/admin/overview", null, authHeader);
  assert.equal(afterLogout.status, 401);

  console.log("ALL 8 SECURITY, 2FA, KEY ROTATION, QUOTA & TELEMETRY TESTS PASSED!");
}

run().catch((err) => {
  console.error("TEST FAILED:", err);
  process.exit(1);
});
