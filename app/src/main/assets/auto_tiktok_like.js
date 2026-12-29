(function() {
  try {
    const captcha = document.querySelector('#captcha-verify-image, .captcha_verify_container, [id*="captcha"]');
    const bodyTxt = (document.body ? document.body.innerText : "").toLowerCase();
    if (captcha || bodyTxt.includes("vous aimez trop vite") || bodyTxt.includes("tapping too fast")) {
      return JSON.stringify({ r: "captcha", rateLimited: true, msg: "Limite J'aime TikTok détectée" });
    }

    const icon = document.querySelector('[data-e2e="like-icon"], [data-e2e="browse-like-icon"], [data-e2e="feed-like-icon"]');
    const btn = icon ? (icon.closest("button") || icon.parentElement) : null;

    if (!btn) {
      return JSON.stringify({ r: "notfound", rateLimited: false, msg: "Bouton Like TikTok introuvable" });
    }

    const pressed = btn.getAttribute("aria-pressed");
    if (pressed === "true") {
      return JSON.stringify({ r: "already", rateLimited: false, msg: "Vidéo TikTok déjà aimée" });
    }

    btn.scrollIntoView({ behavior: "instant", block: "center" });
    const rect = btn.getBoundingClientRect();
    const cx = rect.left + rect.width / 2;
    const cy = rect.top + rect.height / 2;

    btn.click();

    return JSON.stringify({
      r: "clicked",
      rateLimited: false,
      cx: cx,
      cy: cy,
      vw: window.innerWidth,
      vh: window.innerHeight,
      msg: "Clic Like TikTok effectué"
    });
  } catch (e) {
    return JSON.stringify({ r: "error", rateLimited: false, msg: String(e) });
  }
})();
