package com.manu.dataguard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackersTest {

    @Test fun matchesTheDomainAndItsSubdomains() {
        assertEquals("Google", Trackers.lookup("doubleclick.net")?.company)
        assertEquals("Google", Trackers.lookup("pagead2.g.doubleclick.net")?.company)
        assertEquals("LexisNexis ThreatMetrix", Trackers.lookup("h.online-metrix.net")?.company)
    }

    @Test fun doesNotMatchLookalikeDomains() {
        assertNull(Trackers.lookup("notdoubleclick.net"))
        assertNull(Trackers.lookup("doubleclick.net.example.org"))
        assertNull(Trackers.lookup("example.com"))
        assertNull(Trackers.lookup(""))
    }

    @Test fun doesNotFlagAppsOwnCoreServices() {
        // Blocking these would break the Facebook / Google apps themselves.
        assertNull(Trackers.lookup("graph.facebook.com"))
        assertNull(Trackers.lookup("www.google.com"))
    }

    @Test fun suffixesWalkUpTheDomain() {
        assertEquals(listOf("a.b.example.com", "b.example.com", "example.com", "com"), Trackers.suffixes("a.b.example.com"))
        assertEquals(listOf("localhost"), Trackers.suffixes("localhost"))
    }

    @Test fun keyEntriesAreListedWithOwners() {
        val all = listOf(
            "doubleclick.net", "appsflyer.com", "adjust.com", "braze.com", "online-metrix.net",
            "liveramp.com", "foursquare.com", "applovin.com", "app-measurement.com"
        )
        for (d in all) {
            val t = Trackers.lookup(d)
            requireNotNull(t) { "$d should be listed" }
            assertEquals(d, t.domain)
            assertTrue(t.company.isNotBlank() && t.category.isNotBlank())
        }
    }
}
