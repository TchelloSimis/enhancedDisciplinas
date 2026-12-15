package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.*
import com.tchello.edisciplinas.auth.*
import com.tchello.edisciplinas.ui.isPhoto
import com.tchello.edisciplinas.ui.previewKind
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64
import java.util.zip.InflaterInputStream
import java.io.ByteArrayOutputStream
import java.net.URL
import java.nio.file.Files
import java.security.cert.Certificate

import javax.net.ssl.HttpsURLConnection

class CourseImageTest {
    private val root = "$SITE/pluginfile.php/81/mod_resource/content/3/"
    private val ws = root.replace("/pluginfile", "/webservice/pluginfile")
    private val token = "c".repeat(32)
    private fun sections(modules: String) = """[{"id":42,"name":"Mapas","modules":[$modules]}]"""
    private fun module(files: String, kind: String = "resource") =
        """{"id":17,"name":"Aula","modname":"$kind","contents":[$files]}"""
    private fun rows(modules: String) = projectCourse(9, "MAT", parseSections(sections(modules)))
    private class Response(url: URL, val body: ByteArray, val mime: String?) : HttpsURLConnection(url) {
        val sent = ByteArrayOutputStream()
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getOutputStream() = sent
        override fun getResponseCode() = 200
        override fun getContentLengthLong() = body.size.toLong()
        override fun getContentType() = mime
        override fun getInputStream() = body.inputStream()
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates() = emptyArray<Certificate>()
    }
    // Pillow 3x2 RGBA, both scanlines unfiltered, one IDAT chunk. Android's
    // Kotlin test compilation has no java.desktop on the compile classpath.
    private fun png() = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAMAAAACCAYAAACddGYaAAAAEElEQVR4nGNgwAaM02bWAwADyQGylgU6hQAAAABJRU5ErkJggg==")
    private fun lastPixel(image:ByteArray):Int {
        val scanlines=InflaterInputStream(image.inputStream(41,16)).use { it.readBytes() }
        check(scanlines.size==26 && scanlines[0].toInt()==0 && scanlines[13].toInt()==0)
        fun channel(n:Int)=scanlines[n].toInt() and 255
        return (channel(25) shl 24) or (channel(22) shl 16) or (channel(23) shl 8) or channel(24)
    }

    @Test fun courseToSelectedRasterThroughRestProjectionAndEncryptedCache() {
        val image = png()
        val file = "Mapa%20A%2EPNG?forcedownload=1"
        val body = sections(module("""{"fileurl":"$root$file","filename":"Mapa A.PNG","type":"file",
            "mimetype":"application/octet-stream","filesize":${image.size},"timemodified":14}"""))
        val calls = mutableListOf<Response>()
        val api = MoodleClient { url ->
            (if (calls.isEmpty()) Response(url, body.toByteArray(), "application/json")
             else Response(url, image, "application/octet-stream; charset=binary")).also { calls.add(it) }
        }
        val course = Course(9, "MAT", "M")
        val catalog = StudyCatalog(projectCourse(9, course.title, api.materials(token, 9)))
        val entry = catalog.library.ready(Shelf.FILES)!!.single()
        assertTrue(calls.first().sent.toString("UTF-8").contains("wsfunction=core_course_get_contents"))
        assertEquals("$ws$file", entry.preview)
        assertNull(entry.pdf)
        assertEquals(image.size.toLong(), entry.fileBytes)
        val dir = Files.createTempDirectory("image-cache").toFile()
        try {
            val db = FastIndex(dir.resolve("index"), "session")
            db.saveCourse(1, course, listOf(entry))
            val shelf = FileShelf(dir.resolve("cache"), ByteArray(32))
            for (row in listOf(entry, db.course(1, course)!!.single())) {
                assertTrue(row.isPhoto())
                val out = ByteArrayOutputStream()
                shelf.copy(row, out) { api.downloadPreview(token, row.preview!!, it) }
                assertArrayEquals(image, out.toByteArray())
                assertEquals(0x7f336699, lastPixel(out.toByteArray()))
            }
        } finally { dir.deleteRecursively() }
        assertEquals(2, calls.size)
        val call = calls.last()
        assertEquals("$ws$file", call.url.toString())
        assertEquals("token=$token", call.sent.toString("UTF-8"))
        assertEquals("POST", call.requestMethod)
        assertFalse(call.instanceFollowRedirects)
        assertTrue(calls.all { it.closed })
    }

    @Test fun resourceKeepsSeparateIdentitiesAndMetadataForSameNamedFiles() {
        val modules = module("""{"fileurl":"${root}A/x.png","filename":"x.png","filesize":5},
            {"fileurl":"${ws}B/x.png","filename":"x.png","filesize":6},
            {"fileurl":"${ws}A/x.png"},{"fileurl":"${ws}guia.pdf"}""")
        val entries = rows(modules)
        assertNull(entries.first().preview)
        assertEquals(listOf("${ws}A/x.png", "${ws}B/x.png", "${ws}guia.pdf"), entries.drop(1).map { it.preview })
        assertEquals(listOf(5L, 6L, null), entries.drop(1).map { it.fileBytes })
        assertEquals(4, entries.distinctBy { it.id }.size)
        assertEquals(entries[3].preview, entries[3].pdf)
        val folder = rows(modules.replace("mod_resource", "mod_folder").replace("\"resource\"", "\"folder\""))
        assertEquals(4, folder.size)
    }

    @Test fun structuredLinksStayOnApprovedCourseEndpoints() {
        for (link in listOf(module("""{"type":"url","fileurl":"${root}fig.webp"}""", "url"),
            """{"id":11,"name":"Foto","modname":"url","url":"${root}fig.webp"}""")) {
            assertEquals("${ws}fig.webp", rows(link).single().preview)
        }
        for (raw in listOf("${root}fig.webp?token=secret", "${root}fig.webp#x", "${root}%2e%2e/fig.webp",
            "${root}a%2Ffig.webp", "${root}fig.svg", root.replace("usp.br", "usp.br.invalid") + "fig.webp",
            root.replace("mod_resource/content", "assignfeedback_file/feedback_files") + "fig.webp")) {
            assertNull(rows(module("""{"type":"url","fileurl":"$raw","mimetype":"image/png"}""", "url")).single().preview)
        }
    }

    @Test fun rasterHintsOnlyForNeutralNamesNeverActiveOrUnrelatedPaths() {
        for (fields in listOf(""""mimetype":"IMAGE/PNG; charset=binary"""",
            """"filename":"mapa.JPEG","mimetype":"application/octet-stream"""")) {
            assertEquals("${ws}image", rows(module("""{"fileurl":"${ws}image",$fields}""")).single().preview)
        }
        for (name in listOf("a.svg", "a.php", "a.html", "a.docx", "a.js")) {
            assertNull(rows(module("""{"fileurl":"$ws$name","mimetype":"image/png"}""")).single().preview)
        }
        assertNull(rows(module("""{"fileurl":"${ws}image"}""")).single().preview)
        assertNull(rows(module("""{"fileurl":"${ws}a.png","mimetype":"text/html"}""")).single().preview)
        assertNull(rows(module("""{"fileurl":"${ws.replace("mod_resource/content", "mod_forum/post")}a.png"}""")).single().preview)
    }

    @Test fun moduleMimeCannotLeakToSiblingsOrTurnAnHtmlResourceIntoItsIllustration() {
        val unknown = """{"fileurl":"${root}opaque"}"""
        val inline = """{"fileurl":"${root}embedded.png"}"""
        val html = """{"fileurl":"${root}index.html","mimetype":"text/html"}"""
        fun from(files: String) = rows(module(files).replace("\"contents\":",
            """"contentsinfo":{"mimetypes":["image/png"]},"contents":"""))
        assertTrue(from(unknown).single().isPhoto())
        for (mixed in listOf("$unknown,$inline", "$html,$inline")) {
            val resource = from(mixed)
            assertEquals(2, resource.size)
            assertNull(resource.first().preview)
            assertTrue(resource.last().isPhoto())
            assertEquals("${ws}embedded.png", resource.last().preview)
        }
    }

    @Test fun opaqueFeedbackNamesRequireStructuredHintsAndRealRasterBytes() {
        val feedback = "${SITE}/pluginfile.php/34/assignfeedback_file/feedback_files/12/"
        val result = submissionView(SubmissionTarget(2, 3, 4, 5), null, """{"warnings":[],"lastattempt":{},
            "feedback":{"plugins":[{"type":"file","fileareas":[{"area":"feedback_files","files":[
            {"filename":"figura","url":"${feedback}opaque","mimetype":"image/png"},
            {"filename":"figura.PNG","fileurl":"${feedback}second.bin","mimetype":"application/octet-stream"},
            {"filename":"invalid.png","fileurl":"${feedback}x.svg","mimetype":"image/png"},
            {"filename":"login.png","fileurl":"${feedback}x.png","mimetype":"text/html"}]}]}]}}""")
        val files = result.feedback.files
        assertEquals(listOf(PreviewType.IMAGE, PreviewType.IMAGE, null, null), files.map { it.previewKind() })
        val image = png()
        for (file in files.take(2)) {
            val address = file.url.replaceFirst("$SITE/pluginfile.php/", "$SITE/webservice/pluginfile.php/")
            assertTrue(attachmentAllowed("assign", address))
            assertFalse(attachmentAllowed("page", address))
            val out = ByteArrayOutputStream()
            MoodleClient { Response(it, image, null) }.downloadPreview(token, address, out)
            assertArrayEquals(image, out.toByteArray())
        }
    }

    @Test fun mixedFolderRetainsJpegAndWebpAndEachSelectedPayload() {
        val jpeg = Base64.getDecoder().decode("/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAADAAQDASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAj/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFAEBAAAAAAAAAAAAAAAAAAAAAP/EABQRAQAAAAAAAAAAAAAAAAAAAAD/2gAMAwEAAhEDEQA/AJ/AB//Z")
        // 4x3 solid RGB lossless WebP, generated with libwebp via Pillow.
        val webp = java.util.Base64.getDecoder().decode("UklGRh4AAABXRUJQVlA4TBEAAAAvA4AAAAdQxqaVp/+BiOh/AAA=")
        val folder = root.replace("mod_resource", "mod_folder")
        val entries = rows(module("""{"filename":"a.JFIF","fileurl":"${folder}a.JFIF","type":"file"},
            {"filename":"b.webp","fileurl":"${folder}b.webp?forcedownload=0","mimetype":"application/octet-stream"}""", "folder"))
        val files = entries.drop(1)
        assertEquals(listOf("a.JFIF", "b.webp"), files.map { it.title })
        val api = MoodleClient { Response(it, if (it.path.endsWith("JFIF")) jpeg else webp, "binary/octet-stream") }
        for (i in listOf(1, 0)) {
            val out = ByteArrayOutputStream()
            assertEquals(PreviewType.IMAGE, previewType(files[i].preview!!))
            api.downloadPreview(token, files[i].preview!!, out)
            assertArrayEquals(if (i == 0) jpeg else webp, out.toByteArray())
        }
    }

    @Test fun refusingDisallowedTargetsMakesNoRequests() {
        var requests = 0
        val api = MoodleClient { requests++; error("No connection allowed") }
        for (uri in listOf("${root}a.png", "${ws}a.png?token=abc", "${ws}a.png#fragment", "${ws}a%2fb.png",
            "${ws}%252e%252e/a.JFIF", "${ws}%2e./a.apng", "${ws}a.svg", "${ws}a.php", "${ws}a.png%00",
            ws.replace("https:", "http:") + "a.png", ws.replace("usp.br", "usp.br:443") + "a.jpg",
            ws.replace("mod_resource/content", "assignfeedback_editpdf/download") + "a.bin",
            ws.replace("mod_resource/content", "user/private") + "a.png")) {
            assertThrows(IllegalArgumentException::class.java) { api.downloadPreview(token, uri, ByteArrayOutputStream()) }
        }
        assertEquals(0, requests)
    }

    @Test fun mislabeledLoginAndSvgCannotEnterCacheAsImages() {
        for ((mime, data) in listOf("application/octet-stream" to "<html>Login</html>".toByteArray(),
            null to "{\"error\":true,\"code\":500}".toByteArray(), "image/png" to "<svg><title>Not a PNG</title></svg>".toByteArray(),
            "image/svg+xml" to png(), "application/problem+json" to png())) {
            val out = ByteArrayOutputStream()
            val api = MoodleClient { Response(it, data, mime) }
            assertThrows(IllegalStateException::class.java) { api.downloadPreview(token, "${ws}x.png", out) }
            assertEquals(0, out.size())
        }
    }
}
