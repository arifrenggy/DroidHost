package site.arifrenggy.droidhost

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebServerProbeTest {

    @Test
    fun recognizesDroidHostPage() {
        val response = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: 42\r\nConnection: close\r\n\r\n" +
            "<h1>DroidHost is running</h1>"
        assertTrue(WebServer.isDroidHostResponse(response))
    }

    @Test
    fun recognizesHeaderEvenBeforeBodyArrives() {
        val response = "HTTP/1.1 200 OK\r\nX-DroidHost: stage0\r\n\r\n"
        assertTrue(WebServer.isDroidHostResponse(response))
    }

    @Test
    fun toleratesLfOnlyLineEndings() {
        val response = "HTTP/1.0 200 OK\nContent-Type: text/html\n\n" +
            "DroidHost is running"
        assertTrue(WebServer.isDroidHostResponse(response))
    }

    @Test
    fun rejectsOtherAppsPage() {
        val response = "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n" +
            "<h1>Some other app</h1>"
        assertFalse(WebServer.isDroidHostResponse(response))
    }

    @Test
    fun rejectsNon200EvenWithMarker() {
        val response = "HTTP/1.1 500 Internal Server Error\r\n\r\n" +
            "DroidHost is running"
        assertFalse(WebServer.isDroidHostResponse(response))
    }

    @Test
    fun rejectsPartialAndGarbage() {
        assertFalse(WebServer.isDroidHostResponse(""))
        assertFalse(WebServer.isDroidHostResponse("HTTP/1.1 200 OK\r\n"))
        assertFalse(WebServer.isDroidHostResponse("not http at all"))
    }
}
