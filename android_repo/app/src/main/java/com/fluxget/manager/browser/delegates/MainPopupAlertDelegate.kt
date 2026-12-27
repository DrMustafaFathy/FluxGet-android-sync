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
    isUserGesture: Boolean = false
) {
    if (uiState.isFullscreen && !isUserGesture) return
    val sourceTab = tabManager.find(sourceTabId) ?: tabManager.activeTab
    val sourceUrl = sourceTab?.webView?.url

    // Block known ad/popunder targets even when triggered by a user click (popunders hijack taps)
    if (AdBlockManager.shouldBlockPopup(applicationContext, sourceUrl, newUrl)) {
        return
    }

    // Throttle rapid cross-origin popup bursts from the same tab while AdBlock is active
    val sameOrigin = isSameOrigin(sourceUrl, newUrl)
    if (!sameOrigin && AdBlockManager.isMasterEnabled(applicationContext)) {
        val tabKey = sourceTabId ?: sourceTab?.id ?: ""
        val now = SystemClock.elapsedRealtime()
        val last = lastPopupTimeByTab[tabKey] ?: 0L
        if (now - last < CROSS_ORIGIN_POPUP_COOLDOWN_MS) {
            return
        }
        lastPopupTimeByTab[tabKey] = now
    }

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

    if (sameOrigin || (isUserGesture && AdBlockManager.isImmuneOrAuthHost(newUrl))) {
        onAllow()
        return
    }

    // Strict on-click popup protection: even on user gesture, unknown cross-origin popups
    // (common with rotating throwaway ad domains) ask via a compact bar instead of hijacking tabs.
    if (isUserGesture && !sameOrigin && AdBlockManager.isMasterEnabled(applicationContext)) {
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
