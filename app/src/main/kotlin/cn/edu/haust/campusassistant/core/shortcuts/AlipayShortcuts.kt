package cn.edu.haust.campusassistant.core.shortcuts

import android.content.Context
import android.content.Intent
import android.net.Uri

object AlipayShortcuts {
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"
    const val ALIPAY_SCAN = "alipays://platformapi/startapp?appId=10000007"
    const val UJING_ALIPAY_APP = "alipays://platformapi/startapp?appId=2021002174638299&page=pages%2Fhome%2Fhome"

    private val allowedUrls = setOf(ALIPAY_SCAN, UJING_ALIPAY_APP)

    fun openAllowedAlipayUrl(context: Context, url: String): Boolean {
        if (url !in allowedUrls) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage(ALIPAY_PACKAGE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
