package com.example.runtrack

import android.content.Context
import android.util.Log
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.dashboard.ActivityCreateRequest
import com.example.runtrack.network.model.dashboard.ActivityItem
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PendingActivityEntry(
    val localId: String,
    val createdAtMs: Long,
    val request: ActivityCreateRequest,
    val item: ActivityItem
)

object LocalActivityStore {

    private const val PREFS_NAME = "runtrack_local_activities"
    private const val KEY_PENDING_JSON = "pending_activities_json"
    private const val TAG = "LocalActivityStore"
    private const val MIN_SYNC_DISTANCE_KM = 0.01

    private val gson = Gson()
    private val storeLock = Any()
    private val syncMutex = Mutex()

    fun savePending(context: Context, request: ActivityCreateRequest, item: ActivityItem) {
        synchronized(storeLock) {
            val entries = readEntriesLocked(context).toMutableList()
            val nowMs = System.currentTimeMillis()
            val localId = item.id.ifBlank { "local_$nowMs" }
            val normalizedItem = if (item.id.isBlank()) item.copy(id = localId) else item
            entries.removeAll { it.localId == localId }
            entries.add(
                0,
                PendingActivityEntry(
                    localId = localId,
                    createdAtMs = nowMs,
                    request = request,
                    item = normalizedItem
                )
            )
            writeEntriesLocked(context, entries)
        }
    }

    fun getPendingItems(context: Context): List<ActivityItem> {
        return synchronized(storeLock) {
            readEntriesLocked(context)
                .sortedByDescending { it.createdAtMs }
                .map { it.item }
        }
    }

    suspend fun syncPendingActivities(context: Context): Int = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val snapshot = synchronized(storeLock) {
                readEntriesLocked(context).sortedBy { it.createdAtMs }
            }
            if (snapshot.isEmpty()) return@withLock 0

            val service = ApiClient.getAuthenticatedService(context)
            val syncedIds = HashSet<String>()
            for (entry in snapshot) {
                if (tryUploadEntry(service, entry)) {
                    syncedIds.add(entry.localId)
                }
            }
            if (syncedIds.isNotEmpty()) {
                removeSyncedEntries(context, syncedIds)
            }
            syncedIds.size
        }
    }

    fun mergeWithServerActivities(
        serverItems: List<ActivityItem>,
        pendingItems: List<ActivityItem>
    ): List<ActivityItem> {
        val seenIds = HashSet<String>()
        val merged = ArrayList<ActivityItem>(pendingItems.size + serverItems.size)
        for (item in pendingItems) {
            if (item.id.isBlank() || seenIds.add(item.id)) {
                merged.add(item)
            }
        }
        for (item in serverItems) {
            if (item.id.isBlank() || seenIds.add(item.id)) {
                merged.add(item)
            }
        }
        return merged
    }

    fun resolveSyncDistanceKm(rawDistanceKm: Double): Double {
        return if (rawDistanceKm.isFinite()) {
            maxOf(MIN_SYNC_DISTANCE_KM, rawDistanceKm)
        } else {
            MIN_SYNC_DISTANCE_KM
        }
    }

    private suspend fun tryUploadEntry(
        service: com.example.runtrack.network.ApiService,
        entry: PendingActivityEntry
    ): Boolean {
        return try {
            val response = service.createActivity(entry.request)
            if (response.isSuccessful) {
                true
            } else {
                Log.e(
                    TAG,
                    "Sync pending ${entry.localId} failed: HTTP ${response.code()} ${response.errorBody()?.string()}"
                )
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Sync pending ${entry.localId} error: ${e.message}", e)
            false
        }
    }

    private fun removeSyncedEntries(context: Context, syncedIds: Set<String>) {
        synchronized(storeLock) {
            val remaining = readEntriesLocked(context).filterNot { it.localId in syncedIds }
            writeEntriesLocked(context, remaining)
        }
    }

    private fun readEntriesLocked(context: Context): List<PendingActivityEntry> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_PENDING_JSON, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<PendingActivityEntry>>() {}.type
            gson.fromJson<List<PendingActivityEntry>>(rawJson, type).orEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "Corrupted pending activities JSON: ${e.message}", e)
            emptyList()
        }
    }

    private fun writeEntriesLocked(context: Context, entries: List<PendingActivityEntry>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_PENDING_JSON, gson.toJson(entries)).apply()
    }
}
