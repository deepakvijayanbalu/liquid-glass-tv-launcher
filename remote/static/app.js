const $ = (id) => document.getElementById(id);

let lastHealth = null;
let toastTimer = null;

const ICONS = {
  youtube: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="2.5" y="5.5" width="19" height="13" rx="3.5"/><path d="M10 9.2l5.2 2.8-5.2 2.8z" fill="currentColor" stroke="none"/></svg>`,
  smarttube: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="2.5" y="5.5" width="19" height="13" rx="3.5"/><path d="M10 9.2l5.2 2.8-5.2 2.8z" fill="currentColor" stroke="none"/></svg>`,
  netflix: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><path d="M6 19V5l12 14V5"/></svg>`,
  prime: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M8 6.5l8 4.5-8 4.5z"/><path d="M5 18c4 2.4 10 2.4 14 0"/></svg>`,
  appletv: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="3" y="5" width="18" height="12" rx="2.5"/><path d="M8 20h8"/></svg>`,
  airplay: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M6 17H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-2"/><path d="M12 14l5 6H7z"/></svg>`,
  surfshark: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M12 3l7 3v5.5c0 4.6-3 8-7 9.5-4-1.5-7-4.9-7-9.5V6l7-3z"/></svg>`,
  hotstar: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M12 3l2.2 6.2L21 10l-5.2 4 1.8 6.5L12 16.8 6.4 20.5 8.2 14 3 10l6.8-.8z"/></svg>`,
  vlc: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M12 3l6 15H6zM4 20h16"/></svg>`,
  airtel: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="8"/><path d="M9.5 8.5l6 3.5-6 3.5z" fill="currentColor" stroke="none"/></svg>`,
  sonyliv: `<svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="3" y="4" width="18" height="16" rx="3"/><path d="M9 12h6M12 9v6"/></svg>`,
};

function showToast(msg) {
  const el = $("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("show"), 2400);
}

async function api(path, opts = {}) {
  const res = await fetch(path, {
    headers: { "Content-Type": "application/json" },
    ...opts,
  });
  const data = await res.json().catch(() => ({}));
  return { ok: res.ok && data.ok !== false, status: res.status, data };
}

function renderHealth(h) {
  lastHealth = h;
  const dot = $("statusDot");
  dot.classList.toggle("online", !!h.connected);

  if (!h.adb_available) {
    $("modelBadge").textContent = "ADB MISSING";
    $("androidBadge").textContent = "Install adb";
    $("lanSub").textContent = "Install Android Platform-Tools (`brew install android-platform-tools`)";
  } else if (h.connected) {
    $("modelBadge").textContent = h.model || "CONNECTED";
    $("androidBadge").textContent = h.android_version ? `Android ${h.android_version} · SDK ${h.sdk}` : "ONLINE";
    const urls = h.mdns_url ? `${h.mdns_url} · ${h.lan_url}` : h.lan_url;
    $("lanSub").textContent = `Connected to ${h.target}  ·  Phone: ${urls}`;
  } else {
    $("modelBadge").textContent = "OFFLINE";
    $("androidBadge").textContent = "Disconnected";
    const urls = h.mdns_url ? `${h.mdns_url} · ${h.lan_url}` : h.lan_url;
    $("lanSub").textContent = `Auto-reconnecting…  ·  Phone: ${urls}`;
  }

  if (!$("targetInput").value && (h.target || h.saved_target)) {
    $("targetInput").value = h.target || h.saved_target;
  }

  // Maintenance / Home launcher status
  $("activeHomeCode").textContent = h.home_activity || "—";
  const hb = $("homeBadge");
  if (!h.connected) {
    hb.textContent = "Offline";
    hb.className = "badge muted";
  } else if (h.home_ok) {
    hb.textContent = "CleanYourTV Active";
    hb.className = "badge";
  } else {
    hb.textContent = "Hijacked";
    hb.className = "badge warn";
  }

  const showWarn = h.connected && (h.home_hijacked || h.setupwraith_enabled || h.launcherx_enabled);
  $("hijackAlert").classList.toggle("hidden", !showWarn);
  if (showWarn) {
    $("hijackTitle").textContent = h.home_hijacked
      ? "Home Launcher Changed:"
      : "Stock Launcher Present:";
    const details = [];
    if (h.home_hijacked) details.push(`Active Home is ${h.hijacker}`);
    if (h.launcherx_enabled) details.push("launcherx is enabled");
    if (h.setupwraith_enabled) details.push("setupwraith is enabled");
    if (!h.home_hijacked) details.push("CleanYourTV is still active");
    $("hijackDetail").textContent = details.join(" · ");
  }
}

async function refreshHealth() {
  const res = await api("/api/health");
  if (res.data) renderHealth(res.data);
  return res.data;
}

function makeAppTile(app) {
  const btn = document.createElement("button");
  btn.className = "app-tile";
  btn.disabled = !app.installed;
  btn.innerHTML = `
    <div class="app-tile-top">
      ${ICONS[app.icon] || ICONS.appletv}
      <span class="app-dot" title="${app.installed ? "Installed" : "Not found"}"></span>
    </div>
    <div class="app-name">${app.name}</div>
    <div class="app-pkg">${app.installed ? app.package : "Not installed"}</div>
  `;
  btn.addEventListener("click", async () => {
    showToast(`Launching ${app.name}…`);
    const r = await api("/api/launch", {
      method: "POST",
      body: JSON.stringify({ package: app.package }),
    });
    showToast(r.ok ? `Opened ${app.name}` : r.data.error || `Failed to open ${app.name}`);
  });
  return btn;
}

async function refreshApps() {
  const res = await api("/api/apps");
  const apps = res.data.apps || [];
  const dock = $("dockApps");
  const extra = $("extraApps");
  dock.innerHTML = "";
  extra.innerHTML = "";
  apps.forEach((app) => {
    const tile = makeAppTile(app);
    if (app.group === "dock") dock.appendChild(tile);
    else extra.appendChild(tile);
  });
}

async function sendKey(key) {
  const r = await api("/api/key", {
    method: "POST",
    body: JSON.stringify({ key }),
  });
  if (!r.ok) showToast(r.data.error || "Key failed");
}

// Event bindings
$("connectForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const target = $("targetInput").value.trim();
  const btn = $("connectBtn");
  btn.disabled = true;
  btn.textContent = "Connecting…";
  const r = await api("/api/connect", {
    method: "POST",
    body: JSON.stringify({ target }),
  });
  btn.disabled = false;
  btn.textContent = "Connect";
  if (r.data.health) renderHealth(r.data.health);
  if (r.ok) {
    showToast(`Connected to ${target}`);
    refreshApps();
  } else {
    showToast(r.data.message || "Could not connect");
  }
});

// Prevent mobile double-tap & pinch zoom on rapid remote button presses
document.addEventListener("dblclick", (e) => {
  e.preventDefault();
}, { passive: false });

document.addEventListener("gesturestart", (e) => {
  e.preventDefault();
}, { passive: false });

function pulseButton(btn) {
  btn.classList.add("pressed");
  clearTimeout(btn._pulseTimer);
  btn._pulseTimer = setTimeout(() => btn.classList.remove("pressed"), 110);
}

document.querySelectorAll("[data-key]").forEach((btn) => {
  let touchStartX = 0;
  let touchStartY = 0;
  let lastTouchTs = 0;

  btn.addEventListener("touchstart", (e) => {
    const t = e.touches && e.touches[0];
    if (t) {
      touchStartX = t.clientX;
      touchStartY = t.clientY;
    }
    btn.classList.add("pressed");
  }, { passive: true });

  btn.addEventListener("touchend", (e) => {
    const t = e.changedTouches && e.changedTouches[0];
    const moved = t && (Math.abs(t.clientX - touchStartX) > 12 || Math.abs(t.clientY - touchStartY) > 12);
    btn.classList.remove("pressed");
    if (moved) return;
    // Prevent iOS Safari / mobile Chrome double-tap-to-zoom and fire immediately
    e.preventDefault();
    lastTouchTs = Date.now();
    pulseButton(btn);
    sendKey(btn.dataset.key);
  }, { passive: false });

  btn.addEventListener("touchcancel", () => {
    btn.classList.remove("pressed");
  }, { passive: true });

  btn.addEventListener("click", () => {
    // Ignore trailing synthetic click after touchend
    if (Date.now() - lastTouchTs < 500) return;
    pulseButton(btn);
    sendKey(btn.dataset.key);
  });
});

async function submitText(pressEnter) {
  const input = $("tvTextInput");
  const text = input.value.trim();
  if (!text) return;
  const r = await api("/api/text", {
    method: "POST",
    body: JSON.stringify({ text, enter: pressEnter }),
  });
  if (r.ok) {
    showToast(pressEnter ? "Text sent + Enter" : "Text sent to TV");
    input.value = "";
  } else {
    showToast(r.data.error || "Failed to send text");
  }
}

$("textForm").addEventListener("submit", (e) => {
  e.preventDefault();
  submitText(false);
});
$("sendEnterBtn").addEventListener("click", () => submitText(true));
$("backspaceBtn").addEventListener("click", () => sendKey("backspace"));
$("refreshAppsBtn").addEventListener("click", async () => {
  await refreshApps();
  showToast("Package list refreshed");
});

// Screenshot Grabber
$("captureBtn").addEventListener("click", async () => {
  const btn = $("captureBtn");
  btn.disabled = true;
  btn.textContent = "Capturing…";
  const r = await api("/api/screenshot", { method: "POST" });
  btn.disabled = false;
  btn.textContent = "Capture Screen";
  if (!r.ok) {
    showToast(r.data.error || "Screenshot failed");
    return;
  }
  const img = $("shotPreview");
  img.src = r.data.preview_url;
  img.classList.remove("hidden");
  $("shotEmpty").classList.add("hidden");
  $("downloadShotLink").classList.remove("hidden");
  $("downloadShotLink").download = r.data.filename;
  $("shotMeta").textContent = `Saved to ~/Downloads/${r.data.filename} (${r.data.size_kb} KB · ${r.data.captured_at})`;
  showToast(`Saved ${r.data.filename} to ~/Downloads`);
});

// Maintenance modal (explicit confirmation)
function openReapplyModal() {
  const showDisableOpt = !!(lastHealth && (lastHealth.home_hijacked || lastHealth.launcherx_enabled || lastHealth.setupwraith_enabled));
  $("hijackCheckWrap").classList.toggle("hidden", !showDisableOpt);
  $("disableHijackersCheck").checked = false;
  $("confirmModal").classList.remove("hidden");
}

$("reapplyBtn").addEventListener("click", openReapplyModal);
$("alertReapplyBtn").addEventListener("click", openReapplyModal);
$("modalCancelBtn").addEventListener("click", () => $("confirmModal").classList.add("hidden"));

$("modalConfirmBtn").addEventListener("click", async () => {
  const disableHijackers = $("disableHijackersCheck").checked;
  $("confirmModal").classList.add("hidden");
  showToast("Re-applying CleanYourTV Home…");
  const r = await api("/api/launcher/reapply", {
    method: "POST",
    body: JSON.stringify({ disable_hijackers: disableHijackers }),
  });
  if (r.data.health) renderHealth(r.data.health);
  showToast(r.ok ? "CleanYourTV Home re-applied" : r.data.error || "Action failed");
});

// Keyboard navigation on Mac (ignored while focused in text fields)
document.addEventListener("keydown", (e) => {
  const tag = document.activeElement?.tagName;
  if (tag === "INPUT" || tag === "TEXTAREA") return;
  if (!$("confirmModal").classList.contains("hidden")) {
    if (e.key === "Escape") $("confirmModal").classList.add("hidden");
    return;
  }
  const map = {
    ArrowUp: "up",
    ArrowDown: "down",
    ArrowLeft: "left",
    ArrowRight: "right",
    Enter: "ok",
    Escape: "back",
    Backspace: "back",
    h: "home",
    H: "home",
    "+": "vol_up",
    "=": "vol_up",
    "-": "vol_down",
    m: "mute",
    M: "mute",
    " ": "play_pause",
    "[": "media_prev",
    "]": "media_next",
  };
  if (map[e.key]) {
    e.preventDefault();
    sendKey(map[e.key]);
  }
});

// Initial load + gentle 12s health polling
(async () => {
  await refreshHealth();
  await refreshApps();
  setInterval(refreshHealth, 12000);
})();
