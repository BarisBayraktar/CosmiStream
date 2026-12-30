package app.cosmistream.update

import kotlin.test.Test
import kotlin.test.assertEquals

class ReleaseNotesTest {
    private val releases = listOf(
        "v0.7.3" to "Release 0.7.3: TV mode\n\n- **Pop** for the\n  focused card\n- `ARM64`\n\nCo-Authored-By: X <x@example.org>\n",
        "v0.7.2" to "Franchises\n- [Star Trek](https://example.org)",
        "v0.7.1" to "Release 0.7.1: old"
    )

    @Test
    fun listsEveryReleaseSinceTheInstalledOne() {
        assertEquals(
            "0.7.3: TV mode\n\n• Pop for the focused card\n• ARM64\n\n0.7.2\n\nFranchises\n• Star Trek",
            ReleaseNotes.since("0.7.1", releases)
        )
    }

    @Test
    fun emptyWhenUpToDateOrWithoutNotes() {
        assertEquals("", ReleaseNotes.since("0.7.3", releases))
        assertEquals("", ReleaseNotes.since("0.7.2", listOf("v0.7.3" to " ")))
    }

    @Test
    fun ciSwitchesAreDropped() {
        assertEquals("0.7.4: x\n\n• One", ReleaseNotes.since("0.7.3", listOf("v0.7.4" to "Release 0.7.4: x\n\n- One\n\n[skip macos]")))
    }

    @Test
    fun linesByKind() {
        val notes = "0.7.4: Marketplace and more\n\nDesktop\n• New: a tab\n• Fixed\n\nThanks for testing.\n\n0.7.3\n\n• One"
        assertEquals(
            listOf("VERSION 0.7.4", "SUMMARY Marketplace and more", "SECTION Desktop", "BULLET New: a tab", "BULLET Fixed",
                "TEXT Thanks for testing.", "VERSION 0.7.3", "BULLET One"),
            ReleaseNotes.lines(notes).map { "${it.kind} ${it.text}" }
        )
    }
}
