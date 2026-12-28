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
class LiveCourseActionReceiver : BroadcastReceiver() {
    @Inject lateinit var push: NativePushManager

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            PushContract.ACTION_LIVE_MUTE,
            PushContract.ACTION_LIVE_TOGGLE_DND,
            PushContract.ACTION_LIVE_BOUNDARY,
            PushContract.ACTION_BEDTIME -> {
                PushAlarms.withShortWakeLock(context, "live_action", 5_000) { push.onLiveAction(intent) }
            }
            PushContract.ACTION_DAILY_NOTICE_DIGEST -> {
                val pending = goAsync()
                push.onDigestAlarm(pending::finish)
            }
        }
    }
}
