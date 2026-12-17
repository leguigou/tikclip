package fr.tikclip.feed

import org.junit.Assert.*
import org.junit.Test

class LinksTest {
    @Test fun shareText() {
        val url = "https://www.tiktok.com/@scout2015/video/6718335390845095173?lang=fr"
        assertEquals(listOf(url), Links.extract("TikTok ($url) $url"))
        assertEquals("6718335390845095173", Links.resolve(url))
        assertEquals(listOf("https://vm.tiktok.com/ABC/"), Links.extract("https://vm.tiktok.com/ABC/"))
    }

    @Test fun onlyTikTokVideos() {
        listOf("https://tiktok.com.example.org/@x/video/6718335390845095173",
            "https://other.example/@x/video/6718335390845095173",
            "https://www.tiktok.com/@x/photo/6718335390845095173",
            "https://www.tiktok.com/@x/video/123",
            "https://www.tiktok.com/@x/video/6718335390845095173/other"
        ).forEach { assertNull(Links.id(it)) }
    }
}
