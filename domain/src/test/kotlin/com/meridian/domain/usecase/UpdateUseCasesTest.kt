package com.meridian.domain.usecase

import com.meridian.domain.model.AppError
import com.meridian.domain.model.AppRelease
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.ReleaseAsset
import com.meridian.domain.model.SemanticVersion
import com.meridian.domain.model.UpdateCheck
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class UpdateUseCasesTest {
    private val apk = ReleaseAsset("Onyx-TV-1.2.0.apk", "https://example.com/Onyx-TV-1.2.0.apk", 42_000_000)
    private val repo = FakeUpdateRepository()
    private val check = CheckForUpdateUseCase(repo)
    private val download = DownloadUpdateUseCase(repo)

    private fun release(tag: String, asset: ReleaseAsset? = apk) = AppRelease(
        tag = tag,
        version = requireNotNull(SemanticVersion.parse(tag)),
        name = "Onyx TV $tag",
        notes = "Notes",
        apk = asset,
    )

    @Test
    fun aNewerReleaseIsOffered() = runTest {
        repo.release = Outcome.Ok(release("v1.2.0"))

        assertEquals(UpdateCheck.Available(release("v1.2.0")), check("1.1.0"))
    }

    @Test
    fun anEqualOrOlderReleaseIsNotOffered() = runTest {
        repo.release = Outcome.Ok(release("v1.1.0"))
        assertEquals(UpdateCheck.UpToDate, check("1.1.0"))

        repo.release = Outcome.Ok(release("v1.0.9"))
        assertEquals(UpdateCheck.UpToDate, check("1.1.0"))
    }

    @Test
    fun aDebugBuildIsOlderThanTheReleaseItWasMadeFrom() = runTest {
        repo.release = Outcome.Ok(release("v1.1.0"))

        assertTrue(check("1.1.0-debug") is UpdateCheck.Available)
    }

    @Test
    fun aReleaseWithoutAPackageIsReportedButCannotBeDownloaded() = runTest {
        repo.release = Outcome.Ok(release("v1.2.0", asset = null))

        assertTrue(check("1.1.0") is UpdateCheck.Available)
        assertEquals(Outcome.Err(AppError.NotFound), download(release("v1.2.0", asset = null)) {})
    }

    @Test
    fun failuresAreReported() = runTest {
        repo.release = Outcome.Err(AppError.Network)

        assertEquals(UpdateCheck.Failed(AppError.Network), check("1.1.0"))
    }

    @Test
    fun anUnreadableCurrentVersionIsAFailure() = runTest {
        assertEquals(UpdateCheck.Failed(AppError.Unknown("dev")), check("dev"))
    }

    @Test
    fun theApkOfTheReleaseIsDownloaded() = runTest {
        val result = download(release("v1.2.0")) {}

        assertEquals(Outcome.Ok("/cache/updates/update.apk"), result)
        assertEquals(listOf(apk), repo.downloads)
    }
}
