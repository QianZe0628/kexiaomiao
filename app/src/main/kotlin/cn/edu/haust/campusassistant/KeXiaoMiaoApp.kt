package cn.edu.haust.campusassistant

import android.app.Application
import cn.edu.haust.campusassistant.core.shortcuts.AppShortcutsManager
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class KeXiaoMiaoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppShortcutsManager.ensureDynamicShortcuts(this)
    }
}
