package cn.edu.haust.campusassistant.feature.classrooms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.haust.campusassistant.data.ClassroomRepository
import cn.edu.haust.scraper.classrooms.ClassroomMeta
import cn.edu.haust.scraper.classrooms.ClassroomParser
import cn.edu.haust.scraper.classrooms.ClassroomRoomStatus
import cn.edu.haust.scraper.model.ScrapeResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ClassroomsUiState(
    val loadingMeta: Boolean = false,
    val loadingDay: Boolean = false,
    val meta: ClassroomMeta? = null,
    val selectedCampus: String = "",
    val selectedBuilding: String = "",
    val selectedDateIso: String = LocalDate.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ISO_LOCAL_DATE),
    val selectedSlotIndex: Int = ClassroomParser.getDefaultSlotIndex(
        LocalTime.now(ZoneId.of("Asia/Shanghai")).hour,
        LocalTime.now(ZoneId.of("Asia/Shanghai")).minute,
    ),
    val rooms: List<ClassroomRoomStatus> = emptyList(),
    val freeOnlyForSlot: Boolean = false,
    val error: String? = null,
    val authRequired: Boolean = false,
    val emptyConfirmed: Boolean = false,
)

@HiltViewModel
class ClassroomsViewModel @Inject constructor(
    private val repository: ClassroomRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ClassroomsUiState())
    val state: StateFlow<ClassroomsUiState> = _state.asStateFlow()

    private var pendingBuildingQuery: String? = null
    private var pendingCampusHint: String? = null
    private var metaJob: Job? = null

    init {
        loadMeta(requestedCampus = null, force = false)
    }

    fun applyLocationHint(campusHint: String?, buildingHint: String? = null) {
        val cleanCampus = campusHint?.trim()?.takeIf(String::isNotEmpty)
        val cleanBuilding = buildingHint?.trim()?.takeIf(String::isNotEmpty)
        if (cleanCampus == null && cleanBuilding == null) return
        if (cleanBuilding != null) pendingBuildingQuery = cleanBuilding
        if (cleanCampus != null) pendingCampusHint = cleanCampus

        val currentMeta = _state.value.meta
        if (currentMeta != null) {
            val targetCampus = cleanCampus?.let { hint ->
                val shortHint = hint.removeSuffix("校区")
                currentMeta.campuses.firstOrNull {
                    it.equals(hint, ignoreCase = true) ||
                        it.contains(shortHint, ignoreCase = true) ||
                        shortHint.contains(it.removeSuffix("校区"), ignoreCase = true)
                }
            }
            if (targetCampus != null && targetCampus != _state.value.selectedCampus) {
                loadMeta(requestedCampus = targetCampus, force = false)
                return
            }
            if (cleanBuilding != null) {
                val matched = matchBuildingName(cleanBuilding, currentMeta.buildings)
                if (matched != null) {
                    pendingBuildingQuery = null
                    selectBuilding(matched)
                }
            }
        } else if (cleanCampus != null) {
            loadMeta(requestedCampus = cleanCampus, force = false)
        }
    }

    fun selectBuildingByHint(campusHint: String?, buildingHint: String?) {
        applyLocationHint(campusHint, buildingHint)
    }

    fun loadMeta(requestedCampus: String?, force: Boolean) {
        metaJob?.cancel()
        val effectiveRequested = requestedCampus ?: pendingCampusHint
        metaJob = viewModelScope.launch {
            _state.update { it.copy(loadingMeta = true, error = null, authRequired = false) }
            when (val res = repository.fetchMeta(effectiveRequested, force)) {
                is ScrapeResult.TrustedData -> {
                    val meta = res.data
                    val hint = pendingBuildingQuery
                    val chosen = hint?.let { matchBuildingName(it, meta.buildings) }
                        ?: _state.value.selectedBuilding.takeIf { it in meta.buildings }
                        ?: meta.buildings.firstOrNull().orEmpty()
                    if (hint != null && chosen.isNotEmpty()) pendingBuildingQuery = null
                    pendingCampusHint = null
                    _state.update {
                        it.copy(
                            loadingMeta = false,
                            meta = meta,
                            selectedCampus = meta.campus,
                            selectedBuilding = chosen,
                        )
                    }
                    if (chosen.isNotEmpty()) loadDay(force = force)
                }
                is ScrapeResult.TrustedEmpty -> _state.update {
                    it.copy(loadingMeta = false, emptyConfirmed = true, rooms = emptyList())
                }
                is ScrapeResult.AuthExpired -> _state.update {
                    it.copy(loadingMeta = false, authRequired = true, error = res.detail)
                }
                is ScrapeResult.NetworkOrParseError -> _state.update {
                    it.copy(loadingMeta = false, error = res.detail)
                }
                else -> _state.update { it.copy(loadingMeta = false) }
            }
        }
    }

    fun selectCampus(campus: String) {
        if (campus == _state.value.selectedCampus) return
        loadMeta(requestedCampus = campus, force = false)
    }

    fun selectBuilding(building: String) {
        _state.update { it.copy(selectedBuilding = building) }
        loadDay(force = false)
    }

    fun selectDateOffset(daysFromToday: Long) {
        val date = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(daysFromToday)
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
        _state.update { it.copy(selectedDateIso = date) }
        loadDay(force = false)
    }

    fun selectSlot(slotIndex: Int) {
        _state.update { it.copy(selectedSlotIndex = slotIndex.coerceIn(0, ClassroomParser.SLOTS.lastIndex)) }
    }

    fun toggleFreeOnly() {
        _state.update { it.copy(freeOnlyForSlot = !it.freeOnlyForSlot) }
    }

    fun refresh() {
        if (_state.value.meta == null) loadMeta(null, force = true) else loadDay(force = true)
    }

    private fun loadDay(force: Boolean) {
        val cur = _state.value
        val meta = cur.meta ?: return
        if (cur.selectedCampus.isBlank() || cur.selectedBuilding.isBlank()) return
        val week = ClassroomParser.findWeekForDate(meta.weeks, cur.selectedDateIso)
        if (week == null) {
            _state.update { it.copy(error = "未获取到当前学期教学周字典") }
            return
        }
        val weekday = ClassroomParser.weekdayOfDate(cur.selectedDateIso)
        viewModelScope.launch {
            _state.update { it.copy(loadingDay = true, error = null, authRequired = false, emptyConfirmed = false) }
            when (val res = repository.fetchFreeDay(
                campus = cur.selectedCampus,
                building = cur.selectedBuilding,
                dateIso = cur.selectedDateIso,
                weekOfSemester = week.weekOfSemester,
                startDateOfWeek = week.startDay,
                endDateOfWeek = week.endDay,
                weekday = weekday,
                force = force,
            )) {
                is ScrapeResult.TrustedData -> _state.update {
                    it.copy(loadingDay = false, rooms = res.data.rooms, emptyConfirmed = res.data.rooms.isEmpty())
                }
                is ScrapeResult.TrustedEmpty -> _state.update {
                    it.copy(loadingDay = false, rooms = emptyList(), emptyConfirmed = true)
                }
                is ScrapeResult.AuthExpired -> _state.update {
                    it.copy(loadingDay = false, authRequired = true, error = res.detail)
                }
                is ScrapeResult.NetworkOrParseError -> _state.update {
                    it.copy(loadingDay = false, error = res.detail)
                }
                else -> _state.update { it.copy(loadingDay = false) }
            }
        }
    }

    private fun matchBuildingName(hint: String, buildings: List<String>): String? {
        val clean = hint.replace(Regex("""^(?:开元|西苑|景华)"""), "")
            .replace(Regex("""(?:教学楼|号楼|楼)$"""), "").trim()
        return buildings.firstOrNull { it.equals(hint, ignoreCase = true) }
            ?: buildings.firstOrNull { it.contains(clean, ignoreCase = true) || clean.contains(it, ignoreCase = true) }
    }
}
