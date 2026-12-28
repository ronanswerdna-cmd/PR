package com.example.service

import com.example.browser.RestrictedWebViewFactory
import com.example.data.AppRepository
import com.example.domain.BotPhase
import com.example.domain.EngineSnapshot
import com.example.domain.IgFollowResult
import com.example.domain.IgLikeResult
import com.example.domain.IgStateResult
import com.example.domain.LinkResult
import com.example.domain.LogLevel
import com.example.domain.PanelResult
import com.example.domain.SelectResult
import com.example.domain.SiteTarget
import com.example.domain.StartResult
import com.example.domain.StatsSnapshot
import com.example.domain.TaskMode
import com.example.domain.VerifyResult
import com.example.domain.WarmupResult
import com.example.domain.WhoAmIResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import org.json.JSONObject
import kotlin.random.Random

class AutoTaskEngine(
    private val webViewFactory: RestrictedWebViewFactory,
    private val scriptLoader: ScriptAssetLoader,
    private val repository: AppRepository
) {
    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    suspend fun runLoop() {
        var batchCount = 0
        var sessionTotal = 0
        var tasksSinceStats = repository.preferences.config.value.statsIntervalTasks
        var lastKind = "follow"
        var lastTaskKey = ""

        updateSnapshot {
            it.copy(
                isRunning = true,
                phase = BotPhase.CHECKING_ACCOUNTS,
                currentMessage = "Vérification du compte Instagram...",
                batchCompleted = 0
            )
        }

        try {
            // 1a. ig_whoami.js -> { r: "ok"|"none", u: string, login: boolean }
            val whoAmI = runWhoAmI()
            if (whoAmI.loginRequired) {
                repository.log(LogLevel.ERROR, "WhoAmI", "Session Instagram expirée : reconnexion requise")
                updateSnapshot { it.copy(phase = BotPhase.PAUSED_OBSTACLE, currentMessage = "Connexion Instagram requise") }
                return
            }
            if (whoAmI.r == "ok" && whoAmI.username.isNotBlank()) {
                repository.saveSession(SiteTarget.INSTAGRAM, true, whoAmI.username)
                repository.log(LogLevel.SUCCESS, "WhoAmI", "Compte Instagram actif : @${whoAmI.username}")
                updateSnapshot { it.copy(lastInstagramHandle = whoAmI.username) }
            }

            while (currentCoroutineContext().isActive) {
                val cfg = repository.preferences.config.value
                val (allowFollow, allowLike) = modeFlags(cfg.taskMode)

                // Cycle anti-ban : toutes les 50 tâches -> pause 900s + auto_ig_warmup.js (max 3 likes)
                if (batchCount >= cfg.batchTaskLimit) {
                    runCooldownWithWarmup(cfg.batchCooldownSeconds, cfg.warmupMaxLikes)
                    batchCount = 0
                    tasksSinceStats = cfg.statsIntervalTasks
                    continue
                }

                // 1b. auto_stats.js toutes les 10 tâches -> { r, balance, gain, count, verifying, rejected, validated, paid_total }
                if (tasksSinceStats >= cfg.statsIntervalTasks) {
                    updateSnapshot {
                        it.copy(
                            phase = BotPhase.FETCHING_STATS,
                            activeSite = SiteTarget.PR_SOCIAL,
                            currentMessage = "Lecture des statistiques PR.SOCIAL"
                        )
                    }
                    val stats = runStats()
                    if (stats.r == "ok") {
                        updateSnapshot { it.copy(stats = stats) }
                        repository.log(
                            LogLevel.INFO,
                            "Stats",
                            "Solde ${stats.formattedBalance} · Jour ${stats.formattedGain} (${stats.count ?: 0}) · Vérif ${stats.verifying ?: 0} · Validées ${stats.validated ?: 0}"
                        )
                    }
                    tasksSinceStats = 0
                }

                // 2. auto_select.js -> gère __pbAllowFollow / __pbAllowLike / __pbTried / bannière pr_pause
                updateSnapshot {
                    it.copy(
                        phase = BotPhase.SELECTING_TASK,
                        activeSite = SiteTarget.PR_SOCIAL,
                        currentMessage = "Scan des tâches (${cfg.taskMode.label})"
                    )
                }
                val select = runSelect(allowFollow, allowLike, skipContinue = false, waitInProgress = false)
                when (select.r) {
                    "login" -> {
                        repository.log(LogLevel.ERROR, "Select", "Session PR.SOCIAL expirée")
                        updateSnapshot { it.copy(phase = BotPhase.PAUSED_OBSTACLE, currentMessage = "Connexion PR.SOCIAL requise") }
                        return
                    }
                    "pr_pause" -> {
                        val waitSec = select.pauseSeconds.coerceIn(30, 3600)
                        repository.log(LogLevel.WARN, "AntiBan", "Bannière pause PR.SOCIAL (${select.scope}) : ${waitSec}s — ${select.hint}")
                        updateSnapshot { it.copy(phase = BotPhase.PAUSED_OBSTACLE, currentMessage = "Pause PR.SOCIAL (${waitSec}s)") }
                        interruptibleDelaySeconds(waitSec)
                        continue
                    }
                    "pending_verify" -> {
                        lastKind = select.kind
                        val verified = runVerifyLoop(lastKind)
                        if (verified) {
                            batchCount += 1; sessionTotal += 1; tasksSinceStats += 1
                            updateSnapshot { it.copy(batchCompleted = batchCount, totalSessionCompleted = sessionTotal) }
                        }
                        continue
                    }
                    "scrolled", "next", "next_task", "closed" -> {
                        delay(randomJitter(1100L, 1900L))
                        continue
                    }
                    "inprogress_alert" -> {
                        delay(randomJitter(1500L, 2500L))
                        continue
                    }
                    "none" -> {
                        updateSnapshot { it.copy(currentMessage = "Aucune tâche disponible, nouveau scan...") }
                        delay(randomJitter(3500L, 6500L))
                        webViewFactory.loadUrlAndWait(SiteTarget.PR_SOCIAL, "${SiteTarget.PR_SOCIAL.baseUrl}/tasks")
                        continue
                    }
                    "error" -> {
                        repository.log(LogLevel.ERROR, "Select", select.msg.ifBlank { "Erreur JS auto_select" })
                        delay(2500L)
                        continue
                    }
                    "clicked", "continue", "open_panel" -> {
                        lastKind = select.kind.ifBlank { "follow" }
                        lastTaskKey = select.key.ifBlank { lastKind }
                        updateSnapshot {
                            it.copy(
                                currentTaskId = lastTaskKey.take(40),
                                currentTaskType = lastKind.uppercase(),
                                currentMessage = "Tâche sélectionnée : ${lastKind.uppercase()}"
                            )
                        }
                    }
                }

                delay(randomJitter(900L, 1600L))

                // 3a. auto_panel.js -> analyse la fiche ouverte
                updateSnapshot { it.copy(phase = BotPhase.OPENING_PANEL, currentMessage = "Analyse de la fiche") }
                val panel = runPanel(allowFollow, allowLike, forceCancel = false)
                when (panel.r) {
                    "inprogress" -> {
                        val verified = runVerifyLoop(panel.kind.ifBlank { lastKind })
                        if (verified) {
                            batchCount += 1; sessionTotal += 1; tasksSinceStats += 1
                            updateSnapshot { it.copy(batchCompleted = batchCount, totalSessionCompleted = sessionTotal) }
                        }
                        continue
                    }
                    "skipped", "next_task", "cancelled", "closed", "inprogress_alert" -> {
                        repository.log(LogLevel.INFO, "Panel", "Tâche ignorée (${panel.r})")
                        delay(1200L)
                        continue
                    }
                    "start" -> {
                        lastKind = panel.kind.ifBlank { lastKind }
                        // 3b. auto_start.js -> clique sur Commencer
                        val startRes = runStart()
                        if (startRes.r == "next_task" || startRes.r == "none") {
                            delay(1200L)
                            continue
                        }
                        delay(randomJitter(1200L, 2200L))
                    }
                    "error" -> {
                        repository.log(LogLevel.ERROR, "Panel", panel.msg)
                        delay(1800L)
                        continue
                    }
                }

                // 3c. auto_link.js -> extrait l'URL Instagram HTTPS nettoyée
                updateSnapshot { it.copy(phase = BotPhase.EXTRACTING_LINK, currentMessage = "Extraction du lien Instagram") }
                val link = runLink(allowFollow, allowLike)
                if (link.r != "link" || link.url.isBlank()) {
                    repository.log(LogLevel.WARN, "Link", "Lien absent (r=${link.r})")
                    if (link.r == "waiting") {
                        delay(1500L)
                    }
                    continue
                }

                // 4. Instagram : loadUrl + stealth.js + follow/like + fallback performNativeTapFromViewport
                val isLike = lastKind.equals("like", ignoreCase = true)
                updateSnapshot {
                    it.copy(
                        phase = BotPhase.RUNNING_IG_ACTION,
                        activeSite = SiteTarget.INSTAGRAM,
                        currentMessage = if (isLike) "J'aime sur Instagram..." else "Abonnement sur Instagram..."
                    )
                }
                webViewFactory.loadUrlAndWait(SiteTarget.INSTAGRAM, link.url)
                delay(randomJitter(1800L, 3000L))

                // stealth.js est idempotent (window.__pbStealthApplied)
                execRawScript(SiteTarget.INSTAGRAM, "stealth.js")

                val igOk = if (isLike) {
                    performInstagramLike()
                } else {
                    performInstagramFollow()
                }

                if (!igOk) {
                    // Annule proprement la fiche si la cible Instagram est introuvable/bloquée
                    webViewFactory.evaluateJs(SiteTarget.PR_SOCIAL, "window.__pbForceCancel = true;")
                    runPanel(allowFollow, allowLike, forceCancel = true)
                    webViewFactory.evaluateJs(SiteTarget.PR_SOCIAL, "window.__pbForceCancel = false;")
                    delay(1500L)
                    continue
                }

                // 5. Retour sur PR.SOCIAL -> auto_verify.js (click -> wait_countdown -> check_only)
                updateSnapshot {
                    it.copy(
                        phase = BotPhase.VERIFYING_TASK,
                        activeSite = SiteTarget.PR_SOCIAL,
                        currentMessage = "Vérification sur PR.SOCIAL..."
                    )
                }
                delay(randomJitter(1000L, 1800L))
                val verified = runVerifyLoop(lastKind)
                if (verified) {
                    batchCount += 1
                    sessionTotal += 1
                    tasksSinceStats += 1
                    repository.log(LogLevel.SUCCESS, "Verify", "Tâche validée ($batchCount/${cfg.batchTaskLimit}) · ${lastKind.uppercase()}")
                    updateSnapshot {
                        it.copy(
                            batchCompleted = batchCount,
                            totalSessionCompleted = sessionTotal,
                            currentMessage = "Validée ($batchCount/${cfg.batchTaskLimit})"
                        )
                    }
                }

                delay(randomJitter(2200L, 4500L))
            }
        } catch (_: CancellationException) {
            repository.log(LogLevel.INFO, "Engine", "Arrêt demandé par l'utilisateur")
        } catch (t: Throwable) {
            repository.log(LogLevel.ERROR, "Engine", "Erreur moteur : ${t.message ?: t::class.simpleName}")
        } finally {
            updateSnapshot {
                it.copy(
                    isRunning = false,
                    phase = BotPhase.STOPPED,
                    currentMessage = "Arrêté",
                    cooldownRemainingSeconds = 0
                )
            }
        }
    }

    private suspend fun performInstagramFollow(): Boolean {
        repeat(2) { attempt ->
            val res = runIgFollow()
            if (res.rateLimited) {
                handleInstagramRateLimit()
                return false
            }
            when (res.r) {
                "clicked", "already" -> {
                    delay(randomJitter(1800L, 2800L))
                    val state = runIgFollowState()
                    if (state.rateLimited) {
                        handleInstagramRateLimit()
                        return false
                    }
                    repository.log(LogLevel.INFO, "IG Follow", "action=${res.r} · state=${state.r}")
                    return state.r == "following" || res.r == "already"
                }
                "dismissed" -> {
                    delay(1000L)
                    if (attempt == 1) return false
                }
                "login" -> {
                    repository.log(LogLevel.ERROR, "IG Follow", "Session Instagram expirée")
                    return false
                }
                "unavailable", "notfound", "error" -> {
                    repository.log(LogLevel.WARN, "IG Follow", "Profil indisponible (${res.r})")
                    return false
                }
            }
        }
        return false
    }

    private suspend fun performInstagramLike(): Boolean {
        repeat(2) { attempt ->
            val res = runIgLike(locateOnly = false)
            if (res.rateLimited) {
                handleInstagramRateLimit()
                return false
            }
            when (res.r) {
                "already" -> {
                    repository.log(LogLevel.INFO, "IG Like", "Publication déjà aimée")
                    return true
                }
                "located" -> {
                    // Fallback tactile natif Android exact avec (cx, cy, vw, vh)
                    if (res.cx != null && res.cy != null && res.vw != null && res.vh != null) {
                        repository.log(LogLevel.INFO, "Touch", "performNativeTapFromViewport(${res.cx}, ${res.cy})")
                        webViewFactory.tapViewport(SiteTarget.INSTAGRAM, res.cx, res.cy, res.vw, res.vh)
                    }
                    delay(randomJitter(1800L, 2800L))
                    val state = runIgLikeState()
                    if (state.rateLimited) {
                        handleInstagramRateLimit()
                        return false
                    }
                    return state.r == "liked"
                }
                "clicked" -> {
                    delay(randomJitter(1600L, 2600L))
                    var state = runIgLikeState()
                    if (state.rateLimited) {
                        handleInstagramRateLimit()
                        return false
                    }
                    // Si le clic JS n'a pas été pris en compte par Instagram, déclenche un vrai MotionEvent Android
                    if (state.r != "liked" && res.cx != null && res.cy != null && res.vw != null && res.vh != null) {
                        repository.log(LogLevel.INFO, "Touch", "Clic JS ignoré — secours tactile natif (${res.cx}, ${res.cy})")
                        webViewFactory.tapViewport(SiteTarget.INSTAGRAM, res.cx, res.cy, res.vw, res.vh)
                        delay(randomJitter(1600L, 2500L))
                        state = runIgLikeState()
                    }
                    repository.log(LogLevel.INFO, "IG Like", "action=${res.r} · state=${state.r}")
                    return state.r == "liked"
                }
                "dismissed" -> {
                    delay(1000L)
                    if (attempt == 1) return false
                }
                "login" -> {
                    repository.log(LogLevel.ERROR, "IG Like", "Session Instagram expirée")
                    return false
                }
                "unavailable", "notfound", "error" -> {
                    repository.log(LogLevel.WARN, "IG Like", "Publication indisponible (${res.r})")
                    return false
                }
            }
        }
        return false
    }

    private suspend fun runVerifyLoop(taskKind: String): Boolean {
        repeat(6) {
            val clickRes = runVerify(mode = "click", forceCancel = false)
            when (clickRes.r) {
                "wait_countdown" -> {
                    val waitSec = clickRes.waitSeconds.coerceIn(1, 30)
                    repository.log(LogLevel.WARN, "Verify", "Attente revérification (${waitSec}s) : ${clickRes.hint}")
                    interruptibleDelaySeconds(waitSec)
                }
                "kept_task", "resumed" -> {
                    delay(1000L)
                }
                "clicked_verify" -> {
                    delay(randomJitter(1600L, 2500L))
                    val checkRes = runVerify(mode = "check_only", forceCancel = false)
                    if (checkRes.r == "confirmed") return true
                    if (checkRes.waitSeconds > 0) {
                        interruptibleDelaySeconds(checkRes.waitSeconds.coerceIn(1, 30))
                    } else if (checkRes.obstacle == "not_done" || checkRes.obstacle == "expired") {
                        repository.log(LogLevel.WARN, "Verify", "Obstacle vérif (${checkRes.obstacle}) : ${checkRes.hint}")
                        return false
                    }
                }
                "obstacle" -> {
                    repository.log(LogLevel.WARN, "Verify", "Obstacle ${clickRes.obstacle} (${taskKind}) : ${clickRes.hint}")
                    if (clickRes.obstacle == "rate") {
                        interruptibleDelaySeconds(180)
                    }
                    return false
                }
                "none" -> {
                    if (clickRes.hasNextTask) {
                        runVerify(mode = "next_task", forceCancel = false)
                    }
                    return false
                }
                "error" -> {
                    repository.log(LogLevel.ERROR, "Verify", clickRes.msg)
                    return false
                }
            }
        }
        return false
    }

    private suspend fun handleInstagramRateLimit() {
        repository.log(LogLevel.ERROR, "Instagram", "Limite de fréquence / Action Blocked — pause sécurité 10 min")
        updateSnapshot { it.copy(phase = BotPhase.PAUSED_OBSTACLE, currentMessage = "Action bloquée Instagram (10 min)") }
        interruptibleDelaySeconds(600)
    }

    private suspend fun runCooldownWithWarmup(seconds: Int, maxLikes: Int) {
        var likesUsed = 0
        val likeMarks = listOf((seconds * 0.22).toInt(), (seconds * 0.52).toInt(), (seconds * 0.78).toInt())
        webViewFactory.loadUrlAndWait(SiteTarget.INSTAGRAM, SiteTarget.INSTAGRAM.baseUrl)
        delay(2000L)
        execRawScript(SiteTarget.INSTAGRAM, "stealth.js")
        repository.log(LogLevel.INFO, "Cycle", "50 tâches atteintes : pause ${seconds / 60} min avec échauffement anti-ban")

        for (remaining in seconds downTo 1) {
            if (!currentCoroutineContext().isActive) break
            val elapsed = seconds - remaining
            updateSnapshot {
                it.copy(
                    phase = BotPhase.BATCH_COOLDOWN,
                    activeSite = SiteTarget.INSTAGRAM,
                    cooldownRemainingSeconds = remaining,
                    warmupLikesUsed = likesUsed,
                    currentMessage = "Pause anti-ban ${remaining / 60}m${(remaining % 60).toString().padStart(2, '0')}s"
                )
            }
            if (elapsed > 0 && elapsed % 18 == 0) {
                val allowLikeNow = likesUsed < maxLikes && likeMarks.any { elapsed in it..(it + 18) }
                val warmup = runWarmup(allowLikeNow)
                if (warmup.rateLimited) {
                    repository.log(LogLevel.WARN, "Warmup", "Limite détectée pendant l'échauffement")
                } else if (warmup.r == "liked") {
                    likesUsed += 1
                    repository.log(LogLevel.INFO, "Warmup", "Like d'échauffement ($likesUsed/$maxLikes)")
                }
            }
            delay(1000L)
        }
        updateSnapshot { it.copy(cooldownRemainingSeconds = 0, warmupLikesUsed = 0) }
    }

    suspend fun runManualScript(scriptName: String, target: SiteTarget): String {
        val code = scriptLoader.loadScriptCode(scriptName)
            ?: return """{"error":"Script désactivé ou introuvable"}"""
        val raw = webViewFactory.evaluateJs(target, code)
        repository.log(LogLevel.JS, scriptName, "Exécution manuelle terminée", raw.take(300))
        return raw
    }

    private suspend fun interruptibleDelaySeconds(seconds: Int) {
        for (i in seconds downTo 1) {
            if (!currentCoroutineContext().isActive) break
            updateSnapshot { it.copy(cooldownRemainingSeconds = i) }
            delay(1000L)
        }
        updateSnapshot { it.copy(cooldownRemainingSeconds = 0) }
    }

    private fun modeFlags(mode: TaskMode): Pair<Boolean, Boolean> = when (mode) {
        TaskMode.FOLLOWS_ONLY -> true to false
        TaskMode.LIKES_ONLY -> false to true
        TaskMode.FOLLOWS_THEN_LIKES -> true to true
    }

    private suspend fun runWhoAmI(): WhoAmIResult {
        val j = execScriptJson(SiteTarget.INSTAGRAM, "ig_whoami.js")
        return WhoAmIResult(
            r = j.optString("r", "none"),
            username = j.optString("u", ""),
            loginRequired = j.optBoolean("login", false)
        )
    }

    private suspend fun runStats(): StatsSnapshot {
        val j = execScriptJson(SiteTarget.PR_SOCIAL, "auto_stats.js")
        return StatsSnapshot(
            r = j.optString("r", "none"),
            source = j.optString("source", "tasks"),
            balance = if (j.has("balance")) j.optDouble("balance") else null,
            gain = if (j.has("gain")) j.optDouble("gain") else null,
            count = if (j.has("count")) j.optInt("count") else null,
            verifying = if (j.has("verifying")) j.optInt("verifying") else null,
            rejected = if (j.has("rejected")) j.optInt("rejected") else null,
            validated = if (j.has("validated")) j.optInt("validated") else null,
            paidTotal = if (j.has("paid_total")) j.optDouble("paid_total") else null,
            updatedAt = System.currentTimeMillis()
        )
    }

    private suspend fun runSelect(
        allowFollow: Boolean,
        allowLike: Boolean,
        skipContinue: Boolean,
        waitInProgress: Boolean
    ): SelectResult {
        val preamble = "window.__pbAllowFollow = $allowFollow; window.__pbAllowLike = $allowLike; " +
            "window.__pbSkipContinue = $skipContinue; window.__pbWaitInProgress = $waitInProgress; "
        val j = execScriptJson(SiteTarget.PR_SOCIAL, "auto_select.js", preamble)
        return SelectResult(
            r = j.optString("r", "none"),
            kind = j.optString("k", "follow"),
            key = j.optString("key", ""),
            label = j.optString("t", ""),
            isNew = j.optBoolean("isNew", false),
            pauseSeconds = j.optInt("pauseSeconds", 0),
            scope = j.optString("scope", "all"),
            hint = j.optString("hint", ""),
            msg = j.optString("msg", "")
        )
    }

    private suspend fun runPanel(allowFollow: Boolean, allowLike: Boolean, forceCancel: Boolean): PanelResult {
        val preamble = "window.__pbAllowFollow = $allowFollow; window.__pbAllowLike = $allowLike; " +
            "window.__pbForceCancel = $forceCancel; "
        val j = execScriptJson(SiteTarget.PR_SOCIAL, "auto_panel.js", preamble)
        return PanelResult(
            r = j.optString("r", "none"),
            kind = j.optString("k", "follow"),
            hasStart = j.optBoolean("start", false),
            hasCheck = j.optBoolean("check", false),
            expired = j.optBoolean("expired", false),
            text = j.optString("text", ""),
            msg = j.optString("msg", "")
        )
    }

    private suspend fun runStart(): StartResult {
        val j = execScriptJson(SiteTarget.PR_SOCIAL, "auto_start.js")
        return StartResult(r = j.optString("r", "none"), msg = j.optString("msg", ""))
    }

    private suspend fun runLink(allowFollow: Boolean, allowLike: Boolean): LinkResult {
        val preamble = "window.__pbAllowFollow = $allowFollow; window.__pbAllowLike = $allowLike; "
        val j = execScriptJson(SiteTarget.PR_SOCIAL, "auto_link.js", preamble)
        return LinkResult(
            r = j.optString("r", "none"),
            url = j.optString("u", ""),
            msg = j.optString("msg", "")
        )
    }

    private suspend fun runIgFollow(): IgFollowResult {
        val j = execScriptJson(SiteTarget.INSTAGRAM, "auto_ig_follow.js")
        return IgFollowResult(
            r = j.optString("r", "notfound"),
            rateLimited = j.optBoolean("rate", false),
            msg = j.optString("msg", "")
        )
    }

    private suspend fun runIgFollowState(): IgStateResult {
        val j = execScriptJson(SiteTarget.INSTAGRAM, "auto_ig_state.js")
        return IgStateResult(
            r = j.optString("r", "unknown"),
            rateLimited = j.optBoolean("rate", false)
        )
    }

    private suspend fun runIgLike(locateOnly: Boolean): IgLikeResult {
        val preamble = "window.__pbLocateOnly = $locateOnly; "
        val j = execScriptJson(SiteTarget.INSTAGRAM, "ig_like.js", preamble)
        return IgLikeResult(
            r = j.optString("r", "notfound"),
            rateLimited = j.optBoolean("rate", false),
            cx = if (j.has("cx")) j.optDouble("cx").toFloat() else null,
            cy = if (j.has("cy")) j.optDouble("cy").toFloat() else null,
            vw = if (j.has("vw")) j.optDouble("vw").toFloat() else null,
            vh = if (j.has("vh")) j.optDouble("vh").toFloat() else null,
            msg = j.optString("msg", "")
        )
    }

    private suspend fun runIgLikeState(): IgStateResult {
        val j = execScriptJson(SiteTarget.INSTAGRAM, "ig_like_state.js")
        return IgStateResult(
            r = j.optString("r", "unknown"),
            rateLimited = j.optBoolean("rate", false)
        )
    }

    private suspend fun runVerify(mode: String, forceCancel: Boolean): VerifyResult {
        val preamble = "window.__pbVerifyMode = '$mode'; window.__pbForceCancel = $forceCancel; "
        val j = execScriptJson(SiteTarget.PR_SOCIAL, "auto_verify.js", preamble)
        return VerifyResult(
            r = j.optString("r", "none"),
            kind = j.optString("k", "follow"),
            obstacle = j.optString("obstacle", "none"),
            waitSeconds = j.optInt("waitSeconds", 0),
            hasCheck = j.optBoolean("hasCheck", false),
            hasCountdown = j.optBoolean("hasCountdown", false),
            verifyingInFlight = j.optBoolean("verifyingInFlight", false),
            hasContinue = j.optBoolean("hasContinue", false),
            hasClose = j.optBoolean("hasClose", false),
            hasNextTask = j.optBoolean("hasNextTask", false),
            hasPopup = j.optBoolean("hasPopup", false),
            hint = j.optString("hint", ""),
            msg = j.optString("msg", "")
        )
    }

    private suspend fun runWarmup(allowLike: Boolean): WarmupResult {
        val preamble = "window.__pbWarmupAllowLike = $allowLike; "
        val j = execScriptJson(SiteTarget.INSTAGRAM, "auto_ig_warmup.js", preamble)
        return WarmupResult(
            r = j.optString("r", "scrolled"),
            rateLimited = j.optBoolean("rate", false),
            scrollY = j.optInt("scrollY", 0),
            delta = j.optInt("delta", 0),
            msg = j.optString("msg", "")
        )
    }

    private suspend fun execRawScript(target: SiteTarget, scriptName: String) {
        val code = scriptLoader.loadScriptCode(scriptName) ?: return
        webViewFactory.evaluateJs(target, code)
    }

    private suspend fun execScriptJson(
        target: SiteTarget,
        scriptName: String,
        preamble: String = ""
    ): JSONObject {
        val code = scriptLoader.loadScriptCode(scriptName) ?: return JSONObject()
        val raw = webViewFactory.evaluateJs(target, "$preamble\n$code")
        return scriptLoader.decodeJsonResult(raw)
    }

    private fun updateSnapshot(reducer: (EngineSnapshot) -> EngineSnapshot) {
        _snapshot.value = reducer(_snapshot.value)
    }

    private fun randomJitter(minMs: Long, maxMs: Long): Long {
        return Random.nextLong(minMs, maxMs + 1L)
    }
}
