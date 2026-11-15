package com.suixuan.app.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import com.suixuan.app.settings.AppSettings
import com.suixuan.app.settings.ThemeMode

@Composable
fun SettingsScreen(
    settings: AppSettings,
    error: String?,
    onTheme: (ThemeMode) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onRestoreLastTool: (Boolean) -> Unit,
    onRetryRead: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember(context) { installedVersion(context) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("偏好设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        error?.let { message ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = onRetryRead, modifier = Modifier.testTag("retrySettings")) {
                        Text("重试设置")
                    }
                }
            }
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("外观", style = MaterialTheme.typography.titleLarge)
            ThemeMode.entries.forEach { mode ->
                val label = when (mode) {
                    ThemeMode.SYSTEM -> "跟随系统"
                    ThemeMode.LIGHT -> "浅色"
                    ThemeMode.DARK -> "深色"
                }
                Row(
                    Modifier.fillMaxWidth().selectable(
                        selected = settings.themeMode == mode,
                        role = Role.RadioButton,
                        onClick = { onTheme(mode) },
                    ).testTag("theme${mode.name}").padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = settings.themeMode == mode, onClick = null)
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        PreferenceSwitch(
            "减少动画", "直接揭示已保存的结果，抽取规则保持一致。",
            settings.reduceMotion, "reduceMotion", onReduceMotion,
        )
        PreferenceSwitch(
            "恢复上次工具", "下次启动回到上次使用的工具；关闭后从转盘开始。",
            settings.restoreLastTool, "restoreLastTool", onRestoreLastTool,
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("应用信息", style = MaterialTheme.typography.titleLarge)
                Text(version, modifier = Modifier.testTag("appVersion"))
                Text("离线与隐私", style = MaterialTheme.typography.titleMedium)
                Text("应用无需网络权限，不上传候选、答案、模板或历史记录。数据保存在当前设备，卸载应用会删除本地数据。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("灵感球从本地答案池随机抽取，不调用联网模型。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PreferenceSwitch(
    title: String,
    description: String,
    value: Boolean,
    tag: String,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = value, role = Role.Switch, onValueChange = change)
            .testTag(tag).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = value, onCheckedChange = null)
    }
}

@Suppress("DEPRECATION")
private fun installedVersion(context: Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    "版本 ${info.versionName.orEmpty()}（${PackageInfoCompat.getLongVersionCode(info)}）"
}.getOrDefault("版本信息暂不可用")
