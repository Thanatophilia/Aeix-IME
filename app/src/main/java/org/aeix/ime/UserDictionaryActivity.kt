package org.aeix.ime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.concurrent.Executors

class UserDictionaryActivity : Activity() {
    private lateinit var engine: RimeEngine
    private lateinit var list: ListView
    private lateinit var status: TextView
    private val buttons = mutableListOf<Button>()
    private var entries = emptyList<LearnedWord>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = AeixUi.dp(context, 16)
            setPadding(inset, inset, inset, inset)
        }
        panel.addView(TextView(this).apply {
            text = "用户词库管理"
            AeixUi.title(this)
        })
        panel.addView(TextView(this).apply {
            text = "全拼和小鹤共用拼音学习记录。点按词条可编辑或删除。备份未加密，不含自定义短语、个人联想和剪贴板。"
            setTextColor(AeixUi.SECONDARY)
        })
        fun row() = LinearLayout(this).also { panel.addView(it) }
        fun action(row: LinearLayout, label: String, run: () -> Unit) {
            val button = Button(this).apply {
                text = label
                AeixUi.button(this)
                setOnClickListener { run() }
            }
            buttons.add(button)
            row.addView(button, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                val gap = AeixUi.dp(this@UserDictionaryActivity, 3)
                setMargins(gap, gap, gap, gap)
            })
        }
        val manage = row()
        action(manage, "新增") { edit(null) }
        action(manage, "导出") { choose(EXPORT) }
        action(manage, "恢复") { choose(RESTORE) }
        val clear = row()
        action(clear, "清空用户词库") {
            confirm("清空全部拼音学习记录？此操作不可撤销，不影响个人联想和自定义短语。", "清空") {
                refresh("已清空用户词库") { UserLexicon.empty() }
            }
        }
        action(clear, "清空个人联想") {
            confirm("清空个人联想词句和上下文？此操作不可撤销，不影响拼音词库和自定义短语。", "清空") {
                transfer({ PersonalPredictionStore.clear(applicationContext) }) { finishTask("已清空个人联想") }
            }
        }
        status = TextView(this).apply { setTextColor(AeixUi.ACCENT) }
        panel.addView(status)
        list = ListView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(AeixUi.BACKGROUND)
            addHeaderView(panel, null, false)
            adapter = ArrayAdapter<String>(context, android.R.layout.simple_list_item_1)
            setOnItemClickListener { _, _, position, _ ->
                entries.getOrNull(position - headerViewsCount)?.let { edit(it) }
            }
        }
        setContentView(list)
        AeixUi.window(window)
        busy()
        engine = RimeEngine(this) { result ->
            result.onSuccess { refresh() }.onFailure { status.text = "无法打开拼音引擎，请稍后重试。" }
        }
    }

    override fun onDestroy() {
        engine.close()
        super.onDestroy()
    }

    private fun busy() {
        buttons.forEach { it.isEnabled = false }
        list.isEnabled = false
        status.text = "处理中…"
    }

    private fun finishTask(message: String) {
        buttons.forEach { it.isEnabled = true }
        list.isEnabled = true
        status.text = (if (message.isEmpty()) "" else message + " · ") + "共 " + entries.size + " 条"
    }

    private fun refresh(message: String = "", update: (UserLexicon) -> UserLexicon = { it }) {
        busy()
        engine.dictionary(update) { result ->
            result.onSuccess { lexicon ->
                entries = lexicon.visible
                list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1,
                    entries.map { it.text + "    " + it.pinyin + "    ×" + it.commits })
                finishTask(message)
            }.onFailure {
                finishTask(if (it is IllegalArgumentException) "请检查拼音、重复词条或备份格式" else "读写失败或词条已变更，请重新打开")
            }
        }
    }

    private fun confirm(message: String, label: String, run: () -> Unit) {
        AlertDialog.Builder(this).setMessage(message).setNegativeButton("取消", null)
            .setPositiveButton(label) { _, _ -> run() }.show()
    }

    private fun edit(previous: LearnedWord?) {
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun field(label: String, initial: String?, variation: Int) = EditText(this).apply {
            hint = label
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or variation
            imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setText(initial)
            fields.addView(this)
        }
        val phrase = field("词语，例如：星河", previous?.text, 0)
        val code = field("全拼，音节用空格分隔，如 xing he", previous?.pinyin, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        val builder = AlertDialog.Builder(this).setTitle(if (previous == null) "新增词条" else "编辑词条")
            .setView(fields).setPositiveButton("保存", null).setNegativeButton("取消", null)
        if (previous != null) builder.setNeutralButton("删除") { _, _ ->
            confirm("确定从用户词库删除此词条？", "删除") { refresh("已删除") { it.delete(previous) } }
        }
        val dialog = builder.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = phrase.text.toString().trim()
            val pinyin = code.text.toString().trim().lowercase().replace(Regex(" +"), " ")
            if (runCatching { LearnedWord(pinyin, text, "c=1 d=1 t=1") }.isFailure) {
                code.error = "请填写词语和用空格分隔的全拼"
                return@setOnClickListener
            }
            if (entries.any { it != previous && it.pinyin == pinyin && it.text == text }) {
                phrase.error = "词条已存在"
                return@setOnClickListener
            }
            dialog.dismiss()
            refresh("已保存") { it.edit(previous, pinyin, text) }
        }
    }

    private fun choose(request: Int) {
        val export = request == EXPORT
        val intent = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(if (export) "application/octet-stream" else "*/*")
        if (export) intent.putExtra(Intent.EXTRA_TITLE, "Aeix-Pinyin.bin")
        runCatching { startActivityForResult(intent, request) }.onFailure { finishTask("无法打开文件选择器") }
    }

    private fun <Value> transfer(action: () -> Value, success: (Value) -> Unit) {
        busy()
        io.execute {
            val result = runCatching(action)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess(success).onFailure { finishTask("操作失败，请检查文件是否完整及存储权限") }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            EXPORT -> {
                busy()
                engine.dictionary { result ->
                    result.onSuccess { lexicon ->
                        transfer({ checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { lexicon.export(it) } }) {
                            finishTask("已导出 " + lexicon.visible.size + " 条，请妥善保管")
                        }
                    }.onFailure { finishTask("无法读取用户词库") }
                }
            }
            RESTORE -> transfer({ checkNotNull(contentResolver.openInputStream(uri)).use { UserLexicon.restore(it) } }) { restored ->
                finishTask("备份校验通过")
                confirm("用备份中的 " + restored.visible.size + " 条词条替换全部拼音学习记录？不影响个人联想和自定义短语。", "恢复") {
                    refresh("已恢复") { restored }
                }
            }
        }
    }

    private companion object {
        const val EXPORT = 1
        const val RESTORE = 2
        val io = Executors.newSingleThreadExecutor()
    }
}
