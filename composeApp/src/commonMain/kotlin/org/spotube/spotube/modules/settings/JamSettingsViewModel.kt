package org.spotube.spotube.modules.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.spotube.core.jam.JamRoomClient
import org.spotube.spotube.core.jam.JamRoomService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JamSettingsUiState(
    val settings: UserSettings = UserSettings(),
    val isTesting: Boolean = false,
    val testResult: Result<String>? = null,
    /** This device's generated jam name, used while the user hasn't picked one. */
    val defaultName: String = "")

class JamSettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val jamRoomClient: JamRoomClient,
    private val jamRoomService: JamRoomService) : ViewModel() {
    private val _uiState = MutableStateFlow(JamSettingsUiState())
    val uiState: StateFlow<JamSettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val name = jamRoomService.defaultParticipantName()
            _uiState.update { it.copy(defaultName = name) }
        }
        viewModelScope.launch {
            settingsRepository.userSettings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    fun setParticipantName(name: String) {
        viewModelScope.launch { jamRoomService.setParticipantName(name) }
    }

    fun setServerUrl(url: String) {
        val serverUrl = url.trim().trimEnd('/')
        if (!isJamServerUrl(serverUrl)) return
        viewModelScope.launch {
            settingsRepository.editSettings { settings ->
                val saved = settings.savedJamServerUrls.filterNot { it == serverUrl }
                settings.copy(
                    jamServerUrl = serverUrl,
                    savedJamServerUrls = if (serverUrl == DEFAULT_JAM_SERVER_URL) saved
                    else (listOf(serverUrl) + saved).take(10))
            }
            _uiState.update { it.copy(testResult = null) }
        }
    }

    fun testConnection() {
        if (_uiState.value.isTesting) return
        _uiState.update { it.copy(isTesting = true, testResult = null) }
        viewModelScope.launch {
            try {
                val address = settingsRepository.getCurrentSettings().jamServerUrl
                val result = jamRoomClient.testConnection(address)
                if (settingsRepository.getCurrentSettings().jamServerUrl == address) {
                    _uiState.update { it.copy(testResult = result) }
                }
            } finally {
                _uiState.update { it.copy(isTesting = false) }
            }
        }
    }

    fun clearTestResult() {
        _uiState.update { it.copy(testResult = null) }
    }
}
