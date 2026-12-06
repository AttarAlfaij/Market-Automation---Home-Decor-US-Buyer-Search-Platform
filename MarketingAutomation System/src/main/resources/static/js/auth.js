const Auth = (() => {
  const EMAIL_RE = /^[A-Za-z0-9+_.\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}$/;

  let mode = "login"; // login | signup | forgot | reset
  let presetResetToken = "";
  let pendingMessage = null;

  function render(container, initialMode, resetToken, bannerMsg) {
    if (initialMode) mode = initialMode;
    if (resetToken) presetResetToken = resetToken;
    if (bannerMsg) pendingMessage = bannerMsg;

    const cardWidthClass = mode === "signup" ? "auth-card auth-card-wide" : "auth-card";

    container.innerHTML = `
      <div class="auth-wrapper">
        <div class="${cardWidthClass}">
          <div class="auth-header">
            <div class="auth-brand"><span>&#9889;</span> MarketAuto</div>
            <p class="auth-subtitle">Export Marketing Automation Platform</p>
          </div>

          <div class="auth-tabs" role="tablist">
            <button type="button" class="auth-tab ${mode === "login" ? "active" : ""}" data-auth-tab="login">Sign In</button>
            <button type="button" class="auth-tab ${mode === "signup" ? "active" : ""}" data-auth-tab="signup">Create Account</button>
            <button type="button" class="auth-tab ${mode === "forgot" || mode === "reset" ? "active" : ""}" data-auth-tab="forgot">Reset Password</button>
          </div>

          <div id="authMessage"></div>
          <div id="authFormBody"></div>
        </div>
      </div>
    `;

    if (pendingMessage) {
      showMessage(pendingMessage.text, pendingMessage.isError);
      pendingMessage = null;
    }

    container.querySelectorAll("[data-auth-tab]").forEach((btn) => {
      btn.addEventListener("click", () => {
        mode = btn.dataset.authTab;
        render(container);
      });
    });

    renderFormBody(container);
  }

  function showMessage(text, isError) {
    const el = document.getElementById("authMessage");
    if (!el) return;
    if (!text) {
      el.innerHTML = "";
      return;
    }
    el.innerHTML = `<div class="auth-alert ${isError ? "error" : "success"}" role="alert">${escapeHtml(text)}</div>`;
  }

  function bindPasswordToggles(root) {
    root.querySelectorAll("[data-toggle-password]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const input = document.getElementById(btn.dataset.togglePassword);
        if (!input) return;
        const showing = input.type === "text";
        input.type = showing ? "password" : "text";
        btn.textContent = showing ? "Show" : "Hide";
        btn.setAttribute("aria-label", showing ? "Show secret value" : "Hide secret value");
      });
    });
  }

  function setFieldError(inputId, msg) {
    const input = document.getElementById(inputId);
    const err = document.getElementById("err-" + inputId);
    if (input) input.classList.toggle("error", !!msg);
    if (err) {
      err.textContent = msg || "";
      err.style.display = msg ? "block" : "none";
    }
  }

  function clearAllFieldErrors(ids) {
    ids.forEach((id) => setFieldError(id, ""));
  }

  function setButtonLoading(btn, loading, normalLabel, loadingLabel) {
    if (!btn) return;
    btn.disabled = loading;
    btn.innerHTML = loading
      ? `<span class="btn-spinner"></span> ${escapeHtml(loadingLabel)}`
      : escapeHtml(normalLabel);
  }

  function validatePasswordStrength(password) {
    if (!password || password.length < 8 || password.length > 128) {
      return "Password must be between 8 and 128 characters.";
    }
    if (!/[A-Za-z]/.test(password) || !/\d/.test(password)) {
      return "Password must include at least one letter and one number.";
    }
    return "";
  }

  function renderFormBody(container) {
    const body = document.getElementById("authFormBody");
    if (!body) return;

    if (mode === "login") {
      body.innerHTML = `
        <form id="loginForm" class="auth-form" novalidate>
          <div class="form-group">
            <label for="loginEmail">Login Email <span class="required">*</span></label>
            <input type="email" id="loginEmail" required autocomplete="email" placeholder="you@example.com" />
            <span class="error-msg" id="err-loginEmail"></span>
          </div>
          <div class="form-group">
            <label for="loginPassword">Password <span class="required">*</span></label>
            <div class="password-input-wrap">
              <input type="password" id="loginPassword" required autocomplete="current-password" placeholder="Enter your password" />
              <button type="button" class="password-toggle-btn" data-toggle-password="loginPassword">Show</button>
            </div>
            <span class="error-msg" id="err-loginPassword"></span>
          </div>
          <div class="auth-options-row">
            <label class="checkbox-label">
              <input type="checkbox" id="rememberMe" />
              <span>Remember me on this browser</span>
            </label>
            <a href="#forgot-password" id="gotoForgotLink" class="auth-link">Forgot Password?</a>
          </div>
          <button type="submit" class="btn btn-primary auth-submit" id="loginSubmitBtn">Sign In</button>
          <div class="auth-footer-link">
            Don't have an account? <a href="#signup" id="gotoSignupLink" class="auth-link">Create Account</a>
          </div>
        </form>
      `;

      bindPasswordToggles(body);

      document.getElementById("gotoForgotLink").addEventListener("click", (e) => {
        e.preventDefault();
        mode = "forgot";
        render(container);
      });
      document.getElementById("gotoSignupLink").addEventListener("click", (e) => {
        e.preventDefault();
        mode = "signup";
        render(container);
      });

      document.getElementById("loginForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        showMessage("", false);
        clearAllFieldErrors(["loginEmail", "loginPassword"]);

        const loginEmail = document.getElementById("loginEmail").value.trim();
        const password = document.getElementById("loginPassword").value;
        const rememberMe = document.getElementById("rememberMe").checked;

        let hasErr = false;
        if (!EMAIL_RE.test(loginEmail)) {
          setFieldError("loginEmail", "Enter a valid login email address.");
          hasErr = true;
        }
        if (!password) {
          setFieldError("loginPassword", "Password is required.");
          hasErr = true;
        }
        if (hasErr) return;

        const btn = document.getElementById("loginSubmitBtn");
        setButtonLoading(btn, true, "Sign In", "Signing in...");
        try {
          await API.login({ loginEmail, password }, rememberMe);
          showToast("Signed in successfully", "success");
          App.onLoginSuccess();
        } catch (err) {
          showMessage(err.message, true);
          setButtonLoading(btn, false, "Sign In", "Signing in...");
        }
      });
      return;
    }

    if (mode === "signup") {
      body.innerHTML = `
        <form id="signupForm" class="auth-form" novalidate>
          <div class="auth-section">
            <h3 class="auth-section-title">Account Details</h3>
            <div class="form-group">
              <label for="signupLoginEmail">Login Email <span class="required">*</span></label>
              <input type="email" id="signupLoginEmail" required autocomplete="email" placeholder="you@example.com" />
              <span class="error-msg" id="err-signupLoginEmail"></span>
            </div>
            <div class="auth-grid-2">
              <div class="form-group">
                <label for="signupPassword">Password <span class="required">*</span></label>
                <div class="password-input-wrap">
                  <input type="password" id="signupPassword" required autocomplete="new-password" placeholder="Min 8 chars, letter &amp; number" />
                  <button type="button" class="password-toggle-btn" data-toggle-password="signupPassword">Show</button>
                </div>
                <span class="error-msg" id="err-signupPassword"></span>
              </div>
              <div class="form-group">
                <label for="signupConfirmPassword">Confirm Password <span class="required">*</span></label>
                <div class="password-input-wrap">
                  <input type="password" id="signupConfirmPassword" required autocomplete="new-password" placeholder="Re-enter password" />
                  <button type="button" class="password-toggle-btn" data-toggle-password="signupConfirmPassword">Show</button>
                </div>
                <span class="error-msg" id="err-signupConfirmPassword"></span>
              </div>
            </div>
          </div>

          <div class="auth-section">
            <h3 class="auth-section-title">Firecrawl Configuration</h3>
            <div class="form-group">
              <label for="signupFirecrawlKey">Firecrawl API Key <span class="required">*</span></label>
              <div class="password-input-wrap">
                <input type="password" id="signupFirecrawlKey" required autocomplete="off" placeholder="fc-..." />
                <button type="button" class="password-toggle-btn" data-toggle-password="signupFirecrawlKey">Show</button>
              </div>
              <span class="error-msg" id="err-signupFirecrawlKey"></span>
              <p class="field-hint">
                Get your API key from Firecrawl:
                <a href="https://www.firecrawl.dev/" target="_blank" rel="noopener noreferrer">https://www.firecrawl.dev/</a>
              </p>
            </div>
          </div>

          <div class="auth-section">
            <h3 class="auth-section-title">Email Sending Configuration</h3>
            <p class="section-hint">
              This email account will be used to send buyer outreach emails. Your login email and sending email can be the same or different.
            </p>
            <div class="form-group">
              <label for="signupSendingEmail">Sending Email Address <span class="required">*</span></label>
              <input type="email" id="signupSendingEmail" required autocomplete="off" placeholder="sender@gmail.com" />
              <span class="error-msg" id="err-signupSendingEmail"></span>
            </div>
            <div class="form-group">
              <label for="signupGmailAppPassword">Gmail App Password <span class="required">*</span></label>
              <div class="password-input-wrap">
                <input type="password" id="signupGmailAppPassword" required autocomplete="off" placeholder="16-character Gmail App Password" />
                <button type="button" class="password-toggle-btn" data-toggle-password="signupGmailAppPassword">Show</button>
              </div>
              <span class="error-msg" id="err-signupGmailAppPassword"></span>
              <p class="field-hint">
                How to create a Gmail App Password:
                <a href="https://support.google.com/accounts/answer/185833" target="_blank" rel="noopener noreferrer">https://support.google.com/accounts/answer/185833</a>
              </p>
            </div>
          </div>

          <button type="submit" class="btn btn-primary auth-submit" id="signupSubmitBtn">Create Account</button>
          <div class="auth-footer-link">
            Already have an account? <a href="#login" id="gotoLoginFromSignup" class="auth-link">Sign In</a>
          </div>
        </form>
      `;

      bindPasswordToggles(body);

      document.getElementById("gotoLoginFromSignup").addEventListener("click", (e) => {
        e.preventDefault();
        mode = "login";
        render(container);
      });

      document.getElementById("signupForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        showMessage("", false);
        const ids = [
          "signupLoginEmail", "signupPassword", "signupConfirmPassword",
          "signupFirecrawlKey", "signupSendingEmail", "signupGmailAppPassword",
        ];
        clearAllFieldErrors(ids);

        const loginEmail = document.getElementById("signupLoginEmail").value.trim();
        const password = document.getElementById("signupPassword").value;
        const confirmPassword = document.getElementById("signupConfirmPassword").value;
        const firecrawlApiKey = document.getElementById("signupFirecrawlKey").value.trim();
        const sendingEmail = document.getElementById("signupSendingEmail").value.trim();
        const gmailAppPassword = document.getElementById("signupGmailAppPassword").value;

        let hasErr = false;
        if (!EMAIL_RE.test(loginEmail)) {
          setFieldError("signupLoginEmail", "Enter a valid login email address.");
          hasErr = true;
        }
        const pwErr = validatePasswordStrength(password);
        if (pwErr) {
          setFieldError("signupPassword", pwErr);
          hasErr = true;
        }
        if (confirmPassword !== password) {
          setFieldError("signupConfirmPassword", "Confirm password does not match password.");
          hasErr = true;
        }
        if (!firecrawlApiKey || firecrawlApiKey.length < 8 || /\s/.test(firecrawlApiKey)) {
          setFieldError("signupFirecrawlKey", "Enter a valid Firecrawl API key (at least 8 characters, no spaces).");
          hasErr = true;
        }
        if (!EMAIL_RE.test(sendingEmail)) {
          setFieldError("signupSendingEmail", "Enter a valid sending email address.");
          hasErr = true;
        }
        if (!gmailAppPassword || gmailAppPassword.replace(/\s+/g, "").length < 8) {
          setFieldError("signupGmailAppPassword", "Enter a valid Gmail App Password (at least 8 characters).");
          hasErr = true;
        }
        if (hasErr) return;

        const btn = document.getElementById("signupSubmitBtn");
        setButtonLoading(btn, true, "Create Account", "Creating account...");
        try {
          await API.signup({
            loginEmail,
            password,
            confirmPassword,
            firecrawlApiKey,
            sendingEmail,
            gmailAppPassword,
          });
          showToast("Account created successfully", "success");
          App.onLoginSuccess();
        } catch (err) {
          showMessage(err.message, true);
          setButtonLoading(btn, false, "Create Account", "Creating account...");
        }
      });
      return;
    }

    if (mode === "forgot") {
      body.innerHTML = `
        <form id="forgotForm" class="auth-form" novalidate>
          <p class="section-hint">
            Enter your registered login email address. If an account exists, we will send password reset instructions.
          </p>
          <div class="form-group">
            <label for="forgotEmail">Registered Login Email <span class="required">*</span></label>
            <input type="email" id="forgotEmail" required autocomplete="email" placeholder="you@example.com" />
            <span class="error-msg" id="err-forgotEmail"></span>
          </div>
          <button type="submit" class="btn btn-primary auth-submit" id="forgotSubmitBtn">Send Reset Instructions</button>
          <div class="auth-options-row">
            <a href="#reset-password" id="gotoResetLink" class="auth-link">Have a reset token?</a>
            <a href="#login" id="gotoLoginFromForgot" class="auth-link">Back to Sign In</a>
          </div>
        </form>
      `;

      document.getElementById("gotoResetLink").addEventListener("click", (e) => {
        e.preventDefault();
        mode = "reset";
        render(container);
      });
      document.getElementById("gotoLoginFromForgot").addEventListener("click", (e) => {
        e.preventDefault();
        mode = "login";
        render(container);
      });

      document.getElementById("forgotForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        showMessage("", false);
        clearAllFieldErrors(["forgotEmail"]);
        const email = document.getElementById("forgotEmail").value.trim();
        if (!EMAIL_RE.test(email)) {
          setFieldError("forgotEmail", "Enter a valid email address.");
          return;
        }
        const btn = document.getElementById("forgotSubmitBtn");
        setButtonLoading(btn, true, "Send Reset Instructions", "Sending...");
        try {
          const res = await API.forgotPassword(email);
          showMessage(res.message || "If an account exists for that email, password reset instructions have been sent.", false);
        } catch (err) {
          showMessage(err.message, true);
        } finally {
          setButtonLoading(btn, false, "Send Reset Instructions", "Sending...");
        }
      });
      return;
    }

    body.innerHTML = `
      <form id="resetForm" class="auth-form" novalidate>
        <p class="section-hint">
          Enter your single-use reset token and choose a new password.
        </p>
        <div class="form-group">
          <label for="resetToken">Reset Token <span class="required">*</span></label>
          <input type="text" id="resetToken" required value="${escapeHtml(presetResetToken)}" placeholder="Paste reset token from email" />
          <span class="error-msg" id="err-resetToken"></span>
        </div>
        <div class="form-group">
          <label for="resetNewPassword">New Password <span class="required">*</span></label>
          <div class="password-input-wrap">
            <input type="password" id="resetNewPassword" required autocomplete="new-password" placeholder="Min 8 chars, letter &amp; number" />
            <button type="button" class="password-toggle-btn" data-toggle-password="resetNewPassword">Show</button>
          </div>
          <span class="error-msg" id="err-resetNewPassword"></span>
        </div>
        <div class="form-group">
          <label for="resetConfirmPassword">Confirm New Password <span class="required">*</span></label>
          <div class="password-input-wrap">
            <input type="password" id="resetConfirmPassword" required autocomplete="new-password" placeholder="Confirm new password" />
            <button type="button" class="password-toggle-btn" data-toggle-password="resetConfirmPassword">Show</button>
          </div>
          <span class="error-msg" id="err-resetConfirmPassword"></span>
        </div>
        <button type="submit" class="btn btn-primary auth-submit" id="resetSubmitBtn">Reset Password</button>
        <div class="auth-footer-link">
          <a href="#login" id="gotoLoginFromReset" class="auth-link">Back to Sign In</a>
        </div>
      </form>
    `;

    bindPasswordToggles(body);

    document.getElementById("gotoLoginFromReset").addEventListener("click", (e) => {
      e.preventDefault();
      mode = "login";
      render(container);
    });

    document.getElementById("resetForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      showMessage("", false);
      clearAllFieldErrors(["resetToken", "resetNewPassword", "resetConfirmPassword"]);

      const token = document.getElementById("resetToken").value.trim();
      const newPassword = document.getElementById("resetNewPassword").value;
      const confirmPassword = document.getElementById("resetConfirmPassword").value;

      let hasErr = false;
      if (!token) {
        setFieldError("resetToken", "Reset token is required.");
        hasErr = true;
      }
      const pwErr = validatePasswordStrength(newPassword);
      if (pwErr) {
        setFieldError("resetNewPassword", pwErr);
        hasErr = true;
      }
      if (confirmPassword !== newPassword) {
        setFieldError("resetConfirmPassword", "Confirm password does not match new password.");
        hasErr = true;
      }
      if (hasErr) return;

      const btn = document.getElementById("resetSubmitBtn");
      setButtonLoading(btn, true, "Reset Password", "Resetting...");
      try {
        const res = await API.resetPassword({ token, newPassword, confirmPassword });
        presetResetToken = "";
        showToast(res.message || "Password reset successfully", "success");
        mode = "login";
        render(container, "login", "", {
          text: "Your password has been updated. Please sign in with your new password.",
          isError: false,
        });
      } catch (err) {
        showMessage(err.message, true);
        setButtonLoading(btn, false, "Reset Password", "Resetting...");
      }
    });
  }

  return { render };
})();
