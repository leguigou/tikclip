package fr.tikclip.direct

import org.junit.Assert.*
import org.junit.Test

class PublicFeedTest {
    @Test fun handlesAndLinks() {
        assertEquals(listOf("user.1","other"), PublicFeed.accounts(
            "@User.1, https://www.tiktok.com/@other?lang=fr\nuser.1"))
        assertTrue(PublicFeed.accounts("  ").isEmpty())
        for (invalid in listOf("https://example.com/@user","@a/video/1","@","@end.")) {
            assertTrue(runCatching { PublicFeed.accounts(invalid) }.isFailure)
        }
        // Pas de limite de nombre de comptes.
        assertEquals(300, PublicFeed.accounts((1..300).joinToString(","){"user$it"}).size)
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
        assertEquals("hey..465",PublicFeed.handle("@hey..465"))
        assertNull(PublicFeed.handle("nom."))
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

    @Test fun embedPageAvatarFromRegionalCdn() {
        val html="""{"uniqueId":"nasa","nickname":"NASA","avatarThumbUrl":"https://p16-common-sign.tiktokcdn-us.com/a~c:100:100.jpeg?dr=9",
            "followerCount":2700000}"""
        val found=PublicFeed.details(html,"nasa")
        assertEquals("https://p16-common-sign.tiktokcdn-us.com/a~c:100:100.jpeg?dr=9",found.avatar)
        assertEquals(2_700_000L,found.followers)
        assertNull(PublicFeed.details(""""avatarThumbUrl":"https://tiktokcdn-us.com.evil.example/a.jpeg"""","nasa").avatar)
    }

    @Test fun profilePageStatus() {
        assertEquals(209002,PublicFeed.userStatus("""{"webapp.user-detail":{"statusCode":209002,"statusMsg":""}}"""))
        assertEquals(0,PublicFeed.userStatus("""{"webapp.app-context":{"statusCode":7},"webapp.user-detail":{"userInfo":{},"statusCode":0}}"""))
        assertNull(PublicFeed.userStatus("<html></html>"))
    }
}
