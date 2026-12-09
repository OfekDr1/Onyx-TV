package com.meridian.data.remote

import com.meridian.data.di.DataModule
import com.meridian.data.remote.github.GithubReleaseDto
import com.meridian.data.remote.github.GithubReleaseMapper
import com.meridian.domain.model.ReleaseAsset
import com.meridian.domain.model.SemanticVersion
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class GithubReleaseMapperTest {
    private val json = DataModule.json()

    private fun map(body: String) = GithubReleaseMapper.toRelease(json.decodeFromString(GithubReleaseDto.serializer(), body))

    @Test
    fun readsTheTagNotesAndInstallablePackage() {
        val release = requireNotNull(
            map(
                """
                {"tag_name":"v1.2.0","name":"Onyx TV 1.2","body":"  Faster guide.  ","draft":false,"prerelease":false,
                 "html_url":"https://github.com/OfekDr1/Onyx-TV/releases/tag/v1.2.0",
                 "assets":[
                   {"name":"notes.txt","browser_download_url":"https://dl/notes.txt","size":1,"content_type":"text/plain"},
                   {"name":"Onyx-TV-1.2.0.apk","browser_download_url":"https://dl/Onyx-TV-1.2.0.apk","size":42000000}
                 ]}
                """.trimIndent(),
            ),
        )

        assertEquals("v1.2.0", release.tag)
        assertEquals(SemanticVersion(1, 2, 0), release.version)
        assertEquals("Onyx TV 1.2", release.name)
        assertEquals("Faster guide.", release.notes)
        assertEquals(ReleaseAsset("Onyx-TV-1.2.0.apk", "https://dl/Onyx-TV-1.2.0.apk", 42_000_000), release.apk)
    }

    @Test
    fun aReleaseWithoutAnApkHasNoPackageToInstall() {
        val release = requireNotNull(map("""{"tag_name":"v1.2.0","assets":[{"name":"source.zip","browser_download_url":"https://dl/s.zip"}]}"""))

        assertNull(release.apk)
    }

    @Test
    fun theExtensionIsMatchedWhateverItsCase() {
        val release = requireNotNull(map("""{"tag_name":"1.3.0","assets":[{"name":"APP.APK","browser_download_url":"https://dl/app"}]}"""))

        assertEquals("APP.APK", release.apk?.name)
    }

    @Test
    fun aTagThatIsNotAVersionIsRejected() {
        assertNull(map("""{"tag_name":"nightly","assets":[]}"""))
        assertNull(map("""{"name":"no tag"}"""))
    }

    @Test
    fun aMissingNameFallsBackToTheTag() {
        val release = requireNotNull(map("""{"tag_name":"v2.0.0"}"""))

        assertEquals("v2.0.0", release.name)
        assertEquals("", release.notes)
    }
}
