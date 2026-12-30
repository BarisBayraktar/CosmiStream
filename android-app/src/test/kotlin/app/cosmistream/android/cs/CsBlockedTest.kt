package app.cosmistream.android.cs

import java.io.IOException
import java.util.concurrent.ExecutionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsBlockedTest {
    @Test
    fun aRefusedDexLoadIsRecognisedThroughWrappers() {
        // GrapheneOS throws it without a message.
        assertTrue(CsEngine.refusedByOs(SecurityException()))
        assertTrue(CsEngine.refusedByOs(RuntimeException(ExecutionException(SecurityException()))))
        assertFalse(CsEngine.refusedByOs(IOException("No classes.dex in the plugin")))
        assertFalse(CsEngine.refusedByOs(ClassNotFoundException("x.Plugin")))
    }

    @Test
    fun theMarkerCrossesThePluginProcessUnchanged() {
        val answer = String(CsProtocol.encodeResult(null, CsEngine.DCL_MEMORY_BLOCKED), Charsets.UTF_8)
        val error = runCatching { CsProtocol.decodeResult(answer) }.exceptionOrNull()
        assertEquals(CsEngine.DCL_MEMORY_BLOCKED, error?.message)
    }
}
