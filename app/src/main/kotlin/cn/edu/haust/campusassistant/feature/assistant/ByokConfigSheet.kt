package cn.edu.haust.campusassistant.feature.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisIconAction
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.network.recoverable
import com.itos.coui.shape.CouiShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ByokConfigSheet(
    current: ByokConfig,
    onDismiss: () -> Unit,
    onSaved: (ByokConfig) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val iris = IrisKeepsake.palette
    var presetId by remember { mutableStateOf(current.presetId) }
    var name by remember { mutableStateOf(current.name) }
    var baseUrl by remember { mutableStateOf(current.baseUrl) }
    var model by remember { mutableStateOf(current.model) }
    var apiKey by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val same = remember(current, baseUrl) {
        ByokAiStore.normalizeEndpoint(baseUrl) == ByokAiStore.normalizeEndpoint(current.baseUrl)
    }
    val host = remember(baseUrl) { baseUrl.toHttpUrlOrNull()?.host }
    fun update(clear: Boolean) {
        if (changing) return
        val secret = apiKey
        changing = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (clear) recoverable {
                        ByokAiStore.clearApiKey(context)
                        ByokAiStore.readConfig(context)
                    } else ByokAiStore.saveConfig(context, presetId, name, baseUrl, model, secret)
                }
                result.onSuccess {
                    apiKey = ""
                    onSaved(it)
                }.onFailure { error = it.modelHint("未能保存，请检查本机安全设置。") }
            } finally {
                changing = false
                confirming = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!changing) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = CouiShape(30.dp, 2.5f),
        containerColor = iris.card,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("模型设置", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = iris.ink)
                IrisIconAction(onDismiss, enabled = !changing) {
                    Icon(Icons.Outlined.Close, "关闭模型设置", Modifier.size(21.dp), tint = iris.grey)
                }
            }
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("支持 OpenAI 兼容接口。更换地址需要重新填写密钥。", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    byokPresets.forEach { preset ->
                        LiquidChip(
                            text = preset.name, selected = presetId == preset.id,
                            onClick = {
                                if (!changing && preset.id != presetId) {
                                    presetId = preset.id
                                    name = preset.name
                                    baseUrl = preset.baseUrl
                                    model = preset.defaultModel
                                    apiKey = ""
                                    error = null
                                    confirming = false
                                }
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = baseUrl, enabled = !changing, singleLine = true,
                    onValueChange = {
                        if (it != baseUrl) {
                            apiKey = ""
                            baseUrl = it
                            presetId = "custom"
                            name = "自定义模型"
                            error = null
                            confirming = false
                        }
                    },
                    label = { Text("接口地址") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = CouiShape(14.dp, 2.5f), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model, enabled = !changing, singleLine = true,
                    onValueChange = { model = it; error = null; confirming = false },
                    label = { Text("模型名称") },
                    shape = CouiShape(14.dp, 2.5f), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey, enabled = !changing, singleLine = true,
                    onValueChange = { apiKey = it; error = null; confirming = false },
                    label = { Text("API Key") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    visualTransformation = PasswordVisualTransformation(),
                    shape = CouiShape(14.dp, 2.5f), modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    when {
                        current.hasApiKey && same -> "留空沿用本机已保存的密钥。"
                        host != null -> "接收地址  $host"
                        else -> "密钥仅在此设备上加密保存。"
                    }, style = MaterialTheme.typography.bodySmall, color = iris.grey,
                )
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = iris.hueRose) }
            if (confirming) Text("将移除本机密钥。需要再次使用时，请重新填写。", color = iris.hueRose, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current.hasApiKey) LiquidButton(
                    if (confirming) "取消" else "清除密钥", { confirming = !confirming; error = null },
                    Modifier.weight(1f), enabled = !changing, primary = false, contentPadding = PaddingValues(horizontal = 6.dp),
                )
                LiquidButton(
                    if (confirming) "确认清除" else "保存配置", { update(confirming) }, Modifier.weight(1f),
                    enabled = !changing, loading = changing, accentColor = if (confirming) iris.hueRose else iris.iris,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                )
            }
        }
    }
}
