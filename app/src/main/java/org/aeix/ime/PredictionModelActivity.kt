package org.aeix.ime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors

/** Manages built-in, downloaded, and locally imported prediction models. */
class PredictionModelActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "Aeix-ModelSettings") }
    private val main = Handler(Looper.getMainLooper())
    private var destroyed = false
    private var busy = false
    private var remoteLoaded = false
    private var remoteModels: List<RemotePredictionModel> = emptyList()
    private lateinit var currentView: TextView
    private lateinit var personalSwitch: Switch
    private lateinit var personalStatsView: TextView
    private lateinit var clearPersonalButton: Button
    private lateinit var builtinContainer: LinearLayout
    private lateinit var installedContainer: LinearLayout
    private lateinit var remoteContainer: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var checkButton: Button
    private lateinit var importButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(AeixUi.BACKGROUND)
        }
        column.addView(TextView(this).apply {
            text = "联想模型"
            AeixUi.title(this)
        })
        currentView = TextView(this).apply {
            textSize = 15f
            setTextColor(AeixUi.TEXT)
            setPadding(0, 0, 0, dp(12))
            contentDescription = "当前联想模型"
        }
        column.addView(currentView)
        column.addView(sectionHeading("本机个性化"))
        personalSwitch = Switch(this).apply {
            text = "本机个性化联想"
            contentDescription = "本机个性化联想"
            isChecked = PredictionPrefs.isPersonalEnabled(this@PredictionModelActivity)
            setOnCheckedChangeListener { _, checked ->
                PredictionPrefs.setPersonalEnabled(applicationContext, checked)
                setStatus(if (checked) "已开启本机个性化学习" else "已关闭本机个性化学习")
            }
        }
        column.addView(personalSwitch)
        column.addView(description("只在本机记录你上屏的中文词句与上下文，用于把常用表达排在前面；不上传，不记录密码或敏感输入框，可随时清空。"))
        personalStatsView = TextView(this).apply {
            textSize = 14f
            setTextColor(AeixUi.SECONDARY)
            setPadding(0, dp(2), 0, dp(6))
        }
        column.addView(personalStatsView)
        clearPersonalButton = Button(this).apply {
            text = "清空本机学习数据"
            contentDescription = "清空本机学习数据"
            setOnClickListener { confirmClearPersonal() }
        }
        column.addView(clearPersonalButton)
        column.addView(sectionHeading("本地模型"))
        builtinContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(builtinContainer)
        installedContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(installedContainer)
        column.addView(sectionHeading("在线模型"))
        column.addView(description("从 GitHub Release 的模型清单获取可选模型。仅在你点击检查或下载时联网。"))
        checkButton = Button(this).apply {
            text = "检查可用模型"
            contentDescription = "检查可用模型"
            setOnClickListener { checkRemote() }
        }
        column.addView(checkButton)
        remoteContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        column.addView(remoteContainer)
        column.addView(sectionHeading("导入模型包"))
        column.addView(description("选择本地 .aixmodel 文件；导入与校验无需联网。"))
        importButton = Button(this).apply {
            text = "导入模型包"
            contentDescription = "导入模型包"
            setOnClickListener { pickPack() }
        }
        column.addView(importButton)
        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(AeixUi.SECONDARY)
            setPadding(0, dp(12), 0, dp(12))
        }
        column.addView(statusView)
        column.addView(Button(this).apply {
            text = "完成"
            contentDescription = "完成模型设置"
            setOnClickListener { finish() }
        })
        AeixUi.settingsControls(column)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(column)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
        }
        setContentView(scroll)
        AeixUi.window(window)
        refreshModels()
        refreshPersonalStats()
    }

    private fun dp(value: Int) = AeixUi.dp(this, value)

    private fun sectionHeading(label: String) = TextView(this).apply {
        text = label
        textSize = 17f
        setTextColor(AeixUi.TEXT)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(14), 0, dp(6))
    }

    private fun description(value: String) = TextView(this).apply {
        text = value
        textSize = 14f
        setTextColor(AeixUi.SECONDARY)
        setPadding(0, dp(2), 0, dp(6))
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun setStatus(message: String, error: Boolean = false) {
        statusView.text = message
        statusView.setTextColor(if (error) 0xFFB3261E.toInt() else AeixUi.SECONDARY)
    }

    private fun setBusy(value: Boolean, message: String? = null) {
        busy = value
        if (::checkButton.isInitialized) checkButton.isEnabled = !value
        if (::importButton.isInitialized) importButton.isEnabled = !value
        if (::clearPersonalButton.isInitialized) clearPersonalButton.isEnabled = !value
        if (message != null) setStatus(message)
    }

    private fun refreshPersonalStats() {
        val app = applicationContext
        worker.execute {
            val result = runCatching { PersonalPredictionStore.stats(app) }
            main.post {
                if (destroyed || !::personalStatsView.isInitialized) return@post
                result.fold(
                    onSuccess = { stats ->
                        personalStatsView.text = if (stats.entries == 0) "尚未学习本机词句。"
                        else "已学习 ${stats.contexts} 个上下文 / ${stats.tokens} 个词句（${stats.entries} 条记录）"
                    },
                    onFailure = { personalStatsView.text = "无法读取本机学习数据。" }
                )
            }
        }
    }

    private fun confirmClearPersonal() {
        if (busy) return
        AlertDialog.Builder(this)
            .setTitle("清空本机学习数据")
            .setMessage("确定清空本机记录的联想词句和上下文吗？清空后无法恢复，且不会影响已安装的模型包。")
            .setPositiveButton("清空") { _, _ -> clearPersonalData() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun clearPersonalData() {
        if (busy) return
        setBusy(true, "正在清空本机学习数据…")
        val app = applicationContext
        worker.execute {
            val result = runCatching { PersonalPredictionStore.clear(app) }
            main.post {
                if (destroyed) return@post
                setBusy(false)
                result.fold(
                    onSuccess = {
                        setStatus("已清空本机学习数据")
                        refreshPersonalStats()
                    },
                    onFailure = { setStatus("清空失败：${it.message ?: "未知错误"}", error = true) }
                )
            }
        }
    }

    private fun refreshModels() {
        val app = applicationContext
        worker.execute {
            val result = runCatching {
                Triple(
                    PredictionModelStore.builtinModel(app),
                    PredictionModelStore.installedModels(app),
                    PredictionModelStore.activeModel(app)
                )
            }
            main.post {
                if (destroyed) return@post
                result.fold(
                    onSuccess = { (builtin, installed, active) ->
                        if (active != null && PredictionPrefs.getActiveModelId(app) != active.id) {
                            PredictionPrefs.setActiveModelId(app, active.id)
                        }
                        renderModels(builtin, installed, active)
                    },
                    onFailure = { setStatus("无法读取本机模型：${it.message ?: "未知错误"}", error = true) }
                )
            }
        }
    }

    private fun renderModels(
        builtin: PredictionModelInfo?,
        installed: List<PredictionModelInfo>,
        active: PredictionModelInfo?
    ) {
        currentView.text = if (active == null) "当前没有可用的联想模型"
        else "当前启用：${active.name}（v${active.version}，${formatSize(active.sizeBytes)}）"
        builtinContainer.removeAllViews()
        if (builtin == null) {
            builtinContainer.addView(description("未找到内置离线预测资源。"))
        } else {
            val actions = mutableListOf<Pair<String, () -> Unit>>()
            if (active?.id != builtin.id) actions.add("启用" to { activateModel(builtin) })
            builtinContainer.addView(modelCard(
                title = "${builtin.name} v${builtin.version}",
                lines = listOfNotNull(
                    builtin.description.takeIf { it.isNotBlank() },
                    "许可：${builtin.license}",
                    "大小：${formatSize(builtin.sizeBytes)}",
                    if (active?.id == builtin.id) "状态：当前启用" else null
                ),
                actions = actions
            ))
        }
        installedContainer.removeAllViews()
        if (installed.isEmpty()) {
            installedContainer.addView(description("尚未安装可切换的模型包。"))
        } else {
            installed.forEach { model ->
                val actions = mutableListOf<Pair<String, () -> Unit>>()
                if (active?.id != model.id) actions.add("启用" to { activateModel(model) })
                actions.add("删除" to { confirmDelete(model) })
                installedContainer.addView(modelCard(
                    title = "${model.name} v${model.version}",
                    lines = listOfNotNull(
                        model.description.takeIf { it.isNotBlank() },
                        "许可：${model.license}",
                        "大小：${formatSize(model.sizeBytes)}",
                        if (active?.id == model.id) "状态：当前启用" else null
                    ),
                    actions = actions
                ))
            }
        }
        renderRemote(installed)
    }

    private fun renderRemote(installed: List<PredictionModelInfo>) {
        remoteContainer.removeAllViews()
        if (!remoteLoaded) {
            remoteContainer.addView(description("点击“检查可用模型”获取列表。"))
            return
        }
        if (remoteModels.isEmpty()) {
            remoteContainer.addView(description("模型清单中没有可用模型。"))
            return
        }
        remoteModels.forEach { remote ->
            val local = installed.firstOrNull { it.id == remote.id }
            val actions = mutableListOf<Pair<String, () -> Unit>>()
            if (local == null) actions.add("下载" to { startDownload(remote) })
            else if (local.version != remote.version) actions.add("更新" to { startDownload(remote) })
            remoteContainer.addView(modelCard(
                title = "${remote.name} v${remote.version}",
                lines = listOfNotNull(
                    remote.description.takeIf { it.isNotBlank() },
                    "许可：${remote.license}",
                    "大小：${formatSize(remote.sizeBytes)}",
                    if (local != null && local.version == remote.version) "状态：已安装" else null
                ),
                actions = actions
            ))
        }
    }

    private fun modelCard(title: String, lines: List<String>, actions: List<Pair<String, () -> Unit>>): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = AeixUi.surface(this@PredictionModelActivity)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        card.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(AeixUi.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        lines.forEach { line ->
            card.addView(TextView(this).apply {
                text = line
                textSize = 14f
                setTextColor(AeixUi.SECONDARY)
                setPadding(0, dp(2), 0, 0)
            })
        }
        if (actions.isNotEmpty()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            actions.forEachIndexed { index, (label, action) ->
                val button = Button(this@PredictionModelActivity).apply {
                    text = label
                    setOnClickListener { action() }
                }
                AeixUi.button(button)
                row.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) leftMargin = dp(6)
                })
            }
            card.addView(row)
        }
        return card
    }

    private fun activateModel(model: PredictionModelInfo) {
        if (busy) return
        PredictionPrefs.setActiveModelId(applicationContext, model.id)
        setStatus("已启用 ${model.name}")
        refreshModels()
    }

    private fun confirmDelete(model: PredictionModelInfo) {
        if (busy) return
        AlertDialog.Builder(this)
            .setTitle("删除模型")
            .setMessage("确定删除“${model.name}”吗？删除后会回到内置模型。")
            .setPositiveButton("删除") { _, _ -> deleteModel(model) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun deleteModel(model: PredictionModelInfo) {
        if (busy) return
        setBusy(true, "正在删除 ${model.name}…")
        val app = applicationContext
        worker.execute {
            val deleted = PredictionModelStore.deleteModel(app, model.id)
            main.post {
                if (destroyed) return@post
                setBusy(false)
                setStatus(if (deleted) "已删除 ${model.name}" else "无法删除 ${model.name}", error = !deleted)
                refreshModels()
            }
        }
    }

    private fun checkRemote() {
        if (busy) return
        setBusy(true, "正在获取模型列表…")
        worker.execute {
            val result = runCatching { PredictionModelStore.fetchManifest() }
            main.post {
                if (destroyed) return@post
                setBusy(false)
                result.fold(
                    onSuccess = { models ->
                        remoteLoaded = true
                        remoteModels = models
                        setStatus("找到 ${models.size} 个在线模型")
                        refreshModels()
                    },
                    onFailure = { setStatus("无法获取模型列表：${it.message ?: "网络错误"}", error = true) }
                )
            }
        }
    }

    private fun startDownload(remote: RemotePredictionModel) {
        if (busy) return
        setBusy(true, "正在下载 ${remote.name}…")
        val app = applicationContext
        worker.execute {
            val result = runCatching {
                PredictionModelStore.downloadPack(app, remote) { done, total ->
                    if (total > 0) {
                        val percent = ((done * 100) / total).toInt()
                        main.post {
                            if (!destroyed) setStatus("正在下载 ${remote.name}… $percent%")
                        }
                    }
                }
            }
            main.post {
                if (destroyed) return@post
                setBusy(false)
                result.fold(
                    onSuccess = { model ->
                        PredictionPrefs.setActiveModelId(app, model.id)
                        setStatus("已下载并启用 ${model.name} v${model.version}")
                        refreshModels()
                    },
                    onFailure = { setStatus("下载失败：${it.message ?: "网络错误"}", error = true) }
                )
            }
        }
    }

    private fun pickPack() {
        if (busy) return
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(picker, REQUEST_IMPORT)
        } catch (_: Exception) {
            setStatus("无法打开文件选择器", error = true)
        }
    }

    @Deprecated("System document picker result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        importPack(uri)
    }

    private fun importPack(uri: Uri) {
        if (busy) return
        setBusy(true, "正在导入模型包…")
        val app = applicationContext
        worker.execute {
            val result = runCatching {
                val input = app.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
                input.use { PredictionModelStore.installPack(app, it) }
            }
            main.post {
                if (destroyed) return@post
                setBusy(false)
                result.fold(
                    onSuccess = { model ->
                        PredictionPrefs.setActiveModelId(app, model.id)
                        setStatus("已导入并启用 ${model.name} v${model.version}")
                        refreshModels()
                    },
                    onFailure = { setStatus("导入失败：${it.message ?: "无效的模型包"}", error = true) }
                )
            }
        }
    }

    override fun onDestroy() {
        destroyed = true
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_IMPORT = 811
    }
}
