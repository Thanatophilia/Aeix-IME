package org.aeix.ime

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Owns model loading, prediction requests, preferences and personal-data writes. */
internal class PredictionController(
    context: Context,
    private val isAvailable: () -> Boolean,
    private val personalizationAllowed: () -> Boolean,
    private val onChanged: () -> Unit
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue<Runnable>(),
        java.util.concurrent.ThreadFactory { task -> Thread(task, "Aeix-Prediction") })
    @Volatile private var latestQuery: Runnable? = null
    private val session = PredictionSession()
    private val preferences = app.getSharedPreferences(PredictionPrefs.FILE, Context.MODE_PRIVATE)
    private var index: PredictionSource? = null
    @Volatile private var loadGeneration = 0L
    private var loadStarted = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!isClosed) when (key) {
            PredictionPrefs.MODEL_KEY, PredictionPrefs.ENABLED_KEY -> reload()
            PredictionPrefs.PERSONAL_ENABLED_KEY -> {
                invalidate()
                onChanged()
            }
        }
    }

    val context: String get() = session.context
    val candidates: List<String> get() = session.candidates
    val resultFor: String get() = session.resultFor
    val isClosed: Boolean get() = session.closed
    internal val isModelLoaded: Boolean get() = index != null

    init { preferences.registerOnSharedPreferenceChangeListener(preferenceListener) }

    // Only queries are replaceable. Never drop learning, flush or lifecycle work.
    private fun cancelQuery() {
        val stale = latestQuery ?: return
        latestQuery = null
        worker.remove(stale)
    }

    fun reset() { cancelQuery(); session.reset() }
    fun invalidate() { cancelQuery(); session.invalidate() }

    fun load() {
        if (isClosed || loadStarted || !PredictionPrefs.isEnabled(app)) return
        loadStarted = true
        val generation = ++loadGeneration
        worker.execute {
            if (generation != loadGeneration) return@execute
            val result = runCatching { PredictionModelStore.openIndex(app) }
            main.post {
                if (isClosed || generation != loadGeneration) return@post
                result.fold(
                    onSuccess = { index = it; onChanged() },
                    onFailure = { Log.e("Aeix-Prediction", "Cannot open offline prediction index", it) }
                )
            }
        }
    }

    private fun reload() {
        loadGeneration++
        loadStarted = false
        index = null
        invalidate()
        load()
        onChanged()
    }

    fun request() {
        if (isClosed || !PredictionPrefs.isEnabled(app) || !isAvailable()) return
        val source = index ?: run { load(); return }
        val request = session.request() ?: return
        // Capture editor policy before queuing work; a later editor must not change it.
        val personalAllowed = personalizationAllowed() && PredictionPrefs.isPersonalEnabled(app)
        lateinit var query: Runnable
        query = Runnable {
            if (latestQuery !== query) return@Runnable
            val result = runCatching {
                val base = source.nextCandidates(request.context)
                if (latestQuery !== query) return@Runnable
                val personal = if (personalAllowed) {
                    runCatching { PersonalPredictionStore.candidates(app, request.context) }
                        .onFailure { Log.e("Aeix-Prediction", "Cannot read personal predictions", it) }
                        .getOrDefault(emptyList())
                } else emptyList()
                mergePredictionCandidates(personal, base)
            }
            if (latestQuery !== query) return@Runnable
            main.post {
                if (isClosed || latestQuery !== query) return@post
                latestQuery = null
                if (!isAvailable()) { invalidate(); return@post }
                val candidates = result.getOrElse {
                    Log.e("Aeix-Prediction", "Cannot query offline predictions", it)
                    emptyList()
                }
                if (session.complete(request, candidates)) onChanged()
            }
        }
        latestQuery = query
        worker.execute(query)
    }

    fun recordCommitted(text: CharSequence) {
        if (isClosed || text.isEmpty()) return
        cancelQuery()
        val previousContext = session.context
        val canLearn = text.length > 1 || (previousContext.isNotEmpty() && text[0] in '\u3400'..'\u9fff')
        if (canLearn && personalizationAllowed() && PredictionPrefs.isEnabled(app) && PredictionPrefs.isPersonalEnabled(app)) {
            val committed = text.toString()
            worker.execute {
                runCatching { PersonalPredictionStore.record(app, previousContext, committed) }
                    .onFailure { Log.e("Aeix-Prediction", "Cannot record personal prediction data", it) }
            }
        }
        session.append(text)
    }

    fun close() {
        if (isClosed) return
        cancelQuery()
        session.close()
        loadGeneration++
        index = null
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        worker.execute {
            runCatching { PersonalPredictionStore.flush(app) }
                .onFailure { Log.e("Aeix-Prediction", "Cannot flush personal prediction data", it) }
        }
        worker.shutdown()
    }

    internal fun whenIdle(callback: () -> Unit) { worker.execute { main.post(callback) } }
}
