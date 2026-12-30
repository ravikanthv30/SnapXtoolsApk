package com.snapxtools.apk.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "snapxtools_prefs")

enum class ScanSchedule(val label: String, val intervalDays: Long?) {
    OFF("Manual only", null),
    DAILY("Daily", 1L),
    WEEKLY("Weekly", 7L),
}

enum class AlbumActionMode(val label: String) {
    MOVE_IN_PLACE("Move in Place"),
    COPY_SEPARATE("Copy Separate Albums"),
}

data class UserSettings(
    val selectedFolder: String = "DCIM/Camera",
    val scanSchedule: ScanSchedule = ScanSchedule.WEEKLY,
    val requireCharging: Boolean = true,
    val homeCityQuery: String = "",
    val savedBytesCumulative: Long = 0L,
    val removedCountCumulative: Int = 0,
    // SnapSort settings & persistent progress
    val minAlbumPhotos: Int = 4,
    val enableOnlinePoiLookup: Boolean = false,
    val albumActionMode: AlbumActionMode = AlbumActionMode.MOVE_IN_PLACE,
    val albumsDoneCount: Int = 0,
    val photosSortedCount: Int = 0,
    val sortedUris: Set<String> = emptySet(),
    val skippedSortUris: Set<String> = emptySet(),
    val savedPlaceNames: Set<String> = emptySet(), // encoded as "latKey,lonKey=PlaceName"
)

class AppPrefs(private val context: Context) {
    private object Keys {
        val SELECTED_FOLDER = stringPreferencesKey("selected_folder")
        val SCAN_SCHEDULE = stringPreferencesKey("scan_schedule")
        val REQUIRE_CHARGING = booleanPreferencesKey("require_charging")
        val HOME_CITY_QUERY = stringPreferencesKey("home_city_query")
        val SAVED_BYTES = longPreferencesKey("saved_bytes_cumulative")
        val REMOVED_COUNT = intPreferencesKey("removed_count_cumulative")
        val MIN_ALBUM_PHOTOS = intPreferencesKey("min_album_photos")
        val ENABLE_ONLINE_POI = booleanPreferencesKey("enable_online_poi")
        val ALBUM_ACTION_MODE = stringPreferencesKey("album_action_mode")
        val ALBUMS_DONE = intPreferencesKey("albums_done_count")
        val PHOTOS_SORTED = intPreferencesKey("photos_sorted_count")
        val SORTED_URIS = stringSetPreferencesKey("sorted_uris")
        val SKIPPED_SORT_URIS = stringSetPreferencesKey("skipped_sort_uris")
        val SAVED_PLACE_NAMES = stringSetPreferencesKey("saved_place_names")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { p ->
        val scheduleName = p[Keys.SCAN_SCHEDULE] ?: ScanSchedule.WEEKLY.name
        val schedule = runCatching { ScanSchedule.valueOf(scheduleName) }.getOrDefault(ScanSchedule.WEEKLY)
        val modeName = p[Keys.ALBUM_ACTION_MODE] ?: AlbumActionMode.MOVE_IN_PLACE.name
        val albumMode = runCatching { AlbumActionMode.valueOf(modeName) }.getOrDefault(AlbumActionMode.MOVE_IN_PLACE)
        UserSettings(
            selectedFolder = p[Keys.SELECTED_FOLDER] ?: "DCIM/Camera",
            scanSchedule = schedule,
            requireCharging = p[Keys.REQUIRE_CHARGING] ?: true,
            homeCityQuery = p[Keys.HOME_CITY_QUERY] ?: "",
            savedBytesCumulative = p[Keys.SAVED_BYTES] ?: 0L,
            removedCountCumulative = p[Keys.REMOVED_COUNT] ?: 0,
            minAlbumPhotos = (p[Keys.MIN_ALBUM_PHOTOS] ?: 4).coerceIn(2, 20),
            enableOnlinePoiLookup = p[Keys.ENABLE_ONLINE_POI] ?: false,
            albumActionMode = albumMode,
            albumsDoneCount = p[Keys.ALBUMS_DONE] ?: 0,
            photosSortedCount = p[Keys.PHOTOS_SORTED] ?: 0,
            sortedUris = p[Keys.SORTED_URIS] ?: emptySet(),
            skippedSortUris = p[Keys.SKIPPED_SORT_URIS] ?: emptySet(),
            savedPlaceNames = p[Keys.SAVED_PLACE_NAMES] ?: emptySet(),
        )
    }

    suspend fun setScanSchedule(schedule: ScanSchedule, requireCharging: Boolean) {
        context.dataStore.edit {
            it[Keys.SCAN_SCHEDULE] = schedule.name
            it[Keys.REQUIRE_CHARGING] = requireCharging
        }
    }

    suspend fun recordSavedSpace(addedBytes: Long, addedCount: Int) {
        context.dataStore.edit {
            it[Keys.SAVED_BYTES] = (it[Keys.SAVED_BYTES] ?: 0L) + addedBytes
            it[Keys.REMOVED_COUNT] = (it[Keys.REMOVED_COUNT] ?: 0) + addedCount
        }
    }

    suspend fun setHomeCity(city: String) {
        context.dataStore.edit { it[Keys.HOME_CITY_QUERY] = city.trim() }
    }

    suspend fun setMinAlbumPhotos(count: Int) {
        context.dataStore.edit { it[Keys.MIN_ALBUM_PHOTOS] = count.coerceIn(2, 20) }
    }

    suspend fun setOnlinePoiLookup(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ENABLE_ONLINE_POI] = enabled }
    }

    suspend fun setAlbumActionMode(mode: AlbumActionMode) {
        context.dataStore.edit { it[Keys.ALBUM_ACTION_MODE] = mode.name }
    }

    suspend fun recordCompletedAlbums(addedAlbums: Int, uris: Collection<String>) {
        context.dataStore.edit {
            it[Keys.ALBUMS_DONE] = (it[Keys.ALBUMS_DONE] ?: 0) + addedAlbums
            it[Keys.PHOTOS_SORTED] = (it[Keys.PHOTOS_SORTED] ?: 0) + uris.size
            it[Keys.SORTED_URIS] = (it[Keys.SORTED_URIS] ?: emptySet()) + uris
        }
    }

    suspend fun recordSkippedAlbum(uris: Collection<String>) {
        context.dataStore.edit {
            it[Keys.SKIPPED_SORT_URIS] = (it[Keys.SKIPPED_SORT_URIS] ?: emptySet()) + uris
        }
    }

    suspend fun resetSortHistory() {
        context.dataStore.edit {
            it[Keys.ALBUMS_DONE] = 0
            it[Keys.PHOTOS_SORTED] = 0
            it[Keys.SORTED_URIS] = emptySet()
            it[Keys.SKIPPED_SORT_URIS] = emptySet()
        }
    }

    suspend fun rememberPlaceName(lat: Double, lon: Double, rawFolderName: String): String {
        val stripped = stripPlaceSuffixes(rawFolderName)
        if (stripped.isEmpty()) return ""
        val key = "${"%.3f".format(lat)},${"%.3f".format(lon)}"
        context.dataStore.edit { p ->
            val current = (p[Keys.SAVED_PLACE_NAMES] ?: emptySet())
                .filterNot { it.startsWith("$key=") }
                .toSet()
            p[Keys.SAVED_PLACE_NAMES] = current + "$key=$stripped"
        }
        return stripped
    }

    fun stripPlaceSuffixes(raw: String): String {
        var s = raw.trim().replace(Regex("[^A-Za-z0-9_]+"), "_").trim('_')
        // Strip trailing duplicate counter (_02), month/year (_Jan_2025), and kind markers (_Event/_Trip)
        s = s.replace(Regex("""_\d{2}$"""), "")
        s = s.replace(Regex("""_(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)_\d{4}$""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""_(Event|Trip)$""", RegexOption.IGNORE_CASE), "")
        return s.trim('_')
    }

    fun decodeSavedPlaces(encoded: Set<String>): Map<String, String> = buildMap {
        for (entry in encoded) {
            val eq = entry.indexOf('=')
            if (eq > 0 && eq < entry.lastIndex) {
                put(entry.substring(0, eq), entry.substring(eq + 1))
            }
        }
    }
}
