package org.aeix.ime

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class CrashDiagnosticsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = CrashDiagnostics.latest(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = AeixUi.dp(context, 16)
            setPadding(inset, inset, inset, inset)
        }
        panel.addView(TextView(this).apply {
            text = "崩溃诊断"
            AeixUi.title(this)
        })
        panel.addView(TextView(this).apply {
            text = "记录最近一次异常类型、代码堆栈和候选设置，不记录输入文字或异常消息。请复制记录反馈。"
            setTextColor(AeixUi.SECONDARY)
        })
        panel.addView(Button(this).apply {
            text = "复制诊断"
            AeixUi.button(this)
            setOnClickListener {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Aeix crash", report))
                Toast.makeText(this@CrashDiagnosticsActivity, "已复制诊断记录", Toast.LENGTH_SHORT).show()
            }
        })
        panel.addView(TextView(this).apply {
            text = report
            contentDescription = "Aeix crash report"
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(AeixUi.TEXT)
            setTextIsSelectable(true)
        })
        val scroll = ScrollView(this).apply {
            fitsSystemWindows = true
            addView(panel)
        }
        setContentView(scroll)
        AeixUi.window(window)
    }
}
