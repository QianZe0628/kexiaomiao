package cn.edu.haust.campusassistant.core.push

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import cn.edu.haust.campusassistant.R
import java.util.Locale
import org.json.JSONObject

/**
 * 小米澎湃 OS（HyperOS 2/3）焦点通知与超级岛双轨兼容工具：
 * - 仅在 Xiaomi / Redmi / POCO 且 Android < 36 设备上附加 miui.focus.param (param_v2 + param_island) 与 miui.focus.pics；
 * - Android 16 (API 36+) 走原生 Promoted Ongoing + Notification.ProgressStyle；
 * - 任意序列化异常绝不影响标准 Android 通知投递。
 */
object XiaomiFocusIslandHelper {
    private const val KEY_FOCUS_PARAM = "miui.focus.param"
    private const val KEY_FOCUS_PICS = "miui.focus.pics"
    private const val PIC_APP_KEY = "miui.focus.pic_app"

    fun isXiaomiDevice(): Boolean {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
        val brand = Build.BRAND.orEmpty().lowercase(Locale.ROOT)
        return listOf(manufacturer, brand).any {
            it.contains("xiaomi") || it.contains("redmi") || it.contains("poco")
        }
    }

    internal fun shouldAttachXiaomiFocus(
        sdkInt: Int,
        isXiaomi: Boolean,
        promotedAllowed: Boolean,
    ): Boolean = isXiaomi && (sdkInt < 36 || !promotedAllowed)

    fun attachFocusParams(
        ctx: Context,
        builder: Notification.Builder,
        business: String,
        title: String,
        content: String,
        shortChip: String,
        progress: Int,
        accentColorHex: String,
        promotedAllowed: Boolean = false,
    ) {
        if (!shouldAttachXiaomiFocus(Build.VERSION.SDK_INT, isXiaomiDevice(), promotedAllowed)) return
        runCatching {
            val param = buildFocusParamJson(business, title, content, shortChip, progress, accentColorHex)
            val extras = builder.extras
            extras.putString(KEY_FOCUS_PARAM, param)

            val pics = Bundle().apply {
                putParcelable(PIC_APP_KEY, Icon.createWithResource(ctx, R.drawable.ic_stat_kexiaomiao))
            }
            extras.putBundle(KEY_FOCUS_PICS, pics)
        }
    }

    internal fun buildFocusParamJson(
        business: String,
        title: String,
        content: String,
        shortChip: String,
        progress: Int,
        accentColorHex: String,
    ): String {
        val safeProgress = progress.coerceIn(0, 100)
        val safeTitle = safeStr(title, 18)
        val safeContent = safeStr(content, 32)
        val safeChip = safeStr(shortChip, 6)
        val colorHex = accentColorHex.trim().ifEmpty { "#5560F5" }

        val baseInfo = JSONObject()
            .put("type", 2)
            .put("title", safeTitle)
            .put("content", safeContent)
            .put("subContent", safeChip)
            .put("colorTitle", "#1A1A1A")
            .put("colorTitleDark", "#F5F7FA")

        val progressInfo = JSONObject()
            .put("progress", safeProgress)
            .put("colorProgress", colorHex)

        val picInfo = JSONObject().put("type", 1).put("pic", PIC_APP_KEY)
        val imageTextLeft = JSONObject()
            .put("type", 1)
            .put("picInfo", picInfo)
            .put("textInfo", JSONObject().put("title", safeStr(safeTitle, 8)))

        val textInfoRight = JSONObject()
            .put("title", safeChip)
            .put("showHighlightColor", true)

        val bigIslandArea = JSONObject()
            .put("imageTextInfoLeft", imageTextLeft)
            .put("sameWidthDigitInfo", textInfoRight)

        val smallIslandArea = JSONObject()
            .put("combinePicInfo", JSONObject().put("picInfo", picInfo))

        val paramIsland = JSONObject()
            .put("islandProperty", 1)
            .put("highlightColor", colorHex)
            .put("bigIslandArea", bigIslandArea)
            .put("smallIslandArea", smallIslandArea)

        val paramV2 = JSONObject()
            .put("business", business)
            .put("ticker", "$safeTitle · $safeChip")
            .put("tickerPic", PIC_APP_KEY)
            .put("enableFloat", false)
            .put("islandFirstFloat", false)
            .put("updatable", true)
            .put("baseInfo", baseInfo)
            .put("progressInfo", progressInfo)
            .put("param_island", paramIsland)

        return JSONObject().put("param_v2", paramV2).toString()
    }

    private fun safeStr(raw: String, maxLen: Int): String {
        val value = raw.trim()
        val end = value.offsetByCodePoints(0, minOf(maxLen, value.codePointCount(0, value.length)))
        return value.substring(0, end)
    }
}
