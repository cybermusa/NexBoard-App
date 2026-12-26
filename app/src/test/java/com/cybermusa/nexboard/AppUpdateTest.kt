package com.cybermusa.nexboard

import com.cybermusa.nexboard.update.AppUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    private val page = "https://github.com/cybermusa/NexBoard-App/releases"

    private fun answer(url: String = "$page/download/v0.8.0/NexBoard.apk", name: String = "NexBoard.apk", digest: String = "\"sha256:ab12\"") =
        """{"tag_name":"v0.8.0","html_url":"$page/tag/v0.8.0","assets":[
            {"name":"notes.txt","size":3,"digest":null,"browser_download_url":"$page/download/v0.8.0/notes.txt"},
            {"name":"$name","size":17,"digest":$digest,"browser_download_url":"$url"}]}"""

    @Test fun comparesVersionsAsNumbers() {
        assertTrue(AppUpdate.isNewer("0.7.10", "0.7.9"))
        assertTrue(AppUpdate.isNewer("1.0", "0.9.9"))
        assertTrue(AppUpdate.isNewer("0.7.5.1", "0.7.5"))
        assertFalse(AppUpdate.isNewer("0.7.5", "0.7.5"))
        assertFalse(AppUpdate.isNewer("0.7.4", "0.7.5"))
        assertFalse(AppUpdate.isNewer("0.7", "0.7.0"))
        assertFalse(AppUpdate.isNewer("next", "0.7.5"))
    }

    @Test fun readsTheApkOfARelease() {
        val r = AppUpdate.parse(answer())!!
        assertEquals("0.8.0", r.version)
        assertEquals("ab12", r.sha256)
        assertEquals(17L, r.size)
        assertEquals("$page/download/v0.8.0/NexBoard.apk", r.apk)
    }

    @Test fun refusesAnythingElse() {
        assertNull(AppUpdate.parse(answer(url = "https://example.com/NexBoard.apk")))
        assertNull(AppUpdate.parse(answer(name = "NexBoard.zip")))
        assertNull(AppUpdate.parse(answer(digest = "null")))
        assertNull(AppUpdate.parse("""{"message":"Not Found"}"""))
        assertNull(AppUpdate.parse("<html>"))
    }
}
