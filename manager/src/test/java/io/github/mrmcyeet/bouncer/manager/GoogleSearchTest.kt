package io.github.mrmcyeet.bouncer.manager

import com.google.firebase.Timestamp
import io.github.mrmcyeet.bouncer.core.BrowsePage
import io.github.mrmcyeet.bouncer.core.GoogleSearch
import io.github.mrmcyeet.bouncer.ui.googleSearches
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleSearchTest {
    private fun words(url: String) = GoogleSearch.of(url)?.words
    private fun kind(url: String) = GoogleSearch.of(url)?.kind

    @Test fun readsTheWordsOutOfTheAddress() {
        assertEquals("how to draw a cat", words("https://www.google.com/search?q=how+to+draw+a+cat&sca_esv=1f2&source=hp"))
        assertEquals("how to draw a cat", words("google.com/search?client=ms-android&q=how%20to%20draw%20a%20cat"))
        assertEquals("what's 5+5 & 50% off?", words("google.com/search?q=what%27s+5%2B5+%26+50%25+off%3F"))
        assertEquals("café 🐙", words("google.com/search?q=caf%C3%A9+%F0%9F%90%99"))
    }

    @Test fun usesTheSearchThatIsShownNotTheSuggestionTyped() {
        assertEquals("octopus facts", words("google.com/search?oq=octo&q=octopus+facts&gs_lcrp=abc#q=other"))
    }

    @Test fun badOrCutOffEscapesStillShowTheRest() {
        assertEquals("100% cat", words("google.com/search?q=100%+cat"))
        assertEquals("cat %E", words("google.com/search?q=cat+%E"))
    }

    @Test fun countrySitesCountButLookalikesDoNot() {
        assertEquals("tea", words("https://www.google.co.uk/search?q=tea"))
        assertEquals("tea", words("google.com.au/search?q=tea"))
        assertEquals("tea", words("google.ca/search?q=tea"))
        assertNull(words("google.example.com/search?q=tea"))
        assertNull(words("notgoogle.com/search?q=tea"))
    }

    @Test fun otherGooglePagesAreNotSearches() {
        assertNull(words("google.com"))
        assertNull(words("google.com/search"))
        assertNull(words("google.com/search?q="))
        assertNull(words("google.com/url?q=https://example.com"))
        assertNull(words("docs.google.com/search?q=tea"))
        assertNull(words("bing.com/search?q=tea"))
    }

    @Test fun repeatsCloseTogetherAreOneSearchButLaterOnesCountAgain() {
        fun page(minute: Long, url: String) = BrowsePage("google.com", url, "", Timestamp(Date(minute * 60_000)))
        val pages = listOf(
            page(0, "google.com/search?q=cats"), page(1, "google.com/search?q=cats&sei=x"),
            page(2, "google.com/search?q=dogs"), page(24 * 60, "google.com/search?q=dogs"), page(24 * 60 + 1, "google.com"),
        )
        assertEquals(listOf("dogs" to 24 * 60L, "dogs" to 2L, "cats" to 0L), googleSearches(pages).map { it.first.words to it.second / 60_000 })
    }

    @Test fun namesThePartOfGoogle() {
        assertEquals("Google search", kind("google.com/search?q=cats"))
        assertEquals("Google search", kind("google.com/search?q=cats&udm=14"))
        assertEquals("Google image search", kind("google.com/search?q=cats&udm=2"))
        assertEquals("Google image search", kind("google.com/search?q=cats&tbm=isch"))
        assertEquals("Google video search", kind("google.com/search?q=cats&udm=7"))
        assertEquals("Google shopping search", kind("google.com/search?q=cats&udm=28"))
        assertEquals("Google news search", kind("google.com/search?q=cats&tbm=nws"))
        assertEquals("Google news search", kind("google.com/search?q=cats&udm=12"))
        assertEquals("Google AI Mode", kind("google.com/search?q=cats&udm=50"))
        assertEquals("Google AI Mode", kind("google.com/ai?q=cats"))
    }
}
