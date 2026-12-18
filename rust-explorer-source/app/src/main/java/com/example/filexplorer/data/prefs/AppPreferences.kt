package com.example.filexplorer.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.filexplorer.ui.theme.DensityMode
import com.example.filexplorer.ui.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.store by preferencesDataStore("settings")

data class AppSettings(
    val theme: ThemeMode = ThemeMode.FROSTED,
    val dynamicColor: Boolean = false,
    val density: DensityMode = DensityMode.COMFORTABLE,
    val showHidden: Boolean = false,
    val useRustEngine: Boolean = false,
)

@Singleton
class AppPreferences @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val THEME = stringPreferencesKey("theme")
    private val DYNAMIC = booleanPreferencesKey("dynamic")
    private val DENSITY = stringPreferencesKey("density")
    private val HIDDEN = booleanPreferencesKey("hidden")
    private val USE_RUST = booleanPreferencesKey("use_rust")
    private val HISTORY = stringPreferencesKey("search_history")

    val settings: Flow<AppSettings> = ctx.store.data.map { p ->
        AppSettings(
            theme = p[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.FROSTED,
            dynamicColor = p[DYNAMIC] ?: false,
            density = p[DENSITY]?.let { runCatching { DensityMode.valueOf(it) }.getOrNull() } ?: DensityMode.COMFORTABLE,
            showHidden = p[HIDDEN] ?: false,
            useRustEngine = p[USE_RUST] ?: false,
        )
    }

    suspend fun setTheme(v: ThemeMode) { ctx.store.edit { it[THEME] = v.name } }
    suspend fun setDynamic(v: Boolean) { ctx.store.edit { it[DYNAMIC] = v } }
    suspend fun setDensity(v: DensityMode) { ctx.store.edit { it[DENSITY] = v.name } }
    suspend fun setShowHidden(v: Boolean) { ctx.store.edit { it[HIDDEN] = v } }
    suspend fun setUseRust(v: Boolean) { ctx.store.edit { it[USE_RUST] = v } }

    val searchHistory: Flow<List<String>> = ctx.store.data.map { p -> p[HISTORY]?.split('\n')?.filter { it.isNotBlank() } ?: emptyList() }
    suspend fun addSearch(q: String) {
        if (q.isBlank()) return
        val cur = searchHistory.first().filterNot { it.equals(q, true) }
        ctx.store.edit { it[HISTORY] = (listOf(q.trim()) + cur).take(10).joinToString("\n") }
    }
    suspend fun clearSearchHistory() { ctx.store.edit { it.remove(HISTORY) } }
}
