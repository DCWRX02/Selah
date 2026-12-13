package com.example.scheduler

import android.content.Context
import android.util.Log
import com.example.data.firebase.SelahFirestoreRepository
import com.example.data.local.ActiveWallpaperStore
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "BackgroundCycleArchiver"

/**
 * Coordinates durable archiving of background-cycled verses & wallpapers into Firestore.
 * Safe to invoke concurrently from DailyRotationReceiver, SelahWallpaperService (unlock cycles),
 * and SelahViewModel (on foreground resume); a process-wide Mutex prevents duplicate writes.
 */
object BackgroundCycleArchiver {

    private val syncMutex = Mutex()

    suspend fun syncPendingCyclesToFirestore(context: Context): Boolean {
        return syncMutex.withLock {
            val appContext = context.applicationContext
            val store = ActiveWallpaperStore(appContext)
            val pending = store.getPendingBackgroundCycles()
            if (pending.isEmpty()) {
                return@withLock true
            }

            val uid = Firebase.auth.currentUser?.uid
            if (uid.isNullOrBlank()) {
                Log.d(TAG, "Skipping cloud archive sync while signed out; ${pending.size} cycle(s) remain queued locally.")
                return@withLock false
            }

            try {
                val repository = SelahFirestoreRepository(appContext)
                val result = repository.archiveBackgroundCycles(
                    userId = uid,
                    cycles = pending,
                    onEachArchived = { combinationKey, firestoreDocId ->
                        store.markPendingCycleArchived(combinationKey, firestoreDocId)
                    }
                )
                result.onSuccess { count ->
                    Log.d(TAG, "Archived $count background-cycled pairing(s) to Firestore.")
                }.onFailure { err ->
                    Log.w(TAG, "Deferred background archive sync; will retry on next cycle or app resume.", err)
                }
                result.isSuccess
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Unexpected error syncing background cycles; retaining local queue.", e)
                false
            }
        }
    }
}
