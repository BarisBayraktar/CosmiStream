package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidFilePickerCoreTest {

    @Test
    fun detectsAndroidTvStubPickers() {
        assertTrue(AndroidFilePickerCore.isStubPickerComponent(null, null))
        assertTrue(AndroidFilePickerCore.isStubPickerComponent("", ""))
        assertTrue(
            AndroidFilePickerCore.isStubPickerComponent(
                "com.android.tv.frameworkpackagestubs",
                "com.android.tv.frameworkpackagestubs.Stubs\$DocumentsStub"
            )
        )
        assertTrue(
            AndroidFilePickerCore.isStubPickerComponent(
                "com.google.android.tv.frameworkpackagestubs",
                "com.google.android.tv.frameworkpackagestubs.Stubs\$GetContentStub"
            )
        )
        assertFalse(
            AndroidFilePickerCore.isStubPickerComponent(
                "com.google.android.documentsui",
                "com.android.documentsui.picker.PickActivity"
            )
        )
    }

    @Test
    fun mapsMimeTypesToExtensions() {
        val videoExts = AndroidFilePickerCore.extensionsForMimeTypes(arrayOf("video/*", "application/x-matroska"))
        assertTrue("mp4" in videoExts && "mkv" in videoExts && "webm" in videoExts)

        val zipExts = AndroidFilePickerCore.extensionsForMimeTypes(arrayOf("application/zip", "*/*"))
        assertEquals(setOf("zip"), zipExts)

        val m3uExts = AndroidFilePickerCore.extensionsForMimeTypes(arrayOf("audio/x-mpegurl", "*/*"))
        assertEquals(setOf("m3u", "m3u8"), m3uExts)

        val allExts = AndroidFilePickerCore.extensionsForMimeTypes(arrayOf("*/*"))
        assertTrue(allExts.isEmpty())
    }

    @Test
    fun filtersAndSortsDirectoriesBeforeFiles() {
        val exts = setOf("mkv", "mp4")
        assertTrue(AndroidFilePickerCore.matchesFilter("Movies", true, exts, true, "", false))
        assertTrue(AndroidFilePickerCore.matchesFilter("film.MKV", false, exts, true, "", false))
        assertFalse(AndroidFilePickerCore.matchesFilter("notes.txt", false, exts, true, "", false))
        assertTrue(AndroidFilePickerCore.matchesFilter("notes.txt", false, exts, false, "", false))
        assertFalse(AndroidFilePickerCore.matchesFilter(".hidden.mkv", false, exts, true, "", false))
        assertTrue(AndroidFilePickerCore.matchesFilter(".hidden.mkv", false, exts, true, "", true))
        assertTrue(AndroidFilePickerCore.matchesFilter("Interstellar.mkv", false, exts, true, "inter", false))
        assertFalse(AndroidFilePickerCore.matchesFilter("Dune.mkv", false, exts, true, "inter", false))

        val sorted = AndroidFilePickerCore.sortEntries(
            listOf(
                AndroidFilePickerCore.FileEntry("zebra.mp4", false, 100, 0, "/zebra.mp4"),
                AndroidFilePickerCore.FileEntry("Subfolder", true, -1, 0, "/Subfolder"),
                AndroidFilePickerCore.FileEntry("alpha.mkv", false, 200, 0, "/alpha.mkv"),
                AndroidFilePickerCore.FileEntry("Downloads", true, -1, 0, "/Downloads")
            )
        )
        assertEquals(listOf("Downloads", "Subfolder", "alpha.mkv", "zebra.mp4"), sorted.map { it.name })
    }

    @Test
    fun sanitizesFileNamesAndFormatsSizes() {
        assertEquals("backup.json", AndroidFilePickerCore.sanitizeFileName("backup.json"))
        assertEquals("a_b_c.json", AndroidFilePickerCore.sanitizeFileName("a/b\\c.json"))
        assertEquals("fallback.json", AndroidFilePickerCore.sanitizeFileName("..", "fallback.json"))
        assertEquals("fallback.json", AndroidFilePickerCore.sanitizeFileName("   ", "fallback.json"))

        assertEquals("512 B", AndroidFilePickerCore.formatSize(512))
        assertEquals("2.0 KB", AndroidFilePickerCore.formatSize(2048))
        assertEquals("1.5 MB", AndroidFilePickerCore.formatSize(1572864))
    }
}
