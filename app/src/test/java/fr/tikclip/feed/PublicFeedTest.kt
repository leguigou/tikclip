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

    @Test fun searchAcceptsHandleOrProfileLink() {
        assertEquals("zachking",PublicFeed.handle("  @ZachKing "))
        assertEquals("nasa",PublicFeed.handle("https://www.tiktok.com/@nasa?lang=fr"))
        assertNull(PublicFeed.handle("deux mots"))
        assertNull(PublicFeed.handle("https://example.com/@nasa"))
        assertNull(PublicFeed.handle(""))
    }

    @Test fun profileDetailsAreOptional() {
        val link="https://www.tiktok.com/@nasa/video/6768504823336815877"
        val html="""{"uniqueId":"nasa","nickname":"NASA \u00e9toiles","avatarThumb":"https:\u002F\u002Fp16.tiktokcdn.com\u002Fa.jpeg",
            "followerCount":12500000}<a href="$link"></a>"""
        val found=PublicFeed.details(html,"nasa")
        assertEquals("NASA étoiles",found.title)
        assertEquals("https://p16.tiktokcdn.com/a.jpeg",found.avatar)
        assertEquals(12_500_000L,found.followers)
        assertEquals(listOf(link),found.videos)
        val bare=PublicFeed.details("""{"avatarThumb":"https://evil.example/a.jpeg"}""","nasa")
        assertNull(bare.title); assertNull(bare.avatar); assertNull(bare.followers)
        assertTrue(bare.videos.isEmpty())
    }
}
