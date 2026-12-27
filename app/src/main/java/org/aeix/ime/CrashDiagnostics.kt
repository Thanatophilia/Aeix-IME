package org.aeix.ime

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Looper
import android.util.AtomicFile
import java.io.File

class AeixApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashDiagnostics.install(this)
    }
}

internal enum class CrashStage {
    STARTUP, SETTINGS, CHANGE_CANDIDATE_LIMIT, EXPAND_CANDIDATES, RENDER_PREDICTIONS, RENDER_PINYIN
}

internal object CrashDiagnostics {
    @Volatile private var stage = CrashStage.STARTUP

    fun mark(value: CrashStage) { stage = value }

    internal fun reportFile(context: Context) = File(context.filesDir, "last-crash.txt")

    fun install(context: Context) {
        val delegate = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler(handler(context, delegate))
    }

    internal fun handler(context: Context, delegate: Thread.UncaughtExceptionHandler) =
        Thread.UncaughtExceptionHandler { thread, error ->
            try {
                runCatching { record(context, thread === Looper.getMainLooper().thread, error) }
            } finally {
                delegate.uncaughtException(thread, error)
            }
        }

    fun record(context: Context, mainThread: Boolean, error: Throwable) {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val limit = runCatching { PredictionPrefs.getCandidateLimit(context) }.getOrNull()
        val report = buildString {
            append("Aeix IME crash\n")
            append("version: ").append(version).append('\n')
            append("time_ms: ").append(System.currentTimeMillis()).append('\n')
            append("android_sdk: ").append(Build.VERSION.SDK_INT).append('\n')
            append("stage: ").append(stage.name).append('\n')
            append("candidate_limit: ").append(limit ?: "unknown").append('\n')
            append("thread: ").append(if (mainThread) "main" else "worker").append('\n')
            append(CrashReport.trace(error))
        }
        val file = AtomicFile(reportFile(context))
        val stream = file.startWrite()
        try {
            stream.write(report.toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (failure: Throwable) {
            file.failWrite(stream)
            throw failure
        }
    }

    fun latest(context: Context): String {
        val report = runCatching {
            AtomicFile(reportFile(context)).openRead().use { stream ->
                stream.reader(Charsets.UTF_8).use { it.readText().take(160000) }
            }
        }.getOrNull()
        if (report != null) return report
        if (Build.VERSION.SDK_INT >= 30) {
            val exits = runCatching {
                context.getSystemService(ActivityManager::class.java)
                    ?.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                    ?.filter { it.reason in listOf(ApplicationExitInfo.REASON_CRASH,
                        ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR) }
            }.getOrNull().orEmpty()
            if (exits.isNotEmpty()) return buildString {
                append("尚无本版 Java 异常堆栈。系统退出记录：\n")
                for (exit in exits) {
                    append("time_ms: ").append(exit.timestamp).append(" · reason: ")
                    append(when (exit.reason) {
                        ApplicationExitInfo.REASON_CRASH -> "Java crash"
                        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                        else -> "ANR"
                    }).append('\n')
                }
                append("请复现一次闪退，再重新打开此页。")
            }
        }
        return "尚无崩溃记录。请复现一次闪退，再重新打开此页。"
    }
}
