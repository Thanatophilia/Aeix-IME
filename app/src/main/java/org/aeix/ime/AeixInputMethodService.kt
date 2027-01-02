package org.aeix.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.content.SharedPreferences
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Point
import android.widget.LinearLayout
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputConnection
import android.view.inputmethod.ExtractedTextRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.ArrayDeque

private const val MAX_COMPOSITION_BATCH = 8

class AeixInputMethodService : InputMethodService() {
    private var keyboard: AeixKeyboardView? = null
    private var spacingPreferences: SharedPreferences? = null
    private var spacingListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var inputModePreferences: SharedPreferences? = null
    private var inputModeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var topBar: KeyboardTopBar? = null
    private var expandedCandidates: ExpandedCandidateView? = null
    private var inputArea: InputAreaView? = null
    private var preeditPopup: PreeditPopup? = null
    private var inputViewActive = false
    private var inputThemeDark: Boolean? = null
    private var appearancePreferences: SharedPreferences? = null
    private var appearanceListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var candidateMenuBackTracking = false
    private var candidatePageExpanded = false
    private var dismissingPredictionsOnDeletePress = false
    private var engine: RimeEngine? = null
    private var engineReady = false
    private var engineError = false
    private var selectingToolSchema = false
    private var chineseMode = false
    private var supportsPredictions = false
    private var supportsPersonalPredictions = false
    private var allowsRimeUserDictionary = false
    private var terminalEditor = false
    private var languageManuallyOverridden = false
    private var keepLetterOnRestart = false
    private var activeEditorIdentity: Pair<String?, Int>? = null
    private var activeEditorLanguageKey: String? = null
    private var state: RimeState? = null
    private var pinyinOptionsRequestedFor: RimeState? = null
    private var inputGeneration = 0
    private var processing = false
    private val main = Handler(Looper.getMainLooper())
    private sealed interface Command {
        data class Key(
            val action: KeyAction,
            val text: String,
            val dismissPredictions: Boolean = false
        ) : Command
        data class Select(val displayed: RimeState, val index: Int) : Command
        data class SelectExpanded(val displayed: RimeState, val index: Int) : Command
        data class SelectPinyin(val displayed: RimeState, val choice: RimePinyinChoice) : Command
        data class LoadCandidates(val displayed: RimeState, val offset: Int, val limit: Int) : Command
        data class SelectPrediction(val context: String, val candidate: String) : Command
        data class InsertText(val text: String, val pairPunctuation: Boolean = false) : Command
        data class SelectInputMode(val chinese: Boolean, val schema: String) : Command
        data class EditText(val action: String, val repeat: Boolean = false) : Command
    }
    private val pending = ArrayDeque<Command>()
    private val resumeCommands = Runnable { drain() }
    // Optional in-process instrumentation. No key, editor or candidate data leaves this service.
    internal var timingObserver: InputTimingObserver? = null
    internal val preeditWindowShows get() = preeditPopup?.windowShows ?: 0
    private var passwordEditor = false
    private var editorHasSelection = false
    private var editorSelectionMode = false
    private var editorSelectionEnd = -1
    private var deleteSelection: DeleteSelection? = null
    private val editorActions by lazy { EditorActions(PairedPunctuationPrefs(this)) }

    private var predictionKnownSelection: Int? = null
    private var expectedPredictionSelection: Int? = null
    private val predictions by lazy {
        PredictionController(this, ::predictionsAvailable,
            { supportsPersonalPredictions && !passwordEditor && chineseMode },
            { renderComposition() })
    }
    private val clipboard by lazy {
        ClipboardController(this,
            { topBar?.setClipboardQuickPaste(it) },
            { inputArea?.refreshClipboard(it) })
    }

    override fun onCreate() {
        val dark = ThemePrefs.isDark(this)
        AeixUi.setDark(dark)
        super.onCreate()
        appearancePreferences = getSharedPreferences(ThemePrefs.FILE, MODE_PRIVATE)
        appearanceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == ThemePrefs.MODE_KEY) refreshTheme()
        }.also { appearancePreferences?.registerOnSharedPreferenceChangeListener(it) }
        startEngine()
        clipboard.refresh()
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
        predictions.load()
    }

    private fun updateKeyboardKeyHints() {
        keyboard?.setKeyHintMode(InputModePrefs.getSchema(this), InputModePrefs.getFlypyHintsEnabled(this))
    }

    private fun startEngine() {
        engineReady = false
        engineError = false
        engine?.close()
        engine = RimeEngine(this, userDictionaryAllowed = { allowsRimeUserDictionary }) { result ->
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
        val generation = inputGeneration
        activeEngine.selectSchema(InputModePrefs.getSchema(this)) { result ->
            if (engine !== activeEngine) return@selectSchema
            result.fold(
                onSuccess = { updated ->
                    if (generation == inputGeneration) state = updated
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

    private fun applyTheme(configuration: Configuration = resources.configuration): Boolean {
        val dark = ThemePrefs.isDark(this, configuration)
        AeixUi.setDark(dark)
        return dark
    }

    private fun refreshTheme() {
        val dark = applyTheme()
        if (inputThemeDark != null && inputThemeDark != dark) {
            keyboard?.cancelPendingInputEvents()
            expandedCandidates?.cancelPendingInputEvents()
            setInputView(onCreateInputView())
            currentInputEditorInfo?.let { configureKeyboardForEditor(it) }
            renderComposition(animateCandidatePage = false)
        }
        window?.window?.let(AeixUi::window)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        applyTheme(newConfig)
        super.onConfigurationChanged(newConfig)
        refreshTheme()
    }

    override fun onCreateInputView(): View {
        val dark = applyTheme()
        inputThemeDark = dark
        val viewContext = ContextThemeWrapper(this, ThemePrefs.style(dark))
        window?.window?.let(AeixUi::window)
        preeditPopup?.close()
        inputArea?.closeKeyPreviewPopup()
        candidatePageExpanded = false
        val view = AeixKeyboardView(viewContext).also {
            keyboard = it
            it.setKeyHintMode(InputModePrefs.getSchema(this), InputModePrefs.getFlypyHintsEnabled(this))
            it.onKey = ::handleKey
            it.onSpaceDrag = ::moveCursorFromSpace
            it.onDeleteDrag = ::selectFromDeleteDrag
            it.onDeleteDragFinished = ::finishDeleteDrag
            it.onAlternateText = { text ->
                // A selected lowercase letter behaves like its tap and extends Rime input.
                // Symbols (including a literal apostrophe), accents and capitals stay literal.
                if (text.length == 1 && text[0] in 'a'..'z') handleKey(KeyAction.TEXT, text)
                else enqueue(Command.InsertText(text, pairPunctuation = true))
            }
            it.onDeleteRepeatingStopped = {
                dismissingPredictionsOnDeletePress = false
                pending.removeAll { command -> command is Command.Key && command.action == KeyAction.DELETE && command.text == "repeat" }
            }
        }
        val candidates = ExpandedCandidateView(viewContext).also {
            expandedCandidates = it
            it.onSelect = { displayed, index -> enqueue(Command.SelectExpanded(displayed, index)) }
            it.onSelectPrediction = { context, candidate -> enqueue(Command.SelectPrediction(context, candidate)) }
            it.onSelectPinyin = { displayed, choice -> enqueue(Command.SelectPinyin(displayed, choice)) }
            it.onLoadMore = { displayed, offset, limit -> enqueue(Command.LoadCandidates(displayed, offset, limit)) }
            it.onKey = ::handleKey
            it.onDeleteRepeatingStopped = {
                dismissingPredictionsOnDeletePress = false
                pending.removeAll { command -> command is Command.Key && command.action == KeyAction.DELETE && command.text == "repeat" }
            }
        }
        val tools = KeyboardToolsPanel(viewContext)
        val bar = KeyboardTopBar(viewContext).also {
            topBar = it
            it.onCandidate = { displayed, index -> enqueue(Command.Select(displayed, index)) }
            it.onPrediction = { context, candidate -> enqueue(Command.SelectPrediction(context, candidate)) }
            it.onExpandCandidates = {
                CrashDiagnostics.mark(CrashStage.EXPAND_CANDIDATES)
                val hasRimeCandidates = state?.input?.isNotEmpty() == true && state?.candidates?.isNotEmpty() == true
                val hasPredictions = state?.input.isNullOrEmpty() && chineseMode &&
                    predictions.resultFor == predictions.context && predictions.candidates.isNotEmpty()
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
                clipboard.dismissQuickPaste()
                enqueue(Command.InsertText(text))
            }
            it.onDismissQuickPaste = clipboard::dismissQuickPaste
            it.onHideKeyboard = {
                keyboard?.cancelPendingInputEvents()
                expandedCandidates?.cancelPendingInputEvents()
                requestHideSelf(0)
            }
        }
        val inputArea = InputAreaView(viewContext, view, bar, candidates, tools).also { this.inputArea = it }
        tools.onClose = { inputArea.hideTools(); renderComposition() }
        tools.onOpenPage = ::showToolPage
        tools.onSettings = { inputArea.hideTools(); openSettings(KeyboardPreviewActivity::class.java) }
        tools.onLayoutSettings = { inputArea.hideTools(); openSettings(KeyboardLayoutEditorActivity::class.java) }
        tools.onInsertText = { text -> enqueue(Command.InsertText(text)) }
        tools.onChooseMode = { chinese, schema ->
            inputArea.hideTools()
            enqueue(Command.SelectInputMode(chinese, schema))
        }
        tools.onClipboardPin = { clipboard.pin(it) }
        tools.onClipboardDelete = { clipboard.delete(it) }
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
        val spacing = View(viewContext).apply {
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

        return LinearLayout(viewContext).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(AeixUi.color(0xFFE5E9EF.toInt()))
            addView(inputArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(spacing)
            // Android 15 draws IME windows edge to edge. Keep the last key row
            // above the system navigation controls, independently from user spacing.
            var requestedBottom = 0
            var horizontalInsets = BottomSpacingPrefs.Insets(0, 0, 0)
            val location = IntArray(2)
            var lastBottom = Int.MIN_VALUE
            var lastInsets: BottomSpacingPrefs.Insets? = null
            fun applyNavigationSpacing(root: View, force: Boolean = false) {
                root.getLocationOnScreen(location)
                val contentBottom = location[1] + root.height
                if (!force && lastBottom == contentBottom && lastInsets == horizontalInsets) return
                lastBottom = contentBottom
                lastInsets = horizontalInsets
                val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                val displayBottom = if (Build.VERSION.SDK_INT >= 30) {
                    windowManager.currentWindowMetrics.bounds.bottom
                } else {
                    @Suppress("DEPRECATION")
                    Point().also { windowManager.defaultDisplay.getRealSize(it) }.y
                }
                val windowGap = (displayBottom - contentBottom).coerceAtLeast(0)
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
                    lastInsets = null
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
                if (root.isLaidOut) applyNavigationSpacing(root, force = true)
                insets
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        candidateMenuBackTracking = false
        inputViewActive = false
        inputArea?.dismissKeyPreview()
        editorHasSelection = false
        editorSelectionMode = false
        editorSelectionEnd = -1
        candidatePageExpanded = false
        preeditPopup?.setActive(false)
        keyboard?.cancelPendingInputEvents()
        expandedCandidates?.cancelPendingInputEvents()
        inputArea?.hideTools(animate = false)
        clipboard.onViewHidden()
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
        inputArea?.dismissKeyPreview()
        inputArea?.hideTools(animate = false)
        clipboard.onViewHidden()
        candidatePageExpanded = false
        predictions.reset()
        renderComposition(animateCandidatePage = false)
        preeditPopup?.setActive(false)
        super.onWindowHidden()
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        val editorIdentity = attribute.packageName to attribute.fieldId
        val sameRestartedEditor = restarting && activeEditorIdentity == editorIdentity
        val policy = EditorInputPolicy.from(attribute)
        val languageKey = policy.languagePreferenceKey(attribute.packageName, attribute.fieldId,
            attribute.fieldName, attribute.inputType, attribute.imeOptions)
        val sameLanguageContext = activeEditorLanguageKey == languageKey
        keepLetterOnRestart = sameRestartedEditor && inputViewActive && !chineseMode &&
            supportsPersonalPredictions && policy.supportsPersonalPredictions && policy.kind == EditorInputPolicy.Kind.TEXT
        keyboard?.setEditorInputType(attribute.inputType, resetPage = !sameRestartedEditor,
            keepLetter = keepLetterOnRestart)
        supportsPredictions = policy.supportsPredictions
        supportsPersonalPredictions = policy.supportsPersonalPredictions
        allowsRimeUserDictionary = policy.allowsRimeUserDictionary
        terminalEditor = policy.usesTerminalInput
        passwordEditor = policy.isPassword
        resetComposition()
        editorHasSelection = false
        editorSelectionMode = false
        editorSelectionEnd = -1
        if (!sameRestartedEditor || !sameLanguageContext) languageManuallyOverridden = false
        activeEditorIdentity = editorIdentity
        activeEditorLanguageKey = languageKey
        clipboard.onEditorChanged(passwordEditor)
        if (passwordEditor && inputArea?.isToolPanelShown == true) showToolPage(KeyboardToolPage.MORE)
        if (!sameRestartedEditor || !languageManuallyOverridden) {
            chineseMode = policy.initialChineseMode(
                InputLanguagePrefs.isChinese(this),
                InputLanguagePrefs.autoEnglishForAddressFields(this),
                EditorLanguagePrefs.get(this, languageKey)
            )
        }
        predictionKnownSelection = attribute.initialSelStart.takeIf { it >= 0 }
        expectedPredictionSelection = null
        predictions.reset()
        renderComposition()
    }

    override fun onFinishInput() {
        allowsRimeUserDictionary = false
        resetComposition()
        activeEditorIdentity = null
        activeEditorLanguageKey = null
        keepLetterOnRestart = false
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
        if (state?.input.isNullOrEmpty() && predictions.context.isNotEmpty()) {
            val expected = expectedPredictionSelection ?: predictionKnownSelection
            if (expected != null && (newSelStart != expected || newSelEnd != expected)) {
                // Batch-edit notifications can arrive after a newer commit. Compare the editor's
                // current caret before treating an older callback as an actual cursor move.
                if (!PredictionPrefs.isEnabled(this) || currentCaret(currentInputConnection) != expected) {
                    predictions.reset()
                    renderComposition()
                }
            }
        }
        predictionKnownSelection = newSelStart.takeIf { it >= 0 }

    }

    private fun resetComposition() {
        finishDeleteDrag(false)
        inputGeneration++
        pending.clear()
        processing = false
        candidatePageExpanded = false
        state = null
        predictions.reset()
        predictionKnownSelection = null
        expectedPredictionSelection = null
        predictions.invalidate()
        if (!terminalEditor) currentInputConnection?.finishComposingText()
        engine?.clear { }
        renderComposition(animateCandidatePage = false)
    }

    override fun onDestroy() {
        appearancePreferences?.let { prefs ->
            appearanceListener?.let(prefs::unregisterOnSharedPreferenceChangeListener)
        }
        appearancePreferences = null
        appearanceListener = null
        inputThemeDark = null
        main.removeCallbacks(resumeCommands)
        timingObserver = null
        clipboard.close()
        inputArea?.showCandidates(false, animate = false) { expandedCandidates?.render(null) }
        spacingPreferences?.let { prefs -> spacingListener?.let(prefs::unregisterOnSharedPreferenceChangeListener) }
        spacingPreferences = null
        spacingListener = null
        inputModePreferences?.let { prefs -> inputModeListener?.let(prefs::unregisterOnSharedPreferenceChangeListener) }
        predictions.close()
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
        clipboard.onViewStarted()
        preeditPopup?.setActive(true)
        configureKeyboardForEditor(info, keepLetter = restarting && keepLetterOnRestart)
        keepLetterOnRestart = false
        window?.window?.let(AeixUi::window)
        renderComposition()
    }

    private fun configureKeyboardForEditor(info: EditorInfo, keepLetter: Boolean = false) {
        val label = if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "↵" else when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "搜索"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_SEND -> "发送"
            EditorInfo.IME_ACTION_NEXT -> "下一项"
            EditorInfo.IME_ACTION_DONE -> "完成"
            else -> "↵"
        }
        keyboard?.resetForEditor(label, info.inputType, keepLetter)
    }

    private fun moveCursorFromSpace(steps: Int) {
        finishDeleteDrag(false)
        if (!inputViewActive || processing || pending.isNotEmpty() || !state?.input.isNullOrEmpty()) return
        val connection = currentInputConnection ?: return
        if (predictions.context.isNotEmpty()) {
            predictions.reset()
            renderComposition()
        }
        val keyCode = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(steps)) { editorActions.sendKey(connection, keyCode, extendSelection = false) }
    }

    private fun selectFromDeleteDrag(characters: Int) {
        if (deleteSelection == null) {
            if (characters <= 0 || !inputViewActive || passwordEditor || terminalEditor || processing ||
                pending.isNotEmpty() || !state?.input.isNullOrEmpty()) return
            val connection = currentInputConnection ?: return
            val generation = inputGeneration
            deleteSelection = DeleteSelection({
                if (generation != inputGeneration || currentInputConnection !== connection) null else {
                    val extracted = connection.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 8192 }, 0)
                    val text = extracted?.text?.toString()
                    if (extracted == null || text == null || extracted.startOffset != 0 || extracted.partialStartOffset >= 0 ||
                        extracted.selectionStart !in 0..text.length || extracted.selectionEnd !in 0..text.length) null
                    else EditorSelection(text, extracted.startOffset, extracted.selectionStart, extracted.selectionEnd)
                }
            }, { start, end -> connection.setSelection(start, end) }, {
                connection.commitText("", 1)
            })
            predictions.reset()
            renderComposition()
        }
        deleteSelection?.update(characters)
    }

    private fun finishDeleteDrag(commit: Boolean) {
        val selection = deleteSelection ?: return
        deleteSelection = null
        if (selection.finish(commit)) {
            editorSelectionMode = false
            predictions.reset()
            renderComposition()
        }
    }

    private fun handleKey(action: KeyAction, text: String) {
        finishDeleteDrag(false)
        if (action == KeyAction.DELETE && text == "repeat" && dismissingPredictionsOnDeletePress) return
        val dismissPredictions = action == KeyAction.DELETE && text != "repeat" &&
            !candidatePageExpanded && state?.input.isNullOrEmpty() &&
            predictions.candidates.isNotEmpty()
        if (action == KeyAction.DELETE && text != "repeat") {
            dismissingPredictionsOnDeletePress = dismissPredictions
        }
        if (action == KeyAction.LANGUAGE && text == "picker") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            return
        }
        if (action == KeyAction.DELETE && text == "repeat" &&
            pending.any { it is Command.Key && it.action == KeyAction.DELETE && it.text == "repeat" }) return
        enqueue(Command.Key(action, text, dismissPredictions))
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
        if (page == KeyboardToolPage.CLIPBOARD && !passwordEditor) clipboard.captureWhenReady()
        val safePage = if (passwordEditor && page in setOf(KeyboardToolPage.CLIPBOARD, KeyboardToolPage.TEXT_EDIT)) {
            KeyboardToolPage.MORE
        } else page
        inputArea?.showTools(safePage, clipboard.entries(), chineseMode,
            InputModePrefs.getSchema(this), passwordEditor)
    }

    private fun openSettings(activity: Class<*>) {
        startActivity(Intent(this, activity).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    override fun onWindowShown() {
        super.onWindowShown()
        clipboard.onWindowShown(inputViewActive)
    }

    private fun handleToolEditorAction(action: String) {
        when (action) {
            "clear_clipboard" -> clipboard.clear()
            "clipboard_settings" -> openSettings(ClipboardSettingsActivity::class.java)
            else -> enqueue(Command.EditText(action))
        }
    }

    private fun switchToolInputMode(chinese: Boolean, schema: String) {
        languageManuallyOverridden = true
        chineseMode = chinese
        candidatePageExpanded = false
        predictions.reset()
        InputLanguagePrefs.setChinese(this, chineseMode)
        EditorLanguagePrefs.set(this, activeEditorLanguageKey, chineseMode)
        if (schema in setOf(InputModePrefs.FULL_PINYIN_SCHEMA, InputModePrefs.FLYPY_SCHEMA) &&
            InputModePrefs.getSchema(this) != schema) {
            selectingToolSchema = true
            try { InputModePrefs.setSchema(this, schema) }
            finally { selectingToolSchema = false }
            val activeEngine = engine
            if (activeEngine != null) {
                engineReady = false
                val generation = inputGeneration
                activeEngine.selectSchema(schema) { result ->
                    if (engine !== activeEngine) return@selectSchema
                    result.fold(
                        onSuccess = { updated ->
                            if (generation == inputGeneration) state = updated
                            engineReady = true
                            engineError = false
                        },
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
    }

    private fun enqueue(command: Command) {
        finishDeleteDrag(false)
        val clearVisiblePredictions = command is Command.Key && command.action != KeyAction.SHIFT &&
            !command.dismissPredictions && predictions.candidates.isNotEmpty()
        if (command is Command.InsertText || command is Command.EditText || command is Command.SelectInputMode) {
            predictions.reset()
        }
        if (command is Command.Key && command.action != KeyAction.SHIFT) {
            when (command.action) {
                KeyAction.ENTER, KeyAction.SYMBOLS, KeyAction.ALPHABET, KeyAction.LANGUAGE -> predictions.reset()
                else -> if (!command.dismissPredictions) predictions.invalidate()
            }
        }
        // Only speculative page loads may yield. Typing and selections always stay FIFO.
        val page = if (command !is Command.LoadCandidates && pending.peekLast() is Command.LoadCandidates)
            pending.removeLast() else null
        pending.addLast(command)
        if (page != null) pending.addLast(page)
        timingObserver?.queued(pending.size)
        if (clearVisiblePredictions) renderComposition()
        drain()
    }

    private fun predictionsAvailable(): Boolean =
        inputViewActive && !predictions.isClosed && !processing && pending.isEmpty() &&
            chineseMode && supportsPredictions && PredictionPrefs.isEnabled(this) && state?.input.isNullOrEmpty()

    private fun renderComposition(animateCandidatePage: Boolean = true) {
        val probe = timingObserver
        val started = if (probe != null) SystemClock.elapsedRealtimeNanos() else 0L
        keyboard?.setChineseMode(chineseMode)
        val status = when {
            !chineseMode -> ""
            engineError -> "中文输入准备失败，点此重试"
            !engineReady -> "正在准备离线词库…"
            else -> ""
        }
        val displayedState = state.takeIf { chineseMode }
        val composingState = displayedState?.takeIf { it.input.isNotEmpty() || it.candidates.isNotEmpty() }
        val predictionAvailable = predictionsAvailable()
        val availablePredictions = if (predictionAvailable && predictions.resultFor == predictions.context) {
            predictions.candidates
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
            CrashDiagnostics.mark(CrashStage.RENDER_PINYIN)
            expandedCandidates?.render(composingState)
            requestPinyinChoices(composingState)
        } else if (candidatePageExpanded && predictionPageAvailable) {
            CrashDiagnostics.mark(CrashStage.RENDER_PREDICTIONS)
            pinyinOptionsRequestedFor = null
            expandedCandidates?.renderPredictions(predictions.context, availablePredictions)
        } else {
            pinyinOptionsRequestedFor = null
        }
        if (predictionAvailable) predictions.request()
        else predictions.invalidate()
        inputArea?.showCandidates(candidatePageExpanded, animateCandidatePage) {
            expandedCandidates?.render(null)
        }
        topBar?.render(
            displayedState,
            candidatePageExpanded,
            availablePredictions,
            predictions.context,
            sensitiveToolsAllowed = !passwordEditor
        )
        probe?.rendered(SystemClock.elapsedRealtimeNanos() - started)
    }

    private fun recordCommittedText(text: CharSequence) {
        if (text.isEmpty() || !supportsPredictions || !chineseMode) return
        predictions.recordCommitted(text)
        // Latin input and punctuation end the Han chain. A caret read would only
        // make the keyboard wait for a remote editor without a result to protect.
        val caret = if (predictions.context.isNotEmpty() && PredictionPrefs.isEnabled(this)) {
            currentCaret(currentInputConnection)
        } else null
        predictionKnownSelection = caret
        expectedPredictionSelection = caret
    }

    private fun currentCaret(connection: InputConnection?): Int? {
        timingObserver?.caretRead()
        val text = connection?.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 32 }, 0) ?: return null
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

    // Only intermediate, uncommitted states within a run of like keys can be skipped.
    // Held Delete can be cancelled on release, so it always publishes its own result.
    private fun Command.Key.canFollow(previous: Command.Key): Boolean {
        if (action != previous.action || dismissPredictions || previous.dismissPredictions) return false
        return when (action) {
            KeyAction.TEXT -> text.length == 1 && text[0] in 'a'..'z' &&
                previous.text.length == 1 && previous.text[0] in 'a'..'z'
            KeyAction.DELETE -> text != "repeat" && previous.text != "repeat"
            else -> false
        }
    }

    /** Process one command at a time. Stale callbacks cannot write into a new editor. */
    private fun drain(batchSize: Int = 1, lastGoodState: RimeState? = null) {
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
        timingObserver?.started()
        processing = true
        val generation = inputGeneration
        fun complete() {
            if (generation != inputGeneration) return
            processing = false
            renderComposition()
            timingObserver?.completed()
            if (pending.isNotEmpty()) {
                main.removeCallbacks(resumeCommands)
                main.post(resumeCommands)
            }
        }
        fun accept(result: Result<RimeState>, after: (RimeState) -> Unit = {}) {
            if (generation != inputGeneration) return
            val intermediate = result.getOrNull()
            val next = pending.peekFirst()
            if (batchSize < MAX_COMPOSITION_BATCH && inputViewActive && engineReady && chineseMode && !candidatePageExpanded &&
                command is Command.Key && next is Command.Key && next.canFollow(command) &&
                intermediate != null && intermediate.consumed && intermediate.commit.isEmpty() &&
                intermediate.input.isNotEmpty() && currentInputConnection === connection) {
                // The next operation is asynchronous. Keep state equal to the last text the
                // editor actually saw, including for a final Backspace that clears the span.
                processing = false
                timingObserver?.completed()
                drain(batchSize + 1, intermediate)
                return
            }
            result.fold(onSuccess = { updated ->
                applyState(connection, updated)
                after(updated)
            }, onFailure = { error ->
                Log.e("Aeix-Rime", "Input processing failed", error)
                if (lastGoodState != null && currentInputConnection === connection) applyState(connection, lastGoodState)
                connection.finishComposingText()
                state = null
                engineReady = false
                engineError = true
                pending.clear()
                predictions.reset()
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
                    if (editorActions.commitLiteral(connection, text, !passwordEditor && !terminalEditor)) committed()
                } }
            } else {
                if (editorActions.commitLiteral(connection, text, !passwordEditor && !terminalEditor)) committed()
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
                    predictions.reset()
                    when (command.action) {
                        "select_all" -> {
                            editorSelectionMode = true
                            connection.performContextMenuAction(android.R.id.selectAll)
                        }
                        "copy", "cut" -> {
                            editorSelectionMode = false
                            connection.performContextMenuAction(if (command.action == "copy") android.R.id.copy else android.R.id.cut)
                            clipboard.captureChange()
                        }
                        "paste" -> {
                            editorSelectionMode = false
                            connection.performContextMenuAction(android.R.id.paste)
                        }
                        "selection_toggle" -> {
                            val extracted = connection.getExtractedText(ExtractedTextRequest(), 0)
                            val currentSelectionStart = extracted?.selectionStart ?: -1
                            val currentSelectionEnd = extracted?.selectionEnd ?: -1
                            val hasSelectionNow = if (currentSelectionStart >= 0 && currentSelectionEnd >= 0) {
                                currentSelectionStart != currentSelectionEnd
                            } else connection.getSelectedText(0)?.isNotEmpty() ?: editorHasSelection
                            editorHasSelection = hasSelectionNow
                            if (hasSelectionNow) {
                                editorSelectionMode = false
                                if (editorSelectionEnd >= 0) connection.setSelection(editorSelectionEnd, editorSelectionEnd)
                            } else {
                                editorSelectionMode = !editorSelectionMode
                            }
                        }
                        "cursor_up" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_DPAD_UP, editorSelectionMode)
                        "cursor_down" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_DPAD_DOWN, editorSelectionMode)
                        "cursor_left" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_DPAD_LEFT, editorSelectionMode)
                        "cursor_right" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_DPAD_RIGHT, editorSelectionMode)
                        "cursor_home" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_MOVE_HOME, editorSelectionMode, control = true)
                        "cursor_end" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_MOVE_END, editorSelectionMode, control = true)
                        "cursor_line_home" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_MOVE_HOME, editorSelectionMode)
                        "cursor_line_end" -> editorActions.sendKey(connection, KeyEvent.KEYCODE_MOVE_END, editorSelectionMode)
                        "delete_backward" -> editorActions.deleteCommittedText(connection, passwordEditor, terminalEditor)
                        "delete_forward" -> {
                            if (terminalEditor) editorActions.sendKey(connection, KeyEvent.KEYCODE_FORWARD_DEL, extendSelection = false)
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
                fun insert() = if (command.pairPunctuation) {
                    editorActions.commitLiteral(connection, command.text, !passwordEditor && !terminalEditor)
                } else connection.commitText(command.text, 1)
                if (command.text.isEmpty()) complete()
                else if (chineseMode && state?.input?.isNotEmpty() == true) {
                    engine!!.finish(true) { result ->
                        accept(result) {
                            if (insert()) recordCommittedText(command.text)
                        }
                    }
                } else {
                    if (insert()) recordCommittedText(command.text)
                    complete()
                }
            }
            is Command.Select -> {
                if (command.displayed !== state) complete()
                else engine!!.select(command.index) { accept(it) }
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
                    !PredictionPrefs.isEnabled(this) || command.context != predictions.context ||
                    predictions.resultFor != command.context || command.candidate !in predictions.candidates ||
                    state?.input?.isNotEmpty() == true) {
                    complete()
                } else {
                    if (connection.commitText(command.candidate, 1)) recordCommittedText(command.candidate)
                    candidatePageExpanded = false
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
                        engine!!.timedKey(command.text[0].code, timingObserver) { result ->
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
                    if (command.dismissPredictions && state?.input.isNullOrEmpty() &&
                        !candidatePageExpanded) {
                        predictions.reset()
                        complete()
                    } else {
                        if (command.dismissPredictions) dismissingPredictionsOnDeletePress = false
                        if (chineseMode && state?.input?.isNotEmpty() == true) {
                            engine!!.timedKey(RimeEngine.BACKSPACE, timingObserver) { accept(it) }
                        } else if (!candidatePageExpanded && predictions.candidates.isNotEmpty()) {
                            predictions.reset()
                            complete()
                        } else {
                            predictions.reset()
                            editorActions.deleteCommittedText(connection, passwordEditor, terminalEditor)
                            complete()
                        }
                    }
                }
                KeyAction.ENTER -> {
                    if (chineseMode && state?.input?.isNotEmpty() == true) engine!!.finish(false) { accept(it) }
                    else { if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER); complete() }
                }
                KeyAction.SYMBOLS, KeyAction.ALPHABET -> {
                    if (chineseMode && state?.input?.isNotEmpty() == true) engine!!.finish(true) { result ->
                        accept(result) {
                            predictions.reset()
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
        predictions.reset()
        InputLanguagePrefs.setChinese(this, chineseMode)
        EditorLanguagePrefs.set(this, activeEditorLanguageKey, chineseMode)
    }

    private fun applyState(connection: InputConnection, updated: RimeState) {
        val probe = timingObserver
        val started = if (probe != null) SystemClock.elapsedRealtimeNanos() else 0L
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
        probe?.editorWrite(SystemClock.elapsedRealtimeNanos() - started)
        if (updated.commit.isNotEmpty()) {
            if (committed) recordCommittedText(updated.commit)
            else {
                predictions.reset()
            }
        }
    }
}

/** Installed only by device tests. All callbacks are on the IME main thread. */
internal interface InputTimingObserver {
    fun queued(depth: Int)
    fun started()
    fun completed()
    fun engine(waitNanos: Long, workNanos: Long, callbackNanos: Long)
    fun editorWrite(nanos: Long)
    fun rendered(nanos: Long)
    fun caretRead()
}
