package com.vidiohatak.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.domain.ClipboardMode
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.HomeCardId
import com.vidiohatak.domain.PreferencesRepository
import com.vidiohatak.domain.ThemeMode
import com.vidiohatak.domain.UserPreferences
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserPreferences()
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setColorPalette(paletteId: ColorPaletteId) {
        viewModelScope.launch { preferencesRepository.setColorPalette(paletteId) }
    }

    fun setFontScale(scale: Float) {
        viewModelScope.launch { preferencesRepository.setFontScale(scale) }
    }

    fun setScreenReaderBoost(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setScreenReaderBoost(enabled) }
    }

    fun toggleHomeCard(cardId: HomeCardId, visible: Boolean) {
        viewModelScope.launch { preferencesRepository.setHomeCardVisibility(cardId, visible) }
    }

    fun moveHomeCard(cardId: HomeCardId, moveUp: Boolean) {
        viewModelScope.launch { preferencesRepository.moveHomeCard(cardId, moveUp) }
    }

    fun resetHomeLayout() {
        viewModelScope.launch { preferencesRepository.resetHomeLayout() }
    }

    fun setClipboardMode(mode: ClipboardMode) {
        viewModelScope.launch { preferencesRepository.setClipboardMode(mode) }
    }

    fun setAutoDownloadConsent(granted: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoDownloadConsent(granted) }
    }

    fun setDownloadSchedulerConfig(config: DownloadSchedulerConfig) {
        viewModelScope.launch { preferencesRepository.setDownloadSchedulerConfig(config) }
    }
}
