package cn.edu.haust.campusassistant.feature.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LocalLiquidBackdrop
import cn.edu.haust.campusassistant.core.designsystem.rememberOpticalBackdrop
import com.itos.coui.shape.CouiShape
import com.kyant.backdrop.backdrops.layerBackdrop

private data class FastCodeEntry(
    val id: String,
    val title: String,
    val sub: String,
    val badge: String,
    val accent: Color,
    val urls: List<String>,
)

private val IDENTITY_CODES = listOf(
    FastCodeEntry(
        id = "tb-id",
        title = "淘宝 / 菜鸟身份码",
        sub = "驿站扫码免开屏直达",
        badge = "淘",
        accent = Color(0xFFFF5000),
        urls = listOf(
            "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue",
            "tbopen://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue",
            "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code?x-ssr=true",
        ),
    ),
    FastCodeEntry(
        id = "pdd-id",
        title = "拼多多身份码",
        sub = "多多驿站一键亮码",
        badge = "拼",
        accent = Color(0xFFE02E24),
        urls = listOf(
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11&refer_page_name=login&refer_page_sn=10169",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package",
            "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0",
        ),
    ),
)

private val ORDER_ENTRIES = listOf(
    FastCodeEntry(
        id = "tb-orders",
        title = "淘宝待收货",
        sub = "物流与取件码",
        badge = "淘",
        accent = Color(0xFFFF5000),
        urls = listOf(
            "taobao://m.taobao.com/tbopen/index.html?action=ali.open.nav&h5Url=https%3A%2F%2Fh5.m.taobao.com%2Fawp%2Fmtb%2Folist.htm%3FtabCode%3DwaitConfirm",
            "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav&h5Url=https%3A%2F%2Fh5.m.taobao.com%2Fawp%2Fmtb%2Folist.htm%3FtabCode%3DwaitConfirm",
            "https://h5.m.taobao.com/awp/mtb/olist.htm?tabCode=waitConfirm",
        ),
    ),
    FastCodeEntry(
        id = "pdd-orders",
        title = "拼多多待收货",
        sub = "订单与包裹",
        badge = "拼",
        accent = Color(0xFFE02E24),
        urls = listOf(
            "pinduoduo://com.xunmeng.pinduoduo/orders.html?status=wait_receive",
            "pinduoduo://com.xunmeng.pinduoduo/orders.html",
            "https://mobile.yangkeduo.com/orders.html",
        ),
    ),
    FastCodeEntry(
        id = "jd-orders",
        title = "京东订单",
        sub = "快递与签收",
        badge = "京",
        accent = Color(0xFFE1251B),
        urls = listOf(
            "openjd://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22orderlist%22%7D",
            "openapp.jdmobile://",
            "https://order.jd.com/center/list.action",
        ),
    ),
    FastCodeEntry(
        id = "dy-orders",
        title = "抖音订单",
        sub = "主版 / 极速版",
        badge = "抖",
        accent = Color(0xFF111827),
        urls = listOf(
            "snssdk1128://ecom_order_list",
            "snssdk2329://ecom_order_list",
        ),
    ),
    FastCodeEntry(
        id = "ks-orders",
        title = "快手订单",
        sub = "主版 / 极速版",
        badge = "快",
        accent = Color(0xFFFF4906),
        urls = listOf(
            "kwai://webview?url=https%3A%2F%2Fapp.kwaixiaodian.com%2Fpage%2Fkwaishop-trade-order-list-app%3FlayoutType%3D4%26hyId%3DkwaishopOrder",
            "ksnebula://webview?url=https%3A%2F%2Fapp.kwaixiaodian.com%2Fpage%2Fkwaishop-trade-order-list-app%3FlayoutType%3D4%26hyId%3DkwaishopOrder",
            "https://app.kwaixiaodian.com/page/kwaishop-trade-order-list-app?layoutType=4&hyId=kwaishopOrder",
        ),
    ),
    FastCodeEntry(
        id = "dw-orders",
        title = "得物订单",
        sub = "买家待收货",
        badge = "得",
        accent = Color(0xFF00C2C7),
        urls = listOf(
            "dewuapp://m.dewu.com/router/order/buyer/orderList?tabId=0",
            "https://m.dewu.com/",
        ),
    ),
)

private fun launchFastCode(context: Context, entry: FastCodeEntry): Boolean {
    for (url in entry.urls) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (launched) return true
    }
    Toast.makeText(context, "未检测到对应 App，无法打开「${entry.title}」", Toast.LENGTH_SHORT).show()
    return false
}

@Composable
fun FastCodeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val shape = CouiShape(24.dp, 2.5f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = shape,
            color = iris.card,
            contentColor = iris.ink,
            shadowElevation = 18.dp,
        ) {
            val backdrop = rememberOpticalBackdrop()
            Box(Modifier.border(0.5.dp, iris.hairline, shape)) {
                Box(
                    Modifier.matchParentSize()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                        .background(Brush.linearGradient(listOf(iris.irisTint, iris.card, iris.card))),
                )
                CompositionLocalProvider(LocalLiquidBackdrop provides backdrop) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "取件快码",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = iris.ink,
                                )
                                Text(
                                    text = "免开屏一键亮身份码 · 直达各平台待收货",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = iris.grey,
                                )
                            }
                            LiquidCircleButton(onClick = onDismiss, size = 36.dp, contentDescription = "关闭取件快码") {
                                Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                            }
                        }

                        // 2 Hero Identity Codes
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            IDENTITY_CODES.forEach { item ->
                                LiquidButton(
                                    onClick = { if (launchFastCode(context, item)) onDismiss() },
                                    modifier = Modifier.weight(1f),
                                    primary = false,
                                    accentColor = item.accent,
                                    height = 104.dp,
                                    shape = shape,
                                    contentPadding = PaddingValues(12.dp),
                                ) {
                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(item.accent),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(item.badge, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = iris.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = item.sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = iris.grey,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        // 2x3 Order Grid
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ORDER_ENTRIES.chunked(2).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    row.forEach { item ->
                                        LiquidButton(
                                            onClick = { if (launchFastCode(context, item)) onDismiss() },
                                            modifier = Modifier.weight(1f),
                                            primary = false,
                                            height = 54.dp,
                                            shape = shape,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(item.accent),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(item.badge, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = item.title,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = iris.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = item.sub,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontSize = 10.5.sp,
                                                    color = iris.grey,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
