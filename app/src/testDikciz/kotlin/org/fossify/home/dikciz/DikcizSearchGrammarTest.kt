package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.55.0 search grammar: scopes, operators, aliases, groups. */
class DikcizSearchGrammarTest {
    @Test
    fun scopesParseOnlyAtStart() {
        assertEquals(
            DikcizSearchScope.Settings,
            DikcizSearchGrammar.parse("s:wifi").scope,
        )
        assertEquals(
            "wifi", DikcizSearchGrammar.parse("s:wifi").text,
        )
        assertEquals(
            DikcizSearchScope.Actions,
            DikcizSearchGrammar.parse("> send").scope,
        )
        assertEquals(
            DikcizSearchScope.Help,
            DikcizSearchGrammar.parse("?").scope,
        )
        assertEquals(
            DikcizSearchScope.Groups,
            DikcizSearchGrammar.parse("g:bank").scope,
        )
        assertEquals(
            DikcizSearchScope.Files,
            DikcizSearchGrammar.parse("f:report").scope,
        )
        assertEquals(
            DikcizSearchScope.Contacts,
            DikcizSearchGrammar.parse("c:wing").scope,
        )
        // Colon inside a name is not a scope.
        assertNull(DikcizSearchGrammar.parse("maps: offline").scope)
        assertNull(DikcizSearchGrammar.parse("gmail").scope)
    }

    @Test
    fun operatorsExcludeExactGroup() {
        val parsed = DikcizSearchGrammar.parse(
            "map -offline \"google maps\" in:travel",
        )
        assertEquals(listOf("offline"), parsed.excludes)
        assertEquals(listOf("google maps"), parsed.exactPhrases)
        assertEquals("travel", parsed.groupFilter)
        assertTrue(parsed.isExcluded("Maps Offline", "com.maps"))
        assertFalse(parsed.isExcluded("Maps", "com.maps"))
        assertTrue(parsed.matchesExact("Google Maps", "com.maps"))
        assertFalse(parsed.matchesExact("Maps", "com.maps"))
        val groups = mapOf(
            "com.maps" to setOf("Travel"),
            "com.bank" to setOf("Finance"),
        )
        assertTrue(parsed.matchesGroup("com.maps", groups))
        assertFalse(parsed.matchesGroup("com.bank", groups))
        val tagged = DikcizSearchGrammar.parse("tag:finance bank")
        assertEquals("finance", tagged.groupFilter)
        assertEquals("bank", tagged.text)
    }

    @Test
    fun exclusionsAndGroupFiltersAreStrictZeroEdit() {
        // Plan sections 6.1E/9.2: -term exclusions and group
        // titles use matchesStrict (maxEdits=0), so a keyboard
        // typo in the operator never typo-excludes the app the
        // owner is searching for.
        val excluded = DikcizSearchGrammar.parse("muse -nuse")
        assertEquals(listOf("nuse"), excluded.excludes)
        assertFalse(excluded.isExcluded("Muse", "com.muse.app"))
        assertTrue(excluded.isExcluded("Nuse", "com.example.nuse"))
        val grouped = DikcizSearchGrammar.parse("in:travel maps")
        val groups = mapOf(
            "com.maps" to setOf("Travel"),
            "com.bank" to setOf("Finance"),
        )
        assertTrue(grouped.matchesGroup("com.maps", groups))
        assertFalse(grouped.matchesGroup("com.bank", groups))
        // A typo'd group filter does not typo-collide either.
        val typoGroup = DikcizSearchGrammar.parse("in:trsvel maps")
        assertFalse(typoGroup.matchesGroup("com.maps", groups))
    }

    @Test
    fun aliasPackagesResolve() {
        val parsed = DikcizSearchGrammar.parse("gm")
        assertEquals(
            setOf("com.google.android.gm"),
            parsed.aliasPackages(
                mapOf("gm" to "com.google.android.gm"),
            ),
        )
        assertTrue(
            DikcizSearchGrammar.parse("xyz")
                .aliasPackages(mapOf("gm" to "com.gm")).isEmpty(),
        )
    }

    @Test
    fun scopeKindsNarrowNeverWiden() {
        assertEquals(
            setOf(DikcizSearchProviderKind.Settings),
            DikcizSearchGrammar.parse("s:wifi").allowedKinds(),
        )
        // Notifications scope: parsed, no kinds (deferred).
        assertEquals(
            emptySet<DikcizSearchProviderKind>(),
            DikcizSearchGrammar.parse("n:bank").allowedKinds(),
        )
        assertNull(DikcizSearchGrammar.parse("wifi").allowedKinds())
    }

    @Test
    fun settingsSynonymsAndFuzzyIndex() {
        val links = DikcizSearchProviders.SETTINGS_DEEP_LINKS
        fun find(query: String) = links.firstOrNull { link ->
            DikcizSearchRanking.tier(query, link.title, link.aliases) !=
                null || DikcizFuzzySearch.matches(
                query, link.title, *link.aliases.toTypedArray(),
            )
        }
        assertEquals("wifi", find("hotspot")?.id)
        assertEquals("display", find("font")?.id)
        assertEquals("bluetooth", find("bt")?.id)
        assertEquals("language", find("keyboard")?.id)
    }
}
