package org.aeix.ime

import android.content.Context
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

internal class KeyFeedbackSettings(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        background = AeixUi.surface(context)
        val inset = AeixUi.dp(context, 14)
        setPadding(inset, AeixUi.dp(context, 4), inset, inset)
        val prefs = KeyFeedbackPrefs(context)
        addSwitch("按键振动", prefs.haptics) { prefs.haptics = it }
        addSwitch("按键音效", prefs.sounds) { prefs.sounds = it }
        addSwitch("跟随系统设置", prefs.followSystem) { prefs.followSystem = it }
        addView(TextView(context).apply {
            text = "开启跟随后，分别遵守系统触感和触摸音效开关。关闭后由上方开关控制，仍使用系统反馈；手机音量、勿扰及系统振动限制仍可能影响效果。"
            textSize = 14f
            setTextColor(AeixUi.SECONDARY)
        })
    }

    private fun addSwitch(label: String, checked: Boolean, save: (Boolean) -> Unit) {
        addView(Switch(context).apply {
            text = label
            contentDescription = label
            isChecked = checked
            setOnCheckedChangeListener { _, enabled -> save(enabled) }
        })
    }
}
