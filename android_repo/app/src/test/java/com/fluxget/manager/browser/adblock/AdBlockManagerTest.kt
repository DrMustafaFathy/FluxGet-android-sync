package com.fluxget.manager.browser.adblock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockManagerTest {

    @Test
    fun exactDomainBlocked() {
        val blocked = setOf("exoclick.com", "doubleclick.net")

        assertTrue(AdBlockManager.isHostBlockedInternal("exoclick.com", true, blocked))
        assertTrue(AdBlockManager.isHostBlockedInternal("doubleclick.net", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("wikipedia.org", true, blocked))
    }

    @Test
    fun subdomainHierarchicalBlocking() {
        val blocked = setOf("exoclick.com", "ads.google.com")

        assertTrue(AdBlockManager.isHostBlockedInternal("syndication.exoclick.com", true, blocked))
        assertTrue(AdBlockManager.isHostBlockedInternal("a.b.c.exoclick.com", true, blocked))
        assertTrue(AdBlockManager.isHostBlockedInternal("www.syndication.exoclick.com", true, blocked))

        assertTrue(AdBlockManager.isHostBlockedInternal("sub.ads.google.com", true, blocked))
        assertTrue(AdBlockManager.isHostBlockedInternal("cdn.sub.ads.google.com", true, blocked))

        assertFalse(AdBlockManager.isHostBlockedInternal("docs.google.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("mail.google.com", true, blocked))
    }

    @Test
    fun essentialAuthDomainsNeverBlocked() {
        val blocked = setOf("google.com", "accounts.google.com", "github.com", "appleid.apple.com")

        assertFalse(AdBlockManager.isHostBlockedInternal("accounts.google.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("apis.google.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("ssl.gstatic.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("accounts.youtube.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("appleid.apple.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("login.microsoftonline.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("login.live.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("github.com", true, blocked))
    }

    @Test
    fun wwwPrefixStripped() {
        val blocked = setOf("popads.net")

        assertTrue(AdBlockManager.isHostBlockedInternal("www.popads.net", true, blocked))
        assertTrue(AdBlockManager.isHostBlockedInternal("popads.net", true, blocked))
    }

    @Test
    fun masterToggleDisabled() {
        val blocked = setOf("exoclick.com")

        assertFalse(AdBlockManager.isHostBlockedInternal("exoclick.com", false, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("syndication.exoclick.com", false, blocked))
    }

    @Test
    fun emptyAndNullHostsSafe() {
        val blocked = setOf("exoclick.com")

        assertFalse(AdBlockManager.isHostBlockedInternal(null, true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("   ", true, blocked))
    }

    @Test
    fun immuneDomainsHelper() {
        assertTrue(AdBlockManager.isImmuneDomain("google.com"))
        assertTrue(AdBlockManager.isImmuneDomain("www.google.com"))
        assertTrue(AdBlockManager.isImmuneDomain("google.co.uk"))
        assertTrue(AdBlockManager.isImmuneDomain("google.de"))
        assertTrue(AdBlockManager.isImmuneDomain("amazon.com"))
        assertTrue(AdBlockManager.isImmuneDomain("www.amazon.de"))
        assertTrue(AdBlockManager.isImmuneDomain("spotify.com"))
        assertTrue(AdBlockManager.isImmuneDomain("youtube.com"))
        assertTrue(AdBlockManager.isImmuneDomain("bing.com"))
        assertTrue(AdBlockManager.isImmuneDomain("duckduckgo.com"))
        assertTrue(AdBlockManager.isImmuneDomain("wikipedia.org"))
        assertTrue(AdBlockManager.isImmuneDomain("apple.com"))
        assertTrue(AdBlockManager.isImmuneDomain("github.com"))

        assertFalse(AdBlockManager.isImmuneDomain("reddit.com"))
        assertFalse(AdBlockManager.isImmuneDomain("facebook.com"))
        assertFalse(AdBlockManager.isImmuneDomain("twitter.com"))
        assertFalse(AdBlockManager.isImmuneDomain("x.com"))
        assertFalse(AdBlockManager.isImmuneDomain("instagram.com"))
        assertFalse(AdBlockManager.isImmuneDomain("adservice.google.com"))
        assertFalse(AdBlockManager.isImmuneDomain("doubleclick.net"))
        assertFalse(AdBlockManager.isImmuneDomain("amazon-adsystem.com"))
        assertFalse(AdBlockManager.isImmuneDomain("exoclick.com"))
    }

    @Test
    fun immuneDomainsProtectedEvenIfPoisonedInCache() {
        val blocked = setOf(
            "google.com", "amazon.com", "spotify.com", "youtube.com",
            "bing.com", "adservice.google.com", "doubleclick.net"
        )

        assertFalse(AdBlockManager.isHostBlockedInternal("www.google.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("google.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("search.google.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("spotify.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("amazon.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("youtube.com", true, blocked))
        assertFalse(AdBlockManager.isHostBlockedInternal("bing.com", true, blocked))

        assertTrue(AdBlockManager.isHostBlockedInternal("adservice.google.com", true, blocked))
        assertTrue(AdBlockManager.isHostBlockedInternal("doubleclick.net", true, blocked))
        assertTrue(AdBlockManager.isHostBlockedInternal("sub.doubleclick.net", true, blocked))
    }

    @Test
    fun parseFilterRulesRobustness() {
        val filterList = listOf(
            "! Easylist / AdGuard / Fanboy sample rules",
            "# Comment line",
            "[Auto-generated metadata]",
            "||google.com/_/+1/\$third-party",
            "||google.com^*/fastbutton?\$third-party",
            "||spotify.com/follow/\$third-party",
            "||amazon.com/cdp/getVideoAds",
            "||amazon.com/aan/",
            "||bing.com/rewardsapp/reportactivity?\$badfilter",
            "||youtube.com^\$domain=sarapbabe.com",
            "||reddit.com^\$removeparam=recap_redirect",
            "@@||amazon.com^\$generichide",
            "google.com##.ad-container",
            "google.com#@#SHARE-BUTTON",
            "\$script,3p,denyallow=google.com",
            "0.0.0.0 doubleclick.net",
            "127.0.0.1 tracker.example.com # ad tracker",
            "||adservice.google.com^",
            "||evil-tracker.org^\$third-party",
            "||ads.network.com^\$image,script",
            "popcash.net"
        ).joinToString("\n")

        val parsed = AdBlockManager.parseFilterRules(filterList)

        assertFalse(parsed.contains("google.com"))
        assertFalse(parsed.contains("spotify.com"))
        assertFalse(parsed.contains("amazon.com"))
        assertFalse(parsed.contains("bing.com"))
        assertFalse(parsed.contains("youtube.com"))
        assertFalse(parsed.contains("reddit.com"))

        assertTrue(parsed.contains("doubleclick.net"))
        assertTrue(parsed.contains("tracker.example.com"))
        assertTrue(parsed.contains("adservice.google.com"))
        assertTrue(parsed.contains("evil-tracker.org"))
        assertTrue(parsed.contains("ads.network.com"))
        assertTrue(parsed.contains("popcash.net"))
    }
}
