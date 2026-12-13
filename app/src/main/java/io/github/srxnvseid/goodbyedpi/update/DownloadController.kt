package io.github.srxnvseid.goodbyedpi.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Holds the one download that may be running, so it survives screen rotation
 * and is not tied to an Activity instance. Listeners are called on the main thread.
 */
object DownloadController {

    enum class Purpose { INSTALL, EXPORT }

    sealed class State {
        object Idle : State()
        data class Running(val tag: String, val purpose: Purpose, val read: Long, val total: Long) : State()
        data class Done(val tag: String, val purpose: Purpose, val file: File, val verified: Boolean) : State()
        data class Failed(val tag: String, val purpose: Purpose, val reason: ApkDownloader.Failure) : State()
    }

    private val main = Handler(Looper.getMainLooper())
    private var cancelFlag = AtomicBoolean(false)

    @Volatile
    var state: State = State.Idle
        private set

    private var listener: ((State) -> Unit)? = null

    fun setListener(l: ((State) -> Unit)?) {
        listener = l
        l?.invoke(state)
    }

    val isRunning: Boolean
        get() = state is State.Running

    fun start(context: Context, release: ReleaseInfo, purpose: Purpose): Boolean {
        if (isRunning) return false
        val apk = ReleaseSelector.selectApkAsset(release.assets, UpdateChecker.supportedAbis()) ?: return false
        val checksums = ReleaseSelector.findChecksumAsset(release.assets)
        val app = context.applicationContext
        val cancel = AtomicBoolean(false)
        cancelFlag = cancel
        // Called on the main thread: publish synchronously so a double tap cannot start twice.
        val initial = State.Running(release.tag, purpose, 0L, apk.size)
        state = initial
        listener?.invoke(initial)
        Thread({
            val downloader = ApkDownloader(app, UpdateChecker.userAgent(app))
            val result = downloader.download(apk, checksums, cancel) { read, total ->
                if (!cancel.get()) post(State.Running(release.tag, purpose, read, total))
            }
            when (result) {
                is ApkDownloader.Result.Success ->
                    post(State.Done(release.tag, purpose, result.file, result.verified))
                is ApkDownloader.Result.Failed ->
                    post(State.Failed(release.tag, purpose, result.reason))
                ApkDownloader.Result.Cancelled -> post(State.Idle)
            }
        }, "gdpi-apk-download").start()
        return true
    }

    fun cancel() {
        cancelFlag.set(true)
    }

    /** Forget a finished/failed result once the UI has handled it. */
    fun acknowledge() {
        if (!isRunning) post(State.Idle)
    }

    private fun post(s: State) {
        main.post {
            state = s
            listener?.invoke(s)
        }
    }
}
