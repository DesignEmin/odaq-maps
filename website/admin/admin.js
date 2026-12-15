const DEFAULT_PROXY_URL = localStorage.getItem("odaq_admin_server_url") || "https://odaq-maps-api.designemin.workers.dev";
let serverUrl = DEFAULT_PROXY_URL;
let sessionToken = sessionStorage.getItem("odaq_admin_token") || "";

const $ = (id) => document.getElementById(id);

function showToast(msg, isError = false) {
  const el = $("toast-bar");
  el.textContent = msg;
  el.style.borderColor = isError ? "#d93838" : "#1b6ef3";
  el.classList.remove("hidden");
  clearTimeout(window.__toastTimer);
  window.__toastTimer = setTimeout(() => el.classList.add("hidden"), 3800);
}

async function adminFetch(path, options = {}) {
  const headers = { "Content-Type": "application/json", ...(options.headers || {}) };
  if (sessionToken) headers["Authorization"] = `Bearer ${sessionToken}`;
  const res = await fetch(`${serverUrl.replace(/\/+$/, "")}${path}`, {
    ...options,
    headers
  });
  const data = await res.json().catch(() => ({}));
  if (res.status === 401 && path !== "/admin/auth/login") {
    sessionToken = "";
    sessionStorage.removeItem("odaq_admin_token");
    showLoginView();
    throw new Error("Oturum süresi doldu veya yetkisiz erişim.");
  }
  if (!res.ok) {
    throw new Error(data.error || `HTTP ${res.status}`);
  }
  return data;
}

function showLoginView() {
  $("dashboard-view").classList.add("hidden");
  $("login-view").classList.remove("hidden");
  $("input-server-url").value = serverUrl;
}

function showDashboardView() {
  $("login-view").classList.add("hidden");
  $("dashboard-view").classList.remove("hidden");
  $("header-server").textContent = serverUrl;
}

async function loadOverview() {
  try {
    const data = await adminFetch("/admin/overview");
    renderOverview(data);
  } catch (err) {
    showToast(`Veri yüklenemedi: ${err.message}`, true);
  }
}

function setProgressBar(elId, used, cap) {
  const pct = Math.min(100, Math.round((used / Math.max(1, cap)) * 100));
  const bar = $(elId);
  bar.style.width = `${pct}%`;
  bar.style.background = pct >= 90 ? "#d93838" : pct >= 75 ? "#e68a1e" : "#1b6ef3";
}

function renderOverview(d) {
  // TomTom Key Card
  const badge = $("badge-key-state");
  if (d.tomtom.configured) {
    badge.textContent = "Aktif (Şifreli)";
    badge.className = "status-badge ok";
    $("kpi-tomtom-status").textContent = "Bağlı";
    $("kpi-tomtom-mask").textContent = d.tomtom.maskedKey;
    $("masked-key-display").textContent = d.tomtom.maskedKey;
  } else {
    badge.textContent = "Anahtar Yok";
    badge.className = "status-badge warn";
    $("kpi-tomtom-status").textContent = "Anahtar Bekliyor";
    $("kpi-tomtom-mask").textContent = "Açık kaynak yedek aktif";
    $("masked-key-display").textContent = "Yapılandırılmadı";
  }

  if (d.googlePlaces && d.googlePlaces.configured) {
    $("masked-gp-key-display").textContent = d.googlePlaces.maskedKey;
  } else {
    $("masked-gp-key-display").textContent = "Yapılandırılmadı (1.9M Overture + OSM + ArcGIS aktif)";
  }

  // Quotas
  $("kpi-daily-quota").textContent = `${d.usage.dailyNonTile} / ${d.limits.dailyNonTileCap} (Kalan: ${d.usage.dailyNonTileRemaining})`;
  $("kpi-monthly-quota").textContent = `${d.usage.monthlyNonTile} / ${d.limits.monthlyNonTileCap} (Kalan: ${d.usage.monthlyNonTileRemaining})`;
  setProgressBar("bar-daily-nontile", d.usage.dailyNonTile, d.limits.dailyNonTileCap);
  setProgressBar("bar-monthly-nontile", d.usage.monthlyNonTile, d.limits.monthlyNonTileCap);
  $("kpi-daily-reset").textContent = `Günlük sıfırlanma: ${d.usage.dailyResetUtc.slice(0, 16).replace("T", " ")} UTC`;
  $("kpi-monthly-reset").textContent = `Aylık sıfırlanma: ${d.usage.monthlyResetUtc.slice(0, 10)}`;

  // Devices & Downloads
  $("kpi-devices").textContent = `${d.stats.dailyActiveDevices} günlük / ${d.stats.monthlyActiveDevices} aylık`;
  $("kpi-downloads").textContent = `${d.stats.totalDownloads} toplam APK indirme`;
  $("stat-tiles").textContent = `${d.usage.dailyTiles} / ${d.usage.monthlyTiles}`;
  $("stat-cache").textContent = `${d.usage.cacheHits}`;
  $("stat-dev-types").textContent = `${d.stats.deviceTypes.phone || 0} / ${d.stats.deviceTypes.tablet || 0}`;
  const bs = d.usage.byService || {};
  $("stat-by-service").textContent = `Trafik:${bs.traffic || 0} Rota:${bs.routing || 0} Arama:${bs.search || 0}`;

  // Feature flags
  $("flag-traffic").checked = Boolean(d.features.liveTrafficEnabled);
  $("flag-routing").checked = Boolean(d.features.orbisRoutingEnabled);
  $("flag-search").checked = Boolean(d.features.orbisSearchEnabled);
  $("flag-satellite").checked = Boolean(d.features.satelliteEnabled);
  $("flag-offline").checked = Boolean(d.features.offlineMapsEnabled);
  $("flag-maintenance").checked = Boolean(d.features.maintenanceMode);
  $("input-maint-tr").value = d.features.maintenanceMessageTr || "";
  $("input-maint-en").value = d.features.maintenanceMessageEn || "";

  // Limits
  $("lim-daily-nontile").value = d.limits.dailyNonTileCap;
  $("lim-monthly-nontile").value = d.limits.monthlyNonTileCap;
  $("lim-daily-tile").value = d.limits.dailyTileCap;
  $("lim-rate").value = d.limits.perUserPerMinute;

  // Release
  $("rel-code").value = d.release.versionCode;
  $("rel-name").value = d.release.versionName;
  $("rel-url").value = d.release.apkUrl;
  $("rel-sha").value = d.release.sha256 || "";
  $("rel-notes-tr").value = d.release.releaseNotesTr || "";

  // Security 2FA URI
  $("totp-uri").textContent = d.admin.totpProvisioningUri || "—";

  // Alerts
  const alertsEl = $("alerts-list");
  if (!d.alerts.length) {
    alertsEl.innerHTML = `<div class="muted small">Henüz güvenlik veya kota uyarısı yok.</div>`;
  } else {
    alertsEl.innerHTML = d.alerts.map((a) => `
      <div class="log-item ${a.severity}">
        <div><strong>[${a.code}]</strong> ${escapeHtml(a.messageTr)}</div>
        <div class="log-time">${a.timestamp}</div>
      </div>
    `).join("");
  }

  // Errors
  const errEl = $("errors-list");
  if (!d.errorLogs.length) {
    errEl.innerHTML = `<div class="muted small">Hata kaydı yok — tüm servisler stabil.</div>`;
  } else {
    errEl.innerHTML = d.errorLogs.map((e) => `
      <div class="log-item critical">
        <div><strong>${escapeHtml(e.service)} (HTTP ${e.statusCode})</strong>: ${escapeHtml(e.message)}</div>
        <div class="log-time">${e.timestamp}</div>
      </div>
    `).join("");
  }
}

function escapeHtml(str) {
  return String(str || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
}

// --- Event Listeners ---
$("login-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  $("login-error").classList.add("hidden");
  serverUrl = $("input-server-url").value.trim().replace(/\/+$/, "");
  localStorage.setItem("odaq_admin_server_url", serverUrl);

  try {
    const res = await adminFetch("/admin/auth/login", {
      method: "POST",
      body: JSON.stringify({
        username: $("input-username").value.trim(),
        password: $("input-password").value,
        totpCode: $("input-totp").value.trim()
      })
    });
    sessionToken = res.token;
    sessionStorage.setItem("odaq_admin_token", sessionToken);
    $("input-password").value = "";
    $("input-totp").value = "";
    showDashboardView();
    await loadOverview();
    showToast("ODAQ ADMIN oturumu açıldı.");
  } catch (err) {
    $("login-error").textContent = `Giriş reddedildi: ${err.message}`;
    $("login-error").classList.remove("hidden");
  }
});

$("btn-refresh").addEventListener("click", loadOverview);

$("btn-logout").addEventListener("click", async () => {
  try { await adminFetch("/admin/auth/logout", { method: "POST" }); } catch (_) {}
  sessionToken = "";
  sessionStorage.removeItem("odaq_admin_token");
  showLoginView();
});

$("btn-save-key").addEventListener("click", async () => {
  const apiKey = $("input-new-tomtom-key").value.trim();
  if (apiKey.length < 10) return showToast("Geçerli bir TomTom API anahtarı girin.", true);
  try {
    await adminFetch("/admin/api-key", { method: "PUT", body: JSON.stringify({ apiKey }) });
    $("input-new-tomtom-key").value = "";
    await loadOverview();
    showToast("TomTom API anahtarı şifrelendi ve tüm kullanıcılar için anında etkinleştirildi.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-remove-key").addEventListener("click", async () => {
  try {
    await adminFetch("/admin/api-key", { method: "DELETE" });
    await loadOverview();
    showToast("TomTom API anahtarı sunucudan kaldırıldı.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-save-gp-key").addEventListener("click", async () => {
  const apiKey = $("input-new-gp-key").value.trim();
  if (apiKey.length < 10) return showToast("Geçerli bir Google Places API anahtarı girin.", true);
  try {
    await adminFetch("/admin/google-places-key", { method: "PUT", body: JSON.stringify({ apiKey }) });
    $("input-new-gp-key").value = "";
    await loadOverview();
    showToast("Google Places API anahtarı şifrelendi ve tüm kullanıcılar için anında etkinleştirildi.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-remove-gp-key").addEventListener("click", async () => {
  try {
    await adminFetch("/admin/google-places-key", { method: "DELETE" });
    await loadOverview();
    showToast("Google Places API anahtarı sunucudan kaldırıldı.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-test-services").addEventListener("click", async () => {
  $("service-health-box").innerHTML = `<div class="muted small">Canlı servis bağlantıları test ediliyor…</div>`;
  try {
    const res = await adminFetch("/admin/test-services", { method: "POST" });
    const rows = Object.entries(res.services).map(([name, info]) => {
      const badgeCls = info.ok ? "ok" : "err";
      const label = info.ok ? `OK (${info.latencyMs} ms)` : (info.message || `Hata (${info.status || info.error})`);
      return `<div class="health-item"><span>${escapeHtml(name)}</span><span class="status-badge ${badgeCls}">${escapeHtml(label)}</span></div>`;
    });
    $("service-health-box").innerHTML = rows.join("");
    showToast("Canlı bağlantı testi tamamlandı.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-save-features").addEventListener("click", async () => {
  try {
    await adminFetch("/admin/features", {
      method: "PUT",
      body: JSON.stringify({
        liveTrafficEnabled: $("flag-traffic").checked,
        orbisRoutingEnabled: $("flag-routing").checked,
        orbisSearchEnabled: $("flag-search").checked,
        satelliteEnabled: $("flag-satellite").checked,
        offlineMapsEnabled: $("flag-offline").checked,
        maintenanceMode: $("flag-maintenance").checked,
        maintenanceMessageTr: $("input-maint-tr").value.trim(),
        maintenanceMessageEn: $("input-maint-en").value.trim()
      })
    });
    await loadOverview();
    showToast("Özellik ve bakım ayarları kaydedildi.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-save-limits").addEventListener("click", async () => {
  try {
    await adminFetch("/admin/limits", {
      method: "PUT",
      body: JSON.stringify({
        dailyNonTileCap: Number($("lim-daily-nontile").value),
        monthlyNonTileCap: Number($("lim-monthly-nontile").value),
        dailyTileCap: Number($("lim-daily-tile").value),
        perUserPerMinute: Number($("lim-rate").value)
      })
    });
    await loadOverview();
    showToast("Ücretsiz kota ve hız limitleri güncellendi.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-save-release").addEventListener("click", async () => {
  try {
    await adminFetch("/admin/release", {
      method: "PUT",
      body: JSON.stringify({
        versionCode: Number($("rel-code").value),
        versionName: $("rel-name").value.trim(),
        apkUrl: $("rel-url").value.trim(),
        sha256: $("rel-sha").value.trim(),
        releaseNotesTr: $("rel-notes-tr").value.trim()
      })
    });
    await loadOverview();
    showToast("Sürüm ve güncelleme bilgisi yayınlandı.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-clear-logs").addEventListener("click", async () => {
  try {
    await adminFetch("/admin/logs", { method: "DELETE" });
    await loadOverview();
    showToast("Uyarı ve hata kayıtları temizlendi.");
  } catch (err) {
    showToast(err.message, true);
  }
});

$("btn-change-pass").addEventListener("click", async () => {
  try {
    await adminFetch("/admin/security/password", {
      method: "PUT",
      body: JSON.stringify({
        currentPassword: $("sec-cur-pass").value,
        newPassword: $("sec-new-pass").value,
        totpCode: $("sec-totp").value.trim()
      })
    });
    showToast("Şifre güncellendi. Yeni şifreyle tekrar giriş yapın.");
    sessionToken = "";
    sessionStorage.removeItem("odaq_admin_token");
    showLoginView();
  } catch (err) {
    showToast(err.message, true);
  }
});

// Init
if (sessionToken) {
  showDashboardView();
  loadOverview();
} else {
  showLoginView();
}
