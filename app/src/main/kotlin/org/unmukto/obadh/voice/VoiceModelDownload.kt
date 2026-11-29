// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.unmukto.obadh.BuildConfig
import java.io.IOException

enum class VoiceModelPhase { NOT_DOWNLOADED, WAITING, DOWNLOADING, READY, FAILED }
data class VoiceModelStatus(val phase: VoiceModelPhase, val bytes: Long = 0, val message: String = "") {
    val busy get() = phase == VoiceModelPhase.WAITING || phase == VoiceModelPhase.DOWNLOADING
}

/**
 * The one network use of voice typing: fetching the speech model, when the user asks.
 * WorkManager runs it in the app's main process, away from the keyboard, waits for a
 * connection and survives leaving the screen. Cancelling keeps the partial files, so a
 * later download continues where this one stopped.
 */
class VoiceModelDownloads(context: Context) {
    private val app = context.applicationContext
    private val store = VoiceModelStore(app.filesDir)
    private val work get() = WorkManager.getInstance(app)

    fun status(): VoiceModelStatus {
        val info = runCatching { work.getWorkInfosForUniqueWork(WORK).get().lastOrNull() }.getOrNull()
        return when {
            info?.state == WorkInfo.State.RUNNING ->
                VoiceModelStatus(VoiceModelPhase.DOWNLOADING, maxOf(info.progress.getLong(BYTES, 0), store.downloadedBytes))
            info?.state == WorkInfo.State.ENQUEUED || info?.state == WorkInfo.State.BLOCKED ->
                VoiceModelStatus(VoiceModelPhase.WAITING, store.downloadedBytes, "Waiting for a connection")
            store.installed -> VoiceModelStatus(VoiceModelPhase.READY, VoiceModel.TOTAL_BYTES)
            info?.state == WorkInfo.State.FAILED ->
                VoiceModelStatus(VoiceModelPhase.FAILED, store.downloadedBytes, info.outputData.getString(ERROR) ?: "Download failed. Try again.")
            else -> VoiceModelStatus(VoiceModelPhase.NOT_DOWNLOADED, store.downloadedBytes)
        }
    }

    fun start() {
        work.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<VoiceModelWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    fun cancel() { work.cancelUniqueWork(WORK) }

    /** Removes the model and any partial download. Voice typing asks for it again. */
    fun delete() {
        cancel()
        work.pruneWork()
        store.delete()
    }

    companion object {
        const val WORK = "voice-model"
        const val BYTES = "bytes"
        const val ERROR = "error"
    }
}

class VoiceModelWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        val store = VoiceModelStore(applicationContext.filesDir)
        var reported = 0L
        return try {
            VoiceModelDownloader(store, BuildConfig.VOICE_MODEL_BASE_URL).download(cancelled = { isStopped }) { bytes ->
                if (bytes - reported >= 256 * 1024 || bytes == VoiceModel.TOTAL_BYTES) {
                    reported = bytes
                    setProgressAsync(workDataOf(VoiceModelDownloads.BYTES to bytes))
                }
            }
            Result.success()
        } catch (e: VoiceModelException) {
            when (e.reason) {
                VoiceModelException.Reason.CANCELLED -> Result.failure()
                // The partial file is kept; WorkManager tries again with backoff, a few times.
                VoiceModelException.Reason.NETWORK -> if (runAttemptCount < 4) Result.retry() else failure("Couldn't connect. Check your connection and try again.")
                VoiceModelException.Reason.SERVER -> failure("The download server could not complete the request. Try again later.")
                VoiceModelException.Reason.VERIFICATION -> failure("The download did not match the expected speech model and was deleted. Try again.")
                VoiceModelException.Reason.STORAGE -> failure("Not enough storage. Free some space and try again.")
            }
        } catch (_: IOException) {
            failure("Couldn't save the download. Check storage and try again.")
        }
    }

    private fun failure(message: String) = Result.failure(workDataOf(VoiceModelDownloads.ERROR to message))
}
