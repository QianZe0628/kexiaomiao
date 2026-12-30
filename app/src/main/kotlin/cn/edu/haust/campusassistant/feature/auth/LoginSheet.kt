package cn.edu.haust.campusassistant.feature.auth

import cn.edu.haust.campusassistant.core.designsystem.LiquidSwitch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import cn.edu.haust.campusassistant.core.designsystem.IrisIconAction
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.LocalLiquidBackdrop
import cn.edu.haust.campusassistant.feature.main.CampusLoginState
import com.itos.coui.shape.CouiShape

internal val LocalManualSchoolLogin = staticCompositionLocalOf<((String) -> Unit)?> { null }

@Composable
fun LoginSheet(
    state: CampusLoginState,
    rememberPassword: Boolean,
    onSubmit: (String, String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onChaoxingLogin: (() -> Unit)? = null,
    chaoxingLoginUnavailableReason: String? = null,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val onManualLogin = LocalManualSchoolLogin.current
    var username by rememberSaveable { mutableStateOf(state.username) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var rememberPasswordChoice by rememberSaveable { mutableStateOf(rememberPassword) }
    var selectedMode by rememberSaveable { mutableIntStateOf(0) }
    val schoolMode = selectedMode == 0 || onChaoxingLogin == null || state.submitting
    LaunchedEffect(state.username) {
        if (username.isBlank() && state.username.isNotBlank()) {
            username = state.username
        }
    }
    val usingSavedPassword = state.hasSavedPassword &&
        state.savedUsername.isNotBlank() &&
        username.trim() == state.savedUsername &&
        password.isEmpty()
    val canSubmit = username.isNotBlank() && (password.isNotEmpty() || usingSavedPassword)
    val dismiss = { if (!state.submitting) onDismiss() }

    DisposableEffect(Unit) {
        onDispose {
            password = ""
            passwordVisible = false
        }
    }

    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = !state.submitting,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        val focus = LocalFocusManager.current
        val submit: () -> Unit = {
            if (canSubmit && !state.submitting) {
                focus.clearFocus()
                passwordVisible = false
                onSubmit(username, password, rememberPasswordChoice)
            }
        }
        val fieldShape = CouiShape(14.dp, 2.5f)
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = iris.iris,
            unfocusedBorderColor = iris.outline,
            cursorColor = iris.iris,
            focusedContainerColor = iris.ground,
            unfocusedContainerColor = iris.ground,
        )

        CompositionLocalProvider(LocalLiquidBackdrop provides null) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = if (dark) iris.ground else iris.groundTop,
                contentColor = iris.ink,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().imePadding().safeDrawingPadding().padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().heightIn(min = 64.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(shape = CircleShape, color = iris.card, border = BorderStroke(Dp.Hairline, iris.outline)) {
                            IrisIconAction(onClick = dismiss, enabled = !state.submitting, modifier = Modifier.size(46.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = iris.card,
                            contentColor = iris.iris,
                            border = BorderStroke(Dp.Hairline, iris.outline),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                                Text("本机加密存储", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
                            .verticalScroll(rememberScrollState()).padding(top = 22.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Text(
                            text = if (schoolMode) "教务统一认证" else "登录学习通",
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        if (onChaoxingLogin != null) {
                            LiquidSegmentedControl(
                                items = listOf("教务", "学习通"),
                                selectedIndex = if (schoolMode) 0 else 1,
                                onSelect = { index ->
                                    if (!state.submitting && index != selectedMode) {
                                        focus.clearFocus()
                                        password = ""
                                        passwordVisible = false
                                        selectedMode = index
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Surface(
                            shape = CouiShape(22.dp, 2.5f),
                            color = iris.card,
                            contentColor = iris.ink,
                            border = BorderStroke(Dp.Hairline, iris.outline),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (schoolMode) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("学号", style = MaterialTheme.typography.labelLarge)
                                        OutlinedTextField(
                                            value = username,
                                            onValueChange = { username = it },
                                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "学号" },
                                            enabled = !state.submitting,
                                            singleLine = true,
                                            shape = fieldShape,
                                            colors = fieldColors,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("密码", style = MaterialTheme.typography.labelLarge)
                                        OutlinedTextField(
                                            value = password,
                                            onValueChange = { password = it },
                                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "密码" },
                                            enabled = !state.submitting,
                                            singleLine = true,
                                            shape = fieldShape,
                                            colors = fieldColors,
                                            placeholder = if (usingSavedPassword) {
                                                {
                                                    Text(
                                                        "已记住密码，可直接登录",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = iris.iris,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            } else null,
                                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = {
                                                IrisIconAction(onClick = { passwordVisible = !passwordVisible }, enabled = !state.submitting) {
                                                    Icon(
                                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                        contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                                                    )
                                                }
                                            },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(onDone = { submit() }),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("记住密码（本机加密存储）", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        LiquidSwitch(
                                            checked = rememberPasswordChoice,
                                            onCheckedChange = { rememberPasswordChoice = it },
                                            enabled = !state.submitting,
                                            modifier = Modifier.semantics { contentDescription = "记住密码（本机加密存储）" },
                                        )
                                    }
                                    val message = if (state.submitting) state.statusText else state.error
                                    if (message != null) {
                                        Text(
                                            message,
                                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (state.submitting) iris.iris else MaterialTheme.colorScheme.error,
                                        )
                                    }
                                    LiquidButton(
                                        text = when {
                                            state.submitting -> "正在认证…"
                                            state.error != null -> "重试"
                                            usingSavedPassword -> "使用已记住密码登录"
                                            else -> "登录教务"
                                        },
                                        onClick = submit,
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = canSubmit || state.submitting,
                                        loading = state.submitting,
                                    )
                                    LiquidButton(
                                        text = "手动统一认证（网页登录）",
                                        onClick = {
                                            focus.clearFocus()
                                            password = ""
                                            passwordVisible = false
                                            onManualLogin?.invoke(username)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        primary = false,
                                        enabled = onManualLogin != null && !state.submitting,
                                    )
                                } else {
                                    Text(
                                        chaoxingLoginUnavailableReason ?: "在学习通官方页面完成登录。",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = iris.body,
                                    )
                                    LiquidButton(
                                        text = "学习通登录",
                                        onClick = onChaoxingLogin,
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = chaoxingLoginUnavailableReason == null,
                                    )
                                }
                            }
                        }
                        if (schoolMode) {
                            Text("直连学校统一身份认证", style = MaterialTheme.typography.bodySmall, color = iris.body)
                        }
                    }
                }
            }
        }
    }
}
