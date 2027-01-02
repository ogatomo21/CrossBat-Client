package net.ogatomo.crossbat

import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class UpdateDiagnosticTest {
    @Test fun safePhaseAndReasonWithoutSensitiveExceptionText(){
        val sensitive="https://example.invalid/blob?token=private"
        val inputs=listOf(
            SocketTimeoutException(sensitive) to "TIMEOUT",
            UnknownHostException(sensitive) to "DNS",
            SSLException(sensitive) to "TLS",
            UpdateHttpFailure(403) to "HTTP_403",
            SecurityException(sensitive) to "PERMISSION"
        )
        for((error,reason) in inputs){
            val diagnostic=UpdateDiagnostic.from(UpdateFailure(UpdatePhase.TRANSFER,error),UpdatePhase.INSTALLER)
            assertEquals("phase=TRANSFER reason=$reason",diagnostic.log)
            assertTrue(diagnostic.message.contains(reason))
            assertFalse(diagnostic.log.contains(sensitive))
            assertFalse(diagnostic.message.contains(sensitive))
        }
    }
    @Test fun fallbackIsInstallerWhenHandoffFails(){
        val diagnostic=UpdateDiagnostic.from(IllegalArgumentException("private path"),UpdatePhase.INSTALLER)
        assertEquals("phase=INSTALLER reason=ARGUMENT",diagnostic.log)
        assertFalse(diagnostic.message.contains("private path"))
    }
}
