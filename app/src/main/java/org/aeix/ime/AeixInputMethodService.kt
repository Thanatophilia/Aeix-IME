package org.aeix.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.KeyCharacterMap
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.content.SharedPreferences
import android.content.Intent
import android.content.ClipDescription
import android.content.ClipboardManager
import android.graphics.Point
import android.widget.LinearLayout
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputConnection
import android.view.inputmethod.ExtractedTextRequest
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.ArrayDeque
import java.util.concurrent.Executors

private const val QUICK_PASTE_TIMEOUT_MS = 15_000L

class AeixInputMethodService : InputMethodService() {
    private var keyboard: AeixKeyboardView? = null
    private var spacingPreferences: SharedPreferences? = null
    private var spacingListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var inputModePreferences: SharedPreferences? = null
    private var inputModeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var predictionPreferences: SharedPreferences? = null
    private var predictionListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var topBar: KeyboardTopBar? = null
    private var expandedCandidates: ExpandedCandidateView? = null
    private var inputArea: InputAreaView? = null
    private var preeditPopup: PreeditPopup? = null
    private var inputViewActive = false
    private var candidateMenuBackTracking = false
    private var candidatePageExpanded = false
    private var engine: RimeEngine? = null
    private var engineReady = false
    private var engineError = false
    private var selectingToolSchema = false
    private var chineseMode = false
    private var supportsPredictions = false
    private var terminalEditor = false
    private var languageManuallyOverridden = false
    private var activeEditorIdentity: Pair<String?, Int>? = null
    private var state: RimeState? = null
    @Volatile private var predictionIndex: PredictionSource? = null
    private var predictionContext = ""
    private var predictionCandidates: List<String> = emptyList()
    private var predictionResultFor = ""
    private var predictionRequestedFor: String? = null
    private var predictionGeneration = 0
    private var predictionLoadGeneration = 0
    private var predictionLoadStarted = false
    private var predictionClosed = false
    private var predictionKnownSelection: Int? = null
    private var expectedPredictionSelection: Int? = null
    private val predictionWorker = Executors.newSingleThreadExecutor { task -> Thread(task, "Aeix-Prediction") }
    private var pinyinOptionsRequestedFor: RimeState? = null
    private var inputGeneration = 0
    private var processing = false
    private val main = Handler(Looper.getMainLooper())
    private sealed interface Command {
        data class Key(val action: KeyAction, val text: String) : Command
        data class Select(val displayed: RimeState, val index: Int) : Command
        data class Page(val displayed: RimeState, val next: Boolean) : Command
        data class SelectExpanded(val displayed: RimeState, val index: Int) : Command
        data class SelectPinyin(val displayed: RimeState, val choice: RimePinyinChoice) : Command
        data class LoadCandidates(val displayed: RimeState, val offset: Int, val limit: Int) : Command
        data class SelectPrediction(val context: String, val candidate: String) : Command
        data class InsertText(val text: String) : Command
        data class SelectInputMode(val chinese: Boolean, val schema: String) : Command
        data class EditText(val action: String, val repeat: Boolean = false) : Command
    }
    private val pending = ArrayDeque<Command>()
    private val clipboardHistory by lazy { ClipboardHistory.get(this) }
    private val clipboardHistoryChanged: () -> Unit = { inputArea?.refreshClipboard(clipboardHistory.entries()) }
    private var clipboardSettingsPreferences: SharedPreferences? = null
    private var clipboardSettingsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var clipboardManager: ClipboardManager? = null
    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private val clearQuickPaste = Runnable { topBar?.setClipboardQuickPaste(null) }
    private var clipboardCaptureGeneration = 0
    private var lastClipboardToken = ""
    private var offeredClipboardToken = ""
    private var latestClipboardText: String? = null
    private var passwordEditor = false
    private var editorHasSelection = false
    private var editorSelectionMode = false
    private var editorSelectionEnd = -1

    override fun onCreate() {
        super.onCreate()
        startEngine()
        clipboardHistory.addListener(clipboardHistoryChanged)
        clipboardSettingsPreferences = getSharedPreferences(ClipboardPrefs.FILE, MODE_PRIVATE)
        clipboardSettingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                ClipboardPrefs.AUTO_SAVE_KEY -> {
                    if (!passwordEditor) startClipboardTracking()
                }
                ClipboardPrefs.QUICK_PASTE_KEY -> {
                    if (!ClipboardPrefs.quickPasteEnabled(this)) clearQuickPasteSuggestion()
                    if (!passwordEditor) startClipboardTracking()
                }
                ClipboardPrefs.MAX_ENTRIES_KEY -> {
                    inputArea?.refreshClipboard(clipboardHistory.entries())
                }
            }
        }.also { clipboardSettingsPreferences?.registerOnSharedPreferenceChangeListener(it) }
        inputModePreferences = getSharedPreferences(InputModePrefs.FILE, MODE_PRIVATE)
        inputModeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                InputModePrefs.SCHEMA_KEY -> {
                    updateKeyboardKeyHints()
                    if (!selectingToolSchema) applyInputMode()
                }
                InputModePrefs.FLYPY_HINTS_KEY -> updateKeyboardKeyHints()
            }
        }.also { inputModePreferences?.registerOnSharedPreferenceChangeListener(it) }
        predictionPreferences = getSharedPreferences(PredictionPrefs.FILE, MODE_PRIVATE)
        predictionListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                PredictionPrefs.ENABLED_KEY -> {
                    predictionGeneration++
                    predictionCandidates = emptyList()
                    predictionResultFor = ""
                    predictionRequestedFor = null
                    renderComposition()
                }
                PredictionPrefs.MODEL_KEY -> reloadPredictionIndex()
                PredictionPrefs.PERSONAL_ENABLED_KEY -> {
                    invalidatePredictions()
                    renderComposition()
                }
            }
        }.also { predictionPreferences?.registerOnSharedPreferenceChangeListener(it) }
        loadPredictionIndex()
    }

    private fun updateKeyboardKeyHints() {
        keyboard?.setKeyHintMode(InputModePrefs.getSchema(this), InputModePrefs.getFlypyHintsEnabled(this))
    }

    private fun startEngine() {
        engineReady = false
        engineError = false
        engine?.close()
        engine = RimeEngine(this, InputModePrefs.getSchema(this)) { result ->
            engineReady = result.isSuccess
            engineError = result.isFailure
            result.exceptionOrNull()?.let { Log.e("Aeix-Rime", "Offline engine initialization failed", it) }
            if (engineError) pending.clear()
            renderComposition()
            drain()
        }
    }

    private fun applyInputMode() {
        val activeEngine = engine ?: return
        pending.clear()
        resetComposition()
        engineReady = false
        engineError = false
        activeEngine.selectSchema(InputModePrefs.getSchema(this)) { result ->
            if (engine !== activeEngine) return@selectSchema
            result.fold(
                onSuccess = { updated ->
                    state = updated
                    engineReady = true
                    engineError = false
                },
                onFailure = { error ->
                    Log.e("Aeix-Rime", "Cannot switch pinyin schema", error)
                    state = null
                    engineReady = false
                    engineError = true
                }
            )
            renderComposition()
            drain()
        }
    }

    // Keep the application editor visible in landscape, too.
    override fun onEvaluateFullscreenMode() = false

    override fun onCreateInputView(): View {
        preeditPopup?.close()
        inputArea?.closeKeyPreviewPopup()
        candidatePageExpanded = false
        val view = AeixKeyboardView(this).also {
            keyboard = it
            it.setKeyHintMode(InputModePrefs.getSchema(this), InputModePrefs.getFlypyHintsEnabled(this))
            it.onKey = ::handleKey
            it.onAlternateText = { text ->
                // A selected lowercase letter behaves like its tap and extends Rime input.
                // Symbols (including a literal apostrophe), accents and capitals stay literal.
                if (text.length == 1 && text[0] in 'a'..'z') handleKey(KeyAction.TEXT, text)
                else enqueue(Command.InsertText(text))
            }
            it.onDeleteRepeatingStopped = {
                pending.removeAll { command -> command is Command.Key && command.action == KeyAction.DELETE && command.text == "repeat" }
            }
        }
        val candidates = ExpandedCandidateView(this).also {
            expandedCandidates = it
            it.onSelect = { displayed, index -> enqueue(Command.SelectExpanded(displayed, index)) }
            it.onSelectPrediction = { context, candidate -> enqueue(Command.SelectPrediction(context, candidate)) }
            it.onSelectPinyin = { displayed, choice -> enqueue(Command.SelectPinyin(displayed, choice)) }
            it.onLoadMore = { displayed, offset, limit -> enqueue(Command.LoadCandidates(displayed, offset, limit)) }
            it.onKey = ::handleKey
            it.onDeleteRepeatingStopped = {
                pending.removeAll { command -> command is Command.Key && command.action == KeyAction.DELETE && command.text == "repeat" }
            }
        }
        val tools = KeyboardToolsPanel(this)
        val bar = KeyboardTopBar(this).also {
            topBar = it
            it.onCandidate = { displayed, index -> enqueue(Command.Select(displayed, index)) }
            it.onPrediction = { context, candidate -> enqueue(Command.SelectPrediction(context, candidate)) }
            it.onPage = { displayed, next -> enqueue(Command.Page(displayed, next)) }
            it.onExpandCandidates = {
                val hasRimeCandidates = state?.input?.isNotEmpty() == true && state?.candidates?.isNotEmpty() == true
                val hasPredictions = state?.input.isNullOrEmpty() && chineseMode &&
                    predictionResultFor == predictionContext && predictionCandidates.isNotEmpty()
                if (hasRimeCandidates || hasPredictions) {
                    candidatePageExpanded = true
                    renderComposition()
                }
            }
            it.onCollapseCandidates = {
                candidatePageExpanded = false
                renderComposition()
            }
            it.onTool = ::toggleToolPage
            it.onQuickPaste = { text ->
                dismissQuickPasteSuggestion()
                enqueue(Command.InsertText(text))
            }
            it.onDismissQuickPaste = ::dismissQuickPasteSuggestion
            it.onHideKeyboard = {
                keyboard?.cancelPendingInputEvents()
                expandedCandidates?.cancelPendingInputEvents()
                requestHideSelf(0)
            }
        }
        val inputArea = InputAreaView(this, view, bar, candidates, tools).also { this.inputArea = it }
        tools.onClose = { inputArea.hideTools(); renderComposition() }
        tools.onOpenPage = ::showToolPage
        tools.onSettings = { inputArea.hideTools(); openSettings(KeyboardPreviewActivity::class.java) }
        tools.onLayoutSettings = { inputArea.hideTools(); openSettings(KeyboardLayoutEditorActivity::class.java) }
        tools.onInsertText = { text -> enqueue(Command.InsertText(text)) }
        tools.onChooseMode = { chinese, schema ->
            inputArea.hideTools()
            enqueue(Command.SelectInputMode(chinese, schema))
        }
        tools.onClipboardPin = { clipboardHistory.pin(it) }
        tools.onClipboardDelete = { text ->
            clipboardHistory.delete(text)
            if (text == latestClipboardText) dismissQuickPasteSuggestion()
        }
        tools.onEditorAction = ::handleToolEditorAction
        tools.onRepeatEditorAction = { action -> enqueue(Command.EditText(action, repeat = true)) }
        tools.onEditorRepeatStopped = {
            pending.removeAll { it is Command.EditText && it.repeat }
        }
        tools.onTextEditingClosed = {
            editorSelectionMode = false
            inputArea.setTextSelectionState(false, editorHasSelection)
        }
        preeditPopup = PreeditPopup(inputArea).also {
            it.onRetry = { if (engineError) startEngine() }
            it.setActive(inputViewActive)
        }
        renderComposition()
        val spacing = View(this).apply {
            isClickable = true
            contentDescription = "Keyboard bottom spacing"
            setOnTouchListener { _, _ -> true }
        }
        val prefs = getSharedPreferences(KeyboardLayoutPrefs.FILE, MODE_PRIVATE)
        fun updateSpacing() {
            // Keep the system bottom margin when the user changes only height.
            val params = spacing.layoutParams as? LinearLayout.LayoutParams
                ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0)
            params.height = (BottomSpacingPrefs.get(this) * resources.displayMetrics.density + .5f).toInt()
            spacing.layoutParams = params
        }
        updateSpacing()
        spacingPreferences?.let { old -> spacingListener?.let(old::unregisterOnSharedPreferenceChangeListener) }
        spacingPreferences = prefs
        spacingListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "bottom_spacing_portrait_dp" || key == "bottom_spacing_landscape_dp") updateSpacing()
            if (key == "height_percent_portrait" || key == "height_percent_landscape") inputArea.requestLayout()
            if (key == KeyboardLayoutPrefs.PORTRAIT_KEY || key == KeyboardLayoutPrefs.LANDSCAPE_KEY ||
                key == KeyboardLayoutPrefs.CONTENT_KEY) {
                keyboard?.reloadCustomLayout()
            }
        }.also(prefs::registerOnSharedPreferenceChangeListener)

        return LinearLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFE5E9EF.toInt())
            addView(inputArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(spacing)
            // Android 15 draws IME windows edge to edge. Keep the last key row
            // above the system navigation controls, independently from user spacing.
            var requestedBottom = 0
            var horizontalInsets = BottomSpacingPrefs.Insets(0, 0, 0)
            fun applyNavigationSpacing(root: View) {
                val location = IntArray(2)
                root.getLocationOnScreen(location)
                val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                val displayBottom = if (Build.VERSION.SDK_INT >= 30) {
                    windowManager.currentWindowMetrics.bounds.bottom
                } else {
                    @Suppress("DEPRECATION")
                    Point().also { windowManager.defaultDisplay.getRealSize(it) }.y
                }
                val windowGap = (displayBottom - (location[1] + root.height)).coerceAtLeast(0)
                val bottom = BottomSpacingPrefs.remainingSystemInset(requestedBottom, windowGap, requestedBottom)
                val params = spacing.layoutParams as? LinearLayout.LayoutParams ?: return
                if (params.bottomMargin != bottom) {
                    params.bottomMargin = bottom
                    spacing.layoutParams = params
                }
                if (root.paddingLeft != horizontalInsets.left || root.paddingRight != horizontalInsets.right || root.paddingBottom != 0) {
                    root.setPadding(horizontalInsets.left, 0, horizontalInsets.right, 0)
                }
            }
            val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
                if (isShown) {
                    rootWindowInsets?.let {
                        horizontalInsets = BottomSpacingPrefs.navigationInsets(it, this@AeixInputMethodService)
                        requestedBottom = horizontalInsets.bottom
                    }
                    applyNavigationSpacing(this)
                }
            }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)
                    v.requestApplyInsets()
                }
                override fun onViewDetachedFromWindow(v: View) {
                    v.viewTreeObserver.removeOnGlobalLayoutListener(globalLayoutListener)
                }
            })
            setOnApplyWindowInsetsListener { root, insets ->
                horizontalInsets = BottomSpacingPrefs.navigationInsets(insets, this@AeixInputMethodService)
                requestedBottom = horizontalInsets.bottom
                if (root.isLaidOut) applyNavigationSpacing(root)
                insets
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        candidateMenuBackTracking = false
        inputViewActive = false
        editorHasSelection = false
        editorSelectionMode = false
        editorSelectionEnd = -1
        candidatePageExpanded = false
        preeditPopup?.setActive(false)
        keyboard?.cancelPendingInputEvents()
        expandedCandidates?.cancelPendingInputEvents()
        inputArea?.hideTools(animate = false)
        clipboardCaptureGeneration++
        clearQuickPasteSuggestion()
        if (!ClipboardPrefs.autoSaveEnabled(this)) stopClipboardTracking()
        resetComposition()
        super.onFinishInputView(finishingInput)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && inputArea?.isToolPanelShown == true) {
            candidateMenuBackTracking = false
            event.startTracking()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && inputArea?.isCandidateMenuShown == true) {
            candidateMenuBackTracking = true
            event.startTracking()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && inputArea?.isToolPanelShown == true) {
            if (!event.isCanceled) inputArea?.hideTools()
            renderComposition()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && candidateMenuBackTracking) {
            candidateMenuBackTracking = false
            if (!event.isCanceled) inputArea?.dismissCandidateMenu()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onWindowHidden() {
        inputArea?.hideTools(animate = false)
        clipboardCaptureGeneration++
        clearQuickPasteSuggestion()
        if (!ClipboardPrefs.autoSaveEnabled(this)) stopClipboardTracking()
        candidatePageExpanded = false
        predictionContext = ""
        invalidatePredictions()
        renderComposition(animateCandidatePage = false)
        preeditPopup?.setActive(false)
        super.onWindowHidden()
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        val editorIdentity = attribute.packageName to attribute.fieldId
        val sameRestartedEditor = restarting && activeEditorIdentity == editorIdentity
        keyboard?.setEditorInputType(attribute.inputType, resetPage = !sameRestartedEditor)
        val policy = EditorInputPolicy.from(attribute)
        supportsPredictions = policy.supportsPredictions
        terminalEditor = policy.usesTerminalInput
        passwordEditor = policy.isPassword
        resetComposition()
        editorHasSelection = false
        editorSelectionMode = false
        editorSelectionEnd = -1
        if (!sameRestartedEditor) languageManuallyOverridden = false
        activeEditorIdentity = editorIdentity
        if (passwordEditor) {
            stopClipboardTracking()
            clearQuickPasteSuggestion()
            if (inputArea?.isToolPanelShown == true) showToolPage(KeyboardToolPage.MORE)
        } else if (inputViewActive) {
            startClipboardTracking()
        }
        if (!sameRestartedEditor || !languageManuallyOverridden) {
            chineseMode = policy.initialChineseMode(
                InputLanguagePrefs.isChinese(this),
                InputLanguagePrefs.autoEnglishForAddressFields(this)
            )
        }
        predictionKnownSelection = attribute.initialSelStart.takeIf { it >= 0 }
        expectedPredictionSelection = null
        predictionContext = ""
        invalidatePredictions()
        renderComposition()
    }

    override fun onFinishInput() {
        resetComposition()
        activeEditorIdentity = null
        languageManuallyOverridden = false
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        editorHasSelection = newSelStart >= 0 && newSelEnd >= 0 && newSelStart != newSelEnd
        editorSelectionEnd = newSelEnd.takeIf { it >= 0 } ?: -1
        inputArea?.setTextSelectionState(editorSelectionMode, editorHasSelection)
        if (state?.input?.isNotEmpty() == true && candidatesStart >= 0 &&
            (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) resetComposition()
        if (state?.input.isNullOrEmpty() && predictionContext.isNotEmpty()) {
            val expected = expectedPredictionSelection ?: predictionKnownSelection
            if (expected != null && (newSelStart != expected || newSelEnd != expected)) {
                // Batch-edit notifications can arrive after a newer commit. Compare the editor's
                // current caret before treating an older callback as an actual cursor move.
                if (currentCaret(currentInputConnection) != expected) {
                    predictionContext = ""
                    invalidatePredictions()
                    renderComposition()
                }
            }
        }
        predictionKnownSelection = newSelStart.takeIf { it >= 0 }

    }

    private fun resetComposition() {
        inputGeneration++
        pending.clear()
        processing = false
        candidatePageExpanded = false
        state = null
        predictionContext = ""
        predictionKnownSelection = null
        expectedPredictionSelection = null
        invalidatePredictions()
        if (!terminalEditor) currentInputConnection?.finishComposingText()
        engine?.clear { }
        renderComposition(animateCandidatePage = false)
    }

    override fun onDestroy() {
        clipboardCaptureGeneration++
        clearQuickPasteSuggestion()
        stopClipboardTracking()
        clipboardHistory.removeListener(clipboardHistoryChanged)
        inputArea?.showCandidates(false, animate = false) { expandedCandidates?.render(null) }
        spacingPreferences?.let { prefs -> spacingListener?.let(prefs::unregisterOnSharedPreferenceChangeListener) }
        spacingPreferences = null
        spacingListener = null
        clipboardSettingsPreferences?.let { prefs -> clipboardSettingsListener?.let(prefs::unregisterOnSharedPreferenceChangeListener) }
        clipboardSettingsPreferences = null
        clipboardSettingsListener = null
        inputModePreferences?.let { prefs -> inputModeListener?.let(prefs::unregisterOnSharedPreferenceChangeListener) }
        predictionPreferences?.let { prefs -> predictionListener?.let(prefs::unregisterOnSharedPreferenceChangeListener) }
        predictionClosed = true
        predictionLoadGeneration++
        invalidatePredictions()
        predictionWorker.execute {
            runCatching { PersonalPredictionStore.flush(applicationContext) }
                .onFailure { Log.e("Aeix-Prediction", "Cannot flush personal prediction data", it) }
        }
        predictionWorker.shutdown()
        inputModePreferences = null
        inputModeListener = null
        inputGeneration++
        pending.clear()
        preeditPopup?.close()
        preeditPopup = null
        inputArea?.closeKeyPreviewPopup()
        engine?.close()
        engine = null
        keyboard = null
        expandedCandidates = null
        topBar = null
        inputArea = null
        super.onDestroy()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inputViewActive = true
        if (passwordEditor) {
            clearQuickPasteSuggestion()
        } else {
            startClipboardTracking()
            schedulePrimaryClipboardCapture()
        }
        preeditPopup?.setActive(true)
        val label = if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "↵" else when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "搜索"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_SEND -> "发送"
            EditorInfo.IME_ACTION_NEXT -> "下一项"
            EditorInfo.IME_ACTION_DONE -> "完成"
            else -> "↵"
        }
        keyboard?.resetForEditor(label, info.inputType)
        renderComposition()
    }

    private fun handleKey(action: KeyAction, text: String) {
        if (action == KeyAction.LANGUAGE && text == "picker") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            return
        }
        if (action == KeyAction.DELETE && text == "repeat" &&
            pending.any { it is Command.Key && it.action == KeyAction.DELETE && it.text == "repeat" }) return
        enqueue(Command.Key(action, text))
    }

    private fun toggleToolPage(page: KeyboardToolPage) {
        val area = inputArea ?: return
        if (area.isShowingToolPage(page)) {
            area.hideTools()
            renderComposition()
        } else showToolPage(page)
    }

    private fun showToolPage(page: KeyboardToolPage) {
        if (chineseMode && !state?.input.isNullOrEmpty()) return
        if (page == KeyboardToolPage.CLIPBOARD && !passwordEditor) schedulePrimaryClipboardCapture()
        val safePage = if (passwordEditor && page in setOf(KeyboardToolPage.CLIPBOARD, KeyboardToolPage.TEXT_EDIT)) {
            KeyboardToolPage.MORE
        } else page
        inputArea?.showTools(safePage, clipboardHistory.entries(), chineseMode,
            InputModePrefs.getSchema(this), passwordEditor)
    }

    private fun openSettings(activity: Class<*>) {
        startActivity(Intent(this, activity).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    private fun startClipboardTracking() {
        if (passwordEditor) return
        val shouldTrack = ClipboardPrefs.autoSaveEnabled(this) ||
            (inputViewActive && ClipboardPrefs.quickPasteEnabled(this))
        if (!shouldTrack) { stopClipboardTracking(); return }
        val manager = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager = manager
        if (clipboardListener == null) {
            clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
                if (Looper.myLooper() == Looper.getMainLooper()) capturePrimaryClipboard(fromChange = true)
                else main.post { capturePrimaryClipboard(fromChange = true) }
            }.also(manager::addPrimaryClipChangedListener)
        }
        if (inputViewActive) schedulePrimaryClipboardCapture()
    }

    private fun stopClipboardTracking() {
        clipboardListener?.let { listener -> clipboardManager?.removePrimaryClipChangedListener(listener) }
        clipboardListener = null
        clipboardManager = null
    }

    override fun onWindowShown() {
        super.onWindowShown()
        if (inputViewActive && !passwordEditor) schedulePrimaryClipboardCapture()
    }

    private fun schedulePrimaryClipboardCapture() {
        val generation = ++clipboardCaptureGeneration
        fun attempt(number: Int) {
            main.postDelayed({
                if (generation != clipboardCaptureGeneration || !inputViewActive || passwordEditor) return@postDelayed
                // Retry only failed reads; successful reads must not resurrect deleted clips.
                if (!capturePrimaryClipboard() && number < 4) attempt(number + 1)
            }, if (number == 0) 0L else 250L)
        }
        attempt(0)
    }

    private fun clearQuickPasteSuggestion() {
        main.removeCallbacks(clearQuickPaste)
        topBar?.setClipboardQuickPaste(null)
    }

    private fun dismissQuickPasteSuggestion() {
        getSharedPreferences(ClipboardPrefs.FILE, MODE_PRIVATE).edit()
            .putString(ClipboardPrefs.DISMISSED_CLIP_KEY, lastClipboardToken).apply()
        clearQuickPasteSuggestion()
    }

    private fun offerQuickPaste(text: String) {
        if (passwordEditor || !inputViewActive || !ClipboardPrefs.quickPasteEnabled(this) || text.isBlank()) return
        main.removeCallbacks(clearQuickPaste)
        topBar?.setClipboardQuickPaste(text)
        main.postDelayed(clearQuickPaste, QUICK_PASTE_TIMEOUT_MS)
    }

    private fun capturePrimaryClipboard(fromChange: Boolean = false): Boolean {
        if (passwordEditor) return true
        val manager = clipboardManager ?: (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
        val clip = runCatching { manager.primaryClip }.getOrNull() ?: run {
            clearQuickPasteSuggestion()
            return false
        }
        if (Build.VERSION.SDK_INT >= 24 &&
            clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) {
            clearQuickPasteSuggestion()
            return true
        }
        val plainText = clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        val texts = (0 until clip.itemCount).mapNotNull { index ->
            val item = clip.getItemAt(index)
            runCatching { (item.text ?: if (plainText) item.coerceToText(this) else null)?.toString() }
                .getOrNull()?.takeIf { it.isNotBlank() && it.length <= SessionClipboard.MAX_TEXT_LENGTH }
        }.distinct()
        if (texts.isEmpty()) { clearQuickPasteSuggestion(); return true }
        val timestamp = if (Build.VERSION.SDK_INT >= 28) clip.description.timestamp else 0L
        val token = ClipboardCaptureToken.create(texts, timestamp)
        val isNew = token != lastClipboardToken || (fromChange && Build.VERSION.SDK_INT < 28)
        lastClipboardToken = token
        latestClipboardText = texts.first()
        val prefs = getSharedPreferences(ClipboardPrefs.FILE, MODE_PRIVATE)
        if (ClipboardPrefs.autoSaveEnabled(this) &&
            (token != prefs.getString(ClipboardPrefs.LAST_SAVED_CLIP_KEY, "") || (fromChange && Build.VERSION.SDK_INT < 28))) {
            texts.asReversed().forEach { text ->
                clipboardHistory.add(text, timestamp.takeIf { it > 0 } ?: System.currentTimeMillis())
            }
            prefs.edit().putString(ClipboardPrefs.LAST_SAVED_CLIP_KEY, token).apply()
        }
        val age = System.currentTimeMillis() - timestamp
        val recent = fromChange || (timestamp == 0L && isNew) || age in 0L..120_000L
        val dismissed = prefs.getString(ClipboardPrefs.DISMISSED_CLIP_KEY, "") == token
        if (recent && !dismissed && token != offeredClipboardToken && inputViewActive && ClipboardPrefs.quickPasteEnabled(this)) {
            offeredClipboardToken = token
            offerQuickPaste(texts.first())
        }
        return true
    }

    private fun handleToolEditorAction(action: String) {
        when (action) {
            "clear_clipboard" -> {
                dismissQuickPasteSuggestion()
                clipboardHistory.clear()
            }
            "clipboard_settings" -> openSettings(ClipboardSettingsActivity::class.java)
            else -> enqueue(Command.EditText(action))
        }
    }

    private fun switchToolInputMode(chinese: Boolean, schema: String) {
        languageManuallyOverridden = true
        chineseMode = chinese
        candidatePageExpanded = false
        predictionContext = ""
        invalidatePredictions()
        InputLanguagePrefs.setChinese(this, chineseMode)
        if (schema in setOf(InputModePrefs.FULL_PINYIN_SCHEMA, InputModePrefs.FLYPY_SCHEMA) &&
            InputModePrefs.getSchema(this) != schema) {
            selectingToolSchema = true
            try { InputModePrefs.setSchema(this, schema) }
            finally { selectingToolSchema = false }
            val activeEngine = engine
            if (activeEngine != null) {
                engineReady = false
                activeEngine.selectSchema(schema) { result ->
                    if (engine !== activeEngine) return@selectSchema
                    result.fold(
                        onSuccess = { updated -> state = updated; engineReady = true; engineError = false },
                        onFailure = { error ->
                            Log.e("Aeix-Rime", "Cannot switch pinyin schema from the input tools", error)
                            state = null
                            engineReady = false
                            engineError = true
                            pending.clear()
                        }
                    )
                    renderComposition()
                    drain()
                }
            } else applyInputMode()
        }
        renderComposition()
    }

    private fun enqueue(command: Command) {
        if (command is Command.InsertText || command is Command.EditText || command is Command.SelectInputMode) {
            predictionContext = ""
            invalidatePredictions()
        }
        if (command is Command.Key && command.action != KeyAction.SHIFT) {
            invalidatePredictions()
            val committedDelete = command.action == KeyAction.DELETE && state?.input.isNullOrEmpty()
            if (committedDelete || command.action in setOf(
                    KeyAction.ENTER, KeyAction.SYMBOLS, KeyAction.ALPHABET, KeyAction.LANGUAGE
                )) {
                predictionContext = ""
            }
        }
        pending.addLast(command)
        if (command is Command.Key && command.action != KeyAction.SHIFT) renderComposition()
        drain()
    }

    private fun renderComposition(animateCandidatePage: Boolean = true) {
        keyboard?.setChineseMode(chineseMode)
        val status = when {
            !chineseMode -> ""
            engineError -> "中文输入准备失败，点此重试"
            !engineReady -> "正在准备离线词库…"
            else -> ""
        }
        val displayedState = state.takeIf { chineseMode }
        val composingState = displayedState?.takeIf { it.input.isNotEmpty() || it.candidates.isNotEmpty() }
        val predictionAvailable = inputViewActive && !predictionClosed && !processing && pending.isEmpty() &&
            chineseMode && supportsPredictions && PredictionPrefs.isEnabled(this) &&
            displayedState?.input.isNullOrEmpty()
        val availablePredictions = if (predictionAvailable && predictionResultFor == predictionContext) {
            predictionCandidates
        } else {
            emptyList()
        }
        if (!displayedState?.input.isNullOrEmpty()) inputArea?.hideTools(animate = false)
        val rimePageAvailable = composingState?.candidates?.isNotEmpty() == true
        val predictionPageAvailable = composingState == null && availablePredictions.isNotEmpty()
        if (candidatePageExpanded && !rimePageAvailable && !predictionPageAvailable) candidatePageExpanded = false
        preeditPopup?.render(
            displayedState?.preedit?.ifEmpty { displayedState.input }.orEmpty().replace("'", ""),
            status,
            engineError
        )
        if (candidatePageExpanded && rimePageAvailable && composingState != null) {
            expandedCandidates?.render(composingState)
            requestPinyinChoices(composingState)
        } else if (candidatePageExpanded && predictionPageAvailable) {
            pinyinOptionsRequestedFor = null
            expandedCandidates?.renderPredictions(predictionContext, availablePredictions)
        } else {
            pinyinOptionsRequestedFor = null
        }
        if (predictionAvailable) requestPredictions()
        else invalidatePredictions()
        inputArea?.showCandidates(candidatePageExpanded, animateCandidatePage) {
            expandedCandidates?.render(null)
        }
        topBar?.render(
            displayedState,
            candidatePageExpanded,
            availablePredictions,
            predictionContext,
            sensitiveToolsAllowed = !passwordEditor
        )
    }

    private fun loadPredictionIndex() {
        if (predictionLoadStarted) return
        predictionLoadStarted = true
        if (!PredictionPrefs.isIndexAvailable(this)) return
        val generation = ++predictionLoadGeneration
        predictionWorker.execute {
            val loaded = runCatching { PredictionModelStore.openIndex(applicationContext) }
            main.post {
                if (predictionClosed || generation != predictionLoadGeneration) return@post
                loaded.fold(
                    onSuccess = { predictionIndex = it; renderComposition() },
                    onFailure = { Log.e("Aeix-Prediction", "Cannot open offline prediction index", it) }
                )
            }
        }
    }

    private fun reloadPredictionIndex() {
        predictionLoadStarted = false
        predictionIndex = null
        predictionLoadGeneration++
        invalidatePredictions()
        loadPredictionIndex()
        renderComposition()
    }

    private fun requestPredictions() {
        if (predictionContext.isEmpty()) {
            predictionGeneration++
            predictionRequestedFor = null
            predictionCandidates = emptyList()
            predictionResultFor = ""
            return
        }
        if (predictionResultFor == predictionContext || predictionRequestedFor == predictionContext) return
        val index = predictionIndex ?: run {
            loadPredictionIndex()
            return
        }
        val context = predictionContext
        val generation = ++predictionGeneration
        predictionRequestedFor = context
        predictionWorker.execute {
            val result = runCatching {
                val base = index.nextCandidates(context)
                val personal = if (PredictionPrefs.isPersonalEnabled(applicationContext)) {
                    runCatching { PersonalPredictionStore.candidates(applicationContext, context) }
                        .onFailure { Log.e("Aeix-Prediction", "Cannot read personal predictions", it) }
                        .getOrDefault(emptyList())
                } else emptyList()
                mergePredictionCandidates(personal, base)
            }
            main.post {
                if (predictionClosed || generation != predictionGeneration || context != predictionContext ||
                    !inputViewActive || processing || pending.isNotEmpty() ||
                    !PredictionPrefs.isEnabled(this) || !chineseMode || !supportsPredictions ||
                    !state?.input.isNullOrEmpty()) return@post
                predictionRequestedFor = null
                result.fold(
                    onSuccess = { candidates ->
                        predictionCandidates = candidates
                        predictionResultFor = context
                        renderComposition()
                    },
                    onFailure = {
                        predictionCandidates = emptyList()
                        predictionResultFor = context
                        Log.e("Aeix-Prediction", "Cannot query offline predictions", it)
                        renderComposition()
                    }
                )
            }
        }
    }

    private fun invalidatePredictions() {
        predictionGeneration++
        predictionRequestedFor = null
        predictionCandidates = emptyList()
        predictionResultFor = ""
    }

    private fun recordCommittedText(text: CharSequence) {
        if (text.isEmpty() || !supportsPredictions) return
        val previousContext = predictionContext
        if (!passwordEditor && chineseMode && PredictionPrefs.isEnabled(this) &&
            PredictionPrefs.isPersonalEnabled(this)) {
            val committed = text.toString()
            val appContext = applicationContext
            predictionWorker.execute {
                runCatching { PersonalPredictionStore.record(appContext, previousContext, committed) }
                    .onFailure { Log.e("Aeix-Prediction", "Cannot record personal prediction data", it) }
            }
        }
        predictionContext = PredictionContext.append(predictionContext, text)
        val caret = currentCaret(currentInputConnection)
        predictionKnownSelection = caret
        expectedPredictionSelection = caret
        invalidatePredictions()
    }

    private fun currentCaret(connection: InputConnection?): Int? {
        val text = connection?.getExtractedText(ExtractedTextRequest(), 0) ?: return null
        if (text.selectionStart < 0 || text.selectionStart != text.selectionEnd) return null
        return text.startOffset + text.selectionStart
    }

    private fun requestPinyinChoices(displayed: RimeState) {
        if (!engineReady || pinyinOptionsRequestedFor === displayed) return
        pinyinOptionsRequestedFor = displayed
        val generation = inputGeneration
        engine?.pinyinChoices { result ->
            if (generation != inputGeneration || !candidatePageExpanded || displayed !== state) return@pinyinChoices
            result.fold(
                onSuccess = { expandedCandidates?.setPinyinChoices(displayed, it) },
                onFailure = { Log.e("Aeix-Rime", "Cannot read pinyin choices", it) }
            )
        }
    }

    /** Process one command at a time; stale callbacks cannot write into a new editor. */
    private fun drain() {
        if (processing || pending.isEmpty()) return
        val command = pending.peekFirst()
        if (chineseMode && !engineReady && !(command is Command.Key && command.action == KeyAction.LANGUAGE) &&
            command !is Command.SelectPrediction && command !is Command.InsertText &&
            command !is Command.EditText && command !is Command.SelectInputMode) {
            if (engineError) pending.clear()
            return
        }
        val connection = currentInputConnection ?: run { pending.clear(); return }
        pending.removeFirst()
        processing = true
        val generation = inputGeneration
        fun complete() {
            if (generation != inputGeneration) return
            processing = false
            renderComposition()
            main.post { drain() }
        }
        fun accept(result: Result<RimeState>, after: (RimeState) -> Unit = {}) {
            if (generation != inputGeneration) return
            result.fold(onSuccess = { updated ->
                applyState(connection, updated)
                after(updated)
            }, onFailure = { error ->
                Log.e("Aeix-Rime", "Input processing failed", error)
                connection.finishComposingText()
                state = null
                engineReady = false
                engineError = true
                pending.clear()
                predictionContext = ""
                invalidatePredictions()
                renderComposition()
            })
            complete()
        }
        fun literal(text: String, rememberSymbol: Boolean = false) {
            fun committed() {
                recordCommittedText(text)
                if (rememberSymbol && !passwordEditor) {
                    KeyboardPagePrefs.rememberSymbol(this@AeixInputMethodService, text)
                    keyboard?.refreshRecentSymbols()
                }
            }
            if (chineseMode && state?.input?.isNotEmpty() == true) {
                engine!!.finish(true) { result -> accept(result) {
                    if (connection.commitText(text, 1)) committed()
                } }
            } else {
                if (connection.commitText(text, 1)) committed()
                renderComposition()
                complete()
            }
        }
        when (command) {
            is Command.SelectInputMode -> {
                if (chineseMode && state?.input?.isNotEmpty() == true) {
                    engine!!.finish(false) { result -> accept(result) {
                        switchToolInputMode(command.chinese, command.schema)
                    } }
                } else {
                    switchToolInputMode(command.chinese, command.schema)
                    complete()
                }
            }
            is Command.EditText -> {
                fun edit() {
                    predictionContext = ""
                    invalidatePredictions()
                    when (command.action) {
                        "select_all" -> {
                            editorSelectionMode = true
                            connection.performContextMenuAction(android.R.id.selectAll)
                        }
                        "copy", "cut" -> {
                            editorSelectionMode = false
                            connection.performContextMenuAction(if (command.action == "copy") android.R.id.copy else android.R.id.cut)
                            main.post { capturePrimaryClipboard(fromChange = true) }
                        }
                        "paste" -> {
                            editorSelectionMode = false
                            connection.performContextMenuAction(android.R.id.paste)
                        }
                        "selection_toggle" -> {
                            val currentSelection = connection.getSelectedText(0)
                            val extracted = connection.getExtractedText(ExtractedTextRequest(), 0)
                            val currentSelectionStart = extracted?.selectionStart ?: -1
                            val currentSelectionEnd = extracted?.selectionEnd ?: -1
                            val hasSelectionNow = if (currentSelectionStart >= 0 && currentSelectionEnd >= 0) {
                                currentSelectionStart != currentSelectionEnd
                            } else currentSelection?.isNotEmpty() ?: editorHasSelection
                            editorHasSelection = hasSelectionNow
                            if (hasSelectionNow) {
                                editorSelectionMode = false
                                if (editorSelectionEnd >= 0) connection.setSelection(editorSelectionEnd, editorSelectionEnd)
                            } else {
                                editorSelectionMode = !editorSelectionMode
                            }
                        }
                        "cursor_up" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_UP, editorSelectionMode)
                        "cursor_down" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_DOWN, editorSelectionMode)
                        "cursor_left" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_LEFT, editorSelectionMode)
                        "cursor_right" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_RIGHT, editorSelectionMode)
                        "cursor_home" -> sendEditorKey(connection, KeyEvent.KEYCODE_MOVE_HOME, editorSelectionMode, control = true)
                        "cursor_end" -> sendEditorKey(connection, KeyEvent.KEYCODE_MOVE_END, editorSelectionMode, control = true)
                        "cursor_line_home" -> sendEditorKey(connection, KeyEvent.KEYCODE_MOVE_HOME, editorSelectionMode)
                        "cursor_line_end" -> sendEditorKey(connection, KeyEvent.KEYCODE_MOVE_END, editorSelectionMode)
                        "delete_backward" -> deleteCommittedText(connection)
                        "delete_forward" -> {
                            if (terminalEditor) sendEditorKey(connection, KeyEvent.KEYCODE_FORWARD_DEL, extendSelection = false)
                            else if (!connection.getSelectedText(0).isNullOrEmpty()) connection.commitText("", 1)
                            else if (Build.VERSION.SDK_INT >= 24) connection.deleteSurroundingTextInCodePoints(0, 1)
                            else sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
                        }
                        "input_method_picker" -> {
                            inputArea?.hideTools()
                            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                        }
                    }
                    inputArea?.setTextSelectionState(editorSelectionMode, editorHasSelection)
                }
                if (command.action == "input_method_picker" && chineseMode && state?.input?.isNotEmpty() == true) {
                    engine!!.finish(true) { result -> accept(result) { edit() } }
                } else if (command.action == "input_method_picker") {
                    edit()
                    complete()
                } else if (chineseMode && state?.input?.isNotEmpty() == true) {
                    engine!!.finish(true) { result -> accept(result) { edit() } }
                } else { edit(); complete() }
            }
            is Command.InsertText -> {
                if (command.text.isEmpty()) complete()
                else if (chineseMode && state?.input?.isNotEmpty() == true) {
                    engine!!.finish(true) { result ->
                        accept(result) {
                            if (connection.commitText(command.text, 1)) recordCommittedText(command.text)
                        }
                    }
                } else {
                    if (connection.commitText(command.text, 1)) recordCommittedText(command.text)
                    complete()
                }
            }
            is Command.Select -> {
                if (command.displayed !== state) complete()
                else engine!!.select(command.index) { accept(it) }
            }
            is Command.Page -> {
                if (command.displayed !== state) complete()
                else engine!!.key(if (command.next) RimeEngine.PAGE_DOWN else RimeEngine.PAGE_UP) { accept(it) }
            }
            is Command.SelectExpanded -> {
                if (command.displayed !== state) complete()
                else engine!!.selectCandidate(command.index) { accept(it) }
            }
            is Command.SelectPinyin -> {
                if (command.displayed !== state) complete()
                else engine!!.selectPinyinChoice(command.displayed.input, command.choice) { accept(it) }
            }
            is Command.SelectPrediction -> {
                if (!inputViewActive || !chineseMode || !supportsPredictions ||
                    !PredictionPrefs.isEnabled(this) || command.context != predictionContext ||
                    predictionResultFor != command.context || command.candidate !in predictionCandidates ||
                    state?.input?.isNotEmpty() == true) {
                    complete()
                } else {
                    if (connection.commitText(command.candidate, 1)) recordCommittedText(command.candidate)
                    candidatePageExpanded = false
                    renderComposition()
                    complete()
                }
            }
            is Command.LoadCandidates -> {
                if (command.displayed !== state || !candidatePageExpanded) complete()
                else engine!!.candidateBatch(command.offset, command.limit) { result ->
                    if (generation != inputGeneration) return@candidateBatch
                    if (command.displayed === state && candidatePageExpanded) {
                        result.fold(
                            onSuccess = { expandedCandidates?.append(command.displayed, command.offset, it) },
                            onFailure = {
                                Log.e("Aeix-Rime", "Cannot load expanded candidates", it)
                                expandedCandidates?.loadFailed(command.displayed)
                            }
                        )
                    }
                    complete()
                }
            }
            is Command.Key -> when (command.action) {
                KeyAction.LANGUAGE -> {
                    if (chineseMode && state?.input?.isNotEmpty() == true) {
                        engine!!.finish(false) { result -> accept(result) { switchLanguage() } }
                    } else { switchLanguage(); complete() }
                }
                KeyAction.TEXT -> {
                    if (chineseMode && command.text.length == 1 && (command.text[0] in 'a'..'z' || command.text == "'")) {
                        engine!!.key(command.text[0].code) { result ->
                            accept(result) { updated ->
                                if (!updated.consumed && connection.commitText(command.text, 1)) {
                                    recordCommittedText(command.text)
                                }
                            }
                        }
                    } else literal(command.text)
                }
                KeyAction.LITERAL -> literal(command.text)
                KeyAction.SYMBOL_TEXT -> literal(command.text, rememberSymbol = true)
                KeyAction.SPACE -> {
                    if (chineseMode && state?.input?.isNotEmpty() == true) {
                        engine!!.key(' '.code) { result -> accept(result) }
                    } else literal(" ")
                }
                KeyAction.COMMA -> literal(if (chineseMode) "，" else ",")
                KeyAction.PERIOD -> literal(if (chineseMode) "。" else ".")
                KeyAction.DELETE -> {
                    if (chineseMode && state?.input?.isNotEmpty() == true) {
                        engine!!.key(RimeEngine.BACKSPACE) { accept(it) }
                    } else {
                        predictionContext = ""
                        invalidatePredictions()
                        deleteCommittedText(connection)
                        complete()
                    }
                }
                KeyAction.ENTER -> {
                    if (chineseMode && state?.input?.isNotEmpty() == true) engine!!.finish(false) { accept(it) }
                    else { if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER); complete() }
                }
                KeyAction.SYMBOLS, KeyAction.ALPHABET -> {
                    if (chineseMode && state?.input?.isNotEmpty() == true) engine!!.finish(true) { result ->
                        accept(result) {
                            predictionContext = ""
                            invalidatePredictions()
                        }
                    }
                    else complete()
                }
                else -> complete()
            }
        }
    }

    private fun switchLanguage() {
        languageManuallyOverridden = true
        chineseMode = !chineseMode
        candidatePageExpanded = false
        predictionContext = ""
        invalidatePredictions()
        InputLanguagePrefs.setChinese(this, chineseMode)
        renderComposition()
    }

    private fun applyState(connection: InputConnection, updated: RimeState) {
        val wasComposing = state?.input?.isNotEmpty() == true
        state = updated
        var committed = false
        connection.beginBatchEdit()
        try {
            if (updated.commit.isNotEmpty()) {
                committed = connection.commitText(updated.commit, 1)
            }
            val composingText = updated.displayInput
            if (!terminalEditor) {
                val showPinyinInEditor = InputLanguagePrefs.showPinyinInEditor(this)
                // TYPE_NULL terminal editors usually accept committed text but do not implement
                // the composing-text protocol used by ordinary text fields.
                if (composingText.isNotEmpty() && showPinyinInEditor) connection.setComposingText(composingText, 1)
                else {
                    if ((wasComposing && updated.commit.isEmpty()) || composingText.isNotEmpty()) {
                        connection.setComposingText("", 1)
                    }
                    connection.finishComposingText()
                }
            }
        } finally { connection.endBatchEdit() }
        if (updated.commit.isNotEmpty()) {
            if (committed) recordCommittedText(updated.commit)
            else {
                predictionContext = ""
                invalidatePredictions()
            }
        }
        renderComposition()
    }

    private fun deleteCommittedText(connection: InputConnection) {
        if (terminalEditor) {
            sendEditorKey(connection, KeyEvent.KEYCODE_DEL, extendSelection = false)
            return
        }
        if (!connection.getSelectedText(0).isNullOrEmpty()) {
            connection.commitText("", 1)
        } else if (Build.VERSION.SDK_INT >= 24) {
            connection.deleteSurroundingTextInCodePoints(1, 0)
        } else {
            val before = connection.getTextBeforeCursor(2, 0)
            val count = if (before != null && before.length == 2 && Character.isSurrogatePair(before[0], before[1])) 2 else 1
            connection.deleteSurroundingText(count, 0)
        }
    }

    private fun sendEditorKey(connection: InputConnection, keyCode: Int, extendSelection: Boolean, control: Boolean = false) {
        val downTime = android.os.SystemClock.uptimeMillis()
        val modifiers = (if (extendSelection) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0) or
            (if (control) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0)
        fun send(action: Int, code: Int, meta: Int = 0) {
            connection.sendKeyEvent(KeyEvent(downTime, android.os.SystemClock.uptimeMillis(), action,
                code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE))
        }
        // Android's text movement reads Shift from the editor's meta-key state.
        // The flag on an arrow event alone cannot enable selection in EditText.
        if (control) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT)
        if (extendSelection) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT)
        try {
            send(KeyEvent.ACTION_DOWN, keyCode, modifiers)
            send(KeyEvent.ACTION_UP, keyCode, modifiers)
        } finally {
            if (extendSelection) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT)
            if (control) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT)
        }
    }
}
