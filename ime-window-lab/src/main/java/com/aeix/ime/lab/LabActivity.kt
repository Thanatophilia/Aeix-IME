package com.aeix.ime.lab

import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class LabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("AeixIME 测试实验室", style = MaterialTheme.typography.headlineSmall)
                        Text("这是输入法宿主验证原型。先在系统设置中启用 AeixIME Lab Keyboard，再返回此页进行测试。")
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
                        ) {
                            Text("打开输入法设置")
                        }
                        Text("启用后，在任意文本框中切换到 AeixIME Lab Keyboard。键盘上的 Test key 只更新计数，不会向文本框输入文字。")
                    }
                }
            }
        }
    }
}
