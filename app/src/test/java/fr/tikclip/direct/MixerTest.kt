package fr.tikclip.direct

import org.junit.Assert.assertEquals
import org.junit.Test

class MixerTest {
    @Test fun hashtagsOfCaption() {
        assertEquals(listOf("chat", "café_noir", "été2026"),
            Mixer.tags("Mon #Chat adore le #café_noir #fyp #FYPシ #viral #été2026 #chat #a"))
        assertEquals(emptyList<String>(), Mixer.tags(null))
        // Le titre par défaut « TikTok video #<numéro> » ne donne pas de hashtag.
        assertEquals(emptyList<String>(), Mixer.tags("TikTok video #7721089307150208287"))
    }
}
