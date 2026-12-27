package com.fluxget.manager.browser.adblock

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class AdBlockProvider(
    val id: String,
    val name: String,
    val url: String,
    val isPreset: Boolean,
    var isEnabled: Boolean,
    var ruleCount: Int = 0,
    var lastUpdated: Long = 0L
)

data class ParsedFilterList(
    val domains: List<String>,
    val domainPathRules: Map<String, List<String>>,
    val cosmeticSelectors: List<String>
)

/**
 * Multi-layer WebView Ad & Popup Blocker:
 * 1. Offline seed domains + auto-synced EasyList / AdGuard / Popups / HaGeZi Pro Mini / Liste AR
 * 2. O(1) domain + host-scoped URL path rules + first-party ad/popunder path blocking
 * 3. Popup & click-hijack navigation blocking (`shouldBlockPopup` / `shouldBlockNavigation`)
 * 4. Accurate MIME responses (JS / CSS / 1x1 transparent GIF / HTML) to reduce breakage & detection
 * 5. Document-start stealth anti-adblock defuser + invisible click-trap killer + cosmetic CSS
 */
object AdBlockManager {

    private const val TAG = "AdBlockManager"
    private const val PREF_NAME = "adblock_prefs"
    private const val KEY_MASTER_ENABLED = "master_enabled"
    private const val KEY_TOTAL_BLOCKED = "total_blocked"
    private const val KEY_PROVIDERS_JSON = "providers_json"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val BLOCKED_PERSIST_INTERVAL = 25L
    private const val STALE_CACHE_MS = 24L * 60L * 60L * 1000L
    private const val MAX_PATH_RULES_PER_LIST = 6_000
    private const val MAX_COSMETIC_SELECTORS_PER_LIST = 1_500
    private const val MAX_TOTAL_COSMETIC_SELECTORS = 2_500

    private val DOMAIN_REGEX = Regex("^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")
    private val IPV4_REGEX = Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val SEARCH_SHOPPING_REGIONAL_REGEX =
        Regex("^(?:www\\.)?(google|amazon|yahoo|yandex)\\.[a-z]{2,3}(?:\\.[a-z]{2})?$")

    // 1x1 transparent GIF so blocked ad images never show broken icons or trip image error probes
    private val TRANSPARENT_GIF: ByteArray = byteArrayOf(
        0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00,
        0x80.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0x21, 0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00,
        0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00,
        0x00, 0x02, 0x02, 0x44, 0x01, 0x00, 0x3B
    )
    private val EMPTY_JS_BYTES: ByteArray = "/* */".toByteArray(Charsets.UTF_8)
    private val EMPTY_HTML_BYTES: ByteArray = "<!doctype html><html><head></head><body></body></html>".toByteArray(Charsets.UTF_8)

    private val IMMUNE_ROOT_DOMAINS = setOf(
        // Search engines
        "google.com", "bing.com", "duckduckgo.com", "yahoo.com", "baidu.com", "yandex.com", "yandex.ru",
        "ecosia.org", "startpage.com", "brave.com", "kagi.com", "qwant.com",
        // Knowledge & archives
        "wikipedia.org", "wikimedia.org", "archive.org",
        // Essential platforms
        "youtube.com", "youtu.be", "spotify.com", "amazon.com", "apple.com", "icloud.com",
        "microsoft.com", "live.com", "office.com", "outlook.com", "github.com", "gitlab.com",
        // Payment / Auth / Captcha / Infrastructure
        "cloudflare.com", "mozilla.org", "android.com", "paypal.com", "stripe.com",
        "hcaptcha.com", "recaptcha.net", "arkoselabs.com", "funcaptcha.com", "geetest.com"
    )

    private val ESSENTIAL_AUTH_HOSTS = setOf(
        "accounts.google.com",
        "apis.google.com",
        "ssl.gstatic.com",
        "accounts.youtube.com",
        "appleid.apple.com",
        "login.microsoftonline.com",
        "login.live.com",
        "github.com",
        "challenges.cloudflare.com"
    )

    // High-confidence ad/popunder/anti-adblock sub-resource paths (applied safely on non-immune hosts)
    private val FIRST_PARTY_AD_PATH_HINTS = listOf(
        "/pagead/",
        "/popunder",
        "/clickunder",
        "/adsbygoogle.js",
        "/adserver/",
        "/ads/banner",
        "/banner_ads/",
        "/prebid.js",
        "/pop.js",
        "/popads.",
        "/ad-script",
        "/admanager/",
        "/vast.xml",
        "/vast/",
        "/afu.php",
        "/apu.php",
        "/interstitial.js",
        "/directlink",
        "/_ac/",
        "/antiadblock",
        "/anti-adblock",
        "/anti_adblock",
        "/adblock-detect",
        "/adblock_detect",
        "/detect-adblock",
        "/ad-detect",
        "/abdetect",
        "/fuckadblock",
        "/blockadblock"
    )

    // High-confidence popup/redirect URL hints when triggered cross-origin
    private val CROSS_ORIGIN_POPUP_PATH_HINTS = listOf(
        "/popunder",
        "/clickunder",
        "/afu.php",
        "/apu.php",
        "/aclick",
        "/adclick",
        "/click.php?",
        "/pop.php",
        "/redirect.php?url=",
        "/smartlink",
        "/directlink"
    )

    private val CROSS_ORIGIN_POPUP_QUERY_HINTS = listOf(
        "zoneid=",
        "popunder=",
        "clickunder=",
        "adzone=",
        "bng_id=",
        "subid1="
    )

    // IMPORTANT (stealth): Do NOT include generic bait class names like .adsbox, .ad-box,
    // .ad-banner, .ad-slot, .adsbygoogle here — anti-adblock scripts append those invisible
    // divs and read getComputedStyle(el).display === 'none' to detect ad blockers!
    private val BASE_COSMETIC_SELECTORS = listOf(
        "[id^=\"div-gpt-ad\"]",
        "[id*=\"taboola\"]",
        "[id*=\"outbrain\"]",
        "[class*=\"google-auto-placed\"]",
        "[class*=\"sponsored-post\"]",
        "[class*=\"sticky-ad\"]",
        "[class*=\"floating-ad\"]",
        "[class*=\"interstitial-ad\"]",
        "[class*=\"popup-ad\"]",
        "[id*=\"popup-ad\"]",
        "[src*=\"doubleclick.net\"]",
        "[src*=\"googlesyndication.com\"]",
        "iframe[src*=\"doubleclick\"]",
        "iframe[src*=\"googlesyndication\"]",
        "iframe[src*=\"exoclick\"]",
        "iframe[src*=\"trafficjunky\"]",
        "iframe[src*=\"juicyads\"]",
        "iframe[src*=\"adsterra\"]",
        ".outbrain_widget",
        ".taboola-container",
        ".mgbox",
        ".mgline"
    )

    // Generic bait selectors that reveal ad-blocker presence when hidden globally
    private val BAIT_SELECTOR_TOKENS = listOf(
        "adsbox", "adbox", "ad-box", "ad_box", "adsbygoogle", "ad-banner", "ad_banner",
        "ad-slot", "ad_slot", "ad-unit", "ad_unit", "ad-container", "ad_container",
        "ad-wrapper", "ad_wrapper", "pub_300x250", "pub_728x90", "textad", "text-ad", "text_ad"
    )

    private val JS_EXTS = listOf(".js", ".mjs", ".cjs")
    private val CSS_EXTS = listOf(".css")
    private val IMG_EXTS = listOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg", ".ico", ".avif")

    val PRESET_PROVIDERS = listOf(
        AdBlockProvider(
            id = "hagezi_pro_mini",
            name = "HaGeZi Multi PRO Mini (Ads, Trackers & Popups)",
            url = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.mini.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "ublock_quick_fixes",
            name = "uBlock Origin Quick Fixes",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/quick-fixes.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "ublock_filters",
            name = "uBlock Origin Filters",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "adguard_popups",
            name = "AdGuard Popups Filter",
            url = "https://filters.adtidy.org/extension/chromium/filters/19.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "easylist_base",
            name = "EasyList Base (Ads & Banners)",
            url = "https://easylist.to/easylist/easylist.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "adguard_base",
            name = "AdGuard Base Filter",
            url = "https://filters.adtidy.org/extension/ublock/filters/2.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "adguard_annoyances",
            name = "AdGuard Annoyances & Overlays",
            url = "https://filters.adtidy.org/extension/ublock/filters/14.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "liste_ar",
            name = "Liste AR (Arabic Ads)",
            url = "https://raw.githubusercontent.com/easylist/listear/master/Liste_AR.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "peter_lowe",
            name = "Peter Lowe's Ad & Tracker List",
            url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "fanboy_social",
            name = "Fanboy Social Tracking Blocker",
            url = "https://easylist.to/easylist/fanboy-social.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "steven_black",
            name = "Steven Black Unified Hosts",
            url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
            isPreset = true,
            isEnabled = false
        )
    )

    @Volatile private var appContext: Context? = null
    @Volatile private var prefs: SharedPreferences? = null
    private val initialized = AtomicBoolean(false)
    private val syncingFlag = AtomicBoolean(false)
    private val blockedCounter = AtomicLong(0L)
    private val blockedDomains: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val domainPathRules: ConcurrentHashMap<String, List<String>> = ConcurrentHashMap()
    @Volatile private var cachedCosmeticSelectors: List<String> = BASE_COSMETIC_SELECTORS
    @Volatile private var cachedCosmeticCss: String = buildCosmeticCss(BASE_COSMETIC_SELECTORS)
    @Volatile private var cachedDocumentStartJs: String = ""

    @Volatile private var scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _masterEnabled = MutableStateFlow(true)
    val masterEnabledFlow: StateFlow<Boolean> = _masterEnabled.asStateFlow()

    private val _providers = MutableStateFlow<List<AdBlockProvider>>(emptyList())
    val providers: StateFlow<List<AdBlockProvider>> = _providers.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    val isMasterEnabled: Boolean
        get() = prefs?.getBoolean(KEY_MASTER_ENABLED, true) ?: _masterEnabled.value

    val totalBlockedCount: Long
        get() = blockedCounter.get()

    fun init(context: Context) {
        val ctx = context.applicationContext
        if (initialized.compareAndSet(false, true)) {
            appContext = ctx
            val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _masterEnabled.value = sp.getBoolean(KEY_MASTER_ENABLED, true)
            blockedCounter.set(sp.getLong(KEY_TOTAL_BLOCKED, 0L))
            loadProviders(sp)
            scope.launch {
                reloadRulesFromCache(ctx)
            }
        } else if (appContext == null) {
            appContext = ctx
        }
    }

    private fun ensureInitialized(context: Context): Context {
        val ctx = context.applicationContext
        if (!initialized.get()) {
            init(ctx)
        }
        return ctx
    }

    fun isMasterEnabled(context: Context): Boolean {
        ensureInitialized(context)
        return isMasterEnabled
    }

    fun setMasterEnabled(context: Context, enabled: Boolean) {
        val ctx = ensureInitialized(context)
        _masterEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_MASTER_ENABLED, enabled)?.apply()
        if (enabled && blockedDomains.isEmpty()) {
            scope.launch { reloadRulesFromCache(ctx) }
        }
    }

    fun toggleMasterEnabled(context: Context): Boolean {
        val next = !isMasterEnabled(context)
        setMasterEnabled(context, next)
        return next
    }

    fun incrementBlockedCount(amount: Int = 1) {
        if (amount <= 0) return
        val total = blockedCounter.addAndGet(amount.toLong())
        if (total % BLOCKED_PERSIST_INTERVAL == 0L || amount > 1) {
            prefs?.edit()?.putLong(KEY_TOTAL_BLOCKED, total)?.apply()
        }
    }

    fun clearBlockedStats() {
        blockedCounter.set(0L)
        prefs?.edit()?.putLong(KEY_TOTAL_BLOCKED, 0L)?.apply()
    }

    fun reload() {
        val ctx = appContext ?: return
        val sp = prefs ?: return
        _masterEnabled.value = sp.getBoolean(KEY_MASTER_ENABLED, true)
        blockedCounter.set(sp.getLong(KEY_TOTAL_BLOCKED, 0L))
        loadProviders(sp)
        scope.launch { reloadRulesFromCache(ctx) }
    }

    fun toggleProvider(id: String, enabled: Boolean) {
        val updated = _providers.value.map {
            if (it.id == id) it.copy(isEnabled = enabled) else it
        }
        _providers.value = updated
        saveProviders()
        val ctx = appContext ?: return
        scope.launch { reloadRulesFromCache(ctx) }
    }

    fun addCustomProvider(name: String, url: String) {
        val trimmedUrl = url.trim()
        if (trimmedUrl.isEmpty()) return
        val newProvider = AdBlockProvider(
            id = "custom_${UUID.randomUUID()}",
            name = name.ifBlank { "Custom Filter" },
            url = trimmedUrl,
            isPreset = false,
            isEnabled = true
        )
        _providers.value = _providers.value + newProvider
        saveProviders()
        syncProvider(newProvider)
    }

    fun removeProvider(id: String) {
        val ctx = appContext ?: return
        val provider = _providers.value.find { it.id == id } ?: return
        if (provider.isPreset) return

        File(ctx.cacheDir, "adblock_${provider.id}.txt").delete()
        File(ctx.cacheDir, "adblock_paths_${provider.id}.txt").delete()
        File(ctx.cacheDir, "adblock_css_${provider.id}.txt").delete()

        _providers.value = _providers.value.filter { it.id != id }
        saveProviders()
        scope.launch { reloadRulesFromCache(ctx) }
    }

    fun syncAllProviders(onlyStale: Boolean = false) {
        val ctx = appContext ?: return
        if (!syncingFlag.compareAndSet(false, true)) return
        scope.launch {
            _isSyncing.value = true
            try {
                val now = System.currentTimeMillis()
                val targets = _providers.value.filter { p ->
                    p.isEnabled && (
                        !onlyStale ||
                            !File(ctx.cacheDir, "adblock_${p.id}.txt").exists() ||
                            (now - p.lastUpdated > STALE_CACHE_MS)
                        )
                }
                for (p in targets) {
                    val synced = syncProviderInternal(ctx, p)
                    // Apply each list immediately as soon as it finishes downloading
                    if (synced) reloadRulesFromCache(ctx, allowAutoSync = false)
                }
            } finally {
                _isSyncing.value = false
                syncingFlag.set(false)
            }
        }
    }

    fun syncProvider(provider: AdBlockProvider) {
        val ctx = appContext ?: return
        scope.launch {
            _isSyncing.value = true
            try {
                syncProviderInternal(ctx, provider)
                reloadRulesFromCache(ctx, allowAutoSync = false)
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * WebView sub-resource interception hook.
     * Supports both `WebViewClient.shouldInterceptRequest` and `ServiceWorkerClientCompat`.
     */
    fun interceptRequest(context: Context, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame) return null
        val ctx = ensureInitialized(context)
        if (!isMasterEnabled) return null
        val url = request.url ?: return null
        val scheme = url.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = url.host?.lowercase() ?: return null

        if (blockedDomains.isEmpty()) {
            loadSeedDomainsFromAssets(ctx, blockedDomains)
        }

        val path = url.encodedPath?.lowercase().orEmpty()
        val query = url.encodedQuery?.lowercase().orEmpty()
        val pathWithQuery = if (query.isEmpty()) path else "$path?$query"

        val blocked = isHostBlocked(host) || shouldBlockSubresourcePath(host, pathWithQuery)
        if (!blocked) return null

        incrementBlockedCount()
        return buildEmptyResponse(request, path)
    }

    /**
     * Checks whether a popup / new-window URL (`window.open` or `target="_blank"`) should be dropped.
     * Called even when `isUserGesture == true`, because popunders hijack user clicks!
     */
    fun shouldBlockPopup(context: Context, sourceUrl: String?, targetUrl: String?): Boolean {
        val ctx = ensureInitialized(context)
        if (!isMasterEnabled) return false
        if (blockedDomains.isEmpty()) {
            loadSeedDomainsFromAssets(ctx, blockedDomains)
        }
        val blocked = shouldBlockPopupInternal(sourceUrl, targetUrl, isMasterEnabled, blockedDomains, domainPathRules)
        if (blocked) incrementBlockedCount()
        return blocked
    }

    /**
     * Checks whether a cross-origin top-level redirect (e.g. invisible click overlay or JS redirect)
     * points to a known ad/popunder host or path.
     */
    fun shouldBlockNavigation(context: Context, sourceUrl: String?, targetUrl: String?): Boolean {
        val ctx = ensureInitialized(context)
        if (!isMasterEnabled) return false
        if (blockedDomains.isEmpty()) {
            loadSeedDomainsFromAssets(ctx, blockedDomains)
        }
        val blocked = shouldBlockNavigationInternal(sourceUrl, targetUrl, isMasterEnabled, blockedDomains, domainPathRules)
        if (blocked) incrementBlockedCount()
        return blocked
    }

    internal fun shouldBlockPopupInternal(
        sourceUrl: String?,
        targetUrl: String?,
        masterEnabled: Boolean,
        domains: Set<String>,
        pathRules: Map<String, List<String>>
    ): Boolean {
        if (!masterEnabled || targetUrl.isNullOrBlank()) return false
        val targetUri = parseHttpHostPath(targetUrl) ?: return false
        val targetHost = targetUri.first
        val targetPathQuery = targetUri.second

        if (isImmuneOrAuth(targetHost)) return false
        if (isHostBlockedInternal(targetHost, true, domains)) return true
        if (matchesDomainPathRules(targetHost, targetPathQuery, pathRules)) return true

        val sourceHost = sourceUrl?.let { parseHttpHostPath(it)?.first }
        val isCrossOrigin = sourceHost != null && baseDomain(sourceHost) != baseDomain(targetHost)
        if (isCrossOrigin) {
            if (CROSS_ORIGIN_POPUP_PATH_HINTS.any { targetPathQuery.contains(it) }) return true
            if (CROSS_ORIGIN_POPUP_QUERY_HINTS.any { targetPathQuery.contains(it) }) return true
        }
        return false
    }

    internal fun shouldBlockNavigationInternal(
        sourceUrl: String?,
        targetUrl: String?,
        masterEnabled: Boolean,
        domains: Set<String>,
        pathRules: Map<String, List<String>>
    ): Boolean {
        if (!masterEnabled || targetUrl.isNullOrBlank()) return false
        val targetUri = parseHttpHostPath(targetUrl) ?: return false
        val targetHost = targetUri.first
        val targetPathQuery = targetUri.second

        if (isImmuneOrAuth(targetHost)) return false
        if (isHostBlockedInternal(targetHost, true, domains)) return true

        val sourceHost = sourceUrl?.let { parseHttpHostPath(it)?.first }
        if (sourceHost != null && baseDomain(sourceHost) != baseDomain(targetHost)) {
            if (matchesDomainPathRules(targetHost, targetPathQuery, pathRules)) return true
            if (CROSS_ORIGIN_POPUP_PATH_HINTS.any { targetPathQuery.contains(it) }) return true
        }
        return false
    }

    fun shouldBlockSubresourcePath(host: String, pathWithQuery: String): Boolean {
        if (!isMasterEnabled || isImmuneOrAuth(host)) return false
        if (matchesDomainPathRules(host, pathWithQuery, domainPathRules)) return true
        return FIRST_PARTY_AD_PATH_HINTS.any { pathWithQuery.contains(it) }
    }

    private fun matchesDomainPathRules(
        host: String,
        pathWithQuery: String,
        pathRules: Map<String, List<String>>
    ): Boolean {
        if (pathRules.isEmpty() || pathWithQuery.isEmpty()) return false
        var current: String? = host.lowercase().trim().removePrefix("www.")
        while (!current.isNullOrEmpty() && current.contains('.')) {
            val patterns = pathRules[current]
            if (patterns != null && patterns.any { pathWithQuery.contains(it) }) {
                return true
            }
            val dotIdx = current.indexOf('.')
            current = if (dotIdx != -1 && dotIdx + 1 < current.length) {
                current.substring(dotIdx + 1)
            } else {
                null
            }
        }
        return false
    }

    private fun parseHttpHostPath(rawUrl: String): Pair<String, String>? {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        return runCatching {
            val withoutScheme = trimmed.substringAfter("://")
            val hostPart = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
                .substringBefore(':').lowercase().removePrefix("www.")
            if (hostPart.isEmpty()) return null
            val rest = withoutScheme.substringAfter('/', missingDelimiterValue = "")
            val pathQuery = if (rest.isEmpty()) "/" else "/${rest.substringBefore('#')}".lowercase()
            hostPart to pathQuery
        }.getOrNull()
    }

    private fun baseDomain(host: String): String {
        val parts = host.trimEnd('.').removePrefix("www.").split('.')
        return if (parts.size <= 2) parts.joinToString(".") else parts.takeLast(2).joinToString(".")
    }

    private fun buildEmptyResponse(request: WebResourceRequest, path: String): WebResourceResponse {
        val headers = request.requestHeaders
        val dest = headers?.entries?.firstOrNull { it.key.equals("Sec-Fetch-Dest", true) }?.value?.lowercase().orEmpty()
        val accept = headers?.entries?.firstOrNull { it.key.equals("Accept", true) }?.value?.lowercase().orEmpty()
        return when {
            dest == "script" || dest == "worker" || dest == "sharedworker" ||
                JS_EXTS.any { path.endsWith(it) } || path.contains("/_ac/") ->
                WebResourceResponse("application/javascript", "utf-8", 200, "OK", emptyMap(), ByteArrayInputStream(EMPTY_JS_BYTES))
            dest == "style" || accept.startsWith("text/css") || CSS_EXTS.any { path.endsWith(it) } ->
                WebResourceResponse("text/css", "utf-8", 200, "OK", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            dest == "image" || accept.startsWith("image/") || IMG_EXTS.any { path.endsWith(it) } ->
                WebResourceResponse("image/gif", null, 200, "OK", emptyMap(), ByteArrayInputStream(TRANSPARENT_GIF))
            dest == "iframe" || dest == "frame" ->
                WebResourceResponse("text/html", "utf-8", 200, "OK", emptyMap(), ByteArrayInputStream(EMPTY_HTML_BYTES))
            else ->
                WebResourceResponse("text/plain", "utf-8", 200, "OK", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
    }

    fun isHostBlocked(host: String?): Boolean =
        isHostBlockedInternal(host, isMasterEnabled, blockedDomains)

    internal fun isHostBlockedInternal(
        host: String?,
        masterEnabled: Boolean,
        domains: Set<String>
    ): Boolean {
        if (!masterEnabled || host.isNullOrBlank()) return false
        val cleanHost = host.lowercase().trim().removePrefix("www.")
        if (cleanHost.isEmpty()) return false
        if (isImmuneOrAuth(cleanHost)) return false

        var current: String? = cleanHost
        while (!current.isNullOrEmpty() && current.contains('.')) {
            if (isImmuneDomain(current)) break
            if (domains.contains(current)) return true
            val dotIdx = current.indexOf('.')
            current = if (dotIdx != -1 && dotIdx + 1 < current.length) {
                current.substring(dotIdx + 1)
            } else {
                null
            }
        }
        return false
    }

    private fun isImmuneOrAuth(cleanHost: String): Boolean {
        val h = cleanHost.lowercase().trim().removePrefix("www.")
        return isImmuneDomain(h) || h in ESSENTIAL_AUTH_HOSTS
    }

    fun isImmuneOrAuthHost(rawUrlOrHost: String?): Boolean {
        if (rawUrlOrHost.isNullOrBlank()) return false
        val host = parseHttpHostPath(rawUrlOrHost)?.first
            ?: rawUrlOrHost.lowercase().trim().removePrefix("www.")
        return host.isNotEmpty() && isImmuneOrAuth(host)
    }

    fun isImmuneDomain(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.lowercase().trim().removePrefix("www.")
        if (IMMUNE_ROOT_DOMAINS.contains(clean)) return true
        if (SEARCH_SHOPPING_REGIONAL_REGEX.matches(clean)) return true
        return false
    }

    fun isValidDomainCandidate(candidate: String): Boolean {
        if (candidate.length !in 4..253) return false
        if (DOMAIN_REGEX.matches(candidate)) return true
        return IPV4_REGEX.matches(candidate) && candidate != "0.0.0.0" && candidate != "127.0.0.1"
    }

    internal fun parseFilterRules(text: String): List<String> =
        parseFilterList(text).domains

    internal fun parseFilterList(text: String): ParsedFilterList {
        val domains = ArrayList<String>()
        val pathRules = LinkedHashMap<String, MutableList<String>>()
        val cosmetic = LinkedHashSet<String>()
        var pathCount = 0

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isBlank() ||
                line.startsWith("!") ||
                line.startsWith("#") ||
                line.startsWith("[") ||
                line.startsWith("@@") ||
                line.startsWith("$") ||
                line.contains("#?#") ||
                line.contains("#@#") ||
                line.contains("#$#") ||
                line.contains("\$badfilter")
            ) {
                continue
            }

            // Generic cosmetic element-hiding rule: ##.ad-selector
            if (line.startsWith("##")) {
                if (cosmetic.size < MAX_COSMETIC_SELECTORS_PER_LIST) {
                    val selector = line.removePrefix("##").trim()
                    if (isSafeCosmeticSelector(selector)) {
                        cosmetic.add(selector)
                    }
                }
                continue
            }

            // Skip site-specific cosmetic rules in global CSS list to avoid false positives
            if (line.contains("##")) continue

            // Hosts file format: 127.0.0.1 domain or 0.0.0.0 domain
            if (line.startsWith("127.0.0.1") || line.startsWith("0.0.0.0")) {
                val parts = line.split(WHITESPACE_REGEX)
                if (parts.size >= 2) {
                    val candidate = parts[1].trim().lowercase().removePrefix("www.")
                    if (candidate != "localhost" &&
                        candidate != "broadcasthost" &&
                        candidate != "local" &&
                        isValidDomainCandidate(candidate) &&
                        !isImmuneDomain(candidate)
                    ) {
                        domains.add(candidate)
                    }
                }
                continue
            }

            // Adblock Plus format: ||domain.com^ or ||domain.com/path$options
            if (line.startsWith("||")) {
                val after = line.removePrefix("||")
                val caret = after.indexOf('^')
                val slash = after.indexOf('/')
                val dollar = after.indexOf('$')

                val hostEnd = listOf(caret, slash, dollar).filter { it >= 0 }.minOrNull() ?: after.length
                val candidate = after.substring(0, hostEnd).trim().lowercase().removePrefix("www.")
                if (!isValidDomainCandidate(candidate) || isImmuneDomain(candidate)) continue

                val afterHost = after.substring(hostEnd)
                val optPart = if (dollar >= 0) after.substring(dollar + 1).lowercase() else ""
                if (optPart.isNotEmpty() && isExcludedModifier(optPart)) continue

                // Whole-domain rule: ||domain.com^ or ||domain.com^$third-party
                val isWholeDomain = (caret == hostEnd && (afterHost == "^" || afterHost.startsWith("^$"))) ||
                    (afterHost.isEmpty())
                if (isWholeDomain) {
                    domains.add(candidate)
                    continue
                }

                // Domain + path rule: ||domain.com/ads/banner.js
                if (slash == hostEnd && pathCount < MAX_PATH_RULES_PER_LIST) {
                    val rawPath = after.substring(slash, if (dollar >= 0) dollar else after.length)
                        .trim().lowercase().trimEnd('^')
                    // Skip wildcard-heavy or overly short paths to prevent overblocking
                    if (rawPath.length >= 5 && !rawPath.contains('*') && !rawPath.contains('?') && rawPath != "/") {
                        val list = pathRules.getOrPut(candidate) { ArrayList() }
                        if (list.size < 40 && rawPath !in list) {
                            list.add(rawPath)
                            pathCount++
                        }
                    }
                }
                continue
            }

            // Plain domain entry
            val candidate = line.lowercase().removePrefix("www.")
            if (isValidDomainCandidate(candidate) && !isImmuneDomain(candidate)) {
                domains.add(candidate)
            }
        }
        return ParsedFilterList(
            domains = domains.distinct(),
            domainPathRules = pathRules,
            cosmeticSelectors = cosmetic.toList()
        )
    }

    private fun isExcludedModifier(optString: String): Boolean {
        val options = optString.split(",")
        return options.any { opt ->
            opt.startsWith("domain=") ||
                opt.startsWith("from=") ||
                opt.startsWith("removeparam") ||
                opt.startsWith("csp") ||
                opt.startsWith("redirect") ||
                opt.startsWith("replace") ||
                opt.startsWith("header") ||
                opt == "badfilter" ||
                opt == "generichide" ||
                opt == "ghide" ||
                opt == "document" ||
                opt == "doc"
        }
    }

    private fun isSafeCosmeticSelector(selector: String): Boolean {
        if (selector.length !in 4..120) return false
        if (selector.contains(":has(") || selector.contains(":xpath(") || selector.contains("+js(")) return false
        if (selector.contains('{') || selector.contains('}') || selector.contains('<')) return false
        val lower = selector.lowercase()
        // Never globally hide common anti-adblock bait class/id names
        if (BAIT_SELECTOR_TOKENS.any { lower.contains(it) }) return false
        return true
    }

    private fun buildCosmeticCss(selectors: List<String>): String {
        val merged = selectors.ifEmpty { BASE_COSMETIC_SELECTORS }
        return merged.chunked(80).joinToString("\n") { chunk ->
            chunk.joinToString(",") +
                "{display:none!important;visibility:hidden!important;opacity:0!important;height:0!important;max-height:0!important;min-height:0!important;overflow:hidden!important;pointer-events:none!important;}"
        }
    }

    fun getCosmeticAdBlockCss(): String =
        if (!isMasterEnabled) "" else cachedCosmeticCss

    /**
     * Injected at DOCUMENT_START (via `PageScriptGuard`) before inline site scripts execute.
     * Includes:
     * - Clean global ad/anti-adblock stubs (without breaking `window.pubads`)
     * - Bait element spoofing (`offsetHeight`, `offsetWidth`, `clientHeight`, `getBoundingClientRect`)
     * - Native-looking `window.open` + synthetic `<a target="_blank">` popup blocker
     * - Invisible full-screen click-trap overlay killer
     * - Cosmetic CSS + text/selector anti-adblock modal remover (EN + AR)
     */
    fun getDocumentStartJs(): String {
        val existing = cachedDocumentStartJs
        if (existing.isNotEmpty()) return existing
        val built = buildDocumentStartJs(cachedCosmeticCss)
        cachedDocumentStartJs = built
        return built
    }

    fun getStealthDefuserJs(): String = getDocumentStartJs()

    fun getPageInjectionJs(): String = if (!isMasterEnabled) "" else getDocumentStartJs()

    private fun buildDocumentStartJs(cssText: String): String {
        val cssJson = JSONObject.quote(cssText)
        val blockedHostsJson = JSONArray(
            listOf(
                "popads.net", "popcash.net", "popcash.com", "propellerads.com", "monetag.com",
                "adsterra.com", "highcpmgate.com", "highperformanceformat.com", "profitablegatecpm.com",
                "effectivegatecpm.com", "topcreativeformat.com", "onclickalgo.com", "onclickmax.com",
                "clickadu.com", "hilltopads.com", "hilltopads.net", "evadav.com", "galaksion.com",
                "exoclick.com", "exdynsrv.com", "magsrv.com", "realsrv.com", "wtp101.com",
                "trafficjunky.com", "trafficjunky.net", "juicyads.com", "tsyndicate.com",
                "t-syndicate.com", "plugrush.com", "adxad.com", "adcash.com", "revenuehits.com",
                "yllix.com", "bidvertiser.com", "ad-maven.com", "admaven.com", "pubadx.one",
                "al5sm.com", "doubleclick.net", "googlesyndication.com", "googleadservices.com"
            )
        ).toString()

        return """
            (function() {
                if (window.__fgAdBlockEngineV6) return;
                window.__fgAdBlockEngineV6 = true;

                /* Stealth native-function masking via private WeakMap (no own .toString property!) */
                var origFnToString = Function.prototype.toString;
                var maskedNativeMap = (typeof WeakMap === 'function') ? new WeakMap() : null;
                function maskNative(wrapper, origFn) {
                    if (!wrapper || !origFn) return wrapper;
                    try {
                        if (maskedNativeMap) {
                            var src = origFnToString.call(origFn);
                            maskedNativeMap.set(wrapper, src);
                        }
                        if (typeof origFn.name === 'string') {
                            Object.defineProperty(wrapper, 'name', { value: origFn.name, configurable: true });
                        }
                        if (typeof origFn.length === 'number') {
                            Object.defineProperty(wrapper, 'length', { value: origFn.length, configurable: true });
                        }
                    } catch(e) {}
                    return wrapper;
                }
                if (maskedNativeMap) {
                    try {
                        var patchedToString = function toString() {
                            if (maskedNativeMap.has(this)) {
                                return maskedNativeMap.get(this);
                            }
                            return origFnToString.call(this);
                        };
                        maskedNativeMap.set(patchedToString, origFnToString.call(origFnToString));
                        try {
                            Object.defineProperty(patchedToString, 'length', { value: 0, configurable: true });
                        } catch(e) {}
                        Object.defineProperty(Function.prototype, 'toString', {
                            value: patchedToString,
                            writable: true,
                            enumerable: false,
                            configurable: true
                        });
                    } catch(e) {}
                }

                var blockedHosts = $blockedHostsJson;
                var popupPathRe = /\/(popunder|clickunder|afu\.php|apu\.php|aclick|adclick|smartlink|directlink)/i;
                var popupQueryRe = /(zoneid|popunder|clickunder|adzone|bng_id)=/i;

                function isAdUrl(raw) {
                    if (!raw || typeof raw !== 'string') return false;
                    var lower = raw.trim().toLowerCase();
                    if (!lower || lower === 'about:blank' || lower.indexOf('javascript:') === 0) return false;
                    try {
                        var u = new URL(lower, location.href);
                        var h = u.hostname.replace(/^www\./, '');
                        for (var i = 0; i < blockedHosts.length; i++) {
                            var b = blockedHosts[i];
                            if (h === b || h.endsWith('.' + b)) return true;
                        }
                        var curHost = location.hostname.replace(/^www\./, '');
                        if (h !== curHost && (popupPathRe.test(u.pathname) || popupQueryRe.test(u.search))) {
                            return true;
                        }
                    } catch(e) {}
                    return false;
                }

                /*
                 * STEALTH NOTE (V3):
                 * We deliberately DO NOT inject Object.defineProperty traps on window.canRunAds,
                 * window.fuckAdBlock, HTMLElement.prototype.offsetHeight, or getBoundingClientRect.
                 * Modern anti-adblock scripts (AntiAdblock Core, Admiral, etc.) inspect property
                 * descriptors & toString() specifically to catch fake blockers — leaving native DOM
                 * and window globals untouched is why Brave avoids detection on pahe.plus / mega4upload.
                 */

                /* 1. Strict on-click popup blocker (stops throwaway domains, synthetic <a> & <form target=_blank>) */
                try {
                    var immuneHosts = [
                        'google.com', 'youtube.com', 'youtu.be', 'apple.com', 'icloud.com',
                        'microsoft.com', 'microsoftonline.com', 'live.com', 'github.com',
                        'paypal.com', 'stripe.com', 'cloudflare.com', 'hcaptcha.com', 'recaptcha.net'
                    ];
                    function isSafeCrossOriginHost(raw) {
                        if (!raw || typeof raw !== 'string') return false;
                        try {
                            var u = new URL(raw, location.href);
                            var h = u.hostname.toLowerCase().replace(/^www\./, '');
                            var cur = location.hostname.toLowerCase().replace(/^www\./, '');
                            if (h === cur) return true;
                            for (var i = 0; i < immuneHosts.length; i++) {
                                var im = immuneHosts[i];
                                if (h === im || h.endsWith('.' + im)) return true;
                            }
                        } catch(e) {}
                        return false;
                    }
                    function isCrossOriginUrl(raw) {
                        if (!raw || typeof raw !== 'string') return false;
                        try {
                            var u = new URL(raw, location.href);
                            if (u.protocol !== 'http:' && u.protocol !== 'https:') return false;
                            var h = u.hostname.toLowerCase().replace(/^www\./, '');
                            var cur = location.hostname.toLowerCase().replace(/^www\./, '');
                            return h !== cur;
                        } catch(e) {}
                        return false;
                    }

                    var lastAnchorHref = '';
                    var lastAnchorAt = 0;
                    function recordRealAnchor(ev) {
                        try {
                            if (!ev.isTrusted || !ev.target || ev.target.nodeType !== 1) return;
                            var anchor = ev.target.closest ? ev.target.closest('a[href]') : null;
                            if (!anchor) return;
                            var r = anchor.getBoundingClientRect();
                            var cs = window.getComputedStyle(anchor);
                            var hugeTrap = (r.width >= window.innerWidth * 0.6 && r.height >= window.innerHeight * 0.5);
                            var hidden = (parseFloat(cs.opacity) <= 0.05) || cs.visibility === 'hidden' || cs.display === 'none';
                            if (!hugeTrap && !hidden && r.width > 0 && r.height > 0) {
                                lastAnchorHref = String(anchor.href || '');
                                lastAnchorAt = Date.now();
                            }
                        } catch(e) {}
                    }
                    document.addEventListener('pointerdown', recordRealAnchor, true);
                    document.addEventListener('click', recordRealAnchor, true);

                    function makeFakeWindow(url, target, features) {
                        var fakeHref = String(url || '');
                        var handleBlankNav = function(nextUrl) {
                            var s = nextUrl ? String(nextUrl) : '';
                            if (s && isSafeCrossOriginHost(s)) {
                                try { origOpen.call(window, s, target, features); } catch(e) {}
                                return;
                            }
                            fakeHref = s;
                        };
                        var locObj = {
                            assign: handleBlankNav,
                            replace: handleBlankNav
                        };
                        try {
                            Object.defineProperty(locObj, 'href', {
                                get: function() { return fakeHref; },
                                set: handleBlankNav,
                                configurable: true
                            });
                        } catch(e) {
                            locObj.href = fakeHref;
                        }
                        return {
                            closed: false,
                            close: function() { this.closed = true; },
                            focus: function() {},
                            blur: function() {},
                            postMessage: function() {},
                            opener: null,
                            location: locObj
                        };
                    }

                    var origOpen = window.open;
                    var wrappedOpen = function(url, target, features) {
                        var urlStr = url ? String(url) : '';
                        if (isAdUrl(urlStr)) {
                            return makeFakeWindow(urlStr, target, features);
                        }
                        // Popunders commonly open '' or 'about:blank' under user activation, then assign w.location.href.
                        // Returning our smart fake window allows OAuth/safe hosts while blocking rotating ad redirects.
                        if (!urlStr || urlStr === 'about:blank') {
                            return makeFakeWindow(urlStr, target, features);
                        }
                        if (urlStr && isCrossOriginUrl(urlStr) && !isSafeCrossOriginHost(urlStr)) {
                            var matchesTrustedAnchor = (Date.now() - lastAnchorAt < 500) && lastAnchorHref === urlStr;
                            if (!matchesTrustedAnchor) {
                                return makeFakeWindow(urlStr, target, features);
                            }
                        }
                        return origOpen.apply(window, arguments);
                    };
                    maskNative(wrappedOpen, origOpen);
                    window.open = wrappedOpen;

                    var origClick = HTMLAnchorElement.prototype.click;
                    var wrappedClick = function() {
                        try {
                            var href = this.getAttribute('href') || this.href || '';
                            if (this.target === '_blank' && isAdUrl(href)) return;
                            if (this.target === '_blank' && isCrossOriginUrl(href) && !isSafeCrossOriginHost(href)) {
                                if (!this.isConnected || !(navigator.userActivation && navigator.userActivation.isActive)) return;
                                var matchesTrusted = (Date.now() - lastAnchorAt < 400) && lastAnchorHref === String(this.href || '');
                                if (!matchesTrusted) return;
                            }
                        } catch(e) {}
                        return origClick.apply(this, arguments);
                    };
                    maskNative(wrappedClick, origClick);
                    HTMLAnchorElement.prototype.click = wrappedClick;

                    // Guard <form target="_blank" action="https://ad-domain"> popups
                    var origSubmit = HTMLFormElement.prototype.submit;
                    if (origSubmit) {
                        var wrappedSubmit = function() {
                            try {
                                if (this.target === '_blank' && isCrossOriginUrl(this.action) && !isSafeCrossOriginHost(this.action)) {
                                    return;
                                }
                            } catch(e) {}
                            return origSubmit.apply(this, arguments);
                        };
                        maskNative(wrappedSubmit, origSubmit);
                        HTMLFormElement.prototype.submit = wrappedSubmit;
                    }
                    document.addEventListener('submit', function(ev) {
                        try {
                            var form = ev.target;
                            if (!form || form.target !== '_blank') return;
                            var action = String(form.action || '');
                            if (isAdUrl(action)) {
                                ev.preventDefault();
                                ev.stopImmediatePropagation();
                                return;
                            }
                            if (isCrossOriginUrl(action) && !isSafeCrossOriginHost(action)) {
                                var visibleInputs = form.querySelectorAll('input:not([type="hidden"]):not([type="submit"]):not([type="button"]), textarea, select');
                                if (!visibleInputs || visibleInputs.length === 0) {
                                    ev.preventDefault();
                                    ev.stopImmediatePropagation();
                                }
                            }
                        } catch(e) {}
                    }, true);
                } catch(e) {}

                /* 2. Invisible full-screen click-trap overlay killer (never hides real buttons or captchas) */
                try {
                    document.addEventListener('click', function(e) {
                        var el = e.target;
                        if (!el || el.nodeType !== 1) return;
                        try {
                            var a = el.closest ? el.closest('a[href]') : null;
                            if (a) {
                                if (isAdUrl(a.href)) {
                                    e.preventDefault();
                                    e.stopImmediatePropagation();
                                    return;
                                }
                                var acs = window.getComputedStyle(a);
                                var ar = a.getBoundingClientRect();
                                var aCovers = ar.width >= window.innerWidth * 0.55 && ar.height >= window.innerHeight * 0.45;
                                var aInvisible = acs && (parseFloat(acs.opacity) <= 0.05 || (acs.backgroundColor === 'rgba(0, 0, 0, 0)' && !String(a.textContent || '').trim() && a.children.length === 0));
                                if (aCovers && aInvisible && acs && (acs.position === 'fixed' || acs.position === 'absolute')) {
                                    e.preventDefault();
                                    e.stopImmediatePropagation();
                                    a.style.setProperty('display', 'none', 'important');
                                    a.style.setProperty('pointer-events', 'none', 'important');
                                    return;
                                }
                            }
                            var cs = window.getComputedStyle(el);
                            if (cs && (cs.position === 'fixed' || cs.position === 'absolute')) {
                                var z = parseInt(cs.zIndex, 10) || 0;
                                var op = parseFloat(cs.opacity);
                                var r = el.getBoundingClientRect();
                                var coversMost = r.width >= window.innerWidth * 0.6 && r.height >= window.innerHeight * 0.5;
                                var isInvisible = (op <= 0.05) || (cs.backgroundColor === 'rgba(0, 0, 0, 0)' && !el.textContent.trim() && el.children.length === 0);
                                if (z >= 1 && coversMost && isInvisible) {
                                    e.preventDefault();
                                    e.stopImmediatePropagation();
                                    el.style.setProperty('display', 'none', 'important');
                                    el.style.setProperty('pointer-events', 'none', 'important');
                                }
                            }
                        } catch(err) {}
                    }, true);
                } catch(e) {}

                /* 3. Stealth Cosmetic CSS (no bait selectors!) + Shadow-DOM Anti-Adblock Wall Remover */
                var capturedShadows = [];
                function observeShadowRoot(root) {
                    try {
                        if (!root || typeof MutationObserver !== 'function') return;
                        var sDebounce = null;
                        var sObs = new MutationObserver(function() {
                            if (sDebounce) return;
                            sDebounce = setTimeout(function() {
                                sDebounce = null;
                                if (typeof removeOverlays === 'function') removeOverlays();
                            }, 0);
                        });
                        sObs.observe(root, { childList: true, subtree: true, attributes: true, attributeFilter: ['style', 'class', 'hidden', 'open', 'aria-modal'] });
                        return sObs;
                    } catch(e) {
                        return null;
                    }
                }
                try {
                    var origAttachShadow = Element.prototype.attachShadow;
                    if (origAttachShadow) {
                        var wrappedAttachShadow = function(init) {
                            // Keep original mode intact so closed shadow roots stay closed to page scripts
                            var root = origAttachShadow.call(this, init);
                            try {
                                if (capturedShadows.length > 80) {
                                    capturedShadows = capturedShadows.filter(function(item) {
                                        if (item && item.host && item.host.isConnected) return true;
                                        if (item && item.obs && item.obs.disconnect) {
                                            try { item.obs.disconnect(); } catch(e) {}
                                        }
                                        return false;
                                    });
                                }
                                var sObs = observeShadowRoot(root);
                                capturedShadows.push({ host: this, root: root, obs: sObs });
                                if (typeof removeOverlays === 'function') {
                                    setTimeout(removeOverlays, 0);
                                    setTimeout(removeOverlays, 120);
                                }
                            } catch(e) {}
                            return root;
                        };
                        maskNative(wrappedAttachShadow, origAttachShadow);
                        Element.prototype.attachShadow = wrappedAttachShadow;
                    }
                } catch(e) {}

                var cssText = $cssJson;
                function injectCss(targetRoot) {
                    try {
                        var doc = targetRoot || document;
                        if (!doc || (doc.getElementById && doc.getElementById('__fg_adblock_css'))) return;
                        if (doc.querySelector && doc.querySelector('#__fg_adblock_css')) return;
                        var root = targetRoot ? targetRoot : (document.head || document.documentElement);
                        if (!root) return;
                        var st = document.createElement('style');
                        st.id = '__fg_adblock_css';
                        st.textContent = cssText;
                        root.appendChild(st);
                    } catch(e) {}
                }

                var overlaySelectors = [
                    '.fc-ab-root', '.tp-backdrop', '.tp-modal', '#ab-overlay',
                    '.adblock-overlay', '.adblock-modal', '.adblock-popup', '#adb_modal',
                    '.adb-overlay', '.ad-block-dialog', '[class*="anti-adblock" i]',
                    '[id*="anti-adblock" i]', '[class*="adblock-warning" i]',
                    '[id*="adblock-warning" i]', '#adblock-notice', '.adblock-notice'
                ];
                var antiAdblockTextRe = /(disable (?:your )?ad ?block(?:er)?|turn off (?:your )?ad ?block(?:er)?|ad ?block(?:er)?[\s\S]{0,40}detected|detected[\s\S]{0,30}ad ?block(?:er)?|ads? on this site (?:are|were|seem) blocked|please disable ad ?block|we noticed you.?re using an ad ?block|using an ad ?block(?:er)?(?: extension| plugin| app)?|whitelist (?:this|our) site|support us by disabling|إيقاف مانع الإعلانات|تعطيل مانع الإعلانات|تم اكتشاف مانع الإعلانات|أوقف مانع الإعلانات|نلاحظ أنك تستخدم مانع إعلانات|يرجى إيقاف مانع الإعلانات)/i;

                function getCleanText(root) {
                    try {
                        if (!root) return '';
                        if (typeof document.createTreeWalker === 'function') {
                            var walker = document.createTreeWalker(root, 4, null, false);
                            var out = '';
                            var node;
                            while ((node = walker.nextNode())) {
                                var p = node.parentNode;
                                var tag = p && p.tagName ? p.tagName.toUpperCase() : '';
                                if (tag === 'STYLE' || tag === 'SCRIPT' || tag === 'NOSCRIPT') continue;
                                var v = node.nodeValue;
                                if (v) {
                                    out += ' ' + v;
                                    if (out.length > 4000) break;
                                }
                            }
                            return out.replace(/\s+/g, ' ').trim();
                        }
                        return String(root.textContent || '').replace(/\s+/g, ' ').trim();
                    } catch(e) {
                        return '';
                    }
                }

                function containsCaptcha(el) {
                    try {
                        return !!(el.querySelector && el.querySelector(
                            'iframe[src*="captcha"], iframe[src*="turnstile"], iframe[src*="challenges.cloudflare"], .cf-turnstile, .g-recaptcha, .h-captcha'
                        ));
                    } catch(e) {
                        return false;
                    }
                }

                function hideNode(el) {
                    if (!el || el === document.body || el === document.documentElement) return false;
                    if (containsCaptcha(el)) return false;
                    try {
                        var cs = window.getComputedStyle(el);
                        if (cs && cs.display === 'none' && cs.visibility === 'hidden') return false;
                        el.style.setProperty('display', 'none', 'important');
                        el.style.setProperty('visibility', 'hidden', 'important');
                        el.style.setProperty('pointer-events', 'none', 'important');
                        el.style.setProperty('opacity', '0', 'important');
                        return true;
                    } catch(e) {
                        return false;
                    }
                }

                var clickedDismissButtons = (typeof WeakSet === 'function') ? new WeakSet() : null;
                function clickBenignCloseButton(container) {
                    if (!container || !container.querySelectorAll || containsCaptcha(container)) return false;
                    try {
                        var btns = container.querySelectorAll('button, [role="button"]');
                        for (var i = 0; i < btns.length && i < 20; i++) {
                            var btn = btns[i];
                            if (!btn || (clickedDismissButtons && clickedDismissButtons.has(btn))) continue;
                            if (btn.tagName === 'A') continue;
                            var aria = String(btn.getAttribute('aria-label') || btn.getAttribute('title') || '').trim().toLowerCase();
                            var label = String(btn.textContent || '').replace(/\s+/g, '').trim().toLowerCase();
                            var isCloseGlyph = (label === '×' || label === '✕' || label === '✖' || label === 'x' || label === 'close' || label === 'إغلاق');
                            var isCloseAria = (aria === 'close' || aria.indexOf('close ') === 0 || aria.indexOf('dismiss') === 0 || aria === 'إغلاق');
                            if (isCloseGlyph || isCloseAria) {
                                if (clickedDismissButtons) clickedDismissButtons.add(btn);
                                btn.click();
                                return true;
                            }
                        }
                    } catch(e) {}
                    return false;
                }

                function scanRootForOverlays(root, hostEl) {
                    var hidAny = false;
                    if (!root || !root.querySelectorAll) return false;
                    try {
                        for (var s = 0; s < overlaySelectors.length; s++) {
                            var nodes = root.querySelectorAll(overlaySelectors[s]);
                            for (var i = 0; i < nodes.length; i++) {
                                clickBenignCloseButton(nodes[i]);
                                if (hideNode(nodes[i])) hidAny = true;
                            }
                        }
                        // For Shadow DOM walls (AntiAdblock Core), inspect visible text only (skipping <style>/<script>)
                        if (hostEl && hostEl.isConnected && !containsCaptcha(root)) {
                            var stxt = getCleanText(root);
                            if (stxt.length > 10 && stxt.length < 3500 && antiAdblockTextRe.test(stxt)) {
                                clickBenignCloseButton(root);
                                if (hideNode(hostEl)) hidAny = true;
                                return hidAny;
                            }
                        }
                        var fixed = root.querySelectorAll('div, section, aside, dialog, [role="dialog"], [aria-modal="true"]');
                        for (var j = 0; j < fixed.length && j < 400; j++) {
                            var node = fixed[j];
                            if (!node || node === document.body || (node.style && node.style.display === 'none')) continue;
                            var isDialogLike = node.tagName === 'DIALOG' || node.getAttribute('role') === 'dialog' || node.getAttribute('aria-modal') === 'true';
                            var cs = window.getComputedStyle(node);
                            if (cs.position !== 'fixed' && cs.position !== 'absolute' && !isDialogLike) continue;
                            var z = parseInt(cs.zIndex, 10) || 0;
                            if (!hostEl && z < 50 && !isDialogLike) continue;
                            var rect = node.getBoundingClientRect();
                            if (!hostEl && !isDialogLike && rect.width < window.innerWidth * 0.35 && rect.height < window.innerHeight * 0.18) continue;
                            var txt = getCleanText(node);
                            if (txt.length > 0 && txt.length < 2200 && antiAdblockTextRe.test(txt)) {
                                clickBenignCloseButton(node);
                                if (hideNode(hostEl || node)) hidAny = true;
                            }
                        }
                    } catch(e) {}
                    return hidAny;
                }

                function clearFilterIfBlurred(el) {
                    if (!el || !el.style) return;
                    try {
                        var f = el.style.filter || '';
                        if (f.indexOf('blur') !== -1) {
                            el.style.setProperty('filter', 'none', 'important');
                            return;
                        }
                        var cf = window.getComputedStyle(el).filter || '';
                        if (cf && cf !== 'none' && cf.indexOf('blur') !== -1) {
                            el.style.setProperty('filter', 'none', 'important');
                        }
                    } catch(e) {}
                }

                function clearBodyLocks() {
                    try {
                        if (document.body) {
                            document.body.style.setProperty('overflow', 'auto', 'important');
                            document.body.style.setProperty('pointer-events', 'auto', 'important');
                            clearFilterIfBlurred(document.body);
                        }
                        if (document.documentElement) {
                            document.documentElement.style.setProperty('overflow', 'auto', 'important');
                            clearFilterIfBlurred(document.documentElement);
                        }
                        var children = document.body ? document.body.children : [];
                        for (var k = 0; k < children.length && k < 40; k++) {
                            clearFilterIfBlurred(children[k]);
                        }
                    } catch(e) {}
                }

                function removeOverlays() {
                    var hidAny = scanRootForOverlays(document, null);
                    try {
                        for (var i = capturedShadows.length - 1; i >= 0; i--) {
                            var entry = capturedShadows[i];
                            if (!entry || !entry.host || !entry.host.isConnected) {
                                if (entry && entry.obs && entry.obs.disconnect) {
                                    try { entry.obs.disconnect(); } catch(e) {}
                                }
                                capturedShadows.splice(i, 1);
                                continue;
                            }
                            if (scanRootForOverlays(entry.root, entry.host)) hidAny = true;
                        }
                    } catch(e) {}
                    if (hidAny) {
                        clearBodyLocks();
                    }
                }

                try {
                    setInterval(function() {
                        if (document.visibilityState === 'hidden') return;
                        if (capturedShadows.length > 0) {
                            removeOverlays();
                        }
                    }, 300);
                } catch(e) {}

                injectCss();
                if (document.readyState === 'loading') {
                    document.addEventListener('DOMContentLoaded', function() {
                        injectCss();
                        removeOverlays();
                    }, { once: true });
                } else {
                    removeOverlays();
                }

                var debounce = null;
                try {
                    var obs = new MutationObserver(function() {
                        injectCss();
                        if (debounce) return;
                        debounce = setTimeout(function() {
                            debounce = null;
                            removeOverlays();
                        }, 30);
                    });
                    if (document.documentElement) {
                        obs.observe(document.documentElement, { childList: true, subtree: true });
                    } else {
                        document.addEventListener('DOMContentLoaded', function() {
                            if (document.documentElement) {
                                obs.observe(document.documentElement, { childList: true, subtree: true });
                            }
                        }, { once: true });
                    }
                } catch(e) {}
            })();
        """.trimIndent()
    }

    fun trimBlockedDomains() {
        blockedDomains.clear()
        domainPathRules.clear()
        Log.i(TAG, "trimBlockedDomains: in-memory sets cleared")
    }

    fun shutdown() {
        val current = prefs
        if (current != null) {
            current.edit().putLong(KEY_TOTAL_BLOCKED, blockedCounter.get()).apply()
        }
        scope.cancel()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    private fun loadProviders(sp: SharedPreferences) {
        val savedJson = sp.getString(KEY_PROVIDERS_JSON, null)
        val list = mutableListOf<AdBlockProvider>()

        if (savedJson.isNullOrEmpty()) {
            list.addAll(PRESET_PROVIDERS)
        } else {
            try {
                val array = JSONArray(savedJson)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.getString("id")
                    // Migrate old Omni label for filter 14 seamlessly
                    val mappedId = if (id == "adguard_anti_adblock") "adguard_annoyances" else id
                    val preset = PRESET_PROVIDERS.find { it.id == mappedId }
                    list.add(
                        AdBlockProvider(
                            id = mappedId,
                            name = preset?.name ?: obj.getString("name"),
                            url = preset?.url ?: obj.getString("url"),
                            isPreset = obj.optBoolean("isPreset", false),
                            isEnabled = obj.optBoolean("isEnabled", true),
                            ruleCount = obj.optInt("ruleCount", 0),
                            lastUpdated = obj.optLong("lastUpdated", 0L)
                        )
                    )
                }
                for (preset in PRESET_PROVIDERS) {
                    if (list.none { it.id == preset.id }) {
                        list.add(preset)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing saved providers, falling back to presets", e)
                list.addAll(PRESET_PROVIDERS)
            }
        }
        _providers.value = list.distinctBy { it.id }
        saveProviders()
    }

    private fun saveProviders() {
        val sp = prefs ?: return
        try {
            val array = JSONArray()
            for (p in _providers.value) {
                array.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("url", p.url)
                        put("isPreset", p.isPreset)
                        put("isEnabled", p.isEnabled)
                        put("ruleCount", p.ruleCount)
                        put("lastUpdated", p.lastUpdated)
                    }
                )
            }
            sp.edit().putString(KEY_PROVIDERS_JSON, array.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error saving providers", e)
        }
    }

    private fun syncProviderInternal(ctx: Context, p: AdBlockProvider): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            Log.i(TAG, "Fetching filter list for ${p.name}: ${p.url}")
            connection = (URL(p.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 FluxGetAdBlock")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "HTTP $code while syncing ${p.name}")
                return false
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val parsed = parseFilterList(text)
            if (parsed.domains.isEmpty() && parsed.domainPathRules.isEmpty() && parsed.cosmeticSelectors.isEmpty()) {
                return false
            }

            File(ctx.cacheDir, "adblock_${p.id}.txt").writeText(parsed.domains.joinToString("\n"))

            val pathLines = buildList {
                parsed.domainPathRules.forEach { (host, paths) ->
                    paths.forEach { add("$host|$it") }
                }
            }
            File(ctx.cacheDir, "adblock_paths_${p.id}.txt").writeText(pathLines.joinToString("\n"))

            File(ctx.cacheDir, "adblock_css_${p.id}.txt").writeText(parsed.cosmeticSelectors.joinToString("\n"))

            val totalRules = parsed.domains.size + pathLines.size + parsed.cosmeticSelectors.size
            _providers.value = _providers.value.map {
                if (it.id == p.id) {
                    it.copy(ruleCount = totalRules, lastUpdated = System.currentTimeMillis())
                } else {
                    it
                }
            }
            saveProviders()
            Log.i(TAG, "Synced ${p.name}: ${parsed.domains.size} domains, ${pathLines.size} path rules, ${parsed.cosmeticSelectors.size} cosmetic")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to sync provider ${p.name}", e)
            false
        } finally {
            connection?.disconnect()
        }
    }

    private fun reloadRulesFromCache(ctx: Context, allowAutoSync: Boolean = true) {
        val newDomains = mutableSetOf<String>()
        val newPaths = HashMap<String, MutableList<String>>()
        val newCosmetic = LinkedHashSet<String>(BASE_COSMETIC_SELECTORS)

        for (p in _providers.value) {
            if (!p.isEnabled) continue
            val domainFile = File(ctx.cacheDir, "adblock_${p.id}.txt")
            if (domainFile.exists()) {
                runCatching {
                    domainFile.forEachLine { line ->
                        val trimmed = line.trim().lowercase()
                        if (trimmed.isNotEmpty() && !isImmuneDomain(trimmed)) newDomains.add(trimmed)
                    }
                }
            }
            val pathFile = File(ctx.cacheDir, "adblock_paths_${p.id}.txt")
            if (pathFile.exists()) {
                runCatching {
                    pathFile.forEachLine { line ->
                        val sep = line.indexOf('|')
                        if (sep <= 0 || sep >= line.length - 1) return@forEachLine
                        val host = line.substring(0, sep).trim().lowercase()
                        val path = line.substring(sep + 1).trim().lowercase()
                        if (host.isNotEmpty() && path.isNotEmpty() && !isImmuneDomain(host)) {
                            val list = newPaths.getOrPut(host) { ArrayList() }
                            if (path !in list) list.add(path)
                        }
                    }
                }
            }
            val cssFile = File(ctx.cacheDir, "adblock_css_${p.id}.txt")
            if (cssFile.exists() && newCosmetic.size < MAX_TOTAL_COSMETIC_SELECTORS) {
                runCatching {
                    cssFile.forEachLine { line ->
                        if (newCosmetic.size >= MAX_TOTAL_COSMETIC_SELECTORS) return@forEachLine
                        val sel = line.trim()
                        if (isSafeCosmeticSelector(sel)) newCosmetic.add(sel)
                    }
                }
            }
        }

        // Always keep offline seed domains active alongside synced lists
        loadSeedDomainsFromAssets(ctx, newDomains)

        blockedDomains.clear()
        blockedDomains.addAll(newDomains)

        domainPathRules.clear()
        newPaths.forEach { (host, list) -> domainPathRules[host] = list }

        val mergedCss = newCosmetic.toList()
        cachedCosmeticSelectors = mergedCss
        cachedCosmeticCss = buildCosmeticCss(mergedCss)
        cachedDocumentStartJs = buildDocumentStartJs(cachedCosmeticCss)

        Log.i(TAG, "Active rules: ${blockedDomains.size} domains, ${domainPathRules.size} path hosts, ${mergedCss.size} cosmetic selectors")

        if (allowAutoSync && isMasterEnabled) {
            syncAllProviders(onlyStale = true)
        }
    }

    private fun loadSeedDomainsFromAssets(ctx: Context, outSet: MutableSet<String>) {
        try {
            ctx.assets.open("adblock_seed.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val trimmed = line.trim().lowercase()
                    if (trimmed.isNotEmpty() &&
                        !trimmed.startsWith("#") &&
                        !trimmed.startsWith("!") &&
                        !isImmuneDomain(trimmed)
                    ) {
                        outSet.add(trimmed)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load seed domains from assets", e)
        }
    }
}
