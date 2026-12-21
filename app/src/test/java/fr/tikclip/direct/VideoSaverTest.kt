package fr.tikclip.direct

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSaverTest {
    @Test fun percentIsBounded() {
        assertEquals(0, VideoSaver.percent(0, 1000))
        assertEquals(50, VideoSaver.percent(500, 1000))
        assertEquals(100, VideoSaver.percent(1200, 1000))
        assertEquals(-1, VideoSaver.percent(10, -1))
    }
}
