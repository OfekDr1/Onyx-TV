package com.meridian.domain.usecase

import com.meridian.domain.logic.SourceInput
import com.meridian.domain.model.AppError
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SourceDraft
import com.meridian.domain.model.SourceField
import com.meridian.domain.model.SyncTarget
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.repository.SyncRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveSourcesUseCase @Inject constructor(private val sources: SourceRepository) {
    operator fun invoke(): Flow<List<IptvSource>> = sources.observeSources()
}

class ObserveActiveSourceUseCase @Inject constructor(private val sources: SourceRepository) {
    operator fun invoke(): Flow<IptvSource?> = sources.observeActiveSource()
}

sealed interface SaveSourceResult {
    data class Saved(val sourceId: Long) : SaveSourceResult
    data class Invalid(val fields: Set<SourceField>) : SaveSourceResult
    data class Failed(val error: AppError) : SaveSourceResult
}

/** Validates, verifies against the provider, stores, and kicks off the first sync. */
class SaveSourceUseCase @Inject constructor(
    private val sources: SourceRepository,
    private val sync: SyncRepository,
) {
    suspend operator fun invoke(draft: SourceDraft, existingId: Long?): SaveSourceResult {
        val normalized = SourceInput.normalize(draft)
        val invalid = SourceInput.validate(normalized)
        if (invalid.isNotEmpty()) return SaveSourceResult.Invalid(invalid)

        val verification = sources.verify(normalized)
        if (verification is Outcome.Err) return SaveSourceResult.Failed(verification.error)

        val id = sources.save(normalized, existingId)
        sync.requestSource(id)
        return SaveSourceResult.Saved(id)
    }
}

class DeleteSourceUseCase @Inject constructor(private val sources: SourceRepository) {
    suspend operator fun invoke(sourceId: Long) = sources.delete(sourceId)
}

class SetActiveSourceUseCase @Inject constructor(
    private val sources: SourceRepository,
    private val sync: SyncRepository,
) {
    suspend operator fun invoke(sourceId: Long) {
        sources.setActive(sourceId)
        val source = sources.getSource(sourceId) ?: return
        if (source.lastChannelSyncMs == 0L) {
            sync.requestSource(sourceId)
        } else {
            sync.request(setOf(SyncTarget.CHANNELS, SyncTarget.EPG), force = false)
        }
    }
}
