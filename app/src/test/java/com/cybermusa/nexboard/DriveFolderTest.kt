package com.cybermusa.nexboard

import com.cybermusa.nexboard.backup.BackupException
import com.cybermusa.nexboard.backup.BackupProblem
import com.cybermusa.nexboard.backup.DriveFolder
import java.security.MessageDigest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DriveFolderTest {

    /** A small Drive: files by id, in the order they were made. */
    private val files = LinkedHashMap<String, ByteArray>()
    private val answers = ArrayDeque<MockResponse>() // sent before the real ones
    private val server = MockWebServer()
    private val asked = mutableListOf<String?>()

    private val drive by lazy {
        DriveFolder(server.url("/").toString().trimEnd('/')) { refused -> asked += refused; if (refused == null) "old" else "new" }
    }

    private fun json(o: JSONObject) = MockResponse().setBody(o.toString())
    private fun saved(id: String) =
        json(JSONObject().put("md5Checksum", MessageDigest.getInstance("MD5").digest(files[id]!!).joinToString("") { "%02x".format(it) }))

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                answers.removeFirstOrNull()?.let { return it }
                val url = request.requestUrl!!
                val id = url.pathSegments.last()
                return when {
                    url.encodedPath == "/drive/v3/about" -> json(JSONObject().put("user", JSONObject().put("emailAddress", "someone@example.com")))
                    url.encodedPath == "/drive/v3/files" -> {
                        assertEquals("appDataFolder", url.queryParameter("spaces"))
                        assertEquals("createdTime", url.queryParameter("orderBy"))
                        json(JSONObject().put("files", JSONArray(files.keys.map { JSONObject().put("id", it) })))
                    }
                    url.encodedPath == "/upload/drive/v3/files" && request.method == "POST" -> {
                        val boundary = request.getHeader("Content-Type")!!.substringAfter("multipart/related; boundary=")
                        val parts = request.body.readString(Charsets.ISO_8859_1).split("--$boundary").map { it.trim('\r', '\n') }
                        val about = JSONObject(parts[1].substringAfter("\r\n\r\n"))
                        assertEquals("appDataFolder", about.getJSONArray("parents").getString(0))
                        files["id${files.size + 1}"] = parts[2].substringAfter("\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
                        saved(files.keys.last())
                    }
                    id !in files -> MockResponse().setResponseCode(404)
                    request.method == "PATCH" -> {
                        files[id] = request.body.readByteArray()
                        saved(id)
                    }
                    else -> MockResponse().setBody(Buffer().write(files[id]!!))
                }
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun problem(work: () -> Unit): BackupProblem = assertThrows(BackupException::class.java) { work() }.problem

    private fun refusal(code: Int, reason: String = "") =
        MockResponse().setResponseCode(code).setBody("""{"error":{"code":$code,"errors":[{"reason":"$reason"}]}}""")

    @Test fun `the first phone makes the file, later ones replace it`() {
        assertEquals("someone@example.com", drive.email())
        assertNull(drive.find())
        val first = ByteArray(300) { it.toByte() }
        drive.write(null, first)
        val id = drive.find()!!
        assertArrayEquals(first, drive.read(id))
        drive.write(id, "নতুন".toByteArray())
        assertEquals("নতুন", String(drive.read(id)))
        assertEquals(1, files.size)
    }

    @Test fun `with two files every phone takes the older one`() {
        files["older"] = byteArrayOf(1)
        files["newer"] = byteArrayOf(2)
        assertEquals("older", drive.find())
    }

    @Test fun `an expired token is renewed once`() {
        answers += refusal(401)
        assertNull(drive.find())
        assertEquals(listOf(null, "old"), asked)
        assertEquals("Bearer old", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer new", server.takeRequest().getHeader("Authorization"))
        answers += listOf(refusal(401), refusal(401))
        assertEquals(BackupProblem.NEED_GOOGLE, problem { drive.find() })
    }

    @Test fun `a busy Drive is asked once more`() {
        answers += refusal(503)
        assertNull(drive.find())
        answers += listOf(refusal(503), refusal(503))
        assertEquals(BackupProblem.FAILED, problem { drive.find() })
    }

    @Test fun `refusals say what to do`() {
        answers += refusal(403, "accessNotConfigured")
        assertEquals(BackupProblem.NOT_REGISTERED, problem { drive.find() })
        answers += refusal(403, "insufficientPermissions")
        assertEquals(BackupProblem.NEED_GOOGLE, problem { drive.find() })
        answers += refusal(403, "storageQuotaExceeded")
        assertEquals(BackupProblem.DRIVE_FULL, problem { drive.write(null, byteArrayOf(1)) })
        assertEquals(BackupProblem.FAILED, problem { drive.read("gone") })
    }

    @Test fun `a damaged upload and no internet are noticed`() {
        answers += json(JSONObject().put("md5Checksum", "00"))
        assertEquals(BackupProblem.FAILED, problem { drive.write(null, byteArrayOf(1)) })
        val offline = DriveFolder("http://127.0.0.1:1") { "t" }
        assertEquals(BackupProblem.OFFLINE, problem { offline.find() })
        assertTrue(files.isEmpty())
    }
}
