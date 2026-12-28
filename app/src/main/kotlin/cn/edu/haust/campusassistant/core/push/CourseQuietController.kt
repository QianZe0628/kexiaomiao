package cn.edu.haust.campusassistant.core.push

import android.app.NotificationManager
import android.app.NotificationManager.INTERRUPTION_FILTER_ALL
import android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
import android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.media.AudioManager.STREAM_MUSIC
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class CourseQuietController @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.pushPreferences()
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private val audio get() = context.getSystemService(AudioManager::class.java)

    fun saveConfig(editor: SharedPreferences.Editor, config: LiveCourseConfig) {
        editor.putBoolean(AUTO_DND, config.autoDnd)
            .putBoolean(AUTO_MUTE_MEDIA, config.autoMuteMedia)
            .putString(SOUND_MODE, config.soundMode)
            .putInt(LEAD_MINUTES, LiveCourseLogic.quietMinutes(config.quietLeadMinutes))
            .putInt(RESTORE_MINUTES, LiveCourseLogic.quietMinutes(config.quietDelayRestoreMinutes))
    }

    fun readConfig(config: LiveCourseConfig): LiveCourseConfig = config.copy(
        autoDnd = prefs.getBoolean(AUTO_DND, false),
        autoMuteMedia = prefs.getBoolean(AUTO_MUTE_MEDIA, false),
        soundMode = prefs.getString(SOUND_MODE, "silent") ?: "silent",
        quietLeadMinutes = prefs.getInt(LEAD_MINUTES, 0),
        quietDelayRestoreMinutes = prefs.getInt(RESTORE_MINUTES, 0),
    )

    fun hasPolicyAccess(): Boolean = notifications?.isNotificationPolicyAccessGranted == true

    fun isDndOn(): Boolean {
        val filter = notifications?.currentInterruptionFilter ?: INTERRUPTION_FILTER_UNKNOWN
        return filter != INTERRUPTION_FILTER_ALL && filter != INTERRUPTION_FILTER_UNKNOWN
    }

    fun ownsQuietState(): Boolean = prefs.getBoolean(DND_OWNED, false) || prefs.getBoolean(MEDIA_OWNED, false)

    fun toggleManualDnd() {
        val manager = notifications?.takeIf { it.isNotificationPolicyAccessGranted } ?: return
        if (runCatching {
                manager.setInterruptionFilter(if (isDndOn()) INTERRUPTION_FILTER_ALL else INTERRUPTION_FILTER_PRIORITY)
            }.isSuccess
        ) {
            prefs.edit().remove(DND_OWNED).putBoolean(MANUAL_DND, true).apply()
        }
    }

    fun update(config: LiveCourseConfig, inQuietWindow: Boolean) {
        val shouldDnd = inQuietWindow && config.autoDnd
        val shouldMute = inQuietWindow && config.autoMuteMedia
        val dndOwned = prefs.getBoolean(DND_OWNED, false)
        val mediaOwned = prefs.getBoolean(MEDIA_OWNED, false)
        val manualDnd = prefs.getBoolean(MANUAL_DND, false)
        if (!shouldDnd && manualDnd) prefs.edit().remove(MANUAL_DND).apply()
        if (!shouldDnd && !shouldMute && !dndOwned && !mediaOwned) return

        val manager = notifications?.takeIf { it.isNotificationPolicyAccessGranted }
        val previousFilter = if (shouldDnd && !dndOwned && !manualDnd) {
            manager?.currentInterruptionFilter ?: INTERRUPTION_FILTER_UNKNOWN
        } else INTERRUPTION_FILTER_UNKNOWN
        val audioManager = audio
        if (!shouldMute && mediaOwned && audioManager != null) restoreMedia(audioManager)
        if (!shouldDnd && dndOwned) restoreDnd(manager)
        if (shouldMute && !mediaOwned && audioManager != null) muteMedia(audioManager, config.soundMode)
        if (manager != null && previousFilter != INTERRUPTION_FILTER_UNKNOWN) enterDnd(manager, previousFilter)
    }

    private fun muteMedia(audio: AudioManager, soundMode: String) {
        if (audio.isVolumeFixed) return
        val ringer = if (soundMode == "vibrate") AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_SILENT
        val saved = prefs.edit().putBoolean(MEDIA_OWNED, true)
            .putInt(PREVIOUS_VOLUME, audio.getStreamVolume(STREAM_MUSIC))
            .putInt(PREVIOUS_RINGER, audio.ringerMode)
            .putInt(APPLIED_RINGER, ringer)
            .commit()
        if (!saved) {
            prefs.edit().remove(MEDIA_OWNED).remove(APPLIED_RINGER).apply()
            return
        }
        if (runCatching { audio.setStreamVolume(STREAM_MUSIC, 0, 0) }.isFailure) {
            prefs.edit().remove(MEDIA_OWNED).remove(APPLIED_RINGER).apply()
            return
        }
        if (runCatching { audio.ringerMode = ringer }.isFailure) {
            prefs.edit().remove(APPLIED_RINGER).apply()
        }
    }

    private fun restoreMedia(audio: AudioManager) {
        runCatching {
            if (audio.getStreamVolume(STREAM_MUSIC) == 0) {
                audio.setStreamVolume(STREAM_MUSIC, prefs.getInt(PREVIOUS_VOLUME, 0), 0)
            }
        }
        runCatching {
            if (audio.ringerMode == prefs.getInt(APPLIED_RINGER, -1)) {
                audio.ringerMode = prefs.getInt(PREVIOUS_RINGER, AudioManager.RINGER_MODE_NORMAL)
            }
        }
        prefs.edit().remove(MEDIA_OWNED).remove(APPLIED_RINGER).apply()
    }

    private fun enterDnd(manager: NotificationManager, previousFilter: Int) {
        val saved = prefs.edit().putBoolean(DND_OWNED, true).putInt(PREVIOUS_FILTER, previousFilter).commit()
        if (!saved || runCatching { manager.setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY) }.isFailure) {
            prefs.edit().remove(DND_OWNED).apply()
        }
    }

    private fun restoreDnd(manager: NotificationManager?) {
        runCatching {
            if (manager != null && Build.VERSION.SDK_INT >= 35) {
                // Target 35+ changes the app's implicit rule independently of other rules.
                manager.setInterruptionFilter(INTERRUPTION_FILTER_ALL)
            } else if (manager?.currentInterruptionFilter == INTERRUPTION_FILTER_PRIORITY) {
                manager.setInterruptionFilter(prefs.getInt(PREVIOUS_FILTER, INTERRUPTION_FILTER_ALL))
            }
        }
        prefs.edit().remove(DND_OWNED).apply()
    }

    private companion object {
        const val AUTO_DND = "live_auto_dnd"
        const val AUTO_MUTE_MEDIA = "live_auto_mute_media"
        const val SOUND_MODE = "live_sound_mode"
        const val LEAD_MINUTES = "live_quiet_lead_minutes"
        const val RESTORE_MINUTES = "live_quiet_restore_minutes"
        const val MEDIA_OWNED = "live_quiet_media_owned"
        const val PREVIOUS_VOLUME = "live_quiet_prev_volume"
        const val PREVIOUS_RINGER = "live_quiet_prev_ringer"
        const val APPLIED_RINGER = "live_quiet_applied_ringer"
        const val DND_OWNED = "live_dnd_owned"
        const val PREVIOUS_FILTER = "live_dnd_prev_filter"
        const val MANUAL_DND = "live_quiet_manual_dnd"
    }
}
