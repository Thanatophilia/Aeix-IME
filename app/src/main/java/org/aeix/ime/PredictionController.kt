package org.aeix.ime

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.Executors

/** Owns model loading, prediction requests, preferences and personal-data writes. */
internal class PredictionController(
    context: Context,
    private val isAvailable: () -> Boolean,
    private val personalizationAllowed: () -> Boolean,
    private val onChanged: () -> Unit
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "Aeix-Prediction") }
    private val session = PredictionSession()
    private val preferences = app.getSharedPreferences(PredictionPrefs.FILE, Context.MODE_PRIVATE)
    private var index: PredictionSource? = null
    private var loadGeneration = 0L
    private var loadStarted = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!isClosed) when (key) {
            PredictionPrefs.MODEL_KEY, PredictionPrefs.ENABLED_KEY -> reload()
            PredictionPrefs.PERSONAL_ENABLED_KEY, PredictionPrefs.CANDIDATE_LIMIT_KEY -> {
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

    fun reset() = session.reset()
    fun invalidate() = session.invalidate()

    fun load() {
        if (isClosed || loadStarted || !PredictionPrefs.isEnabled(app)) return
        loadStarted = true
        if (!PredictionPrefs.isIndexAvailable(app)) return
        val generation = ++loadGeneration
        worker.execute {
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
        val limit = PredictionPrefs.getCandidateLimit(app)
        worker.execute {
            val result = runCatching {
                val base = source.nextCandidates(request.context, limit)
                val personal = if (personalAllowed) {
                    runCatching { PersonalPredictionStore.candidates(app, request.context, limit) }
                        .onFailure { Log.e("Aeix-Prediction", "Cannot read personal predictions", it) }
                        .getOrDefault(emptyList())
                } else emptyList()
                mergePredictionCandidates(personal, base, limit)
            }
            main.post {
                if (isClosed) return@post
                if (!isAvailable()) { invalidate(); return@post }
                val candidates = result.getOrElse {
                    Log.e("Aeix-Prediction", "Cannot query offline predictions", it)
                    emptyList()
                }
                if (session.complete(request, candidates)) onChanged()
            }
        }
    }

    fun recordCommitted(text: CharSequence) {
        if (isClosed || text.isEmpty()) return
        val previousContext = session.context
        if (personalizationAllowed() && PredictionPrefs.isEnabled(app) && PredictionPrefs.isPersonalEnabled(app)) {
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
