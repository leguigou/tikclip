package fr.tikclip.direct

import org.junit.Assert.*
import org.junit.Test

class PublicFeedTest {
    @Test fun handlesAndLinks() {
        assertEquals(listOf("user.1","other"), PublicFeed.accounts(
            "@User.1, https://www.tiktok.com/@other?lang=fr\nuser.1"))
        assertTrue(PublicFeed.accounts("  ").isEmpty())
        for (invalid in listOf("https://example.com/@user","@a/video/1","a..b","@","@end.",
            (1..51).joinToString(","){"user$it"})) {
            assertTrue(runCatching { PublicFeed.accounts(invalid) }.isFailure)
        }
    }

    @Test fun onlyVideosOfSelectedCreator() {
        val link="https://www.tiktok.com/@user/video/6768504823336815877"
        val html="""<a href="$link?x=1"></a><a href="$link"></a>
            <a href="/@other/video/6768504823336815878"></a>
            <a href="https://example.com/@user/video/6768504823336815879"></a>"""
        assertEquals(listOf(link),PublicFeed.profile(html,"user"))
        assertTrue(PublicFeed.profile(html,"missing").isEmpty())
        assertEquals(listOf("user"),PublicFeed.sources(listOf("user")))
    }
}
