package com.resh.hypermtz

import com.resh.hypermtz.data.mtz.InvalidMtzException
import com.resh.hypermtz.data.mtz.MtzParser
import com.resh.hypermtz.data.mtz.ThemeComponent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MtzParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parseDescriptionXml parses real Super27 Pro metadata`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="no"?>
            <theme>
              <version><![CDATA[OS3 v1.2]]></version>
              <uiVersion>17</uiVersion>
              <author><![CDATA[KIEN BUI]]></author>
              <designer><![CDATA[KIEN BUI]]></designer>
              <title><![CDATA[Super27 Pro]]></title>
              <description><![CDATA[Channel: test]]></description>
            </theme>
        """.trimIndent()

        val desc = MtzParser.parseDescriptionXml(xml)
        assertEquals("Super27 Pro", desc.title)
        assertEquals("KIEN BUI", desc.author)
        assertEquals("KIEN BUI", desc.designer)
        assertEquals("OS3 v1.2", desc.version)
        assertEquals(17, desc.uiVersion)
        assertEquals("Channel: test", desc.description)
    }

    @Test
    fun `parseDescriptionXml falls back to localized tags`() {
        val xml = """
            <theme>
              <titles>
                <title locale="zh_CN">中文主题</title>
                <title locale="en_US">English Theme</title>
                <title locale="uk_UA">Українська Тема</title>
                <title locale="ru_RU">Русская Тема</title>
              </titles>
              <authors>
                <author locale="en_US">Author EN</author>
              </authors>
            </theme>
        """.trimIndent()

        val uk = MtzParser.parseDescriptionXml(xml, preferredLanguage = "uk")
        assertEquals("Українська Тема", uk.title)
        assertEquals("Author EN", uk.author)

        val ru = MtzParser.parseDescriptionXml(xml, preferredLanguage = "ru")
        assertEquals("Русская Тема", ru.title)
        assertEquals("Author EN", ru.author)

        val en = MtzParser.parseDescriptionXml(xml, preferredLanguage = "en")
        assertEquals("English Theme", en.title)
        assertEquals("Author EN", en.author)
    }

    @Test
    fun `validateEntryPath blocks zip slip and invalid paths`() {
        assertTrue(MtzParser.validateEntryPath("icons"))
        assertTrue(MtzParser.validateEntryPath("fonts/Roboto-Regular.ttf"))
        assertTrue(MtzParser.validateEntryPath("preview/preview_lockscreen_0.jpg"))

        assertFalse(MtzParser.validateEntryPath("../evil"))
        assertFalse(MtzParser.validateEntryPath("fonts/../../evil.ttf"))
        assertFalse(MtzParser.validateEntryPath("/etc/passwd"))
        assertFalse(MtzParser.validateEntryPath("fonts\\evil.ttf"))
        assertFalse(MtzParser.validateEntryPath("C:/windows/system32"))
        assertFalse(MtzParser.validateEntryPath("evil\u0000.png"))
        assertFalse(MtzParser.validateEntryPath(""))
    }

    @Test
    fun `classifyEntry maps all theme components accurately`() {
        assertEquals(ThemeComponent.ICONS, MtzParser.classifyEntry("icons"))
        assertEquals(ThemeComponent.STATUSBAR, MtzParser.classifyEntry("com.android.systemui"))
        assertEquals(ThemeComponent.STATUSBAR, MtzParser.classifyEntry("miui.systemui.plugin"))
        assertEquals(ThemeComponent.LOCKSCREEN, MtzParser.classifyEntry("lockscreen"))
        assertEquals(ThemeComponent.LOCKSCREEN, MtzParser.classifyEntry("clock_2x4"))
        assertEquals(ThemeComponent.FONTS, MtzParser.classifyEntry("fonts/Roboto-Regular.ttf"))
        assertEquals(ThemeComponent.WALLPAPER, MtzParser.classifyEntry("wallpaper/default_wallpaper.jpg"))
        assertEquals(ThemeComponent.WALLPAPER, MtzParser.classifyEntry("miwallpaper"))
        assertEquals(ThemeComponent.BOOT_ANIMATION, MtzParser.classifyEntry("boots/bootanimation.zip"))
        assertEquals(ThemeComponent.AOD, MtzParser.classifyEntry("aod"))
        assertEquals(ThemeComponent.AOD, MtzParser.classifyEntry("com.miui.aod"))
        assertEquals(ThemeComponent.LAUNCHER, MtzParser.classifyEntry("com.miui.home"))
        assertEquals(ThemeComponent.SYSTEM_APPS, MtzParser.classifyEntry("framework-res"))
        assertEquals(ThemeComponent.SYSTEM_APPS, MtzParser.classifyEntry("com.android.settings"))

        assertNull(MtzParser.classifyEntry("description.xml"))
        assertNull(MtzParser.classifyEntry("preview/preview_lockscreen_0.jpg"))
        assertNull(MtzParser.classifyEntry("fonts/"))
    }

    @Test
    fun `parseMtzFile parses valid archive and extracts previews lazily`() {
        val mtz = tempFolder.newFile("sample.mtz")
        val previewCache = tempFolder.newFolder("previews")
        writeZip(
            mtz,
            mapOf(
                "description.xml" to """<theme><title>Clean</title><author>KinoResh</author><version>1.0</version><uiVersion>17</uiVersion></theme>""".toByteArray(),
                "icons" to byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3),
                "com.android.systemui" to byteArrayOf(0x50, 0x4B, 0x03, 0x04, 4, 5),
                "fonts/Roboto-Regular.ttf" to byteArrayOf(0, 1, 0, 0, 9),
                "preview/preview_lockscreen_0.jpg" to byteArrayOf(-1, -40, -1, -32),
            ),
        )

        val info = MtzParser.parseMtzFile(mtz, previewCache)
        assertEquals("Clean", info.title)
        assertEquals("KinoResh", info.author)
        assertEquals(17, info.uiVersion)
        assertNull(info.compatibilityWarning)
        assertEquals(
            setOf(ThemeComponent.ICONS, ThemeComponent.STATUSBAR, ThemeComponent.FONTS),
            info.availableComponents,
        )
        assertEquals(1, info.previewPaths.size)
        assertTrue(File(info.previewPaths.first()).exists())
    }

    @Test(expected = InvalidMtzException::class)
    fun `parseMtzFile rejects non-zip file`() {
        val bad = tempFolder.newFile("corrupt.mtz")
        bad.writeText("not a zip archive at all")
        MtzParser.parseMtzFile(bad, tempFolder.newFolder("previews"))
    }

    @Test(expected = InvalidMtzException::class)
    fun `parseMtzFile rejects zip slip entry`() {
        val evil = tempFolder.newFile("evil.mtz")
        writeZip(
            evil,
            mapOf(
                "icons" to byteArrayOf(0x50, 0x4B, 0x03, 0x04),
                "../escaped" to byteArrayOf(1, 2, 3),
            ),
        )
        MtzParser.parseMtzFile(evil, tempFolder.newFolder("previews"))
    }

    @Test
    fun `parseMtzFile uses fallbackFileName when description xml is missing`() {
        val tempCopy = tempFolder.newFile("tmp_parse.mtz")
        writeZip(tempCopy, mapOf("icons" to byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1)))
        val info = MtzParser.parseMtzFile(
            file = tempCopy,
            previewCacheRoot = tempFolder.newFolder("previews"),
            fallbackFileName = "Super27 Pro.mtz",
        )
        assertEquals("Super27 Pro", info.title)
        assertEquals("Super27 Pro.mtz", info.displayFileName)
    }

    @Test
    fun `compatibility warning shown for old uiVersion`() {
        assertNotNull(MtzParser.buildCompatibilityWarning(12))
        assertNull(MtzParser.buildCompatibilityWarning(15))
        assertNull(MtzParser.buildCompatibilityWarning(17))
    }

    private fun writeZip(target: File, entries: Map<String, ByteArray>) {
        ZipOutputStream(target.outputStream()).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
    }
}
