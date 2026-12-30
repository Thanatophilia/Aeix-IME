package org.aeix.ime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class SettingsBackupActivity : Activity() {
    private class State {
        var busy = false
        var pending: SettingsBackupSnapshot? = null
        var status = ""
        var restored = false
        var changed: (() -> Unit)? = null
    }

    private lateinit var state: State
    private lateinit var status: TextView
    private lateinit var export: Button
    private lateinit var restore: Button
    private var confirmation: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AeixUi.setDark(ThemePrefs.isDark(this))
        setTheme(ThemePrefs.style(AeixUi.isDark))
        super.onCreate(savedInstanceState)
        state = (lastNonConfigurationInstance as? State) ?: State().apply {
            restored = savedInstanceState?.getBoolean("restored", false) ?: false
            status = if (savedInstanceState != null) "如尚未恢复，请重新选择备份文件" else ""
        }
        if (state.restored) setResult(RESULT_OK)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = AeixUi.dp(this@SettingsBackupActivity, 20)
            setPadding(padding, padding, padding, padding)
            setBackgroundColor(AeixUi.BACKGROUND)
        }
        column.addView(TextView(this).apply {
            text = "设置与布局备份"
            AeixUi.title(this)
        })
        column.addView(TextView(this).apply {
            text = "导出主题、输入方案、按键反馈、常规输入选项、横竖屏高度和留白、两套按键位置、自定义按键文本及长按选项。\n\n不包含剪贴板设置或历史、短语、用户词库、学习记录、最近使用、模型文件与模型选择；恢复不会开启剪贴板保存或个人学习。\n\n文件是未加密 JSON，自定义按键可能包含私人文本。请选择可信位置，跨设备时请妥善保管。恢复将替换上述设置与布局；其他数据保留。"
            textSize = 16f
            setTextColor(AeixUi.TEXT)
        })
        export = Button(this).apply {
            text = "导出设置与布局"
            setOnClickListener { choose(true) }
        }
        restore = Button(this).apply {
            text = "从文件恢复设置与布局"
            setOnClickListener { choose(false) }
        }
        column.addView(export)
        column.addView(restore)
        status = TextView(this).apply {
            textSize = 16f
            setTextColor(AeixUi.SECONDARY)
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        column.addView(status)
        column.addView(Button(this).apply { text = "返回"; setOnClickListener { finish() } })
        AeixUi.settingsControls(column)
        val viewport = ScrollView(this).apply {
            isFillViewport = true
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val padding = AeixUi.dp(this, 20)
            viewport.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                column.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + bars.bottom)
                insets
            }
        }
        setContentView(viewport)
        AeixUi.window(window)
        state.changed = { render() }
        render()
    }

    override fun onRetainNonConfigurationInstance(): Any = state

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("restored", state.restored)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        state.changed = null
        confirmation?.setOnDismissListener(null)
        confirmation?.dismiss()
        super.onDestroy()
    }

    private fun render() {
        if (isFinishing || isDestroyed) return
        if (state.restored) setResult(RESULT_OK)
        val blocked = state.busy || SettingsBackupStore.recoveryError != null || state.pending != null
        export.isEnabled = !blocked
        restore.isEnabled = !blocked
        status.text = SettingsBackupStore.recoveryError ?: state.status
        val pending = state.pending ?: return
        if (confirmation?.isShowing == true) return
        confirmation = AlertDialog.Builder(this).setTitle("确认替换设置与布局？")
            .setMessage("设置 ${pending.settings.size} 项\n竖屏按键位置 ${pending.portrait.size} 项\n横屏按键位置 ${pending.landscape.size} 项\n自定义键内容 ${pending.contents.size} 项\n\n仅在点击恢复后写入。原有对应设置会被替换，空布局代表恢复默认布局。建议先导出当前设置。其他私人数据和隐私开关不变。")
            .setNegativeButton("取消") { _, _ -> state.pending = null; state.status = "已取消，设置未更改" }
            .setPositiveButton("恢复") { _, _ ->
                state.pending = null
                work("正在恢复…", { SettingsBackupStore.restore(applicationContext, pending) }) {
                    state.restored = true
                    "恢复完成。返回设置页后将刷新；重新打开键盘查看效果。"
                }
            }.create().apply {
                setOnCancelListener { state.pending = null; state.status = "已取消，设置未更改" }
                setOnDismissListener { confirmation = null; render() }
                show()
            }
    }

    private fun choose(exporting: Boolean) {
        val picker = Intent(if (exporting) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            if (exporting) putExtra(Intent.EXTRA_TITLE, "Aeix-settings-layout-v1.json")
        }
        try {
            startActivityForResult(picker, if (exporting) REQUEST_EXPORT else REQUEST_RESTORE)
        } catch (failure: Exception) {
            state.status = "无法打开系统文件选择器"
            render()
        }
    }

    @Deprecated("System document picker result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode !in setOf(REQUEST_EXPORT, REQUEST_RESTORE)) return
        val uri: Uri = data?.data ?: run { state.status = "已取消，设置未更改"; render(); return }
        if (resultCode != RESULT_OK) return
        val resolver = applicationContext.contentResolver
        if (requestCode == REQUEST_EXPORT) {
            work("正在导出…", {
                val text = SettingsBackupCodec.encode(SettingsBackupStore.snapshot(applicationContext))
                checkNotNull(resolver.openOutputStream(uri, "wt")) { "无法写入所选文件" }.use {
                    it.write(text.toByteArray(Charsets.UTF_8))
                }
            }) { "导出完成。文件未加密，请妥善保管。" }
        } else {
            work("正在校验备份…", {
                checkNotNull(resolver.openInputStream(uri)) { "无法读取所选文件" }.use(SettingsBackupCodec::read)
            }) { snapshot -> state.pending = snapshot; "校验通过，等待确认" }
        }
    }

    private fun <ResultType> work(label: String, operation: () -> ResultType, success: (ResultType) -> String) {
        val retained = state
        retained.busy = true
        retained.status = label
        render()
        executor.execute {
            val result = runCatching(operation)
            Handler(Looper.getMainLooper()).post {
                retained.busy = false
                retained.status = result.fold(success) { failure ->
                    when (failure) {
                        is IllegalArgumentException -> failure.message ?: "备份格式无效，设置未更改"
                        is IllegalStateException -> failure.message ?: "操作失败，请重试"
                        else -> "无法完成操作，请检查文件格式、访问权限或剩余空间"
                    }
                }
                retained.changed?.invoke()
            }
        }
    }

    companion object {
        private const val REQUEST_EXPORT = 831
        private const val REQUEST_RESTORE = 832
        private val executor = Executors.newSingleThreadExecutor()
    }
}
