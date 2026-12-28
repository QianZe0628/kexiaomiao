package cn.edu.haust.campusassistant.feature.resources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.haust.campusassistant.data.CampusRepository
import cn.edu.haust.campusassistant.data.HekehuiRepository
import cn.edu.haust.campusassistant.data.HekehuiUgcReceipt
import cn.edu.haust.campusassistant.data.HekehuiUgcReportResult
import cn.edu.haust.campusassistant.data.HekehuiUgcRepository
import cn.edu.haust.campusassistant.data.HekehuiUgcSubmission
import cn.edu.haust.campusassistant.data.LocalUgcRecord
import cn.edu.haust.scraper.eams.ExamItem
import cn.edu.haust.scraper.model.DataTrustLevel
import cn.edu.haust.scraper.resources.CampusCatalog
import cn.edu.haust.scraper.resources.GpaCourseEntry
import cn.edu.haust.scraper.resources.ResourceItem
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

data class ResourcesUiState(
    val catalog: CampusCatalog = CampusCatalog(),
    val syncing: Boolean = false,
    val syncNote: String = "本地缓存",
    val favorites: Set<String> = emptySet(),
    val gpaCourses: List<GpaCourseEntry> = emptyList(),
    val ugcResources: List<ResourceItem> = emptyList(),
    val ugcCatalogOffline: Boolean = false,
    val mySubmissions: List<LocalUgcRecord> = emptyList(),
    val savedContributor: String = "",
    val exams: List<ExamItem> = emptyList(),
    val examTrust: DataTrustLevel? = null,
)

@HiltViewModel
class ResourcesViewModel @Inject constructor(
    private val repository: HekehuiRepository,
    private val ugcRepository: HekehuiUgcRepository,
    campusRepository: CampusRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        ResourcesUiState(
            catalog = repository.catalog.value,
            favorites = repository.favorites.value,
            gpaCourses = repository.gpaCourses.value,
            ugcResources = ugcRepository.resources.value,
            mySubmissions = ugcRepository.mySubmissions.value,
            savedContributor = ugcRepository.savedContributorNickname(),
            exams = campusRepository.data.value.exams.items,
            examTrust = campusRepository.data.value.exams.trust,
        ),
    )
    val uiState = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.catalog.collect { cat ->
                _uiState.update { it.copy(catalog = cat) }
            }
        }
        viewModelScope.launch {
            repository.favorites.collect { favs ->
                _uiState.update { it.copy(favorites = favs) }
            }
        }
        viewModelScope.launch {
            repository.gpaCourses.collect { list ->
                _uiState.update { it.copy(gpaCourses = list) }
            }
        }
        viewModelScope.launch {
            ugcRepository.resources.collect { list ->
                _uiState.update { it.copy(ugcResources = list) }
            }
        }
        viewModelScope.launch {
            ugcRepository.mySubmissions.collect { list ->
                _uiState.update {
                    it.copy(
                        mySubmissions = list,
                        savedContributor = ugcRepository.savedContributorNickname(),
                    )
                }
            }
        }
        viewModelScope.launch {
            campusRepository.data.map { it.exams }.distinctUntilChanged().collect { exams ->
                _uiState.update { it.copy(exams = exams.items, examTrust = exams.trust) }
            }
        }
        if (repository.shouldAutoSync()) {
            refresh(force = false)
        } else {
            viewModelScope.launch {
                val ugcSynced = ugcRepository.syncPublished()
                _uiState.update { it.copy(ugcCatalogOffline = !ugcSynced) }
            }
        }
    }

    fun refresh(force: Boolean = true) {
        if (_uiState.value.syncing) return
        _uiState.update { it.copy(syncing = true) }
        viewModelScope.launch {
            val ugcSync = async { ugcRepository.syncPublished() }
            val outcome = repository.syncCatalog(force = force)
            val ugcSynced = ugcSync.await()
            _uiState.update {
                it.copy(syncing = false, catalog = outcome.catalog, syncNote = outcome.note, ugcCatalogOffline = !ugcSynced)
            }
        }
    }

    fun toggleFavorite(id: String) = repository.toggleFavorite(id)

    fun addGpaCourse(name: String, credits: Double, score: Double) = repository.addGpaCourse(name, credits, score)

    fun removeGpaCourse(id: String) = repository.removeGpaCourse(id)

    suspend fun downloadDocument(resource: ResourceItem): Result<File> = repository.downloadDocumentToCache(resource)

    suspend fun submitUgc(submission: HekehuiUgcSubmission): Result<HekehuiUgcReceipt> =
        ugcRepository.submit(submission)

    suspend fun editUgc(
        resourceId: String,
        editToken: String,
        title: String,
        summary: String,
        contributor: String,
        aliases: List<String>,
    ): Result<ResourceItem?> = ugcRepository.editPublished(resourceId, editToken, title, summary, contributor, aliases)

    suspend fun reportResource(resourceId: String, reason: String, detail: String = ""): Result<HekehuiUgcReportResult> =
        ugcRepository.reportResource(resourceId, reason, detail)
}
