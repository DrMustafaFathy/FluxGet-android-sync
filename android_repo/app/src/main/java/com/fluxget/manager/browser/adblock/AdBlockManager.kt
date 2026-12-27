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

/**
 * WebView-compatible Ad Blocker ported from Omni Browser.
 * Supports instant offline blocking via `assets/adblock_seed.txt`, background
 * filter-list sync (EasyList, AdGuard, uBlock Unbreak, Peter Lowe, Fanboy Social),
 * cosmetic element hiding CSS, and stealth anti-adblock overlay defusing.
 */
object AdBlockManager {

    private const val TAG = "AdBlockManager"
    private const val PREF_NAME = "adblock_prefs"
    private const val KEY_MASTER_ENABLED = "master_enabled"
    private const val KEY_TOTAL_BLOCKED = "total_blocked"
    private const val KEY_PROVIDERS_JSON = "providers_json"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val BLOCKED_PERSIST_INTERVAL = 25L

    private val DOMAIN_REGEX = Regex("^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")
    private val IPV4_REGEX = Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")
    private val WHITESPACE_REGEX = Regex("\\s+")

    // Immune domains are ONLY for search engines, knowledge bases, and essential infrastructure
    // that should never be whole-domain-blocked by filter list parsing.
    // Social media platforms are deliberately EXCLUDED so their tracking subdomains remain blockable.
    private val IMMUNE_ROOT_DOMAINS = setOf(
        // Search engines
        "google.com", "bing.com", "duckduckgo.com", "yahoo.com", "baidu.com", "yandex.com", "yandex.ru",
        "ecosia.org", "startpage.com", "brave.com", "kagi.com", "qwant.com",
        // Knowledge & archives
        "wikipedia.org", "wikimedia.org", "archive.org",
        // Essential platforms
        "youtube.com", "youtu.be", "spotify.com", "amazon.com", "apple.com", "icloud.com",
        "microsoft.com", "live.com", "office.com", "outlook.com", "github.com", "gitlab.com",
        // Infrastructure
        "cloudflare.com", "mozilla.org", "android.com"
    )

    private val ESSENTIAL_AUTH_HOSTS = setOf(
        "accounts.google.com",
        "apis.google.com",
        "ssl.gstatic.com",
        "accounts.youtube.com",
        "appleid.apple.com",
        "login.microsoftonline.com",
        "login.live.com",
        "github.com"
    )

    private val SEARCH_SHOPPING_REGIONAL_REGEX =
        Regex("^(?:www\\.)?(google|amazon|yahoo|yandex)\\.[a-z]{2,3}(?:\\.[a-z]{2})?$")

    val PRESET_PROVIDERS = listOf(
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
            id = "adguard_anti_adblock",
            name = "AdGuard Anti-AdBlock Defusers",
            url = "https://filters.adtidy.org/extension/ublock/filters/14.txt",
            isPreset = true,
            isEnabled = true
        ),
        AdBlockProvider(
            id = "ublock_unbreak",
            name = "uBlock Origin Unbreak & Anti-Block",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/unbreak.txt",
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
            id = "steven_black",
            name = "Steven Black Unified Hosts",
            url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
            isPreset = true,
            isEnabled = false
        ),
        AdBlockProvider(
            id = "fanboy_social",
            name = "Fanboy Social Tracking Blocker",
            url = "https://easylist.to/easylist/fanboy-social.txt",
            isPreset = true,
            isEnabled = true
        )
    )

    @Volatile private var appContext: Context? = null
    @Volatile private var prefs: SharedPreferences? = null
    private val initialized = AtomicBoolean(false)
    private val syncingFlag = AtomicBoolean(false)
    private val blockedCounter = AtomicLong(0L)
    private val blockedDomains: MutableSet<String> = ConcurrentHashMap.newKeySet()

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
            // Load seed list synchronously only if disk cache is missing? No — keep main thread instant.
            scope.launch {
                reloadBlockedDomainsFromCache(ctx)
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
            scope.launch { reloadBlockedDomainsFromCache(ctx) }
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
        scope.launch { reloadBlockedDomainsFromCache(ctx) }
    }

    fun toggleProvider(id: String, enabled: Boolean) {
        val updated = _providers.value.map {
            if (it.id == id) it.copy(isEnabled = enabled) else it
        }
        _providers.value = updated
        saveProviders()
        val ctx = appContext ?: return
        scope.launch { reloadBlockedDomainsFromCache(ctx) }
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

        val cacheFile = File(ctx.cacheDir, "adblock_${provider.id}.txt")
        if (cacheFile.exists()) cacheFile.delete()

        _providers.value = _providers.value.filter { it.id != id }
        saveProviders()
        scope.launch { reloadBlockedDomainsFromCache(ctx) }
    }

    fun syncAllProviders() {
        val ctx = appContext ?: return
        if (!syncingFlag.compareAndSet(false, true)) return
        scope.launch {
            _isSyncing.value = true
            try {
                for (p in _providers.value) {
                    if (p.isEnabled) {
                        syncProviderInternal(ctx, p)
                    }
                }
                reloadBlockedDomainsFromCache(ctx)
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
                reloadBlockedDomainsFromCache(ctx)
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * WebView request interception hook.
     * Only blocks sub-resource requests (`!request.isForMainFrame`) so top-level page
     * navigations are never blanked accidentally.
     */
    fun interceptRequest(context: Context, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame) return null
        val ctx = ensureInitialized(context)
        if (!isMasterEnabled) return null
        val url = request.url ?: return null
        val scheme = url.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = url.host ?: return null

        // Rebuild lazily if memory was trimmed under low-memory pressure.
        if (blockedDomains.isEmpty()) {
            loadSeedDomainsFromAssets(ctx, blockedDomains)
        }

        if (!isHostBlocked(host)) return null
        incrementBlockedCount()
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "OK",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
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

        // Essential authentication, identity, and platform root domains must never be blocked.
        if (isImmuneDomain(cleanHost) || cleanHost in ESSENTIAL_AUTH_HOSTS) {
            return false
        }

        // Hierarchical suffix check: sub.ads.exoclick.com -> ads.exoclick.com -> exoclick.com
        var current: String? = cleanHost
        while (!current.isNullOrEmpty() && current.contains('.')) {
            if (isImmuneDomain(current)) {
                break
            }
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

    internal fun parseFilterRules(text: String): List<String> {
        val domains = ArrayList<String>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isBlank() ||
                line.startsWith("!") ||
                line.startsWith("#") ||
                line.startsWith("[") ||
                line.startsWith("@@") ||
                line.startsWith("$") ||
                line.contains("##") ||
                line.contains("#?#") ||
                line.contains("#@#") ||
                line.contains("#$#") ||
                line.contains("\$badfilter")
            ) {
                continue
            }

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

            // Adblock Plus domain blocking format: ||domain.com^ or ||domain.com^$options
            if (line.startsWith("||")) {
                val after = line.removePrefix("||")
                val caret = after.indexOf('^')
                if (caret != -1) {
                    val rest = after.substring(caret + 1)
                    if (rest.isEmpty() || rest.startsWith("$")) {
                        if (rest.startsWith("$")) {
                            val options = rest.substring(1).lowercase().split(",")
                            val isExcluded = options.any { opt ->
                                opt.startsWith("domain=") ||
                                    opt.startsWith("from=") ||
                                    opt.startsWith("removeparam") ||
                                    opt.startsWith("csp") ||
                                    opt.startsWith("redirect") ||
                                    opt.startsWith("replace") ||
                                    opt.startsWith("header") ||
                                    opt == "badfilter" ||
                                    opt == "generichide" ||
                                    opt == "ghide"
                            }
                            if (isExcluded) continue
                        }

                        val candidate = after.substring(0, caret).trim().lowercase().removePrefix("www.")
                        if (isValidDomainCandidate(candidate) && !isImmuneDomain(candidate)) {
                            domains.add(candidate)
                        }
                    }
                }
                continue
            }

            // Plain domain entry (one per line, e.g. custom or seed lists)
            val candidate = line.lowercase().removePrefix("www.")
            if (isValidDomainCandidate(candidate) && !isImmuneDomain(candidate)) {
                domains.add(candidate)
            }
        }
        return domains.distinct()
    }

    fun getCosmeticAdBlockCss(): String {
        if (!isMasterEnabled) return ""
        return """
            [id*="google_ads"], [class*="google-auto-placed"], [id*="taboola"], [id*="outbrain"],
            [class*="ad-slot"], [class*="sponsored-post"], [src*="doubleclick.net"], [src*="googlesyndication.com"],
            iframe[src*="doubleclick"], .outbrain_widget, .taboola-container, .adsbygoogle
            { display: none !important; visibility: hidden !important; opacity: 0 !important; height: 0 !important; max-height: 0 !important; overflow: hidden !important; pointer-events: none !important; }
        """.trimIndent()
    }

    fun getStealthDefuserJs(): String {
        if (!isMasterEnabled) return ""
        return """
            (function() {
                if (window.__fgStealthDefuserActive) return;
                window.__fgStealthDefuserActive = true;

                /* 1. Stub common ad network globals expected by site scripts */
                window.google_ad_client = true;
                window.google_ad_status = 1;
                window.canRunAds = true;
                window.isAdBlockActive = false;
                window.fuckAdBlock = false;
                window.BlockAdBlock = false;
                window.SniffAdBlock = false;
                window.adBlockDetected = false;

                if (!window.googletag) {
                    var noop = function() {};
                    window.googletag = {
                        cmd: [],
                        flag: {},
                        display: noop,
                        openConsole: noop,
                        enableServices: noop,
                        pubads: function() {
                            return {
                                addEventListener: noop,
                                clear: noop,
                                clearTargeting: noop,
                                collapseEmptyDivs: noop,
                                definePassback: function() { return { display: noop, set: noop }; },
                                enableLazyLoad: noop,
                                enableSingleRequest: noop,
                                getSlots: function() { return []; },
                                refresh: noop,
                                set: noop,
                                setTargeting: noop
                            };
                        }
                    };
                }

                if (!window.ga) window.ga = function() {};
                if (!window._gaq) window._gaq = [];

                /* 2. Traps for window properties probed by FuckAdBlock / BlockAdBlock / Admiral */
                try {
                    var trueProps = ['canRunAds', 'google_ad_client', 'google_ad_status', 'pubads'];
                    var falseProps = ['isAdBlockActive', 'fuckAdBlock', 'BlockAdBlock', 'SniffAdBlock', 'adBlockDetected'];

                    trueProps.forEach(function(p) {
                        try {
                            Object.defineProperty(window, p, {
                                get: function() { return true; },
                                set: function() {},
                                configurable: true,
                                enumerable: true
                            });
                        } catch(e) {}
                    });

                    falseProps.forEach(function(p) {
                        try {
                            Object.defineProperty(window, p, {
                                get: function() { return false; },
                                set: function() {},
                                configurable: true,
                                enumerable: true
                            });
                        } catch(e) {}
                    });
                } catch(e) {}

                /* 3. OffsetHeight spoofing for bait elements */
                try {
                    var adPattern = /(?:^|[\s_-])(?:ads?|banner|sponsor|adsbygoogle)(?:[\s_-]|$)/i;
                    var origOffsetHeight = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetHeight');
                    if (origOffsetHeight && origOffsetHeight.get) {
                        var rawGet = origOffsetHeight.get;
                        Object.defineProperty(HTMLElement.prototype, 'offsetHeight', {
                            get: function() {
                                var h = rawGet.call(this);
                                if (h === 0) {
                                    var c = this.className;
                                    var i = this.id;
                                    if ((typeof c === 'string' && adPattern.test(c)) || (typeof i === 'string' && adPattern.test(i))) {
                                        return 250;
                                    }
                                }
                                return h;
                            },
                            configurable: true,
                            enumerable: true
                        });
                    }
                } catch(e) {}

                /* 4. MutationObserver anti-adblock overlay defuser (debounced) */
                try {
                    var selectors = [
                        '.fc-ab-root', '.tp-backdrop', '.tp-modal', '#ab-overlay',
                        '.adblock-overlay', '.adblock-modal', '[class*="anti-adblock"]',
                        '[id*="anti-adblock"]', '[class*="adblock-warning"]',
                        '#adblock-notice', '.adblock-notice'
                    ];
                    var removeAntiAdblockOverlays = function() {
                        try {
                            for (var s = 0; s < selectors.length; s++) {
                                var elems = document.querySelectorAll(selectors[s]);
                                for (var i = 0; i < elems.length; i++) {
                                    var el = elems[i];
                                    if (el) {
                                        el.style.setProperty('display', 'none', 'important');
                                        el.style.setProperty('visibility', 'hidden', 'important');
                                    }
                                }
                            }
                            if (document.body) {
                                document.body.style.setProperty('overflow', 'auto', 'important');
                            }
                            if (document.documentElement) {
                                document.documentElement.style.setProperty('overflow', 'auto', 'important');
                            }
                        } catch(e) {}
                    };

                    if (document.readyState === 'loading') {
                        document.addEventListener('DOMContentLoaded', removeAntiAdblockOverlays, { once: true });
                    } else {
                        removeAntiAdblockOverlays();
                    }

                    var overlayDebounceTimer = null;
                    var observer = new MutationObserver(function() {
                        if (overlayDebounceTimer) return;
                        overlayDebounceTimer = setTimeout(function() {
                            overlayDebounceTimer = null;
                            removeAntiAdblockOverlays();
                        }, 250);
                    });
                    if (document.documentElement) {
                        observer.observe(document.documentElement, { childList: true, subtree: true });
                    }
                } catch(e) {}
            })();
        """.trimIndent()
    }

    /**
     * Combined cosmetic CSS injection + stealth anti-adblock defuser for `onPageFinished`.
     */
    fun getPageInjectionJs(): String {
        if (!isMasterEnabled) return ""
        val cssJson = JSONObject.quote(getCosmeticAdBlockCss())
        return """
            (function() {
                try {
                    if (!document.getElementById('__fg_adblock_css')) {
                        var st = document.createElement('style');
                        st.id = '__fg_adblock_css';
                        st.textContent = $cssJson;
                        var root = document.head || document.documentElement;
                        if (root) root.appendChild(st);
                    }
                } catch(e) {}
            })();
            ${getStealthDefuserJs()}
        """.trimIndent()
    }

    fun trimBlockedDomains() {
        blockedDomains.clear()
        Log.i(TAG, "trimBlockedDomains: in-memory set cleared")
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
                    list.add(
                        AdBlockProvider(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            url = obj.getString("url"),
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
        _providers.value = list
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

    private fun syncProviderInternal(ctx: Context, p: AdBlockProvider) {
        var connection: HttpURLConnection? = null
        try {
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
                return
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val parsedDomains = parseFilterRules(text)
            if (parsedDomains.isEmpty()) return

            val cacheFile = File(ctx.cacheDir, "adblock_${p.id}.txt")
            cacheFile.writeText(parsedDomains.joinToString("\n"))

            _providers.value = _providers.value.map {
                if (it.id == p.id) {
                    it.copy(ruleCount = parsedDomains.size, lastUpdated = System.currentTimeMillis())
                } else {
                    it
                }
            }
            saveProviders()
            Log.i(TAG, "Synced ${p.name}: ${parsedDomains.size} domains parsed")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to sync provider ${p.name}", e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun reloadBlockedDomainsFromCache(ctx: Context) {
        val newSet = mutableSetOf<String>()
        for (p in _providers.value) {
            if (!p.isEnabled) continue
            val cacheFile = File(ctx.cacheDir, "adblock_${p.id}.txt")
            if (cacheFile.exists()) {
                try {
                    cacheFile.forEachLine { line ->
                        val trimmed = line.trim().lowercase()
                        if (trimmed.isNotEmpty() && !isImmuneDomain(trimmed)) {
                            newSet.add(trimmed)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error reading cached rules for ${p.name}", e)
                }
            }
        }

        if (newSet.isEmpty()) {
            loadSeedDomainsFromAssets(ctx, newSet)
        }

        blockedDomains.clear()
        blockedDomains.addAll(newSet)
        Log.i(TAG, "Loaded ${blockedDomains.size} active blocked domains into memory")

        checkAndTriggerBackgroundSync(ctx)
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
            Log.i(TAG, "Loaded ${outSet.size} seed domains from assets/adblock_seed.txt")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load seed domains from assets", e)
        }
    }

    private fun checkAndTriggerBackgroundSync(ctx: Context) {
        val hasAnyCache = _providers.value.any { p ->
            p.isEnabled && File(ctx.cacheDir, "adblock_${p.id}.txt").exists()
        }
        if (!hasAnyCache && isMasterEnabled) {
            Log.i(TAG, "No cached adblock lists found — auto-syncing filter providers")
            syncAllProviders()
        }
    }
}
