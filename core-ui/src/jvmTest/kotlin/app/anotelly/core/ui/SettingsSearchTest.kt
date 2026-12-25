package app.anotelly.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsSearchTest {
    private fun score(query: String, name: String = "Dark paper", keywords: String = "night mode black pages", place: String = "Appearance", typos: Boolean = false) =
        searchScore(query, name, keywords, place, typos)

    @Test fun fillerWordsAreSkipped() {
        assertEquals(listOf("dark", "mode"), searchTerms("How to turn on the dark mode?"))
        assertEquals(listOf("on"), searchTerms("on"), "a search of only small words is still a search")
    }

    @Test fun everyWordThatMattersIsFoundAndNamesCountForMore() {
        assertTrue(score("night mode") > 0)
        assertEquals(0, score("night pressure"))
        assertEquals(0, score(""))
        assertTrue(score("dark") > score("black"), "the name beats a keyword")
        assertTrue(score("black") > score("appearance"), "a keyword beats the place")
    }

    @Test fun slipsAreForgivenOnlyWhenAsked() {
        for (slip in listOf("drak", "papre", "nigth", "blak", "appearence")) {
            assertEquals(0, score(slip), slip)
            assertTrue(score(slip, typos = true) > 0, slip)
        }
        assertEquals(0, score("zzzz", typos = true))
        assertEquals(0, score("dxx", typos = true), "too short to guess")
    }

    @Test fun otherScriptsKeepTheirWordsWhole() {
        assertEquals(listOf("भाषा"), searchTerms("भाषा"))
        assertTrue(searchScore("भाषा", "Language भाषा", "", "") > 0)
    }
}
