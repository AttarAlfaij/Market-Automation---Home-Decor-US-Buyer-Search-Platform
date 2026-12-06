const App = (() => {
  const routes = {
    dashboard: { title: "Dashboard", icon: "&#9632;", render: Dashboard.render },
    buyers:    { title: "Buyers",     icon: "&#9823;", render: Buyers.render },
    campaigns: { title: "Campaigns",  icon: "&#9993;", render: Campaigns.render },
    tracking:  { title: "Email Tracking", icon: "&#9201;", render: Tracking.render },
    profile:   { title: "Profile",    icon: "&#9881;", render: Profile.render },
  };

  let currentPage = "dashboard";
  let initializedListeners = false;
  let statusInterval = null;

  async function init() {
    API.onAuthExpired(() => {
      location.hash = "login";
      showAuthScreen("login", null, {
        text: "Your session has expired. Please sign in again.",
        isError: true,
      });
    });

    setupListeners();

    const resetToken = extractResetTokenFromHash();
    if (resetToken) {
      showAuthScreen("reset", resetToken);
      return;
    }

    if (!API.isAuthenticated() && API.hasRefreshToken()) {
      const ok = await API.tryRefreshTokens();
      if (!ok) {
        showAuthScreen("login", null, {
          text: "Your session has expired. Please sign in again.",
          isError: true,
        });
        return;
      }
    }

    if (!API.isAuthenticated()) {
      const hash = getHash();
      const initialMode = hash === "signup" ? "signup"
        : (hash === "forgot-password" ? "forgot"
          : (hash === "reset-password" ? "reset" : "login"));
      showAuthScreen(initialMode);
      return;
    }

    enterApp();
  }

  function extractResetTokenFromHash() {
    const hash = location.hash || "";
    if (!hash.startsWith("#reset-password")) return null;
    const idx = hash.indexOf("?");
    if (idx < 0) return null;
    const params = new URLSearchParams(hash.slice(idx + 1));
    return params.get("token");
  }

  function showAuthScreen(mode, resetToken, bannerMsg) {
    document.getElementById("appLayout").style.display = "none";
    const authContainer = document.getElementById("authContainer");
    authContainer.style.display = "block";
    Auth.render(authContainer, mode || "login", resetToken, bannerMsg);
  }

  function updateHeaderUser(user) {
    const emailEl = document.getElementById("headerUserEmail");
    if (emailEl) {
      emailEl.textContent = user && user.loginEmail ? user.loginEmail : "";
      emailEl.title = user && user.sendingEmail
        ? `Login: ${user.loginEmail} | Sending: ${user.sendingEmail}`
        : "";
    }
  }

  function enterApp() {
    document.getElementById("authContainer").style.display = "none";
    document.getElementById("appLayout").style.display = "flex";

    updateHeaderUser(API.getCurrentUser());

    const hashPage = getHash();
    navigateTo(routes[hashPage] ? hashPage : "dashboard");
    startStatusPolling();

    // Refresh profile silently to keep header metadata accurate and validate active session
    API.getProfile().then((profile) => {
      if (profile) updateHeaderUser(profile);
    }).catch(() => {
      // 401/refresh failure triggers onAuthExpired automatically
    });
  }

  function onLoginSuccess() {
    location.hash = "dashboard";
    enterApp();
  }

  function getHash() {
    const raw = location.hash.replace("#", "");
    const q = raw.indexOf("?");
    return (q >= 0 ? raw.slice(0, q) : raw) || null;
  }

  function setupListeners() {
    if (initializedListeners) return;
    initializedListeners = true;

    document.querySelectorAll(".sidebar-nav a").forEach((a) => {
      a.addEventListener("click", (e) => {
        e.preventDefault();
        const page = a.dataset.page;
        navigateTo(page);
        closeMobileMenu();
      });
    });

    const profilePill = document.getElementById("headerProfileBtn");
    if (profilePill) {
      profilePill.addEventListener("click", () => {
        if (API.isAuthenticated()) navigateTo("profile");
      });
    }

    window.addEventListener("hashchange", () => {
      const resetToken = extractResetTokenFromHash();
      if (resetToken) {
        showAuthScreen("reset", resetToken);
        return;
      }
      if (!API.isAuthenticated()) {
        const hash = getHash();
        const mode = hash === "signup" ? "signup"
          : (hash === "forgot-password" ? "forgot"
            : (hash === "reset-password" ? "reset" : "login"));
        showAuthScreen(mode);
        return;
      }
      const page = getHash() || "dashboard";
      if (page !== currentPage) navigateTo(page);
    });

    const toggle = document.getElementById("menuToggle");
    const overlay = document.getElementById("sidebarOverlay");
    if (toggle) toggle.addEventListener("click", openMobileMenu);
    if (overlay) overlay.addEventListener("click", closeMobileMenu);

    const logoutBtn = document.getElementById("logoutBtn");
    if (logoutBtn) {
      logoutBtn.addEventListener("click", async () => {
        logoutBtn.disabled = true;
        try {
          await API.logout();
        } finally {
          logoutBtn.disabled = false;
          location.hash = "login";
          showToast("Logged out successfully", "success");
          showAuthScreen("login");
        }
      });
    }
  }

  function openMobileMenu() {
    document.getElementById("sidebar").classList.add("open");
    document.getElementById("sidebarOverlay").classList.add("visible");
  }

  function closeMobileMenu() {
    document.getElementById("sidebar").classList.remove("open");
    document.getElementById("sidebarOverlay").classList.remove("visible");
  }

  function navigateTo(page) {
    if (!API.isAuthenticated()) {
      showAuthScreen("login");
      return;
    }
    if (!routes[page]) page = "dashboard";
    currentPage = page;
    location.hash = page;

    document.querySelectorAll(".sidebar-nav a").forEach((a) => {
      a.classList.toggle("active", a.dataset.page === page);
    });

    document.getElementById("pageTitle").textContent = routes[page].title;
    document.getElementById("pageIcon").innerHTML = routes[page].icon;

    const container = document.getElementById("pageContent");
    container.innerHTML = "";
    routes[page].render(container);
  }

  async function startStatusPolling() {
    const dot = document.getElementById("statusDot");
    const label = document.getElementById("statusLabel");

    async function check() {
      const ok = await API.checkHealth();
      dot.classList.toggle("connected", ok);
      label.textContent = ok ? "API Online" : "API Offline";
    }

    check();
    if (!statusInterval) {
      statusInterval = setInterval(check, 15000);
    }
  }

  return { init, onLoginSuccess };
})();
