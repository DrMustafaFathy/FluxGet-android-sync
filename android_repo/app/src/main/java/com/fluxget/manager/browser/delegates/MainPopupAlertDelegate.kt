package com.fluxget.manager.browser.delegates

import com.fluxget.manager.R
import com.fluxget.manager.browser.MainActivity
import com.fluxget.manager.browser.adblock.AdBlockManager
import com.fluxget.manager.browser.dialogs.PopupAlertRequest
import com.fluxget.manager.browser.webview.FluxGetWebViewClient
import com.fluxget.manager.ui.showFluxGetDestinationSnackbar
import android.net.Uri
import android.os.SystemClock

private const val CROSS_ORIGIN_POPUP_COOLDOWN_MS = 1_500L
private val lastPopupTimeByTab = mutableMapOf<String, Long>()

internal fun MainActivity.showPopupAlertDialog(
    newUrl: String,
    isIncognito: Boolean,
    sourceTabId: String? = null,
    isUserGesture: Boolean = false,
    anchorHitUrl: String? = null
) {
    if (uiState.isFullscreen && !isUserGesture) return
    val sourceTab = tabManager.find(sourceTabId) ?: tabManager.activeTab
    val sourceUrl = sourceTab?.webView?.url

    // Block known ad/popunder targets even when triggered by a user click (popunders hijack taps)
    if (AdBlockManager.shouldBlockPopup(applicationContext, sourceUrl, newUrl)) {
        return
    }

    val adBlockEnabled = AdBlockManager.isMasterEnabled(applicationContext)
    val sameOrigin = isSameOrigin(sourceUrl, newUrl)
    val matchesAnchorHit = isUserGesture && isSameBaseHost(anchorHitUrl, newUrl)

    val sourceHost = sourceUrl
        ?.let { Uri.parse(it).host?.takeIf { h -> h.isNotEmpty() } ?: it }
        ?: getString(R.string.popup_alert_source_unknown)

    val onAllow: () -> Unit = {
        val uri = Uri.parse(newUrl)
        val scheme = uri.scheme?.lowercase()
        val activeWebView = tabManager.activeTab?.webView
        val client = activeWebView?.webViewClient as? FluxGetWebViewClient
        if ((scheme == "http" || scheme == "https") && !isUserGesture && !sameOrigin) {
            if (client == null || !client.tryOpenInApp(activeWebView, uri)) {
                openNewTab(isIncognito = isIncognito, url = newUrl, openerTabId = sourceTabId)
            }
        } else {
            openNewTab(isIncognito = isIncognito, url = newUrl, openerTabId = sourceTabId)
        }
    }

    // Direct user tap on a real visible non-ad <a href target="_blank"> link opens immediately
    // (avoids holding legitimate download/mirror links hostage behind the popup snackbar).
    if (matchesAnchorHit) {
        onAllow()
        return
    }

    // Immune/auth destinations (OAuth, payment, etc.) triggered by gesture open directly
    if (isUserGesture && AdBlockManager.isImmuneOrAuthHost(newUrl)) {
        onAllow()
        return
    }

    // Non-anchor same-origin JS popups (e.g. window.open('https://site/hop') -> 302 to rotating ad domain)
    // ask via compact snackbar on non-immune sites while AdBlock is active; direct <a> taps already opened above.
    if (sameOrigin) {
        if (adBlockEnabled && !AdBlockManager.isImmuneOrAuthHost(sourceUrl)) {
            uiState.popupAlertRequest = null
            showFluxGetDestinationSnackbar(
                message = getString(R.string.popup_alert_snackbar_message, sourceHost),
                destination = newUrl,
                actionLabel = getString(R.string.popup_alert_snackbar_action),
                onAction = onAllow
            )
            return
        }
        onAllow()
        return
    }

    // Throttle rapid untrusted cross-origin popup bursts (never blocks real anchor clicks above)
    if (adBlockEnabled) {
        val tabKey = sourceTabId ?: sourceTab?.id ?: ""
        val now = SystemClock.elapsedRealtime()
        val last = lastPopupTimeByTab[tabKey] ?: 0L
        if (now - last < CROSS_ORIGIN_POPUP_COOLDOWN_MS) {
            return
        }
        lastPopupTimeByTab[tabKey] = now
    }

    // Strict on-click popup protection for non-anchor cross-origin JS popups (e.g. window.open)
    if (isUserGesture && adBlockEnabled) {
        uiState.popupAlertRequest = null
        showFluxGetDestinationSnackbar(
            message = getString(R.string.popup_alert_snackbar_message, sourceHost),
            destination = newUrl,
            actionLabel = getString(R.string.popup_alert_snackbar_action),
            onAction = onAllow
        )
        return
    }

    if (isUserGesture) {
        onAllow()
        return
    }

    if (prefs.getString("popup_alert_style", "dialog") == "snackbar") {
        uiState.popupAlertRequest = null
        showFluxGetDestinationSnackbar(
            message = getString(R.string.popup_alert_snackbar_message, sourceHost),
            destination = newUrl,
            actionLabel = getString(R.string.popup_alert_snackbar_action),
            onAction = onAllow
        )
        return
    }

    uiState.popupAlertRequest = PopupAlertRequest(
        sourceHost = sourceHost,
        newUrl = newUrl,
        onAllow = onAllow
    )
}

private fun isSameBaseHost(firstUrl: String?, secondUrl: String?): Boolean {
    if (firstUrl.isNullOrBlank() || secondUrl.isNullOrBlank()) return false
    return runCatching {
        val a = Uri.parse(firstUrl)
        val b = Uri.parse(secondUrl)
        val aScheme = a.scheme?.lowercase() ?: return false
        val bScheme = b.scheme?.lowercase() ?: return false
        if ((aScheme != "http" && aScheme != "https") || (bScheme != "http" && bScheme != "https")) return false
        val aHost = a.host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() } ?: return false
        val bHost = b.host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() } ?: return false
        if (aHost == bHost) return true
        val aParts = aHost.split('.')
        val bParts = bHost.split('.')
        val aBase = if (aParts.size <= 2) aHost else aParts.takeLast(2).joinToString(".")
        val bBase = if (bParts.size <= 2) bHost else bParts.takeLast(2).joinToString(".")
        aBase == bBase
    }.getOrDefault(false)
}

private fun isSameOrigin(sourceUrl: String?, targetUrl: String): Boolean {
    val source = sourceUrl?.let { Uri.parse(it) } ?: return false
    val target = Uri.parse(targetUrl)
    val sourceScheme = source.scheme?.lowercase() ?: return false
    val targetScheme = target.scheme?.lowercase() ?: return false
    if (sourceScheme != targetScheme || (sourceScheme != "http" && sourceScheme != "https")) return false
    val sourceHost = source.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
    val targetHost = target.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
    return sourceHost == targetHost && effectivePort(source, sourceScheme) == effectivePort(target, targetScheme)
}

private fun effectivePort(uri: Uri, scheme: String): Int =
    uri.port.takeIf { it != -1 } ?: if (scheme == "https") 443 else 80
