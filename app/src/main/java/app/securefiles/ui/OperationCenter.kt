// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.securefiles.OperationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

data class Busy(val title: String, val detail: String)

/**
 * Runs the one file operation that may be active at a time, independent of any
 * screen. The operation lives in a process-wide scope, so leaving the app or
 * closing its window does not cut a copy off half way; a foreground service
 * (with a notification) keeps the process alive for operations that take a while.
 */
object OperationCenter {

    enum class Outcome { DONE, FAILED, CANCELLED }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    /** Progress of the running operation, observed by whichever screen is showing. */
    var busy: Busy? by mutableStateOf(null)
        private set

    val isActive: Boolean get() = job?.isActive == true

    fun cancel() {
        job?.cancel()
    }

    /**
     * Starts [body] unless another operation is running; returns false in that
     * case. [onFinished] is always called, on the main thread.
     */
    fun start(
        context: Context,
        title: String,
        background: Boolean,
        body: suspend (progress: (String) -> Unit) -> Unit,
        onFinished: (Outcome) -> Unit,
    ): Boolean {
        if (isActive) return false
        val appContext = context.applicationContext
        job = scope.launch {
            busy = Busy(title, "")
            var serviceStarted = false
            // Short operations finish before a notification would be worth showing.
            val starter = if (background) {
                launch {
                    delay(SERVICE_DELAY_MILLIS)
                    serviceStarted = OperationService.start(appContext, title)
                }
            } else {
                null
            }
            val outcome = try {
                body { name -> busy = Busy(title, name) }
                Outcome.DONE
            } catch (e: CancellationException) {
                Outcome.CANCELLED
            } catch (e: IOException) {
                Outcome.FAILED
            } catch (e: RuntimeException) {
                // A bug in one operation must not take the whole app down mid-write.
                Outcome.FAILED
            }
            starter?.cancel()
            if (serviceStarted) OperationService.stop(appContext)
            busy = null
            onFinished(outcome)
        }
        return true
    }

    private const val SERVICE_DELAY_MILLIS = 1_500L
}
