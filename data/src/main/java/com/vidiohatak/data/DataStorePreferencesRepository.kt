package com.vidiohatak.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vidiohatak.domain.ClipboardMode
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.HomeCardId
import com.vidiohatak.domain.PreferencesRepository
import com.vidiohatak.domain.ThemeMode
import com.vidiohatak.domain.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.vidiohatakDataStore by preferencesDataStore(name = "vidiohatak_settings")

class DataStorePreferencesRepository(
    private val context: Context
) : PreferencesRepository {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PALETTE_ID = stringPreferencesKey("palette_id")
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val SCREEN_READER_BOOST = booleanPreferencesKey("screen_reader_boost")
        val VISIBLE_CARDS = stringPreferencesKey("visible_cards")
        val CARD_ORDER = stringPreferencesKey("card_order")
        val CLIPBOARD_MODE = stringPreferencesKey("clipboard_mode")
        val AUTO_DOWNLOAD_CONSENT = booleanPreferencesKey("auto_download_consent")

        val DL_WIFI_ONLY = booleanPreferencesKey("dl_wifi_only")
        val DL_ALLOW_CELLULAR = booleanPreferencesKey("dl_allow_cellular")
        val DL_ASK_BEFORE_CELLULAR = booleanPreferencesKey("dl_ask_before_cellular")
        val DL_MAX_CONCURRENT = intPreferencesKey("dl_max_concurrent")
        val DL_DEFER_LOW_BATTERY = booleanPreferencesKey("dl_defer_low_battery")
        val DL_MIN_FREE_MB = intPreferencesKey("dl_min_free_mb")
        val DL_MAX_RETRIES = intPreferencesKey("dl_max_retries")
    }

    override val preferences: Flow<UserPreferences> = context.vidiohatakDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.DARK
        val palette = prefs[Keys.PALETTE_ID]?.let { runCatching { ColorPaletteId.valueOf(it) }.getOrNull() }
            ?: ColorPaletteId.OBSIDIAN_CYAN
        val fontScale = (prefs[Keys.FONT_SCALE] ?: 1.0f).coerceIn(0.85f, 1.35f)
        val screenReader = prefs[Keys.SCREEN_READER_BOOST] ?: false
        val clipboardMode = prefs[Keys.CLIPBOARD_MODE]?.let {
            runCatching { ClipboardMode.valueOf(it) }.getOrNull()
        } ?: ClipboardMode.DETECT_WITH_CONFIRM
        val autoDownloadConsent = prefs[Keys.AUTO_DOWNLOAD_CONSENT] ?: false

        val schedulerConfig = DownloadSchedulerConfig(
            wifiOnly = prefs[Keys.DL_WIFI_ONLY] ?: false,
            allowCellular = prefs[Keys.DL_ALLOW_CELLULAR] ?: true,
            askBeforeCellular = prefs[Keys.DL_ASK_BEFORE_CELLULAR] ?: true,
            maxConcurrentDownloads = (prefs[Keys.DL_MAX_CONCURRENT] ?: 2).coerceIn(1, 4),
            deferOnLowBattery = prefs[Keys.DL_DEFER_LOW_BATTERY] ?: true,
            minFreeStorageMb = (prefs[Keys.DL_MIN_FREE_MB] ?: 200).coerceIn(50, 2000),
            maxRetryCount = (prefs[Keys.DL_MAX_RETRIES] ?: 3).coerceIn(0, 6)
        )

        val allCards = HomeCardId.entries
        val order = prefs[Keys.CARD_ORDER]
            ?.split(",")
            ?.mapNotNull { name -> runCatching { HomeCardId.valueOf(name) }.getOrNull() }
            ?.let { saved -> (saved + allCards).distinct() }
            ?: allCards

        val visible = prefs[Keys.VISIBLE_CARDS]
            ?.split(",")
            ?.mapNotNull { name -> runCatching { HomeCardId.valueOf(name) }.getOrNull() }
            ?.distinct()
            ?: allCards

        UserPreferences(
            themeMode = theme,
            paletteId = palette,
            fontScale = fontScale,
            screenReaderBoost = screenReader,
            visibleHomeCards = visible,
            homeCardOrder = order,
            clipboardMode = clipboardMode,
            autoDownloadConsentGranted = autoDownloadConsent,
            schedulerConfig = schedulerConfig
        )
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.vidiohatakDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    override suspend fun setColorPalette(paletteId: ColorPaletteId) {
        context.vidiohatakDataStore.edit { it[Keys.PALETTE_ID] = paletteId.name }
    }

    override suspend fun setFontScale(scale: Float) {
        context.vidiohatakDataStore.edit { it[Keys.FONT_SCALE] = scale.coerceIn(0.85f, 1.35f) }
    }

    override suspend fun setScreenReaderBoost(enabled: Boolean) {
        context.vidiohatakDataStore.edit { it[Keys.SCREEN_READER_BOOST] = enabled }
    }

    override suspend fun setHomeCardVisibility(cardId: HomeCardId, visible: Boolean) {
        context.vidiohatakDataStore.edit { prefs ->
            val current = prefs[Keys.VISIBLE_CARDS]
                ?.split(",")
                ?.mapNotNull { name -> runCatching { HomeCardId.valueOf(name) }.getOrNull() }
                ?.toMutableSet()
                ?: HomeCardId.entries.toMutableSet()
            if (visible) current.add(cardId) else current.remove(cardId)
            prefs[Keys.VISIBLE_CARDS] = current.joinToString(",") { it.name }
        }
    }

    override suspend fun moveHomeCard(cardId: HomeCardId, moveUp: Boolean) {
        context.vidiohatakDataStore.edit { prefs ->
            val current = prefs[Keys.CARD_ORDER]
                ?.split(",")
                ?.mapNotNull { name -> runCatching { HomeCardId.valueOf(name) }.getOrNull() }
                ?.let { (it + HomeCardId.entries).distinct() }
                ?.toMutableList()
                ?: HomeCardId.entries.toMutableList()

            val index = current.indexOf(cardId)
            if (index >= 0) {
                val targetIndex = if (moveUp) index - 1 else index + 1
                if (targetIndex in current.indices) {
                    val item = current.removeAt(index)
                    current.add(targetIndex, item)
                }
            }
            prefs[Keys.CARD_ORDER] = current.joinToString(",") { it.name }
        }
    }

    override suspend fun resetHomeLayout() {
        context.vidiohatakDataStore.edit { prefs ->
            prefs[Keys.CARD_ORDER] = HomeCardId.entries.joinToString(",") { it.name }
            prefs[Keys.VISIBLE_CARDS] = HomeCardId.entries.joinToString(",") { it.name }
        }
    }

    override suspend fun setClipboardMode(mode: ClipboardMode) {
        context.vidiohatakDataStore.edit { it[Keys.CLIPBOARD_MODE] = mode.name }
    }

    override suspend fun setAutoDownloadConsent(granted: Boolean) {
        context.vidiohatakDataStore.edit { it[Keys.AUTO_DOWNLOAD_CONSENT] = granted }
    }

    override suspend fun setDownloadSchedulerConfig(config: DownloadSchedulerConfig) {
        context.vidiohatakDataStore.edit { prefs ->
            prefs[Keys.DL_WIFI_ONLY] = config.wifiOnly
            prefs[Keys.DL_ALLOW_CELLULAR] = config.allowCellular
            prefs[Keys.DL_ASK_BEFORE_CELLULAR] = config.askBeforeCellular
            prefs[Keys.DL_MAX_CONCURRENT] = config.maxConcurrentDownloads.coerceIn(1, 4)
            prefs[Keys.DL_DEFER_LOW_BATTERY] = config.deferOnLowBattery
            prefs[Keys.DL_MIN_FREE_MB] = config.minFreeStorageMb.coerceIn(50, 2000)
            prefs[Keys.DL_MAX_RETRIES] = config.maxRetryCount.coerceIn(0, 6)
        }
    }
}
