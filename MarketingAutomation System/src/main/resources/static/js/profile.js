const Profile = (() => {
  const EMAIL_RE = /^[A-Za-z0-9+_.\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}$/;

  async function render(container) {
    container.innerHTML = `
      <div class="panel">
        <div class="panel-body">
          <div class="state-message"><div class="spinner"></div><p>Loading profile...</p></div>
        </div>
      </div>
    `;
    try {
      const profile = await API.getProfile();
      renderView(container, profile);
    } catch (err) {
      container.innerHTML = `
        <div class="panel">
          <div class="panel-body">
            <div class="state-message error-state">
              <div class="state-icon">&#9888;</div>
              <p>${escapeHtml(err.message)}</p>
            </div>
          </div>
        </div>
      `;
    }
  }

  function bindPasswordToggles(root) {
    root.querySelectorAll("[data-toggle-password]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const input = document.getElementById(btn.dataset.togglePassword);
        if (!input) return;
        const showing = input.type === "text";
        input.type = showing ? "password" : "text";
        btn.textContent = showing ? "Show" : "Hide";
      });
    });
  }

  function setButtonLoading(btn, loading, normalText, loadingText) {
    if (!btn) return;
    btn.disabled = loading;
    btn.innerHTML = loading
      ? `<span class="btn-spinner"></span> ${escapeHtml(loadingText)}`
      : escapeHtml(normalText);
  }

  function renderView(container, profile) {
    container.innerHTML = `
      <div class="profile-grid">
        <div class="panel">
          <div class="panel-header">
            <h2>Account Information</h2>
            ${profile.legacyOwner ? badge("DEMO ACCOUNT") : badge("ACTIVE")}
          </div>
          <div class="panel-body">
            <div class="detail-row">
              <span class="detail-label">Login Email</span>
              <span class="detail-value">${escapeHtml(profile.loginEmail)}</span>
            </div>
            <div class="detail-row">
              <span class="detail-label">Sending Email</span>
              <span class="detail-value">${escapeHtml(profile.sendingEmail || "Not configured")}</span>
            </div>
            <div class="detail-row">
              <span class="detail-label">Firecrawl API Key</span>
              <span class="detail-value">
                ${profile.firecrawlApiKeyConfigured
                  ? `<span class="masked-secret">fc-••••••••••••••••</span> ${badge("CONFIGURED")}`
                  : badge("NOT SET")}
              </span>
            </div>
            <div class="detail-row">
              <span class="detail-label">Gmail App Password</span>
              <span class="detail-value">
                ${profile.gmailAppPasswordConfigured
                  ? `<span class="masked-secret">•••• •••• •••• ••••</span> ${badge("CONFIGURED")}`
                  : badge("NOT SET")}
              </span>
            </div>
            <div class="detail-row">
              <span class="detail-label">Account Created</span>
              <span class="detail-value">${formatDateTime(profile.createdAt)}</span>
            </div>
            <div class="detail-row">
              <span class="detail-label">Last Updated</span>
              <span class="detail-value">${formatDateTime(profile.updatedAt)}</span>
            </div>
            <p class="field-hint" style="margin-top: 12px;">
              Login email is fixed for account identity. Saved API keys and App Passwords are encrypted at rest and never displayed after saving.
            </p>
          </div>
        </div>

        <div class="panel">
          <div class="panel-header">
            <h2>Firecrawl Settings</h2>
          </div>
          <div class="panel-body">
            <div class="detail-row" style="margin-bottom: 14px;">
              <span class="detail-label">Current Status</span>
              <span class="detail-value">
                ${profile.firecrawlApiKeyConfigured
                  ? `<span class="masked-secret">fc-••••••••••••••••</span> ${badge("CONFIGURED")}`
                  : badge("NOT SET")}
              </span>
            </div>
            <form id="firecrawlUpdateForm" class="profile-form" novalidate>
              <div class="form-group">
                <label for="newFirecrawlKey">Update Firecrawl API Key <span class="required">*</span></label>
                <div class="password-input-wrap">
                  <input type="password" id="newFirecrawlKey" required autocomplete="off" placeholder="Enter new Firecrawl API key" />
                  <button type="button" class="password-toggle-btn" data-toggle-password="newFirecrawlKey">Show</button>
                </div>
                <span class="error-msg" id="err-newFirecrawlKey"></span>
                <p class="field-hint">
                  Get your API key from Firecrawl:
                  <a href="https://www.firecrawl.dev/" target="_blank" rel="noopener noreferrer">https://www.firecrawl.dev/</a>
                </p>
              </div>
              <div id="firecrawlFeedback"></div>
              <button type="submit" class="btn btn-primary" id="saveFirecrawlBtn">Save &amp; Validate Key</button>
            </form>
          </div>
        </div>

        <div class="panel">
          <div class="panel-header">
            <h2>Email Sending Settings</h2>
          </div>
          <div class="panel-body">
            <p class="section-hint">
              Your sending email and Gmail App Password are used exclusively for your outbound buyer outreach. You can use the same email as your login email or a different Gmail account.
            </p>

            <form id="sendingEmailUpdateForm" class="profile-form" novalidate style="margin-bottom: 20px;">
              <div class="form-group">
                <label for="newSendingEmail">Sending Email Address <span class="required">*</span></label>
                <input type="email" id="newSendingEmail" required value="${escapeHtml(profile.sendingEmail || "")}" placeholder="sender@gmail.com" />
                <span class="error-msg" id="err-newSendingEmail"></span>
              </div>
              <div id="sendingEmailFeedback"></div>
              <button type="submit" class="btn btn-secondary" id="saveSendingEmailBtn">Update Sending Email</button>
            </form>

            <div class="form-section" style="margin-bottom: 0; padding-top: 16px; border-top: 1px solid var(--color-border);">
              <form id="appPasswordUpdateForm" class="profile-form" novalidate>
                <div class="form-group">
                  <label for="newGmailAppPassword">Change Gmail App Password <span class="required">*</span></label>
                  <div class="password-input-wrap">
                    <input type="password" id="newGmailAppPassword" required autocomplete="off" placeholder="Enter new 16-character Gmail App Password" />
                    <button type="button" class="password-toggle-btn" data-toggle-password="newGmailAppPassword">Show</button>
                  </div>
                  <span class="error-msg" id="err-newGmailAppPassword"></span>
                  <p class="field-hint">
                    Need an App Password?
                    <a href="https://support.google.com/accounts/answer/185833" target="_blank" rel="noopener noreferrer">https://support.google.com/accounts/answer/185833</a>
                  </p>
                </div>
                <div id="appPasswordFeedback"></div>
                <button type="submit" class="btn btn-primary" id="saveAppPasswordBtn">Save &amp; Validate App Password</button>
              </form>
            </div>
          </div>
        </div>
      </div>
    `;

    bindPasswordToggles(container);

    function showFeedback(targetId, message, isError) {
      const el = document.getElementById(targetId);
      if (!el) return;
      el.innerHTML = `<div class="auth-alert ${isError ? "error" : "success"}" style="margin-bottom:0;">${escapeHtml(message)}</div>`;
    }

    document.getElementById("firecrawlUpdateForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const errEl = document.getElementById("err-newFirecrawlKey");
      const key = document.getElementById("newFirecrawlKey").value.trim();
      errEl.textContent = "";
      errEl.style.display = "none";

      if (!key || key.length < 8 || /\s/.test(key)) {
        errEl.textContent = "Enter a valid Firecrawl API key (at least 8 characters, no spaces).";
        errEl.style.display = "block";
        return;
      }

      const btn = document.getElementById("saveFirecrawlBtn");
      setButtonLoading(btn, true, "Save & Validate Key", "Validating...");
      try {
        const res = await API.updateFirecrawlKey(key);
        showToast(res.message || "Firecrawl API key updated", "success");
        renderView(container, res.data);
      } catch (err) {
        showFeedback("firecrawlFeedback", err.message, true);
        showToast(err.message, "error");
        setButtonLoading(btn, false, "Save & Validate Key", "Validating...");
      }
    });

    document.getElementById("sendingEmailUpdateForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const errEl = document.getElementById("err-newSendingEmail");
      const sendingEmail = document.getElementById("newSendingEmail").value.trim();
      errEl.textContent = "";
      errEl.style.display = "none";

      if (!EMAIL_RE.test(sendingEmail)) {
        errEl.textContent = "Enter a valid sending email address.";
        errEl.style.display = "block";
        return;
      }

      const btn = document.getElementById("saveSendingEmailBtn");
      setButtonLoading(btn, true, "Update Sending Email", "Saving...");
      try {
        const res = await API.updateSendingEmail(sendingEmail);
        showToast(res.message || "Sending email updated", "success");
        renderView(container, res.data);
      } catch (err) {
        showFeedback("sendingEmailFeedback", err.message, true);
        showToast(err.message, "error");
        setButtonLoading(btn, false, "Update Sending Email", "Saving...");
      }
    });

    document.getElementById("appPasswordUpdateForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const errEl = document.getElementById("err-newGmailAppPassword");
      const pwd = document.getElementById("newGmailAppPassword").value;
      errEl.textContent = "";
      errEl.style.display = "none";

      if (!pwd || pwd.replace(/\s+/g, "").length < 8) {
        errEl.textContent = "Enter a valid Gmail App Password (at least 8 characters).";
        errEl.style.display = "block";
        return;
      }

      const btn = document.getElementById("saveAppPasswordBtn");
      setButtonLoading(btn, true, "Save & Validate App Password", "Validating SMTP...");
      try {
        const res = await API.updateGmailAppPassword(pwd);
        showToast(res.message || "Gmail App Password updated", "success");
        renderView(container, res.data);
      } catch (err) {
        showFeedback("appPasswordFeedback", err.message, true);
        showToast(err.message, "error");
        setButtonLoading(btn, false, "Save & Validate App Password", "Validating SMTP...");
      }
    });
  }

  return { render };
})();
