package org.aeix.ime

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/** Hosts Android's document picker for clipboard history backup and restore. */
class ClipboardTransferActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val export = intent.getBooleanExtra(EXTRA_EXPORT, false)
        val picker = if (export) Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "Aeix-clipboard-history.json")
        } else Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
        }
        try {
            startActivityForResult(picker, if (export) REQUEST_EXPORT else REQUEST_IMPORT)
        } catch (error: Exception) {
            Toast.makeText(this, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("System document picker result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) { finish(); return }
        val uri: Uri = data.data!!
        val history = ClipboardHistory.get(this)
        when (requestCode) {
            REQUEST_EXPORT -> history.exportTo(uri) { result ->
                result.onSuccess { count -> Toast.makeText(this, "已导出 $count 条剪贴板记录", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this, it.message ?: "导出失败", Toast.LENGTH_LONG).show() }
                finish()
            }
            REQUEST_IMPORT -> history.importFrom(uri) { result ->
                result.onSuccess { count -> Toast.makeText(this, "已导入剪贴板记录，共 $count 条", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this, it.message ?: "导入失败", Toast.LENGTH_LONG).show() }
                finish()
            }
            else -> finish()
        }
    }

    companion object {
        const val EXTRA_EXPORT = "clipboard_export"
        private const val REQUEST_EXPORT = 801
        private const val REQUEST_IMPORT = 802
    }
}
