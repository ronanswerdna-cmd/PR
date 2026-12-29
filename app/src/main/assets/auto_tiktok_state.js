(function() {
  try {
    const bodyTxt = (document.body ? document.body.innerText : "").toLowerCase();
    if (bodyTxt.includes("vous suivez trop vite") || bodyTxt.includes("following too fast") || bodyTxt.includes("vous aimez trop vite")) {
      return JSON.stringify({ r: "blocked", rateLimited: true });
    }

    // Vérification Abonnement resté actif
    const followBtn = document.querySelector('[data-e2e="follow-button"]');
    if (followBtn) {
      const label = (followBtn.innerText || followBtn.textContent || "").trim().toLowerCase();
      if (label.includes("abonné") || label.includes("following") || label.includes("amis") || label.includes("friends") || label.includes("demandé")) {
        return JSON.stringify({ r: "done", rateLimited: false });
      }
    }

    // Vérification Like resté actif
    const icon = document.querySelector('[data-e2e="like-icon"], [data-e2e="browse-like-icon"], [data-e2e="feed-like-icon"]');
    const btn = icon ? (icon.closest("button") || icon.parentElement) : null;
    if (btn && btn.getAttribute("aria-pressed") === "true") {
      return JSON.stringify({ r: "done", rateLimited: false });
    }

    return JSON.stringify({ r: "pending", rateLimited: false });
  } catch (e) {
    return JSON.stringify({ r: "unknown", rateLimited: false });
  }
})();
