package org.aeix.ime

import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.SeekBar
import android.widget.ScrollView

/** Setup and a real editor: the keyboard here is provided by the IME service. */
class KeyboardPreviewActivity : AeixActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashDiagnostics.mark(CrashStage.SETTINGS)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val density = resources.displayMetrics.density
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val padding = ((if (landscape) 8 else 16) * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(AeixUi.BACKGROUND)
            setPadding(padding, padding, padding, padding)
        }
        // Leave the real editor visible when settings exceed the space above the IME.
        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * density).toInt(), 0, (8 * density).toInt(), (12 * density).toInt())
        }
        fun sectionHeading(label: String) = TextView(this).apply {
            text = label
            textSize = 17f
            setTextColor(AeixUi.TEXT)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding((4 * density).toInt(), (8 * density).toInt(), 0, (8 * density).toInt())
        }
        val settingsViewport = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = View.MeasureSpec.getSize(heightMeasureSpec)
                val editorSpace = minOf((96 * density).toInt(), available / 2)
                val limit = (available - editorSpace).coerceAtLeast(0)
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST))
            }
        }.apply {
            isFocusable = false
            addView(settings)
        }
        root.addView(settingsViewport, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + maxOf(bars.bottom, ime.bottom))
                insets
            }
        }
        settings.addView(TextView(this).apply {
            val version = packageManager.getPackageInfo(packageName, 0).versionName
            text = "Aeix"
            contentDescription = "Aeix IME · $version"
            AeixUi.title(this)
        })
        val buttons = LinearLayout(this)
        buttons.addView(Button(this).apply {
            text = "启用输入法"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = (6 * density).toInt()
        })
        buttons.addView(Button(this).apply {
            text = "选择输入法"
            setOnClickListener { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = (6 * density).toInt()
        })
        settings.addView(buttons)
        settings.addView(sectionHeading("外观"))
        settings.addView(Button(this).apply {
            text = "主题：${ThemePrefs.getMode(this@KeyboardPreviewActivity).label}"
            contentDescription = "选择界面主题"
            setOnClickListener {
                val modes = ThemeMode.entries
                android.app.AlertDialog.Builder(this@KeyboardPreviewActivity)
                    .setTitle("界面主题")
                    .setSingleChoiceItems(modes.map { it.label }.toTypedArray(),
                        modes.indexOf(ThemePrefs.getMode(this@KeyboardPreviewActivity))) { dialog, which ->
                        ThemePrefs.setMode(this@KeyboardPreviewActivity, modes[which])
                        dialog.dismiss()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        settings.addView(sectionHeading("输入"))
        val inputSettings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = AeixUi.surface(this@KeyboardPreviewActivity)
            setPadding((14 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (8 * density).toInt())
        }
        settings.addView(inputSettings, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (14 * density).toInt()
        })
        inputSettings.addView(TextView(this).apply {
            text = "中文方案"
            textSize = 16f
            setTextColor(AeixUi.SECONDARY)
            setPadding((6 * density).toInt(), (8 * density).toInt(), 0, 0)
        })
        val modeRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        val modeGroup = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        val fullPinyin = RadioButton(this).apply {
            id = View.generateViewId()
            text = "全拼"
            contentDescription = "全拼输入模式"
            textSize = 16f
        }
        val flypy = RadioButton(this).apply {
            id = View.generateViewId()
            text = "小鹤双拼"
            contentDescription = "小鹤双拼输入模式"
            textSize = 16f
        }
        modeGroup.addView(fullPinyin)
        modeGroup.addView(flypy)
        modeGroup.check(if (InputModePrefs.getSchema(this) == InputModePrefs.FLYPY_SCHEMA) flypy.id else fullPinyin.id)
        fullPinyin.setOnCheckedChangeListener { _, checked ->
            if (checked) InputModePrefs.setSchema(this, InputModePrefs.FULL_PINYIN_SCHEMA)
        }
        flypy.setOnCheckedChangeListener { _, checked ->
            if (checked) InputModePrefs.setSchema(this, InputModePrefs.FLYPY_SCHEMA)
        }
        modeRow.addView(modeGroup, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val flypyHintsSwitch = Switch(this).apply {
            text = "小鹤键位提示"
            contentDescription = "小鹤双拼键位映射提示"
            isChecked = InputModePrefs.getFlypyHintsEnabled(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                InputModePrefs.setFlypyHintsEnabled(this@KeyboardPreviewActivity, checked)
            }
        }
        inputSettings.addView(modeRow)
        val autoEnglishAddressSwitch = Switch(this).apply {
            text = "网址与邮箱默认英文"
            contentDescription = "网址和邮箱框默认英文"
            isChecked = InputLanguagePrefs.autoEnglishForAddressFields(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                InputLanguagePrefs.setAutoEnglishForAddressFields(this@KeyboardPreviewActivity, checked)
            }
        }
        inputSettings.addView(autoEnglishAddressSwitch)
        val showPinyinInEditorSwitch = Switch(this).apply {
            text = "输入框显示拼音"
            contentDescription = "输入框显示拼音"
            isChecked = InputLanguagePrefs.showPinyinInEditor(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                InputLanguagePrefs.setShowPinyinInEditor(this@KeyboardPreviewActivity, checked)
            }
        }
        inputSettings.addView(showPinyinInEditorSwitch)
        inputSettings.addView(flypyHintsSwitch)
        inputSettings.addView(Button(this).apply {
            text = "剪贴板设置"
            contentDescription = "剪贴板设置"
            setOnClickListener { startActivity(Intent(this@KeyboardPreviewActivity, ClipboardSettingsActivity::class.java)) }
        })
        val predictionSwitch = Switch(this).apply {
            text = "下一字联想"
            contentDescription = "上屏后联想下一字"
            isChecked = PredictionPrefs.isEnabled(this@KeyboardPreviewActivity)
            isEnabled = PredictionPrefs.isIndexAvailable(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                PredictionPrefs.setEnabled(this@KeyboardPreviewActivity, checked)
            }
        }
        inputSettings.addView(predictionSwitch)
        inputSettings.addView(Button(this).apply {
            text = "自定义短语"
            setOnClickListener { startActivity(Intent(this@KeyboardPreviewActivity, ShortcutActivity::class.java)) }
        })
        inputSettings.addView(Button(this).apply {
            text = "用户词库管理"
            setOnClickListener { startActivity(Intent(this@KeyboardPreviewActivity, UserDictionaryActivity::class.java)) }
        })
        inputSettings.addView(Button(this).apply {
            text = "联想模型管理"
            contentDescription = "打开联想模型管理"
            setOnClickListener {
                startActivity(Intent(this@KeyboardPreviewActivity, PredictionModelActivity::class.java))
            }
        })
        inputSettings.addView(Button(this).apply {
            text = "崩溃诊断"
            setOnClickListener { startActivity(Intent(this@KeyboardPreviewActivity, CrashDiagnosticsActivity::class.java)) }
        })
        settings.addView(sectionHeading("声音与触感"))
        settings.addView(KeyFeedbackSettings(this), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (14 * density).toInt()
        })
        settings.addView(sectionHeading("键盘"))
        val keyboardSettings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = AeixUi.surface(this@KeyboardPreviewActivity)
            setPadding((14 * density).toInt(), (4 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
        }
        settings.addView(keyboardSettings, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (14 * density).toInt()
        })
        val punctuation = PairedPunctuationPrefs(this)
        keyboardSettings.addView(Switch(this).apply {
            text = "成对标点"
            contentDescription = "成对标点"
            isChecked = punctuation.enabled
            setOnCheckedChangeListener { _, checked -> punctuation.enabled = checked }
        })
        val sensitivityControl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt(), (6 * density).toInt())
        }
        val sensitivityTenths = LongPressSelectionPrefs.getSensitivityTenths(this)
        val sensitivityLabel = TextView(this).apply {
            text = "长按字符滑动灵敏度：${sensitivityTenths / 10f}×"
            textSize = 16f
            setTextColor(AeixUi.TEXT)
        }
        val sensitivitySlider = SeekBar(this).apply {
            isFocusable = false
            max = LongPressSelectionPrefs.MAX_SENSITIVITY_TENTHS - LongPressSelectionPrefs.MIN_SENSITIVITY_TENTHS
            progress = sensitivityTenths - LongPressSelectionPrefs.MIN_SENSITIVITY_TENTHS
            contentDescription = "长按字符滑动灵敏度"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = progress + LongPressSelectionPrefs.MIN_SENSITIVITY_TENTHS
                    sensitivityLabel.text = "长按字符滑动灵敏度：${value / 10f}×"
                    if (fromUser) LongPressSelectionPrefs.setSensitivityTenths(this@KeyboardPreviewActivity, value)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        sensitivityControl.addView(sensitivityLabel)
        sensitivityControl.addView(sensitivitySlider)
        keyboardSettings.addView(sensitivityControl)
        if (!PredictionPrefs.isIndexAvailable(this)) {
            settings.addView(TextView(this).apply {
                text = "尚未安装联想数据"
                contentDescription = "联想数据不可用"
                textSize = 16f
                setTextColor(AeixUi.SECONDARY)
            })
        }
        fun heightControl(
            title: String,
            description: String,
            initialPercent: Int,
            maxPercent: Int,
            onValueChanged: (Int) -> Unit
        ): LinearLayout {
            val control = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt(), (8 * density).toInt())
            }
            val label = TextView(this).apply {
                text = "$title：$initialPercent%"
                textSize = 16f
                setTextColor(AeixUi.TEXT)
            }
            val slider = SeekBar(this).apply {
                isFocusable = false
                max = maxPercent - KeyboardHeightPrefs.MIN_PERCENT
                progress = initialPercent - KeyboardHeightPrefs.MIN_PERCENT
                contentDescription = description
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        val percent = progress + KeyboardHeightPrefs.MIN_PERCENT
                        label.text = "$title：$percent%"
                        if (fromUser) onValueChanged(percent)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                })
            }
            control.addView(label)
            control.addView(slider)
            return control
        }
        val portraitHeightControl = heightControl(
            "竖屏高度", "竖屏输入区高度百分比", KeyboardHeightPrefs.getPortrait(this), KeyboardHeightPrefs.MAX_PERCENT
        ) { KeyboardHeightPrefs.setPortrait(this, it) }
        val landscapeHeightControl = heightControl(
            "横屏高度", "横屏输入区高度百分比", KeyboardHeightPrefs.getLandscape(this), KeyboardHeightPrefs.MAX_LANDSCAPE_PERCENT
        ) { KeyboardHeightPrefs.setLandscape(this, it) }
        val spacingControl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt(), (8 * density).toInt())
        }
        val spacingLabel = TextView(this).apply {
            textSize = 16f
            setTextColor(AeixUi.TEXT)
        }
        val spacingSlider = SeekBar(this).apply {
            isFocusable = false
            max = BottomSpacingPrefs.MAX_DP
            progress = BottomSpacingPrefs.get(this@KeyboardPreviewActivity)
            contentDescription = "键盘底部留白"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    spacingLabel.text = "底部留白：${progress}dp"
                    if (fromUser) BottomSpacingPrefs.set(this@KeyboardPreviewActivity, progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        spacingLabel.text = "底部留白：${spacingSlider.progress}dp"
        spacingControl.addView(spacingLabel)
        spacingControl.addView(spacingSlider)
        if (landscape) {
            val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            controls.addView(portraitHeightControl,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            controls.addView(landscapeHeightControl,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            controls.addView(spacingControl,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            keyboardSettings.addView(controls)
        } else {
            val heightControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            heightControls.addView(portraitHeightControl,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            heightControls.addView(landscapeHeightControl,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            keyboardSettings.addView(heightControls)
            keyboardSettings.addView(spacingControl)
        }
        keyboardSettings.addView(Button(this).apply {
            text = "自定义键盘布局"
            contentDescription = "打开自定义键盘布局"
            setOnClickListener { startActivity(Intent(this@KeyboardPreviewActivity, KeyboardLayoutEditorActivity::class.java)) }
        })
        keyboardSettings.addView(Button(this).apply {
            text = "设置与布局备份"
            setOnClickListener {
                startActivityForResult(Intent(this@KeyboardPreviewActivity, SettingsBackupActivity::class.java), 833)
            }
        })
        val editor = EditText(this).apply {
            id = android.R.id.edit
            contentDescription = "Aeix test editor"
            hint = "试试输入"
            gravity = Gravity.TOP or Gravity.START
            textSize = 20f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_NONE
            AeixUi.field(this)
        }
        root.addView(editor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        AeixUi.settingsControls(settings)
        setContentView(root)
        AeixUi.window(window)
        editor.requestFocus()
        editor.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) }, 400)
    }

    @Deprecated("Settings backup result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 833 && resultCode == RESULT_OK) recreate()
    }
}
