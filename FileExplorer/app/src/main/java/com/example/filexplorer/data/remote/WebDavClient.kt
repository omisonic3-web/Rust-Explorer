package com.example.filexplorer.data.remote

import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.StringReader
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class WebDavException(val code: Int, message: String) : IOException(message)

data class DavEntry(val segments: List<String>, val isDirectory: Boolean, val sizeBytes: Long, val modifiedMs: Long) {
    val name: String get() = segments.lastOrNull().orEmpty()
    val path: String get() = "/" + segments.joinToString("/")
}

/** Remote paths look like "/Docs/a.txt" (relative to the server base URL). Items are addressed as remote://<accountId>/<path>. */
object RemotePaths {
    const val SCHEME = "remote://"
    fun isRemote(p: String) = p.startsWith(SCHEME)
    fun build(accountId: String, remote: String) = SCHEME + accountId + (if (remote.startsWith("/")) remote else "/$remote")
    fun parse(p: String): Pair<String, String>? {
        if (!isRemote(p)) return null
        val rest = p.removePrefix(SCHEME); val i = rest.indexOf('/')
        return if (i < 0) rest to "/" else rest.substring(0, i) to rest.substring(i)
    }
    fun segments(path: String) = path.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
    fun parentOf(path: String) = "/" + segments(path).dropLast(1).joinToString("/")
    fun child(dir: String, name: String) = (segments(dir) + name).joinToString("/", prefix = "/")
}

class WebDavClient(
    private val http: OkHttpClient,
    baseUrl: String,
    username: String,
    password: String,
    allowInsecure: Boolean,
) {
    private val base: HttpUrl
    private val auth: String
    init {
        val normalized = baseUrl.trim().let { if (it.endsWith("/")) it else "$it/" }
        base = normalized.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid server address")
        require(base.isHttps || allowInsecure) { "Plain HTTP is blocked. Use https:// or allow insecure HTTP for this server." }
        auth = Credentials.basic(username, password, Charsets.UTF_8)
    }
    private val baseSegments = base.pathSegments.filter { it.isNotEmpty() }

    private fun urlOf(segs: List<String>, dir: Boolean): HttpUrl =
        base.newBuilder().apply { segs.forEach { addPathSegment(it) }; if (dir && segs.isNotEmpty()) addPathSegment("") }.build()

    private fun <T> execute(method: String, url: HttpUrl, body: RequestBody? = null, headers: Map<String, String> = emptyMap(), ok: Set<Int>, block: (Response) -> T): T {
        val req = Request.Builder().url(url).header("Authorization", auth).apply { headers.forEach { (k, v) -> header(k, v) } }.method(method, body).build()
        return http.newCall(req).execute().use { r ->
            if (r.code !in ok) throw r.toException()
            block(r)
        }
    }

    private fun Response.toException() = WebDavException(code, when (code) {
        401 -> "Wrong username or password"
        403 -> "Access denied"
        404 -> "Not found on the server"
        405 -> "The server does not allow this action"
        409 -> "The parent folder does not exist"
        412 -> "An item with that name already exists"
        423 -> "The item is locked"
        507 -> "The server is out of storage"
        else -> "Server error $code $message"
    })

    private fun relative(href: String): List<String>? {
        val segs = (base.resolve(href) ?: return null).pathSegments.filter { it.isNotEmpty() }
        return if (segs.size >= baseSegments.size && segs.take(baseSegments.size) == baseSegments) segs.drop(baseSegments.size) else null
    }

    private fun propfind(path: String, depth: Int): List<DavEntry> {
        val xml = execute("PROPFIND", urlOf(RemotePaths.segments(path), true), PROPFIND_BODY.toRequestBody("application/xml".toMediaType()),
            mapOf("Depth" to depth.toString()), setOf(207)) { r ->
            val len = r.body?.contentLength() ?: -1
            if (len > MAX_XML_BYTES) throw IOException("Server response too large")
            r.body!!.string()
        }
        return parseMultistatus(xml, ::relative)
    }

    fun list(path: String): List<DavEntry> {
        val self = RemotePaths.segments(path)
        return propfind(path, 1).filter { it.segments != self }
    }

    fun stat(path: String): DavEntry {
        val self = RemotePaths.segments(path)
        val entries = propfind(path, 0)
        return entries.firstOrNull { it.segments == self } ?: entries.firstOrNull() ?: throw WebDavException(404, "Not found on the server")
    }

    fun download(path: String, out: OutputStream, onBytes: (Int) -> Unit) {
        execute("GET", urlOf(RemotePaths.segments(path), false), ok = setOf(200)) { r ->
            r.body!!.byteStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); onBytes(n) }
            }
        }
    }

    fun upload(path: String, input: InputStream, length: Long, onBytes: (Int) -> Unit) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; sink.write(buf, 0, n); onBytes(n) }
            }
        }
        execute("PUT", urlOf(RemotePaths.segments(path), false), body, ok = setOf(200, 201, 204)) { }
    }

    fun mkcol(path: String) {
        try { execute("MKCOL", urlOf(RemotePaths.segments(path), true), ok = setOf(201)) { } }
        catch (e: WebDavException) { if (e.code == 405) throw WebDavException(405, "A folder with that name already exists") else throw e }
    }

    fun delete(path: String) = execute("DELETE", urlOf(RemotePaths.segments(path), false), ok = setOf(200, 202, 204)) { }

    fun move(from: String, to: String) = execute("MOVE", urlOf(RemotePaths.segments(from), false),
        headers = mapOf("Destination" to urlOf(RemotePaths.segments(to), false).toString(), "Overwrite" to "F"), ok = setOf(201, 204)) { }

    fun copy(from: String, to: String) = execute("COPY", urlOf(RemotePaths.segments(from), false),
        headers = mapOf("Destination" to urlOf(RemotePaths.segments(to), false).toString(), "Overwrite" to "F"), ok = setOf(201, 204)) { }

    companion object {
        const val MAX_XML_BYTES = 20L * 1024 * 1024
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""
    }
}

/** [relative] maps an href to path segments below the server base URL (null = outside the base, skip it). */
fun parseMultistatus(xml: String, relative: (String) -> List<String>?): List<DavEntry> {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        isXIncludeAware = false
        // Fail closed: never parse server-controlled XML if the parser cannot disable DTDs/entities.
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
    }
    val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
    val responses = doc.getElementsByTagNameNS("DAV:", "response")
    val out = mutableListOf<DavEntry>()
    for (i in 0 until responses.length) {
        val resp = responses.item(i) as Element
        val href = resp.getElementsByTagNameNS("DAV:", "href").item(0)?.textContent?.trim() ?: continue
        val segs = relative(href) ?: continue
        var isDir = false; var size = 0L; var modified = 0L
        val propstats = resp.getElementsByTagNameNS("DAV:", "propstat")
        for (j in 0 until propstats.length) {
            val ps = propstats.item(j) as Element
            val status = ps.getElementsByTagNameNS("DAV:", "status").item(0)?.textContent.orEmpty()
            if (!status.contains(" 200")) continue
            if (ps.getElementsByTagNameNS("DAV:", "collection").length > 0) isDir = true
            ps.getElementsByTagNameNS("DAV:", "getcontentlength").item(0)?.textContent?.trim()?.toLongOrNull()?.let { size = it }
            ps.getElementsByTagNameNS("DAV:", "getlastmodified").item(0)?.textContent?.trim()?.let { d ->
                modified = runCatching { ZonedDateTime.parse(d, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrDefault(0L)
            }
        }
        out += DavEntry(segs, isDir, if (isDir) 0 else size, modified)
    }
    return out
}
