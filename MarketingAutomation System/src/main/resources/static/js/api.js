const API = (() => {
  const BASE = window.location.protocol === "file:" ? "http://localhost:8090" : "";
  const TOKEN_KEY = "ma_access_token";
  const REFRESH_KEY = "ma_refresh_token";
  const USER_KEY = "ma_user";
  const REMEMBER_KEY = "ma_remember_me";

  let refreshPromise = null;
  let authExpiredHandler = null;

  function activeStorage() {
    return localStorage.getItem(REMEMBER_KEY) === "true" ? localStorage : sessionStorage;
  }

  function getAccessToken() {
    return sessionStorage.getItem(TOKEN_KEY) || localStorage.getItem(TOKEN_KEY);
  }

  function getRefreshToken() {
    return sessionStorage.getItem(REFRESH_KEY) || localStorage.getItem(REFRESH_KEY);
  }

  function getCurrentUser() {
    try {
      const raw = sessionStorage.getItem(USER_KEY) || localStorage.getItem(USER_KEY);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  }

  function setSession(authData, rememberMe) {
    if (!authData) return;
    if (typeof rememberMe === "boolean") {
      if (rememberMe) {
        localStorage.setItem(REMEMBER_KEY, "true");
      } else {
        localStorage.removeItem(REMEMBER_KEY);
      }
    }
    const store = activeStorage();
    const other = store === localStorage ? sessionStorage : localStorage;
    other.removeItem(TOKEN_KEY);
    other.removeItem(REFRESH_KEY);
    other.removeItem(USER_KEY);

    if (authData.accessToken) store.setItem(TOKEN_KEY, authData.accessToken);
    if (authData.refreshToken) store.setItem(REFRESH_KEY, authData.refreshToken);
    if (authData.user) store.setItem(USER_KEY, JSON.stringify(authData.user));
  }

  function updateStoredUser(user) {
    if (!user) return;
    const store = activeStorage();
    store.setItem(USER_KEY, JSON.stringify(user));
  }

  function clearSession() {
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(REFRESH_KEY);
    sessionStorage.removeItem(USER_KEY);
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(REFRESH_KEY);
    localStorage.removeItem(USER_KEY);
    localStorage.removeItem(REMEMBER_KEY);
  }

  function isAuthenticated() {
    return !!getAccessToken();
  }

  function hasRefreshToken() {
    return !!getRefreshToken();
  }

  function onAuthExpired(cb) {
    authExpiredHandler = cb;
  }

  async function tryRefreshTokens() {
    const rt = getRefreshToken();
    if (!rt) return false;
    if (!refreshPromise) {
      refreshPromise = (async () => {
        try {
          const res = await fetch(`${BASE}/api/auth/refresh`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ refreshToken: rt }),
          });
          const json = await res.json();
          if (!res.ok || json.success === false || !json.data) {
            clearSession();
            return false;
          }
          setSession(json.data);
          return true;
        } catch {
          clearSession();
          return false;
        } finally {
          refreshPromise = null;
        }
      })();
    }
    return refreshPromise;
  }

  async function fetchWithAuth(path, opts = {}, retry = true) {
    const headers = Object.assign({}, opts.headers || {});
    const token = getAccessToken();
    if (token) {
      headers["Authorization"] = `Bearer ${token}`;
    }

    const res = await fetch(`${BASE}${path}`, Object.assign({}, opts, { headers }));
    if (res.status === 401 && retry && !path.startsWith("/api/auth/")) {
      const refreshed = await tryRefreshTokens();
      if (refreshed) {
        return fetchWithAuth(path, opts, false);
      }
      clearSession();
      if (authExpiredHandler) authExpiredHandler();
    }
    return res;
  }

  async function parseResponse(res) {
    let json;
    try {
      json = await res.json();
    } catch {
      json = { success: false, message: `Request failed (${res.status})` };
    }
    if (!res.ok || json.success === false) {
      let msg = json.message || `Request failed (${res.status})`;
      if (json.errors && typeof json.errors === "object") {
        const details = Object.values(json.errors).join("; ");
        if (details) msg = details;
      }
      throw new Error(msg);
    }
    return json;
  }

  async function request(path) {
    const res = await fetchWithAuth(path, { method: "GET" });
    const json = await parseResponse(res);
    return json.data;
  }

  async function mutate(path, method, body) {
    const opts = { method };
    if (body instanceof FormData) {
      opts.body = body;
    } else if (body !== undefined) {
      opts.headers = { "Content-Type": "application/json" };
      opts.body = JSON.stringify(body);
    }
    const res = await fetchWithAuth(path, opts);
    return parseResponse(res);
  }

  async function publicPost(path, body) {
    const res = await fetch(`${BASE}${path}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    return parseResponse(res);
  }

  async function checkHealth() {
    try {
      const res = await fetch(`${BASE}/api/health`, { method: "GET" });
      return res.ok;
    } catch {
      return false;
    }
  }

  function dateRangeQuery(startDate, endDate) {
    const params = new URLSearchParams();
    if (startDate) params.set("startDate", startDate);
    if (endDate) params.set("endDate", endDate);
    const qs = params.toString();
    return qs ? `?${qs}` : "";
  }

  return {
    isAuthenticated,
    hasRefreshToken,
    tryRefreshTokens,
    getCurrentUser,
    setSession,
    clearSession,
    onAuthExpired,
    signup: async (payload) => {
      const json = await publicPost("/api/auth/signup", payload);
      setSession(json.data, false);
      return json;
    },
    login: async (payload, rememberMe) => {
      const json = await publicPost("/api/auth/login", payload);
      setSession(json.data, !!rememberMe);
      return json;
    },
    logout: async () => {
      try {
        await fetchWithAuth("/api/auth/logout", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ refreshToken: getRefreshToken() }),
        }, false);
      } finally {
        clearSession();
      }
    },
    forgotPassword: (email) => publicPost("/api/auth/forgot-password", { email }),
    resetPassword: (payload) => publicPost("/api/auth/reset-password", payload),
    getProfile: async () => {
      const profile = await request("/api/profile");
      updateStoredUser(profile);
      return profile;
    },
    updateFirecrawlKey: async (firecrawlApiKey) => {
      const json = await mutate("/api/profile/firecrawl-key", "PUT", { firecrawlApiKey });
      updateStoredUser(json.data);
      return json;
    },
    updateSendingEmail: async (sendingEmail, gmailAppPassword) => {
      const payload = { sendingEmail };
      if (gmailAppPassword) payload.gmailAppPassword = gmailAppPassword;
      const json = await mutate("/api/profile/sending-email", "PUT", payload);
      updateStoredUser(json.data);
      return json;
    },
    updateGmailAppPassword: async (gmailAppPassword) => {
      const json = await mutate("/api/profile/gmail-app-password", "PUT", { gmailAppPassword });
      updateStoredUser(json.data);
      return json;
    },
    updateEmailSettings: async (sendingEmail, gmailAppPassword) => {
      const json = await mutate("/api/profile/email-settings", "PUT", { sendingEmail, gmailAppPassword });
      updateStoredUser(json.data);
      return json;
    },
    getBuyers: () => request("/api/buyers"),
    getCampaigns: () => request("/api/campaigns"),
    getCampaign: (id) => request(`/api/campaigns/${id}`),
    createCampaign: (formData) => mutate("/api/campaigns", "POST", formData),
    updateCampaign: (id, formData) => mutate(`/api/campaigns/${id}`, "PUT", formData),
    deleteCampaign: (id) => mutate(`/api/campaigns/${id}`, "DELETE"),
    removeCampaignAttachment: (id) => mutate(`/api/campaigns/${id}/attachment`, "DELETE"),
    getCampaignRecipients: (id) => request(`/api/campaigns/${id}/recipients`),
    updateRecipientEmail: (campaignId, buyerId, email) =>
      mutate(`/api/campaigns/${campaignId}/recipients/${buyerId}`, "PUT", { email }),
    deleteRecipient: (campaignId, buyerId) =>
      mutate(`/api/campaigns/${campaignId}/recipients/${buyerId}`, "DELETE"),
    deleteRecipients: (campaignId, buyerIds) =>
      mutate(`/api/campaigns/${campaignId}/recipients/bulk`, "DELETE", { buyerIds }),
    sendCampaign: (campaignId, recipients) =>
      mutate(`/api/campaigns/${campaignId}/send`, "POST", { recipients }),
    getSendStatus: (id) => request(`/api/campaigns/${id}/send-status`),
    getEmailTrackingStats: (startDate, endDate) =>
      request("/api/email/tracking-stats" + dateRangeQuery(startDate, endDate)),
    getEmailSummary: (startDate, endDate) =>
      request("/api/email/summary" + dateRangeQuery(startDate, endDate)),
    createBuyer: (data) => mutate("/api/buyers", "POST", data),
    searchBuyersUSA: (productName, resultLimit, state, city, country) =>
      mutate("/api/buyers/search-usa", "POST", { productName, resultLimit, state, city, country }),
    getBuyersByProduct: (productName) =>
      request(`/api/buyers/product/${encodeURIComponent(productName)}`),
    discoverEmails: (buyerIds) =>
      mutate("/api/email-discovery/discover", "POST", { buyerIds }),
    getLeads: () => request("/api/leads"),
    addLead: (data) => mutate("/api/leads", "POST", data),
    updateLead: (id, data) => mutate(`/api/leads/${id}`, "PUT", data),
    deleteLead: (id) => mutate(`/api/leads/${id}`, "DELETE"),
    getResponses: () => request("/api/leads/responses"),
    addResponse: (data) => mutate("/api/leads/responses", "POST", data),
    getLeadsAndResponsesStats: () => request("/api/leads/stats"),
    checkForReplies: () => mutate("/api/leads/check-replies", "POST", {}),
    getImapStatus: () => request("/api/leads/imap-status"),
    checkHealth,
  };
})();
