package dev.ethan.notecard.home.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BraveSearchTest {
    @Test fun buildsBraveSearchAddress() {
        assertEquals("https://search.brave.com/search?q=arch%20linux%20hyprland", BraveSearch.url("  arch linux hyprland "))
        assertEquals("https://search.brave.com/search?q=c%2B%2B%20%26%20rust%3F%20100%25", BraveSearch.url("c++ & rust? 100%"))
        assertEquals("https://search.brave.com/search?q=caf%C3%A9%20%F0%9F%90%88", BraveSearch.url("café 🐈"))
        assertEquals("https://search.brave.com/search?q=youtube.com", BraveSearch.url("youtube.com"))
    }

    @Test fun nothingToSearch() {
        assertNull(BraveSearch.url(""))
        assertNull(BraveSearch.url("   \n "))
        assertEquals(BraveSearch.Plan.Nothing, BraveSearch.plan(" ", braveInstalled = true))
    }

    @Test fun plainAddressesOpenDirectly() {
        assertEquals("https://example.com/a?b=c", BraveSearch.url("https://example.com/a?b=c"))
        assertEquals("http://192.168.1.1", BraveSearch.url("http://192.168.1.1"))
        assertEquals("https://www.jccny.edu", BraveSearch.url("www.jccny.edu"))
        assertTrue(BraveSearch.url("www.")!!.startsWith(BraveSearch.SEARCH))
        assertTrue(BraveSearch.url("https://a b")!!.startsWith(BraveSearch.SEARCH))
    }

    @Test fun plansDependOnBraveBeingInstalled() {
        val u = "https://search.brave.com/search?q=cats"
        assertEquals(BraveSearch.Plan.Brave(u), BraveSearch.plan("cats", braveInstalled = true))
        assertEquals(BraveSearch.Plan.Brave(u), BraveSearch.plan("cats", braveInstalled = true, alwaysDefault = true))
        assertEquals(BraveSearch.Plan.OfferDefault(u), BraveSearch.plan("cats", braveInstalled = false))
        assertEquals(BraveSearch.Plan.Default(u), BraveSearch.plan("cats", braveInstalled = false, alwaysDefault = true))
    }

    @Test fun veryLongQueriesAreCapped() {
        val u = BraveSearch.url("a".repeat(5000))!!
        assertEquals(BraveSearch.SEARCH.length + 2000, u.length)
    }
}

class SearchMatchTest {
    @Test fun ranksExactThenPrefixThenWordThenInitialsThenSubstring() {
        val labels = listOf("Deep Rock Galactic", "Docs", "Drive", "Android Auto", "Dr. Rock", "Hydra")
        assertEquals(listOf("Dr. Rock", "Drive", "Deep Rock Galactic", "Android Auto", "Hydra"), SearchMatch.rank("dr", labels, { it }))
        assertEquals(listOf("Deep Rock Galactic"), SearchMatch.rank("drg", labels, { it }))
        assertEquals(listOf("Docs"), SearchMatch.rank("docs", labels, { it }))
        assertEquals(listOf("Android Auto"), SearchMatch.rank("auto", labels, { it }))
    }

    @Test fun ignoresCaseAndAccents() {
        assertEquals(1000, SearchMatch.score("cafe", "Café"))
        assertEquals(800, SearchMatch.score("POK", "Pokémon GO"))
    }

    @Test fun keywordsMatchSettings() {
        assertEquals("Wi-Fi", SettingsShortcuts.find("wifi").first().label)
        assertEquals("Display", SettingsShortcuts.find("brightness").first().label)
        assertEquals("Default apps", SettingsShortcuts.find("home app").first().label)
        assertTrue(SettingsShortcuts.find("zzzz").isEmpty())
        assertTrue(SettingsShortcuts.find("s").size <= 4)
    }

    @Test fun emptyQueryMatchesNothing() {
        assertEquals(0, SearchMatch.score("", "Anything"))
        assertEquals(0, SearchMatch.score("  ", "Anything"))
    }
}

class UsageTest {
    private val day = 86_400_000L

    @Test fun bumpCountsAndStamps() {
        val e = Usage.bump(null, "k", 100)
        assertEquals(1, e.count); assertEquals(100L, e.last)
        val f = Usage.bump(e, "k", 200)
        assertEquals(2, f.count); assertEquals(200L, f.last)
    }

    @Test fun recentHabitsBeatOldOnes() {
        val now = 100 * day
        val old = UsageEntry("old", 40, now - 90 * day)   // used a lot, three months ago
        val new = UsageEntry("new", 6, now - day)           // a few times this week
        val mid = UsageEntry("mid", 10, now - 3 * day)
        assertEquals(listOf("mid", "new", "old"), Usage.top(listOf(old, new, mid), now, 3))
    }

    @Test fun topSkipsUninstalledAndLimits() {
        val now = 10 * day
        val es = (1..10).map { UsageEntry("k$it", it, now) }
        assertEquals(listOf("k10", "k8", "k7"), Usage.top(es, now, 3) { it != "k9" })
    }

    @Test fun encodeDecode() {
        val e = UsageEntry("a/b/0", 12, 1733260000000)
        val d = Usage.decode("a/b/0", Usage.encode(e))!!
        assertEquals(12, d.count); assertEquals(1733260000000, d.last)
        assertNull(Usage.decode("x", "junk"))
        assertNull(Usage.decode("x", null))
        assertNull(Usage.decode("x", "1,2,3"))
    }
}
