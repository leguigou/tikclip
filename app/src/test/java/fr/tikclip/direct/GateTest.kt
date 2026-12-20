package fr.tikclip.direct

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GateTest {
    @Test fun refusalsLookLikeRateLimits() {
        assertTrue(Gate.refused(HttpStatus(429)))
        assertTrue(Gate.refused(HttpStatus(403)))
        assertTrue(Gate.refused(RuntimeException("ERROR: HTTP Error 403: Forbidden")))
        assertTrue(Gate.refused(RuntimeException("wrapped", RuntimeException("Too Many Requests"))))
        assertFalse(Gate.refused(HttpStatus(404)))
        assertFalse(Gate.refused(RuntimeException("Video unavailable")))
    }
}
