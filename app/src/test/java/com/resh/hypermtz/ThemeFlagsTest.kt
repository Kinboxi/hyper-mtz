package com.resh.hypermtz

import com.resh.hypermtz.data.mtz.ThemeComponent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeFlagsTest {

    @Test
    fun `collectMiuiFlagNames deduplicates and sorts flags`() {
        val flags = ThemeComponent.collectMiuiFlagNames(
            setOf(ThemeComponent.LOCKSCREEN, ThemeComponent.AOD, ThemeComponent.ICONS)
        )
        assertEquals(
            listOf(
                "THEME_FLAG_CLOCK",
                "THEME_FLAG_ICON",
                "THEME_FLAG_LOCKSCREEN",
                "THEME_FLAG_LOCKSTYLE",
            ),
            flags,
        )
    }

    @Test
    fun `every component defines at least one MiuiConfiguration flag`() {
        for (component in ThemeComponent.entries) {
            assertTrue(
                "Component ${component.name} has empty flag list",
                component.miuiFlagNames.isNotEmpty(),
            )
            assertTrue(component.miuiFlagNames.all { it.startsWith("THEME_FLAG_") })
        }
    }
}
