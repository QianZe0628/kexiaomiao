package cn.edu.haust.campusassistant.feature.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.haust.campusassistant.BuildConfig
import cn.edu.haust.campusassistant.R
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.feature.profile.ProfileUpdateState
import cn.edu.haust.scraper.updater.UpdateManifest
import com.itos.coui.shape.CouiShape
import java.util.Locale

internal fun shouldAutoShowUpdatePrompt(
    availableVersionCode: Int,
    ignoredVersionCode: Int,
    dismissedInSession: Boolean,
): Boolean = !dismissedInSession && availableVersionCode > 0 && availableVersionCode != ignoredVersionCode

private fun formatApkSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.CHINA, "%.1f MB", mb)
}

@Composable
internal fun AutoUpdatePushDialog(
    manifest: UpdateManifest,
    update: ProfileUpdateState,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onIgnoreVersion: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val sizeText = formatApkSize(manifest.sizeBytes)
    val progress = update.downloadProgress

    Dialog(
        onDismissRequest = { if (!update.installing) onLater() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !update.installing,
            dismissOnClickOutside = !update.installing,
        ),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = CouiShape(26.dp, 2.5f),
            color = if (dark) Color(0xFF151E33) else Color.White,
            border = BorderStroke(0.9.dp, if (dark) Color(0x33B9D3FF) else Color(0x1A293C69)),
            shadowElevation = 18.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_kexiaomiao_brand),
                        contentDescription = null,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "发现新版本 v${manifest.versionName}",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        Text(
                            text = listOfNotNull(
                                "v${BuildConfig.VERSION_NAME} → v${manifest.versionName}",
                                sizeText.takeIf(String::isNotBlank),
                                if (update.beta) "Beta" else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = iris.iris,
                        )
                    }
                    if (!update.installing) {
                        LiquidCircleButton(onClick = onLater, size = 34.dp, contentDescription = "稍后更新") {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                modifier = Modifier.align(Alignment.Center).size(17.dp),
                                tint = iris.grey,
                            )
                        }
                    }
                }

                if (manifest.releaseNotes.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(CouiShape(16.dp, 2.5f))
                            .background(if (dark) Color(0xFF1D2944) else iris.ground)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = manifest.releaseNotes.trim(),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 20.sp),
                            color = iris.body,
                        )
                    }
                }

                if (update.installing) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val statusLabel = when {
                            progress != null && progress in 1..99 -> "正在下载安装包… $progress%"
                            progress == 100 -> "下载完成，正在校验并拉起安装…"
                            else -> update.message ?: "正在连接高速镜像源…"
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = iris.iris,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (progress != null && progress in 0..100) {
                            LinearProgressIndicator(
                                progress = { progress / 100f },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = iris.iris,
                                trackColor = iris.chip,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = iris.iris,
                                trackColor = iris.chip,
                            )
                        }
                    }
                } else if (!update.message.isNullOrBlank()) {
                    Text(
                        text = update.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if ("失败" in update.message || "无法" in update.message) iris.hueRose else iris.grey,
                    )
                }

                LiquidButton(
                    text = if (update.installing) "正在下载更新…" else "立即下载并安装",
                    onClick = onInstall,
                    enabled = !update.installing,
                    loading = update.installing,
                    leadingIcon = Icons.Outlined.SystemUpdate,
                    height = 48.dp,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!update.installing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = onIgnoreVersion,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("忽略此版本", style = MaterialTheme.typography.labelMedium, color = iris.grey)
                        }
                        TextButton(
                            onClick = onLater,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("稍后再说", style = MaterialTheme.typography.labelMedium, color = iris.body)
                        }
                    }
                }
            }
        }
    }
}
