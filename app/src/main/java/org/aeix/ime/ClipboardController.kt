package org.aeix.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper

/** Owns clipboard tracking, quick-paste expiry and editor-scoped capture callbacks. */
internal class ClipboardController(
    private val context: Context,
    private val onQuickPaste: (ClipboardQuickPaste?) -> Unit,
    private val onHistoryChanged: (List<ClipboardEntry>) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val clipboardHistory = ClipboardHistory.get(context)
    private val preferences = context.getSharedPreferences(ClipboardPrefs.FILE, Context.MODE_PRIVATE)
    private var clipboardManager: ClipboardManager? = null
    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private val clearQuickPasteTimeout = Runnable { if (!closed) onQuickPaste(null) }
    @Volatile private var clipboardCaptureGeneration = 0
    private var lastClipboardToken = ""
    private var offeredClipboardToken = ""
    private var latestClipboardText: String? = null
    private var lastClipTemporary = false
    private var active = false
    private var password = false
    private var closed = false
    private val historyChanged: () -> Unit = { if (!closed) refresh() }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!closed) when (key) {
            ClipboardPrefs.AUTO_SAVE_KEY, ClipboardPrefs.QUICK_PASTE_KEY -> {
                if (!ClipboardPrefs.quickPasteEnabled(context)) clearQuickPaste()
                if (!password) startTracking()
            }
            ClipboardPrefs.SENSITIVE_MODE_KEY -> {
                clearQuickPaste()
                latestClipboardText = null
                offeredClipboardToken = ""
                if (active && !password) captureWhenReady()
            }
            ClipboardPrefs.MAX_ENTRIES_KEY -> refresh()
        }
    }

    init {
        clipboardHistory.addListener(historyChanged)
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    fun entries(): List<ClipboardEntry> = clipboardHistory.entries()
    fun refresh() = onHistoryChanged(entries())
    fun pin(text: String) = clipboardHistory.pin(text)
    fun delete(text: String) {
        clipboardHistory.delete(text)
        if (text == latestClipboardText) dismissQuickPaste()
    }
    fun clear() { dismissQuickPaste(); clipboardHistory.clear() }

    fun onEditorChanged(isPassword: Boolean) {
        clipboardCaptureGeneration++
        password = isPassword
        if (password) {
            stopTracking()
            clearQuickPaste()
        } else if (active) {
            // A normal editor restart can follow setText or a candidate insertion.
            // Preserve the still-valid quick-paste offer and its existing expiry.
            startTracking()
        }
    }

    fun onViewStarted() {
        active = true
        if (password) clearQuickPaste() else startTracking()
    }

    fun onViewHidden() {
        active = false
        clipboardCaptureGeneration++
        clearQuickPaste()
        if (!ClipboardPrefs.autoSaveEnabled(context)) stopTracking()
    }

    fun onWindowShown(inputViewActive: Boolean) {
        active = inputViewActive
        if (active && !password) captureWhenReady()
    }

    fun close() {
        if (closed) return
        closed = true
        stopTracking()
        clearQuickPaste()
        clipboardHistory.removeListener(historyChanged)
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
    }

    private fun startTracking() {
        if (closed || password) return
        val shouldTrack = ClipboardPrefs.autoSaveEnabled(context) ||
            (active && ClipboardPrefs.quickPasteEnabled(context))
        if (!shouldTrack) { stopTracking(); return }
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager = manager
        if (clipboardListener == null) {
            clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
                val generation = clipboardCaptureGeneration
                val capture = Runnable {
                    if (!closed && generation == clipboardCaptureGeneration) capturePrimaryClipboard(fromChange = true)
                }
                if (Looper.myLooper() == Looper.getMainLooper()) capture.run()
                else main.post(capture)
            }.also(manager::addPrimaryClipChangedListener)
        }
        if (active) captureWhenReady()
    }

    private fun stopTracking() {
        clipboardCaptureGeneration++
        clipboardListener?.let { listener -> clipboardManager?.removePrimaryClipChangedListener(listener) }
        clipboardListener = null
        clipboardManager = null
    }

    fun captureWhenReady() {
        val generation = ++clipboardCaptureGeneration
        fun attempt(number: Int) {
            main.postDelayed({
                if (closed || generation != clipboardCaptureGeneration || !active || password) return@postDelayed
                // Retry only failed reads; successful reads must not resurrect deleted clips.
                if (!capturePrimaryClipboard() && number < 4) attempt(number + 1)
            }, if (number == 0) 0L else 250L)
        }
        attempt(0)
    }

    fun captureChange() {
        val generation = clipboardCaptureGeneration
        main.post {
            if (!closed && generation == clipboardCaptureGeneration) capturePrimaryClipboard(fromChange = true)
        }
    }

    fun clearQuickPaste() {
        main.removeCallbacks(clearQuickPasteTimeout)
        onQuickPaste(null)
    }

    fun dismissQuickPaste() {
        if (!lastClipTemporary) preferences.edit()
            .putString(ClipboardPrefs.DISMISSED_CLIP_KEY, lastClipboardToken).apply()
        clearQuickPaste()
    }

    private fun offerQuickPaste(offer: ClipboardQuickPaste) {
        main.removeCallbacks(clearQuickPasteTimeout)
        onQuickPaste(offer)
        main.postDelayed(clearQuickPasteTimeout, QUICK_PASTE_TIMEOUT_MS)
    }

    private fun capturePrimaryClipboard(fromChange: Boolean = false): Boolean {
        if (closed || password) return true
        val manager = clipboardManager ?: (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        val clip = runCatching { manager.primaryClip }.getOrNull() ?: run {
            clearQuickPaste()
            return false
        }
        val sensitive = Build.VERSION.SDK_INT >= 24 &&
            clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true
        val mode = if (sensitive) ClipboardPrefs.sensitiveMode(context) else SensitiveClipMode.SAVE
        val canOffer = active && mode.offersPaste(ClipboardPrefs.quickPasteEnabled(context))
        val saveHistory = mode.savesHistory(ClipboardPrefs.autoSaveEnabled(context))
        if (!canOffer && !saveHistory) {
            latestClipboardText = null
            clearQuickPaste()
            return true
        }
        val plainText = clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        val texts = (0 until clip.itemCount).mapNotNull { index ->
            val item = clip.getItemAt(index)
            runCatching { (item.text ?: if (plainText) item.coerceToText(context) else null)?.toString() }
                .getOrNull()?.takeIf { it.isNotBlank() && it.length <= SessionClipboard.MAX_TEXT_LENGTH }
        }.distinct()
        if (texts.isEmpty()) { clearQuickPaste(); return true }
        val timestamp = if (Build.VERSION.SDK_INT >= 28) clip.description.timestamp else 0L
        val token = ClipboardCaptureToken.create(texts, timestamp)
        val temporary = mode == SensitiveClipMode.TEMPORARY
        val isNew = token != lastClipboardToken || temporary != lastClipTemporary || (fromChange && Build.VERSION.SDK_INT < 28)
        if (isNew) {
            clearQuickPaste()
            offeredClipboardToken = ""
        }
        lastClipboardToken = token
        lastClipTemporary = temporary
        latestClipboardText = if (temporary) null else texts.first()
        val prefs = preferences
        if (saveHistory &&
            (token != prefs.getString(ClipboardPrefs.LAST_SAVED_CLIP_KEY, "") || (fromChange && Build.VERSION.SDK_INT < 28))) {
            texts.asReversed().forEach { text ->
                clipboardHistory.add(text, timestamp.takeIf { it > 0 } ?: System.currentTimeMillis())
            }
            prefs.edit().putString(ClipboardPrefs.LAST_SAVED_CLIP_KEY, token).apply()
        }
        val age = System.currentTimeMillis() - timestamp
        val recent = fromChange || (timestamp == 0L && isNew) || age in 0L..120_000L
        val dismissed = !temporary && prefs.getString(ClipboardPrefs.DISMISSED_CLIP_KEY, "") == token
        if (recent && !dismissed && token != offeredClipboardToken && canOffer) {
            offeredClipboardToken = token
            offerQuickPaste(ClipboardQuickPaste(texts.first(), temporary))
        }
        return true
    }

    companion object {
        private const val QUICK_PASTE_TIMEOUT_MS = 15_000L
    }
}
