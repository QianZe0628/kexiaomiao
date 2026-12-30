package cn.edu.haust.campusassistant.feature.electricity

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.haust.campusassistant.core.database.AppPreferencesDataStore
import cn.edu.haust.campusassistant.core.database.ElectricityBalanceCache
import cn.edu.haust.campusassistant.core.push.PushPrefsBridge
import cn.edu.haust.campusassistant.data.ElectricityRepository
import cn.edu.haust.campusassistant.data.ElectricityRepository.RoomStep
import cn.edu.haust.scraper.electricity.AirconSelection
import cn.edu.haust.scraper.electricity.DormOption
import cn.edu.haust.scraper.electricity.DormRoomSelection
import cn.edu.haust.scraper.model.ScrapeResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject

enum class ElectricityKind(val title: String, val steps: List<RoomStep>) {
    LIGHTING("宿舍照明电费", listOf(RoomStep.CAMPUS, RoomStep.BUILDING, RoomStep.ROOM)),
    AIRCON("宿舍空调电费", RoomStep.entries),
}

data class ElectricityReading(val roomLabel: String, val kwh: Double?, val yuan: Double?)

data class ElectricityCardState(
    val roomLabel: String? = null,
    val balance: ScrapeResult<ElectricityReading>? = null,
    val loading: Boolean = false,
    val trend: ElectricityTrendSummary? = null,
)

data class ElectricityPickerState(
    val kind: ElectricityKind,
    val selected: List<DormOption> = emptyList(),
    val options: ScrapeResult<List<DormOption>>? = null,
    val saving: Boolean = false,
    val saveError: String? = null,
) {
    val step: RoomStep? get() = kind.steps.getOrNull(selected.size)
}

data class ElectricityUiState(
    val ready: Boolean = false,
    val settingsError: String? = null,
    val cards: Map<ElectricityKind, ElectricityCardState> = emptyMap(),
    val picker: ElectricityPickerState? = null,
)

@HiltViewModel
class ElectricityViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val repository: ElectricityRepository,
    private val preferences: AppPreferencesDataStore,
) : ViewModel() {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(ElectricityUiState())
    val state = _state.asStateFlow()

    private var settings: BindingSettings? = null
    private val bindings = mutableMapOf<ElectricityKind, RoomBinding?>()
    private val balanceJobs = mutableMapOf<ElectricityKind, Job>()
    private var pickerJob: Job? = null
    private var saveJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.settings.map { BindingSettings(it.activeUsername, it.dormRoomJson, it.airconRoomJson) }
                .distinctUntilChanged()
                .catch { error ->
                    if (error !is IOException) throw error
                    _state.update { it.copy(settingsError = "无法读取已绑定宿舍") }
                }
                .collect(::applyBindings)
        }
    }

    fun refresh(kind: ElectricityKind) {
        val room = bindings[kind] ?: return
        val identity = settings ?: return
        val roomJson = if (kind == ElectricityKind.AIRCON) identity.airconJson else identity.dormJson
        val existingTrend = ElectricityTrendCalculator.analyze(
            ElectricityTrendStore.readSamples(appContext, identity.username, kind, roomJson),
        )
        balanceJobs[kind]?.cancel()
        setCard(kind, ElectricityCardState(room.label, loading = true, trend = existingTrend))
        balanceJobs[kind] = viewModelScope.launch {
            val balance = when (kind) {
                ElectricityKind.LIGHTING -> repository.fetchDormBalance(room.toDorm()).toReading {
                    ElectricityReading(it.roomLabel, it.remainKwh, it.remainYuan)
                }
                ElectricityKind.AIRCON -> repository.fetchAirconBalance(room.toAircon()).toReading {
                    ElectricityReading(it.roomLabel, it.remainKwh, it.remainYuan)
                }
            }
            val reading = (balance as? ScrapeResult.TrustedData)?.data
            val updatedTrend = if (reading != null && identity.username.isNotBlank()) {
                val samples = ElectricityTrendStore.recordSample(
                    context = appContext,
                    username = identity.username,
                    kind = kind,
                    roomJson = roomJson,
                    kwh = reading.kwh,
                    yuan = reading.yuan,
                )
                ElectricityTrendCalculator.analyze(samples)
            } else existingTrend

            setCard(kind, ElectricityCardState(room.label, balance, trend = updatedTrend))
            if (reading != null) {
                PushPrefsBridge.maybeNotifyLowElectricity(
                    context = appContext,
                    meterKey = if (kind == ElectricityKind.AIRCON) "aircon" else "dorm",
                    meterLabel = kind.title,
                    roomLabel = reading.roomLabel.ifBlank { room.label },
                    remainKwh = reading.kwh,
                )
            }
            if (balance is ScrapeResult.TrustedData || balance is ScrapeResult.TrustedEmpty) {
                val isAircon = kind == ElectricityKind.AIRCON
                try {
                    preferences.cacheElectricityBalance(
                        username = identity.username,
                        roomJson = roomJson,
                        isAircon = isAircon,
                        balance = reading?.let {
                            ElectricityBalanceCache(it.yuan?.takeIf(Double::isFinite), it.kwh?.takeIf(Double::isFinite))
                        },
                    )
                } catch (_: IOException) {
                    // The current reading remains usable in this screen if disk storage fails.
                }
            }
        }
    }

    fun openPicker(kind: ElectricityKind) {
        if (!_state.value.ready || _state.value.picker != null) return
        loadOptions(ElectricityPickerState(kind))
    }

    fun selectOption(option: DormOption) {
        val picker = _state.value.picker ?: return
        val options = (picker.options as? ScrapeResult.TrustedData)?.data ?: return
        if (option in options) loadOptions(picker.copy(selected = picker.selected + option))
    }

    fun previousStep() {
        val picker = _state.value.picker ?: return
        if (!picker.saving && picker.selected.isNotEmpty()) loadOptions(picker.copy(selected = picker.selected.dropLast(1)))
    }

    fun retryOptions() {
        val picker = _state.value.picker ?: return
        if (!picker.saving) loadOptions(picker)
    }

    fun closePicker() {
        if (_state.value.picker?.saving == true) return
        pickerJob?.cancel()
        _state.update { it.copy(picker = null) }
    }

    fun saveRoom() {
        val picker = _state.value.picker ?: return
        if (picker.step != null || picker.saving) return
        val room = RoomBinding(
            campus = picker.selected[0], building = picker.selected[1],
            floor = picker.selected.getOrNull(2)?.takeIf { picker.kind == ElectricityKind.AIRCON },
            room = picker.selected.last(),
        )
        val json = room.toJson()
        _state.update { it.copy(picker = picker.copy(saving = true, saveError = null)) }
        saveJob = viewModelScope.launch {
            try {
                when (picker.kind) {
                    ElectricityKind.LIGHTING -> preferences.setDormRoomJson(json)
                    ElectricityKind.AIRCON -> preferences.setAirconRoomJson(json)
                }
                _state.update { it.copy(picker = null) }
            } catch (_: IOException) {
                _state.update { it.copy(picker = picker.copy(saveError = "宿舍未保存，请重试")) }
            }
        }
    }

    private fun applyBindings(updated: BindingSettings) {
        val changedAccount = settings?.username != updated.username
        val previous = settings
        settings = updated
        if (changedAccount) {
            pickerJob?.cancel()
            saveJob?.cancel()
            _state.update { it.copy(picker = null) }
        }
        if (changedAccount || previous?.dormJson != updated.dormJson) applyRoom(ElectricityKind.LIGHTING, updated.dormJson)
        if (changedAccount || previous?.airconJson != updated.airconJson) applyRoom(ElectricityKind.AIRCON, updated.airconJson)
        _state.update { it.copy(ready = true, settingsError = null) }
    }

    private fun applyRoom(kind: ElectricityKind, json: String) {
        balanceJobs.remove(kind)?.cancel()
        val binding = RoomBinding.fromJson(json)
        bindings[kind] = binding
        if (binding == null) setCard(kind, ElectricityCardState()) else refresh(kind)
    }

    private fun loadOptions(picker: ElectricityPickerState) {
        pickerJob?.cancel()
        val loading = picker.copy(options = null, saveError = null)
        _state.update { it.copy(picker = loading) }
        val step = loading.step ?: return
        pickerJob = viewModelScope.launch {
            val selected = loading.selected
            val result = when (loading.kind) {
                ElectricityKind.LIGHTING -> repository.fetchDormOptions(
                    step, selected.getOrNull(0)?.id ?: "-1", selected.getOrNull(1)?.id ?: "-1",
                )
                ElectricityKind.AIRCON -> repository.fetchAirconOptions(
                    step, selected.getOrNull(0)?.id ?: "1", selected.getOrNull(1)?.id ?: "0", selected.getOrNull(2)?.id ?: "0",
                )
            }
            _state.update { it.copy(picker = loading.copy(options = result)) }
        }
    }

    private fun setCard(kind: ElectricityKind, card: ElectricityCardState) {
        _state.update { it.copy(cards = it.cards + (kind to card)) }
    }

    private fun <T> ScrapeResult<T>.toReading(transform: (T) -> ElectricityReading): ScrapeResult<ElectricityReading> = when (this) {
        is ScrapeResult.TrustedData -> ScrapeResult.TrustedData(transform(data), fetchedAtEpochMs, source)
        is ScrapeResult.StaleCache -> ScrapeResult.StaleCache(transform(cachedData), cachedAtEpochMs, refreshError)
        is ScrapeResult.TrustedEmpty -> this
        is ScrapeResult.AuthExpired -> this
        is ScrapeResult.NetworkOrParseError -> this
        is ScrapeResult.NotIntegrated -> this
    }

    private data class BindingSettings(val username: String, val dormJson: String, val airconJson: String)

    private data class RoomBinding(val campus: DormOption, val building: DormOption, val floor: DormOption?, val room: DormOption) {
        val label get() = listOfNotNull(campus.name, building.name, floor?.name, room.name).joinToString(" / ")

        fun toDorm() = DormRoomSelection(campus.id, campus.name, building.id, building.name,
            floor?.id.orEmpty(), floor?.name.orEmpty(), room.id, room.name)

        fun toAircon() = AirconSelection(campus.id, campus.name, building.id, building.name,
            floor?.id.orEmpty(), floor?.name.orEmpty(), room.id, room.name)

        fun toJson(): String = JSONObject()
            .put("campusId", campus.id).put("campusName", campus.name)
            .put("buildingId", building.id).put("buildingName", building.name)
            .put("floorId", floor?.id.orEmpty()).put("floorName", floor?.name.orEmpty())
            .put("roomId", room.id).put("roomName", room.name).toString()

        companion object {
            fun fromJson(raw: String): RoomBinding? {
                if (raw.isBlank()) return null
                val json = try { JSONObject(raw) } catch (_: JSONException) { return null }
                val campus = json.option("campus") ?: return null
                val building = json.option("building") ?: return null
                val room = json.option("room") ?: return null
                return RoomBinding(campus, building, json.option("floor"), room)
            }

            private fun JSONObject.option(key: String): DormOption? {
                val id = optString("${key}Id").trim()
                val name = optString("${key}Name").trim()
                return if (id.isNotEmpty() && name.isNotEmpty()) DormOption(id, name) else null
            }
        }
    }
}
