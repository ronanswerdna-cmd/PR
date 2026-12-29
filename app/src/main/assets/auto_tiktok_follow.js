(function() {
  try {
    // 1. Détection immédiate de Captcha ou blocage temporaire TikTok
    const captcha = document.querySelector('#captcha-verify-image, .captcha_verify_container, [id*="captcha"], [class*="captcha"]');
    const bodyTxt = (document.body ? document.body.innerText : "").toLowerCase();
    if (captcha || bodyTxt.includes("vous suivez trop vite") || bodyTxt.includes("following too fast") || bodyTxt.includes("vérifiez pour continuer")) {
      return JSON.stringify({ r: "captcha", rateLimited: true, msg: "Protection ou limite TikTok détectée" });
    }

    // 2. Recherche du bouton principal d'abonnement
    let btn = document.querySelector('[data-e2e="follow-button"]');
    if (!btn) {
      const allButtons = Array.from(document.querySelectorAll("button"));
      btn = allButtons.find(b => {
        const t = (b.innerText || b.textContent || "").trim().toLowerCase();
        return t === "s'abonner" || t === "follow" || t === "suivre" || t === "abonné" || t === "following" || t === "amis" || t === "friends";
      }) || null;
    }

    if (!btn) {
      return JSON.stringify({ r: "notfound", rateLimited: false, msg: "Bouton S'abonner introuvable" });
    }

    const label = (btn.innerText || btn.textContent || "").trim().toLowerCase();
    if (label.includes("abonné") || label.includes("following") || label.includes("amis") || label.includes("friends") || label.includes("demandé") || label.includes("requested")) {
      return JSON.stringify({ r: "already", rateLimited: false, msg: "Déjà abonné sur TikTok" });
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
      msg: "Clic S'abonner TikTok effectué"
    });
  } catch (e) {
    return JSON.stringify({ r: "error", rateLimited: false, msg: String(e) });
  }
})();
