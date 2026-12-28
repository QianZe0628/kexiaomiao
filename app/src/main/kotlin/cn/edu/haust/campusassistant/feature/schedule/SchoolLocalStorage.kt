package cn.edu.haust.campusassistant.feature.schedule

import android.content.Context
import cn.edu.haust.campusassistant.KeXiaoMiaoApp
import cn.edu.haust.campusassistant.core.database.AppPreferencesDataStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface SchoolLocalStorageEntryPoint {
    fun schoolLocalStorage(): SchoolLocalStorage
}

@Singleton
internal class SchoolLocalStorage @Inject constructor(
    @ApplicationContext context: Context,
    preferences: AppPreferencesDataStore,
) {
    private val disk = context.getSharedPreferences("school_local_features", Context.MODE_PRIVATE)
    private val schedules = context.getSharedPreferences("school_local_schedules", Context.MODE_PRIVATE)
    private val active = MutableStateFlow<Owner?>(null)
    val owner = active.asStateFlow()
    val settings = preferences.settings

    // The instance also guards against callbacks from an earlier login of the same student.
    class Owner(val username: String)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            preferences.settings.map { it.activeUsername }.distinctUntilChanged().collect { username ->
                if (disk.getString("owner", "") != username) {
                    disk.edit().clear().putString("owner", username).apply()
                }
                active.value = username.takeIf(String::isNotBlank)?.let(::Owner)
            }
        }
    }

    fun read(owner: Owner?, key: String): String? =
        if (owner != null && active.value === owner) disk.getString(key, null) else null

    fun observe(owner: Owner?, key: String) = callbackFlow {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == key || changedKey == null || changedKey == "owner") trySend(read(owner, key))
        }
        disk.registerOnSharedPreferenceChangeListener(listener)
        trySend(read(owner, key))
        awaitClose { disk.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun write(owner: Owner?, key: String, value: String): Boolean {
        if (owner == null || active.value !== owner) return false
        disk.edit().putString(key, value).apply()
        return true
    }

    fun readSchedule(owner: Owner?): String? =
        if (owner != null && active.value === owner) schedules.getString(owner.username, null) else null

    fun writeSchedule(owner: Owner?, value: String): Boolean {
        if (owner == null || active.value !== owner) return false
        schedules.edit().putString(owner.username, value).apply()
        return true
    }

    companion object {
        fun from(context: Context): SchoolLocalStorage? =
            if (context.applicationContext is KeXiaoMiaoApp) {
                EntryPointAccessors.fromApplication(context.applicationContext, SchoolLocalStorageEntryPoint::class.java)
                    .schoolLocalStorage()
            } else null
    }
}
