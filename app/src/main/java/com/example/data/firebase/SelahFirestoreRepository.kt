package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.local.PendingBackgroundCycle
import com.example.data.local.QuietHoursPolicy
import com.example.data.model.BibleTranslation
import com.example.data.model.ContrastBackingStyle
import com.example.data.model.CycleInterval
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.UserSettings
import com.example.data.model.VerseFontStyle
import com.example.data.model.VerseTextColor
import com.example.data.model.VerseVerticalAlignment
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class SelahFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireAuthenticatedUid(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user mismatch; refusing cross-user operation." }
        return uid
    }

    fun observeUserSettings(userId: String): Flow<UserSettings?> = flow {
        val uid = requireAuthenticatedUid(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserSettings::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeDailyPairings(userId: String): Flow<List<DailyPairing>> = flow {
        val uid = requireAuthenticatedUid(userId)
        val path = "users/$uid/daily_pairings"
        emitAll(
            db.collection("users").document(uid)
                .collection("daily_pairings")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { querySnapshot ->
                    querySnapshot.toObjects(
                        DailyPairing::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserSettingsExists(userId: String, displayName: String): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName.trim().take(80),
                    "rotationHour" to 7L,
                    "rotationMinute" to 0L,
                    "translation" to BibleTranslation.NIV.code,
                    "currentFeelings" to listOf("Hopeful", "Seeking clarity"),
                    "challenges" to "",
                    "plans" to "",
                    "interests" to listOf("Peace", "Wisdom"),
                    "recentInteractions" to "",
                    "calendarContextEnabled" to false,
                    "autoRotateEnabled" to true,
                    "showReflectionOnWallpaper" to false,
                    "lastRotationDate" to "",
                    "cycleInterval" to CycleInterval.DAILY.name,
                    "fontStyle" to VerseFontStyle.SERIF.name,
                    "autoFontStyle" to true,
                    "fontScale" to 1.0,
                    "textColorId" to VerseTextColor.WARM_IVORY.name,
                    "autoTextColor" to true,
                    "contrastBacking" to ContrastBackingStyle.SHADOW.name,
                    "verticalAlignment" to VerseVerticalAlignment.CENTER.name,
                    "quietHoursEnabled" to QuietHoursPolicy.DEFAULT_ENABLED,
                    "quietHoursStartMinutes" to QuietHoursPolicy.DEFAULT_START_MINUTES.toLong(),
                    "quietHoursEndMinutes" to QuietHoursPolicy.DEFAULT_END_MINUTES.toLong(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateUserSettings(
        userId: String,
        displayName: String,
        rotationHour: Int,
        rotationMinute: Int,
        translation: BibleTranslation,
        currentFeelings: List<String>,
        challenges: String,
        plans: String,
        interests: List<String>,
        recentInteractions: String,
        calendarContextEnabled: Boolean,
        autoRotateEnabled: Boolean,
        showReflectionOnWallpaper: Boolean,
        lastRotationDate: String,
        cycleInterval: CycleInterval = CycleInterval.DAILY,
        fontStyle: VerseFontStyle = VerseFontStyle.SERIF,
        autoFontStyle: Boolean = true,
        fontScale: Double = 1.0,
        textColor: VerseTextColor = VerseTextColor.WARM_IVORY,
        autoTextColor: Boolean = true,
        contrastBacking: ContrastBackingStyle = ContrastBackingStyle.SHADOW,
        verticalAlignment: VerseVerticalAlignment = VerseVerticalAlignment.CENTER,
        quietHoursEnabled: Boolean = QuietHoursPolicy.DEFAULT_ENABLED,
        quietHoursStartMinutes: Int = QuietHoursPolicy.DEFAULT_START_MINUTES,
        quietHoursEndMinutes: Int = QuietHoursPolicy.DEFAULT_END_MINUTES
    ): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = db.collection("users").document(uid)
            val sanitizedFeelings = currentFeelings.map { it.trim().take(40) }.filter { it.isNotEmpty() }.take(12)
            val sanitizedInterests = interests.map { it.trim().take(40) }.filter { it.isNotEmpty() }.take(12)
            val clampedScale = fontScale.coerceIn(0.75, 1.40)
            val updateMap = mapOf(
                "displayName" to displayName.trim().take(80),
                "rotationHour" to rotationHour.coerceIn(0, 23).toLong(),
                "rotationMinute" to rotationMinute.coerceIn(0, 59).toLong(),
                "translation" to translation.code,
                "currentFeelings" to sanitizedFeelings,
                "challenges" to challenges.trim().take(600),
                "plans" to plans.trim().take(600),
                "interests" to sanitizedInterests,
                "recentInteractions" to recentInteractions.trim().take(600),
                "calendarContextEnabled" to calendarContextEnabled,
                "autoRotateEnabled" to autoRotateEnabled,
                "showReflectionOnWallpaper" to showReflectionOnWallpaper,
                "lastRotationDate" to lastRotationDate.trim().take(20),
                "cycleInterval" to cycleInterval.name,
                "fontStyle" to fontStyle.name,
                "autoFontStyle" to autoFontStyle,
                "fontScale" to clampedScale,
                "textColorId" to textColor.name,
                "autoTextColor" to autoTextColor,
                "contrastBacking" to contrastBacking.name,
                "verticalAlignment" to verticalAlignment.name,
                "quietHoursEnabled" to quietHoursEnabled,
                "quietHoursStartMinutes" to QuietHoursPolicy.clampMinutes(quietHoursStartMinutes).toLong(),
                "quietHoursEndMinutes" to QuietHoursPolicy.clampMinutes(quietHoursEndMinutes).toLong(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val snapshot = docRef.get().await()
            if (snapshot.exists()) {
                docRef.update(updateMap).await()
            } else {
                val createMap = updateMap + mapOf(
                    "userId" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateTypographySettings(
        userId: String,
        displayName: String,
        fontStyle: VerseFontStyle,
        autoFontStyle: Boolean,
        fontScale: Double,
        textColor: VerseTextColor,
        autoTextColor: Boolean,
        contrastBacking: ContrastBackingStyle,
        verticalAlignment: VerseVerticalAlignment
    ): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = db.collection("users").document(uid)
            val clampedScale = fontScale.coerceIn(0.75, 1.40)
            val updateMap = mapOf(
                "fontStyle" to fontStyle.name,
                "autoFontStyle" to autoFontStyle,
                "fontScale" to clampedScale,
                "textColorId" to textColor.name,
                "autoTextColor" to autoTextColor,
                "contrastBacking" to contrastBacking.name,
                "verticalAlignment" to verticalAlignment.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val snapshot = docRef.get().await()
            if (snapshot.exists()) {
                docRef.update(updateMap).await()
            } else {
                val createMap = mapOf(
                    "userId" to uid,
                    "displayName" to displayName.trim().take(80),
                    "rotationHour" to 7L,
                    "rotationMinute" to 0L,
                    "translation" to BibleTranslation.NIV.code,
                    "currentFeelings" to listOf("Hopeful", "Seeking clarity"),
                    "challenges" to "",
                    "plans" to "",
                    "interests" to listOf("Peace", "Wisdom"),
                    "recentInteractions" to "",
                    "calendarContextEnabled" to false,
                    "autoRotateEnabled" to true,
                    "showReflectionOnWallpaper" to false,
                    "lastRotationDate" to "",
                    "cycleInterval" to CycleInterval.DAILY.name,
                    "quietHoursEnabled" to QuietHoursPolicy.DEFAULT_ENABLED,
                    "quietHoursStartMinutes" to QuietHoursPolicy.DEFAULT_START_MINUTES.toLong(),
                    "quietHoursEndMinutes" to QuietHoursPolicy.DEFAULT_END_MINUTES.toLong(),
                    "createdAt" to FieldValue.serverTimestamp()
                ) + updateMap
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveNewActivePairing(
        userId: String,
        pairing: DailyPairing,
        currentlyActiveIds: List<String>
    ): Result<DailyPairing> {
        val collectionPath = "users/$userId/daily_pairings"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val col = db.collection("users").document(uid).collection("daily_pairings")

            // Mark previous active pairings inactive
            for (oldId in currentlyActiveIds) {
                if (oldId.isNotBlank()) {
                    col.document(oldId).update(
                        mapOf(
                            "active" to false,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            val newDocRef = col.document()
            val payload = mapOf(
                "userId" to uid,
                "combinationKey" to pairing.combinationKey.trim().take(160),
                "verseReference" to pairing.verseReference.trim().take(80),
                "verseText" to pairing.verseText.trim().take(800),
                "translation" to pairing.translation.trim().take(20),
                "tailoredNote" to pairing.tailoredNote.trim().take(500),
                "contextSummary" to pairing.contextSummary.trim().take(300),
                "sceneId" to WallpaperScene.fromRaw(pairing.sceneId).name,
                "motionStyle" to MotionStyle.fromRaw(pairing.motionStyle).name,
                "paletteId" to WallpaperPalette.fromRaw(pairing.paletteId).name,
                "favorite" to pairing.favorite,
                "active" to true,
                "scheduledDate" to pairing.scheduledDate.trim().take(20),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            newDocRef.set(payload).await()
            Result.success(pairing.copy(id = newDocRef.id, userId = uid, active = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, collectionPath)
            Result.failure(e)
        }
    }

    /**
     * Archives one or more background-cycled verse + wallpaper pairings (from scheduled multi-hour
     * alarms, daily rotations, or screen unlock cycles) directly into Firestore using the exact
     * same schema and active-state invariant as foreground manual crafting.
     */
    suspend fun archiveBackgroundCycles(
        userId: String,
        cycles: List<PendingBackgroundCycle>,
        onEachArchived: (combinationKey: String, firestoreDocId: String) -> Unit
    ): Result<Int> {
        if (cycles.isEmpty()) return Result.success(0)
        val collectionPath = "users/$userId/daily_pairings"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val userDocRef = db.collection("users").document(uid)
            val col = userDocRef.collection("daily_pairings")

            val existingDocs = col.get().await().documents
            val existingByKey = mutableMapOf<String, String>()
            val activeIds = mutableSetOf<String>()
            for (doc in existingDocs) {
                val key = doc.getString("combinationKey")
                if (!key.isNullOrBlank()) {
                    existingByKey[key] = doc.id
                }
                if (doc.getBoolean("active") == true) {
                    activeIds.add(doc.id)
                }
            }

            var archivedCount = 0
            cycles.forEachIndexed { index, entry ->
                val isLatest = index == cycles.lastIndex
                val comboKey = entry.combinationKey.trim().take(160)
                val existingId = existingByKey[comboKey]

                if (existingId != null) {
                    if (isLatest) {
                        for (oldActiveId in activeIds.toList()) {
                            if (oldActiveId != existingId) {
                                col.document(oldActiveId).update(
                                    mapOf(
                                        "active" to false,
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                ).await()
                                activeIds.remove(oldActiveId)
                            }
                        }
                        if (existingId !in activeIds) {
                            col.document(existingId).update(
                                mapOf(
                                    "active" to true,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                            activeIds.add(existingId)
                        }
                    }
                    onEachArchived(entry.combinationKey, existingId)
                    archivedCount++
                } else {
                    if (isLatest) {
                        for (oldActiveId in activeIds.toList()) {
                            col.document(oldActiveId).update(
                                mapOf(
                                    "active" to false,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                        activeIds.clear()
                    }

                    val newDocRef = col.document()
                    val nowMs = System.currentTimeMillis()
                    val createdAtValue: Any = if (entry.cycledAtMillis in 1L..(nowMs - 5_000L)) {
                        Timestamp(Date(entry.cycledAtMillis))
                    } else {
                        FieldValue.serverTimestamp()
                    }
                    val payload = mapOf(
                        "userId" to uid,
                        "combinationKey" to comboKey,
                        "verseReference" to entry.verseReference.trim().take(80),
                        "verseText" to entry.verseText.trim().take(800),
                        "translation" to entry.translation.trim().take(20),
                        "tailoredNote" to entry.tailoredNote.trim().take(500),
                        "contextSummary" to entry.contextSummary.trim().take(300),
                        "sceneId" to WallpaperScene.fromRaw(entry.sceneId).name,
                        "motionStyle" to MotionStyle.fromRaw(entry.motionStyle).name,
                        "paletteId" to WallpaperPalette.fromRaw(entry.paletteId).name,
                        "favorite" to false,
                        "active" to isLatest,
                        "scheduledDate" to entry.scheduledDate.trim().take(20),
                        "createdAt" to createdAtValue,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    newDocRef.set(payload).await()
                    existingByKey[comboKey] = newDocRef.id
                    if (isLatest) {
                        activeIds.add(newDocRef.id)
                    }
                    onEachArchived(entry.combinationKey, newDocRef.id)
                    archivedCount++
                }
            }

            // Keep UserSettings.lastRotationDate aligned when a daily rotation occurred in the background
            val lastCycle = cycles.last()
            if (lastCycle.cycleIntervalName == CycleInterval.DAILY.name && lastCycle.scheduledDate.isNotBlank()) {
                val userSnap = userDocRef.get().await()
                if (userSnap.exists() && userSnap.getString("lastRotationDate") != lastCycle.scheduledDate) {
                    userDocRef.update(
                        mapOf(
                            "lastRotationDate" to lastCycle.scheduledDate.trim().take(20),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            Result.success(archivedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, collectionPath)
            Result.failure(e)
        }
    }

    suspend fun activatePairing(
        userId: String,
        targetPairingId: String,
        allPairings: List<DailyPairing>
    ): Result<Unit> {
        val path = "users/$userId/daily_pairings/$targetPairingId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            require(targetPairingId.isNotBlank()) { "Target pairing ID must not be blank" }
            val col = db.collection("users").document(uid).collection("daily_pairings")

            allPairings.filter { it.active && it.id != targetPairingId && it.id.isNotBlank() }.forEach { prev ->
                col.document(prev.id).update(
                    mapOf(
                        "active" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            col.document(targetPairingId).update(
                mapOf(
                    "active" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(
        userId: String,
        pairingId: String,
        favorite: Boolean
    ): Result<Unit> {
        val path = "users/$userId/daily_pairings/$pairingId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            require(pairingId.isNotBlank()) { "Pairing ID must not be blank" }
            db.collection("users").document(uid)
                .collection("daily_pairings").document(pairingId)
                .update(
                    mapOf(
                        "favorite" to favorite,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePairing(userId: String, pairingId: String): Result<Unit> {
        val path = "users/$userId/daily_pairings/$pairingId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            require(pairingId.isNotBlank()) { "Pairing ID must not be blank" }
            db.collection("users").document(uid)
                .collection("daily_pairings").document(pairingId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
