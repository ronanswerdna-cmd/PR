(function() {
  try {
    const loginBtn = document.querySelector('[data-e2e="top-login-button"], [data-e2e="login-button"], a[href*="/login"]');
    const profileEl = document.querySelector('[data-e2e="nav-profile"], a[href^="/@"]');
    let username = "";

    if (profileEl) {
      const href = profileEl.getAttribute("href") || "";
      const match = href.match(/\/@([a-zA-Z0-9._]+)/);
      if (match && match[1]) username = match[1];
    }

    if (!username) {
      const stateScript = document.getElementById("__UNIVERSAL_DATA_FOR_REHYDRATION__") || document.getElementById("SIGI_STATE");
      if (stateScript && stateScript.textContent) {
        const userMatch = stateScript.textContent.match(/"uniqueId"\s*:\s*"([a-zA-Z0-9._]+)"/);
        if (userMatch && userMatch[1]) username = userMatch[1];
      }
    }

    if (username) {
      return JSON.stringify({ r: "ok", username: username, loginRequired: false });
    }
    if (!loginBtn && document.cookie && document.cookie.indexOf("sessionid") !== -1) {
      return JSON.stringify({ r: "ok", username: "tiktok_actif", loginRequired: false });
    }

    return JSON.stringify({ r: "none", username: "", loginRequired: true });
  } catch (e) {
    return JSON.stringify({ r: "error", username: "", loginRequired: true });
  }
})();
