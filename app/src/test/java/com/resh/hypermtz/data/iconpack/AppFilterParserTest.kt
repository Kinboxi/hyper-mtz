package com.resh.hypermtz.data.iconpack

import com.resh.hypermtz.data.mtz.ActiveThemeMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterParserTest {

    @Test
    fun parseComponentInfo_normalizesFullAndShorthandActivities() {
        assertEquals(
            "org.telegram.messenger" to "org.telegram.messenger.DefaultIcon",
            AppFilterParser.parseComponentInfo("ComponentInfo{org.telegram.messenger/org.telegram.messenger.DefaultIcon}"),
        )
        assertEquals(
            "com.whatsapp" to "com.whatsapp.Main",
            AppFilterParser.parseComponentInfo("ComponentInfo{com.whatsapp/.Main}"),
        )
        assertEquals(
            "com.example.app" to "com.example.app.LauncherActivity",
            AppFilterParser.parseComponentInfo("ComponentInfo{com.example.app/LauncherActivity}"),
        )
        assertNull(AppFilterParser.parseComponentInfo("invalid"))
        assertNull(AppFilterParser.parseComponentInfo(""))
    }

    @Test
    fun parseXmlString_extractsItemsCalendarsAndMasks() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <iconback img1="iconback_1" img2="iconback_2" />
                <iconmask img1="iconmask" />
                <iconupon img1="iconupon" />
                <scale factor="0.82" />
                <item component="ComponentInfo{org.telegram.messenger/org.telegram.messenger.DefaultIcon}" drawable="telegram" />
                <item component="ComponentInfo{com.whatsapp/.Main}" drawable="whatsapp" />
                <calendar component="ComponentInfo{com.google.android.calendar/com.android.calendar.AllInOneActivity}" prefix="calendar_" />
            </resources>
        """.trimIndent()

        val filter = AppFilterParser.parseXmlString(xml, dayOfMonth = 28)

        assertEquals(3, filter.totalEntries)
        assertTrue(filter.supportsMasking)
        assertEquals(listOf("iconback_1", "iconback_2"), filter.iconBacks)
        assertEquals("iconmask", filter.iconMask)
        assertEquals("iconupon", filter.iconUpon)
        assertEquals(0.82f, filter.scale, 0.001f)
        assertEquals(
            "telegram",
            AppFilterParser.resolveDrawableName(filter, "org.telegram.messenger", "org.telegram.messenger.DefaultIcon"),
        )
        assertEquals(
            "whatsapp",
            AppFilterParser.resolveDrawableName(filter, "com.whatsapp", ".Main"),
        )
        assertEquals(
            "whatsapp",
            AppFilterParser.resolveDrawableName(filter, "com.whatsapp", "com.whatsapp.OtherActivity"),
        )
        assertEquals(
            "calendar_28",
            AppFilterParser.resolveDrawableName(
                filter,
                "com.google.android.calendar",
                "com.android.calendar.AllInOneActivity",
            ),
        )
        assertNull(AppFilterParser.resolveDrawableName(filter, "com.unknown.app", ".Main"))
    }

    @Test
    fun parseXmlString_withoutMaskTagsDisablesMaskSupport() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.miui.gallery/.activity.HomePageActivity}" drawable="gallery" />
            </resources>
        """.trimIndent()

        val filter = AppFilterParser.parseXmlString(xml)
        assertEquals(1, filter.totalEntries)
        assertFalse(filter.supportsMasking)
    }

    @Test
    fun activeThemeMarker_preservesIconPackFieldsAndBackwardCompatibility() {
        val marker = ActiveThemeMarker(
            title = "Stock",
            author = "System",
            version = "1.0",
            sha256 = "abc123",
            appliedAtMs = 1700000000000L,
            components = listOf("icons"),
            iconPackPackage = "com.donnnno.arcticons",
            iconPackTitle = "Arcticons",
        )
        val restored = ActiveThemeMarker.fromJson(marker.toJson())
        assertEquals("com.donnnno.arcticons", restored?.iconPackPackage)
        assertEquals("Arcticons", restored?.iconPackTitle)

        val legacyJson = """
            {"title":"OldTheme","author":"Dev","version":"1.0","sha256":"deadbeef","appliedAtMs":123,"components":["lockscreen"]}
        """.trimIndent()
        val legacy = ActiveThemeMarker.fromJson(legacyJson)
        assertEquals("OldTheme", legacy?.title)
        assertNull(legacy?.iconPackPackage)
        assertNull(legacy?.iconPackTitle)
    }
}
