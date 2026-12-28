package cn.edu.haust.campusassistant

import android.app.job.JobParameters
import android.app.job.JobService
import cn.edu.haust.campusassistant.feature.chargers.ChargePollScheduler
import java.util.concurrent.Executors

/**
 * 15 分钟周期充电空位提醒后台轮询 JobService（Android 原生 JobScheduler，零额外依赖）。
 * 仅携带匿名设备凭证访问 https://charge.qianze.top/api/v1/notify/pending。
 */
class ChargePollJobService : JobService() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onStartJob(params: JobParameters): Boolean {
        executor.execute {
            val shouldReschedule = runCatching {
                ChargePollScheduler.executePollSync(applicationContext)
            }.getOrDefault(false)
            jobFinished(params, shouldReschedule)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
