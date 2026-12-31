package com.folio.files.data

import android.content.Context
import com.folio.files.model.FavoriteItem
import com.folio.files.model.SortConfig
import com.folio.files.model.SortDirection
import com.folio.files.model.SortField
import com.folio.files.model.ViewDensity

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    OLED_BLACK
}

enum class AppThemeStyle {
    DEFAULT,
    CHRISTMAS,
    SPRING,
    SUMMER,
    AUTUMN,
    WINTER
}

enum class MediaOpenBehavior {
    ASK,
    BUILT_IN,
    EXTERNAL
}

class FolioPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("folio_prefs", Context.MODE_PRIVATE)

    fun loadSortConfig(): SortConfig {
        val field = runCatching {
            SortField.valueOf(prefs.getString(KEY_SORT_FIELD, SortField.NAME.name)!!)
        }.getOrDefault(SortField.NAME)
        val dir = runCatching {
            SortDirection.valueOf(prefs.getString(KEY_SORT_DIR, SortDirection.ASC.name)!!)
        }.getOrDefault(SortDirection.ASC)
        return SortConfig(
            field = field,
            direction = dir,
            foldersFirst = prefs.getBoolean(KEY_FOLDERS_FIRST, true),
            showHidden = prefs.getBoolean(KEY_SHOW_HIDDEN, false)
        )
    }

    fun saveSortConfig(config: SortConfig) {
        prefs.edit()
            .putString(KEY_SORT_FIELD, config.field.name)
            .putString(KEY_SORT_DIR, config.direction.name)
            .putBoolean(KEY_FOLDERS_FIRST, config.foldersFirst)
            .putBoolean(KEY_SHOW_HIDDEN, config.showHidden)
            .apply()
    }

    fun loadViewDensity(): ViewDensity {
        return runCatching {
            ViewDensity.valueOf(prefs.getString(KEY_VIEW_DENSITY, ViewDensity.COMFORTABLE.name)!!)
        }.getOrDefault(ViewDensity.COMFORTABLE)
    }

    fun saveViewDensity(density: ViewDensity) {
        prefs.edit().putString(KEY_VIEW_DENSITY, density.name).apply()
    }

    fun loadThemeMode(): AppThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name).orEmpty()
        return runCatching { AppThemeMode.valueOf(raw) }.getOrElse {
            // Migrate legacy v1.8.0 seasonal values stored inside KEY_THEME_MODE cleanly
            if (raw == AppThemeStyle.WINTER.name) AppThemeMode.DARK else AppThemeMode.SYSTEM
        }
    }

    fun saveThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun loadThemeStyle(): AppThemeStyle {
        val savedStyle = prefs.getString(KEY_THEME_STYLE, null)
        if (savedStyle != null) {
            return runCatching { AppThemeStyle.valueOf(savedStyle) }.getOrDefault(AppThemeStyle.DEFAULT)
        }
        // Migrate legacy v1.8.0 seasonal selection if user previously picked one in KEY_THEME_MODE
        val legacyMode = prefs.getString(KEY_THEME_MODE, null)
        return if (legacyMode != null) {
            runCatching { AppThemeStyle.valueOf(legacyMode) }.getOrDefault(AppThemeStyle.DEFAULT)
        } else {
            AppThemeStyle.DEFAULT
        }
    }

    fun saveThemeStyle(style: AppThemeStyle) {
        prefs.edit().putString(KEY_THEME_STYLE, style.name).apply()
    }

    fun loadCustomFavorites(): List<FavoriteItem> {
        val raw = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty()
        return raw.mapNotNull { entry ->
            val sep = entry.indexOf('|')
            if (sep <= 0) null
            else FavoriteItem(
                path = entry.substring(0, sep),
                label = entry.substring(sep + 1),
                isBuiltIn = false
            )
        }.sortedBy { it.label.lowercase() }
    }

    fun saveCustomFavorites(items: List<FavoriteItem>) {
        val encoded = items
            .filterNot { it.isBuiltIn }
            .map { "${it.path}|${it.label}" }
            .toSet()
        prefs.edit().putStringSet(KEY_FAVORITES, encoded).apply()
    }

    fun loadLastSeenVersionCode(): Int {
        return prefs.getInt(KEY_LAST_SEEN_VERSION_CODE, 0)
    }

    fun saveLastSeenVersionCode(versionCode: Int) {
        prefs.edit().putInt(KEY_LAST_SEEN_VERSION_CODE, versionCode).apply()
    }

    fun loadMediaOpenBehavior(): MediaOpenBehavior {
        return runCatching {
            MediaOpenBehavior.valueOf(prefs.getString(KEY_MEDIA_OPEN_BEHAVIOR, MediaOpenBehavior.ASK.name)!!)
        }.getOrDefault(MediaOpenBehavior.ASK)
    }

    fun saveMediaOpenBehavior(behavior: MediaOpenBehavior) {
        prefs.edit().putString(KEY_MEDIA_OPEN_BEHAVIOR, behavior.name).apply()
    }

    fun loadAutoCheckUpdates(): Boolean {
        return prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
    }

    fun saveAutoCheckUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
    }

    fun loadFontConfig(): AppFontConfig {
        val preset = runCatching {
            AppFontPreset.valueOf(prefs.getString(KEY_FONT_PRESET, AppFontPreset.SYSTEM.name)!!)
        }.getOrDefault(AppFontPreset.SYSTEM)
        val customPath = prefs.getString(KEY_CUSTOM_FONT_PATH, null)?.takeIf { it.isNotBlank() }
        val scale = runCatching {
            AppFontScale.valueOf(prefs.getString(KEY_FONT_SCALE, AppFontScale.STANDARD.name)!!)
        }.getOrDefault(AppFontScale.STANDARD)
        val effectivePreset = if (preset == AppFontPreset.CUSTOM && customPath == null) {
            AppFontPreset.SYSTEM
        } else {
            preset
        }
        return AppFontConfig(
            preset = effectivePreset,
            customFontPath = customPath,
            fontScale = scale
        )
    }

    fun saveFontConfig(config: AppFontConfig) {
        prefs.edit()
            .putString(KEY_FONT_PRESET, config.preset.name)
            .putString(KEY_CUSTOM_FONT_PATH, config.customFontPath)
            .putString(KEY_FONT_SCALE, config.fontScale.name)
            .apply()
    }

    companion object {
        private const val KEY_SORT_FIELD = "sort_field"
        private const val KEY_SORT_DIR = "sort_dir"
        private const val KEY_FOLDERS_FIRST = "folders_first"
        private const val KEY_SHOW_HIDDEN = "show_hidden"
        private const val KEY_VIEW_DENSITY = "view_density"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_THEME_STYLE = "theme_style"
        private const val KEY_FAVORITES = "custom_favorites"
        private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
        private const val KEY_MEDIA_OPEN_BEHAVIOR = "media_open_behavior"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_FONT_PRESET = "font_preset"
        private const val KEY_CUSTOM_FONT_PATH = "custom_font_path"
        private const val KEY_FONT_SCALE = "font_scale"
    }
}
