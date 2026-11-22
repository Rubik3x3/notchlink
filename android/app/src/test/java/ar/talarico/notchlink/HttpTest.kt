// Tests for the HTTP parser (Content-Length, chunked, keep-alive) and for sanitising received file names.
package ar.talarico.notchlink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class HttpTest {
    private fun stream(text: String) = ByteArrayInputStream(text.toByteArray())

    @Test
    fun contentLengthAndKeepAlive() {
        val input = stream("POST /api/localsend/v2/upload?sessionId=s1&fileId=a%20b HTTP/1.1\r\nContent-Length: 5\r\n\r\nhello" +
            "GET /api/localsend/v2/info HTTP/1.1\r\nHost: x\r\n\r\n")
        val first = Http.readRequest(input)!!
        assertEquals("POST", first.method)
        assertEquals("/api/localsend/v2/upload", first.path)
        assertEquals(mapOf("sessionId" to "s1", "fileId" to "a b"), first.query)
        assertEquals("hello", String(first.readBody(100)))
        assertTrue(first.body.finished)
        val second = Http.readRequest(input)!!
        assertEquals("x", second.headers["host"])
        assertEquals("", String(second.readBody(100)))
        assertNull(Http.readRequest(input))
    }

    @Test
    fun chunkedBody() {
        val input = stream("POST /x HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n5;ext=1\r\nhello\r\nB\r\n, chunked!!\r\n0\r\nX-T: y\r\n\r\n")
        val req = Http.readRequest(input)!!
        assertEquals("hello, chunked!!", String(req.readBody(100)))
        assertNull(Http.readRequest(input))
    }

    @Test(expected = IOException::class)
    fun truncatedBodyThrows() {
        Http.readRequest(stream("POST /x HTTP/1.1\r\nContent-Length: 10\r\n\r\nabc"))!!.readBody(100)
    }

    @Test(expected = IOException::class)
    fun bodyOverLimitThrows() {
        Http.readRequest(stream("POST /x HTTP/1.1\r\nContent-Length: 10\r\n\r\n0123456789"))!!.readBody(5)
    }

    @Test
    fun destinationNeverEscapesDownloads() {
        assertEquals("etc" to "passwd", safeDestination("../../etc/passwd"))
        assertEquals("Photos" to "b.png", safeDestination("Photos\\b.png"))
        assertEquals("" to "file", safeDestination(".."))
        assertEquals("" to "a.jpg", safeDestination("/a.jpg"))
    }
}
