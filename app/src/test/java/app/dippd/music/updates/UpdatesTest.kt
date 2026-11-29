package app.dippd.music.updates

import app.dippd.music.ui.settings.plainNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val release = GitHubReleases.parse(
        """
        {"tag_name":"v0.1.4","name":"Rockbox 0.1.4","body":"**New**\n- [Updates](https://example.org) in the app","html_url":"https://github.com/o/r/releases/tag/v0.1.4",
         "draft":false,"prerelease":false,"unknown":1,
         "assets":[
           {"name":"rockbox-quarry-0.1.4.apk","browser_download_url":"https://github.com/o/r/releases/download/v0.1.4/rockbox-quarry-0.1.4.apk","size":1664285},
           {"name":"rockbox-0.1.4.apk","browser_download_url":"https://github.com/o/r/releases/download/v0.1.4/rockbox-0.1.4.apk","size":20302990},
           {"name":"rockbox-0.1.4.apk.sha256","browser_download_url":"https://github.com/o/r/releases/download/v0.1.4/rockbox-0.1.4.apk.sha256","size":64}
         ]}
        """.trimIndent(),
    )

    @Test
    fun versionsCompareByNumberNotText() {
        assertTrue(Versions.isNewer("0.1.10", "0.1.9"))
        assertTrue(Versions.isNewer("v0.2", "0.1.3"))
        assertTrue(Versions.isNewer("1.0.0", "0.9.9"))
        assertFalse(Versions.isNewer("0.1.3", "0.1.3"))
        assertFalse(Versions.isNewer("0.1.3", "0.1.3.0"))
        assertFalse(Versions.isNewer("0.1.2", "0.1.3"))
        assertFalse(Versions.isNewer("1.0.0-beta", "1.0.0"))
        assertFalse(Versions.isNewer("latest", "0.1.3"))
        assertFalse(Versions.isNewer("0.1.4", ""))
        assertEquals(listOf(0, 1, 4), Versions.parse("v0.1.4"))
        assertNull(Versions.parse("0..1"))
    }

    @Test
    fun eachAppPicksItsOwnFileFromTheRelease() {
        assertEquals("0.1.4", release.version)
        assertEquals("rockbox-0.1.4.apk", release.asset(Regex("^rockbox-[0-9]"))?.name)
        assertEquals("rockbox-quarry-0.1.4.apk", release.asset(Regex("^rockbox-quarry-[0-9]"))?.name)
        assertNull(release.asset(Regex("^something-else")))
    }

    @Test
    fun plainHttpDownloadsAreOnlyAllowedForATestServer() {
        val local = release.copy(assets = release.assets.map { it.copy(url = it.url.replace("https://", "http://")) })
        assertNull(local.asset(Regex("^rockbox-[0-9]")))
        assertNotNull(local.asset(Regex("^rockbox-[0-9]"), allowHttp = true))
    }

    @Test
    fun aSourceNeedsARepositoryAndAFilePattern() {
        val source = UpdateSource.of("DippityDapper/rockbox-android", "^rockbox-quarry-[0-9]")
        assertEquals("DippityDapper/rockbox-android", source?.repo)
        assertEquals("https://github.com/DippityDapper/rockbox-android/releases", source?.page)
        assertNull(UpdateSource.of("DippityDapper/rockbox-android", ""))
        assertNull(UpdateSource.of("not a repo", "^x"))
        assertNull(UpdateSource.of("a/b/../c", "^x"))
        assertNull(UpdateSource.of("../etc", "^x"))
        assertNull(UpdateSource.of("o/r", "[unclosed"))
        assertNull(UpdateSource.of(null, null))
    }

    @Test
    fun releaseNotesAreShownAsPlainText() {
        assertEquals("New\n• Updates in the app", plainNotes(release.body.orEmpty()))
    }
}
