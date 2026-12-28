package cn.edu.haust.campusassistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.edu.haust.campusassistant.core.push.NativePushManager
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class NativePushReceiver : BroadcastReceiver() {
    @Inject lateinit var push: NativePushManager

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PushContract.ACTION_FIRE_PUSH) return
        PushAlarms.withShortWakeLock(context, "fire_push", 5_000) { push.onPushAlarm(intent) }
    }
}
