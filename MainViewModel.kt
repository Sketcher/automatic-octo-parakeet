package sk.colaakcie.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sk.colaakcie.app.data.ConfigStore
import sk.colaakcie.app.data.DealsRepository
import sk.colaakcie.app.model.AppConfig
import sk.colaakcie.app.model.DealsSnapshot

data class MainUiState(
    val snapshot: DealsSnapshot = DealsSnapshot(),
    val config: AppConfig = AppConfig(),
    val isLoading: Boolean = false,
    val errorBanner: String? = null,
    val selectedBrand: String = "ALL",
    val selectedVolume: String = "ALL",
    val settingsOpen: Boolean = false,
    val expandedDiagnostics: Set<String> = emptySet(),
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val configStore = ConfigStore(application)
    private val repository = DealsRepository()

    private val _uiState = MutableStateFlow(MainUiState(config = configStore.load()))
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        if (_uiState.value.isLoading) return
        val cfg = _uiState.value.config
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorBanner = null) }
            runCatching { repository.fetchDeals(cfg) }
                .onSuccess { snapshot ->
                    _uiState.update { it.copy(snapshot = snapshot, isLoading = false, errorBanner = null) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorBanner = "Aktualizácia zlyhala: ${err.message ?: "neznáma chyba"}",
                        )
                    }
                }
        }
    }

    fun setBrandFilter(brand: String) {
        _uiState.update { it.copy(selectedBrand = brand) }
    }

    fun setVolumeFilter(volume: String) {
        _uiState.update { it.copy(selectedVolume = volume) }
    }

    fun setSettingsOpen(open: Boolean) {
        _uiState.update { it.copy(settingsOpen = open) }
    }

    fun toggleDiagnostic(sourceId: String) {
        _uiState.update { st ->
            val next = st.expandedDiagnostics.toMutableSet()
            if (!next.add(sourceId)) next.remove(sourceId)
            st.copy(expandedDiagnostics = next)
        }
    }

    fun saveConfigAndRefresh(newConfig: AppConfig) {
        configStore.save(newConfig)
        _uiState.update { it.copy(config = newConfig, settingsOpen = false) }
        refresh()
    }

    override fun onCleared() {
        super.onCleared()
        repository.close()
    }
}
