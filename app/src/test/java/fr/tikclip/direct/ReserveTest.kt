package fr.tikclip.direct

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReserveTest {
    private fun url(author: String, n: Int) = "https://www.tiktok.com/@$author/video/7${n.toString().padStart(18, '0')}"
    private fun author(url: String) = url.substringAfter("/@").substringBefore("/")

    @Test fun neverThreeInARow() {
        val items = listOf(url("a", 1), url("a", 2), url("a", 3), url("a", 4), url("b", 5), url("c", 6), url("a", 7))
        val out = Reserve.diversify(emptyList(), items, ::author)
        val authors = out.map(::author)
        for (i in 2 until authors.size) assertTrue(authors.joinToString(), !(authors[i] == authors[i - 1] && authors[i] == authors[i - 2]))
        assertEquals(listOf("a", "a", "b", "a", "a", "c", "a"), authors)
    }

    @Test fun takesTailIntoAccount() {
        val out = Reserve.diversify(listOf(url("a", 1), url("a", 2)), listOf(url("a", 3), url("b", 4)), ::author)
        assertEquals(listOf("b", "a"), out.map(::author))
    }

    @Test fun onlyOneProfileLeftWaits() {
        val out = Reserve.diversify(emptyList(), listOf(url("a", 1), url("a", 2), url("a", 3)), ::author)
        assertEquals(2, out.size)
    }
}
