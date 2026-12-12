package org.aeix.ime

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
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
class KeyboardPreviewActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val density = resources.displayMetrics.density
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val padding = ((if (landscape) 8 else 16) * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(padding, padding, padding, padding)
        }
        // Leave the real editor visible when settings exceed the space above the IME.
        val settings = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
            text = if (landscape) "Aeix IME · $version" else "Aeix IME · $version\n离线全拼、小鹤双拼、中英文与符号输入测试"
            textSize = 18f
            setTextColor(Color.DKGRAY)
        })
        val buttons = LinearLayout(this)
        buttons.addView(Button(this).apply {
            text = "启用输入法"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(Button(this).apply {
            text = "选择输入法"
            setOnClickListener { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        settings.addView(buttons)
        val modeRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@KeyboardPreviewActivity).apply {
                text = "中文输入方式："
                textSize = 14f
                setTextColor(Color.DKGRAY)
            })
        }
        val modeGroup = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        val fullPinyin = RadioButton(this).apply {
            id = View.generateViewId()
            text = "全拼"
            contentDescription = "全拼输入模式"
            textSize = 14f
        }
        val flypy = RadioButton(this).apply {
            id = View.generateViewId()
            text = "小鹤双拼"
            contentDescription = "小鹤双拼输入模式"
            textSize = 14f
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
            text = if (landscape) "双拼映射" else "显示小鹤双拼键位映射"
            contentDescription = "小鹤双拼键位映射提示"
            isChecked = InputModePrefs.getFlypyHintsEnabled(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                InputModePrefs.setFlypyHintsEnabled(this@KeyboardPreviewActivity, checked)
            }
        }
        if (landscape) modeRow.addView(flypyHintsSwitch)
        settings.addView(modeRow)
        val autoEnglishAddressSwitch = Switch(this).apply {
            text = "网址和邮箱框默认英文"
            contentDescription = "网址和邮箱框默认英文"
            isChecked = InputLanguagePrefs.autoEnglishForAddressFields(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                InputLanguagePrefs.setAutoEnglishForAddressFields(this@KeyboardPreviewActivity, checked)
            }
        }
        settings.addView(autoEnglishAddressSwitch)
        settings.addView(TextView(this).apply {
            text = "仅选择默认输入语言；这些输入框仍可随时切换中英文。浏览器搜索栏和 Termux 终端沿用当前语言。"
            textSize = 12f
            setTextColor(Color.DKGRAY)
        })
        val showPinyinInEditorSwitch = Switch(this).apply {
            text = "输入框显示拼音"
            contentDescription = "输入框显示拼音"
            isChecked = InputLanguagePrefs.showPinyinInEditor(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                InputLanguagePrefs.setShowPinyinInEditor(this@KeyboardPreviewActivity, checked)
            }
        }
        settings.addView(showPinyinInEditorSwitch)
        settings.addView(TextView(this).apply {
            text = "关闭后，组字拼音只显示在键盘上方的编码区；选词后仍正常上屏。"
            textSize = 12f
            setTextColor(Color.DKGRAY)
        })
        if (!landscape) {
            settings.addView(flypyHintsSwitch)
            settings.addView(TextView(this).apply {
                text = "开启后，小鹤双拼键帽显示映射；关闭后显示数字与符号。全拼始终显示数字与符号。"
                textSize = 12f
                setTextColor(Color.DKGRAY)
            })
        }
        val predictionSwitch = Switch(this).apply {
            text = "上屏后联想下一字"
            contentDescription = "上屏后联想下一字"
            isChecked = PredictionPrefs.isEnabled(this@KeyboardPreviewActivity)
            isEnabled = PredictionPrefs.isIndexAvailable(this@KeyboardPreviewActivity)
            setOnCheckedChangeListener { _, checked ->
                PredictionPrefs.setEnabled(this@KeyboardPreviewActivity, checked)
            }
        }
        settings.addView(predictionSwitch)
        val sensitivityControl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sensitivityTenths = LongPressSelectionPrefs.getSensitivityTenths(this)
        val sensitivityLabel = TextView(this).apply {
            text = "长按字符滑动灵敏度：${sensitivityTenths / 10f}×"
            textSize = 14f
            setTextColor(Color.DKGRAY)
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
        sensitivityControl.addView(TextView(this).apply {
            text = "1.0×–2.5×，数值越高，滑动更短距离即可切换字符。默认 1.7×。"
            textSize = 12f
            setTextColor(Color.DKGRAY)
        })
        settings.addView(sensitivityControl)
        if (!PredictionPrefs.isIndexAvailable(this)) {
            settings.addView(TextView(this).apply {
                text = "尚未安装联想数据"
                contentDescription = "联想数据不可用"
                textSize = 12f
                setTextColor(Color.DKGRAY)
            })
        }
        fun heightControl(
            title: String,
            description: String,
            initialPercent: Int,
            maxPercent: Int,
            onValueChanged: (Int) -> Unit
        ): LinearLayout {
            val control = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val label = TextView(this).apply {
                text = "$title：$initialPercent%"
                textSize = 14f
                setTextColor(Color.DKGRAY)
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
        val spacingControl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val spacingLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.DKGRAY)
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
            settings.addView(controls)
        } else {
            val heightControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            heightControls.addView(portraitHeightControl,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            heightControls.addView(landscapeHeightControl,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            settings.addView(heightControls)
            settings.addView(spacingControl)
            settings.addView(TextView(this).apply {
                text = "竖屏与横屏分别设置；高度不含系统导航区和底部留白"
                textSize = 12f
                setTextColor(Color.DKGRAY)
            })
        }
        settings.addView(Button(this).apply {
            text = "自定义键盘布局"
            contentDescription = "打开自定义键盘布局"
            setOnClickListener { startActivity(Intent(this@KeyboardPreviewActivity, KeyboardLayoutEditorActivity::class.java)) }
        })
        val editor = EditText(this).apply {
            id = android.R.id.edit
            contentDescription = "Aeix test editor"
            hint = "在此测试全拼、小鹤双拼、中英文和符号"
            gravity = Gravity.TOP or Gravity.START
            textSize = 20f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_NONE
        }
        root.addView(editor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        editor.requestFocus()
        editor.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) }, 400)
    }
}
