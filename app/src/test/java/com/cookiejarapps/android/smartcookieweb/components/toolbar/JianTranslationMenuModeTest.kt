package com.cookiejarapps.android.smartcookieweb.components.toolbar

import org.junit.Assert.assertEquals
import org.junit.Test

class JianTranslationMenuModeTest {
    @Test fun disallowedPageNeverShowsAnActivatedTranslation() {
        for (auto in listOf(false, true)) {
            for (translated in listOf(false, true)) {
                assertEquals(JianTranslationMenuMode.OFF, jianTranslationMenuMode(false, auto, translated))
            }
        }
    }

    @Test fun actualTranslatedPageWithoutAutomaticTranslationUsesTranslatedState() {
        assertEquals(JianTranslationMenuMode.OFF, jianTranslationMenuMode(true, false, false))
        assertEquals(JianTranslationMenuMode.TRANSLATED, jianTranslationMenuMode(true, false, true))
    }

    @Test fun automaticTranslationHasSeparateStateRegardlessOfCurrentPageResult() {
        assertEquals(JianTranslationMenuMode.AUTO, jianTranslationMenuMode(true, true, false))
        assertEquals(JianTranslationMenuMode.AUTO, jianTranslationMenuMode(true, true, true))
    }

    @Test fun visibleLabelsAreDistinct() {
        assertEquals(3, JianTranslationMenuMode.entries.map { it.label }.distinct().size)
    }
}
