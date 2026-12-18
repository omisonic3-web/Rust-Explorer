package com.example.filexplorer

import com.example.filexplorer.data.remote.RemotePaths
import com.example.filexplorer.data.remote.WebDavClient
import com.example.filexplorer.data.remote.WebDavException
import com.example.filexplorer.data.remote.uniqueName
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class WebDavClientTest {
    private lateinit var server: MockWebServer
    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun client(allowInsecure: Boolean = true) =
        WebDavClient(OkHttpClient(), server.url("/remote.php/dav/files/u/").toString(), "u", "p", allowInsecure)

    private val listing = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:">
 <d:response><d:href>/remote.php/dav/files/u/Docs/</d:href>
  <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
 <d:response><d:href>/remote.php/dav/files/u/Docs/My%20Doc.txt</d:href>
  <d:propstat><d:prop><d:resourcetype/><d:getcontentlength>42</d:getcontentlength>
   <d:getlastmodified>Wed, 09 Dec 2026 10:00:00 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
 <d:response><d:href>/remote.php/dav/files/u/Docs/Sub/</d:href>
  <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
  <d:propstat><d:prop><d:getcontentlength/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>
</d:multistatus>"""

    @Test fun `list parses entries, decodes names and excludes the folder itself`() {
        server.enqueue(MockResponse().setResponseCode(207).setBody(listing))
        val items = client().list("/Docs")
        assertEquals(listOf("My Doc.txt", "Sub"), items.map { it.name })
        assertEquals(42L, items[0].sizeBytes); assertFalse(items[0].isDirectory); assertTrue(items[0].modifiedMs > 0)
        assertTrue(items[1].isDirectory)
        assertEquals("/Docs/My Doc.txt", items[0].path)
        val req = server.takeRequest()
        assertEquals("PROPFIND", req.method); assertEquals("1", req.getHeader("Depth"))
        assertEquals("/remote.php/dav/files/u/Docs/", req.path)
        assertTrue(req.getHeader("Authorization")!!.startsWith("Basic "))
    }

    @Test fun `plain http is refused unless explicitly allowed`() {
        assertThrows(IllegalArgumentException::class.java) { client(allowInsecure = false) }
    }

    @Test fun `401 becomes a readable error`() {
        server.enqueue(MockResponse().setResponseCode(401))
        val e = assertThrows(WebDavException::class.java) { client().list("/") }
        assertEquals(401, e.code); assertTrue(e.message!!.contains("password", ignoreCase = true))
    }

    @Test fun `download streams the body`() {
        server.enqueue(MockResponse().setBody("hello"))
        val out = ByteArrayOutputStream(); var n = 0
        client().download("/a b.txt", out) { n += it }
        assertEquals("hello", out.toString()); assertEquals(5, n)
        assertEquals("/remote.php/dav/files/u/a%20b.txt", server.takeRequest().path)
    }

    @Test fun `upload sends PUT with the exact bytes`() {
        server.enqueue(MockResponse().setResponseCode(201))
        client().upload("/new.bin", ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3) { }
        val req = server.takeRequest()
        assertEquals("PUT", req.method); assertArrayEquals(byteArrayOf(1, 2, 3), req.body.readByteArray())
    }

    @Test fun `move never overwrites and mkcol reports an existing folder`() {
        server.enqueue(MockResponse().setResponseCode(201))
        client().move("/a.txt", "/b.txt")
        val req = server.takeRequest()
        assertEquals("MOVE", req.method); assertEquals("F", req.getHeader("Overwrite"))
        assertTrue(req.getHeader("Destination")!!.endsWith("/remote.php/dav/files/u/b.txt"))
        server.enqueue(MockResponse().setResponseCode(405))
        val e = assertThrows(WebDavException::class.java) { client().mkcol("/Docs") }
        assertTrue(e.message!!.contains("already exists"))
    }

    @Test fun `path traversal segments are dropped`() {
        assertEquals(listOf("a", "b"), RemotePaths.segments("/a/../b/./"))
        assertEquals("/a", RemotePaths.parentOf("/a/b"))
        assertEquals("id" to "/x/y", RemotePaths.parse(RemotePaths.build("id", "/x/y")))
    }

    @Test fun `copy sends COPY with Destination and no overwrite`() {
        server.enqueue(MockResponse().setResponseCode(201))
        client().copy("/a.txt", "/Docs/a.txt")
        val req = server.takeRequest()
        assertEquals("COPY", req.method); assertEquals("F", req.getHeader("Overwrite"))
        assertTrue(req.getHeader("Destination")!!.endsWith("/remote.php/dav/files/u/Docs/a.txt"))
    }

    @Test fun `unique names add a counter before the extension`() {
        assertEquals("a.txt", uniqueName("a.txt", emptySet()))
        assertEquals("a (1).txt", uniqueName("a.txt", setOf("a.txt")))
        assertEquals("a (2).txt", uniqueName("a.txt", setOf("a.txt", "a (1).txt")))
        assertEquals("Folder (1)", uniqueName("Folder", setOf("Folder")))
        assertEquals(".env (1)", uniqueName(".env", setOf(".env")))
    }
}
