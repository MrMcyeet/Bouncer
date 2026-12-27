package io.github.mrmcyeet.bouncer.manager

import io.github.mrmcyeet.bouncer.core.UrlRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlRulesTest {
    @Test fun pathPrefixOnHostAndSubdomains() {
        assertTrue(UrlRules.matches("reddit.com/answers", "reddit.com/answers"))
        assertTrue(UrlRules.matches("reddit.com/answers", "https://www.reddit.com/answers/abc?q=1"))
        assertTrue(UrlRules.matches("reddit.com/answers", "old.reddit.com/answers/"))
        assertFalse(UrlRules.matches("reddit.com/answers", "reddit.com/r/answers"))
        assertFalse(UrlRules.matches("reddit.com/answers", "notreddit.com/answers"))
        assertFalse(UrlRules.matches("reddit.com/answers", "reddit.com"))
    }

    @Test fun queryTokensInAnyOrder() {
        assertTrue(UrlRules.matches("google.com/search?udm=50", "google.com/search?q=cats&udm=50"))
        assertTrue(UrlRules.matches("google.com/search?udm=50", "https://www.google.com/search?udm=50&q=cats#x"))
        assertFalse(UrlRules.matches("google.com/search?udm=50", "google.com/search?q=cats&udm=2"))
        assertFalse(UrlRules.matches("google.com/search?udm=50", "google.com/search?q=cats"))
    }

    @Test fun hostForms() {
        assertTrue(UrlRules.matches("example.com", "sub.example.com/x"))
        assertFalse(UrlRules.matches(".example.com", "sub.example.com/x"))
        assertTrue(UrlRules.matches(".example.com", "example.com/x"))
        assertTrue(UrlRules.matches("*", "anything.org/page"))
        assertFalse(UrlRules.matches("http://example.com", "https://example.com"))
        assertTrue(UrlRules.matches("https://example.com", "example.com/a"))
    }

    @Test fun allowlistWins() {
        val blocked = listOf("reddit.com/answers", "google.com/ai")
        assertTrue(UrlRules.isBlocked("reddit.com/answers/x", blocked, emptyList()))
        assertFalse(UrlRules.isBlocked("reddit.com/answers/x", blocked, listOf("reddit.com/answers/x")))
        assertFalse(UrlRules.isBlocked("reddit.com/r/aww", blocked, emptyList()))
    }
}
