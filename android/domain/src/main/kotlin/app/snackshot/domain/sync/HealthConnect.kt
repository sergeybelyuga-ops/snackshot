package app.snackshot.domain.sync

import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionValues
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow

/** `HealthConnectClient.getSdkStatus` in domain terms (doc 02 §2.5). */
enum class HealthConnectAvailability {
    AVAILABLE,

    /** Android 13 and earlier: the Health Connect app must be installed or updated from Google Play. */
    UPDATE_REQUIRED,

    /** Not supported on this device or profile. */
    UNAVAILABLE,
}

/** The two Health Connect permissions Snackshot asks for. Goals are never read or written (F-19). */
enum class HealthPermission {
    /** Save meals: every meal's calories and macros as a `NutritionRecord`. */
    WRITE_NUTRITION,

    /** Read meals: the bootstrap import and changes made in Health Connect (F-20). */
    READ_NUTRITION,
}

/** A meal as Health Connect stores it: one `NutritionRecord`, upserted by [clientRecordId] (doc 02 §3.6). */
data class NutritionUpload(
    val clientRecordId: String,
    val clientRecordVersion: Long,
    val name: String,
    val mealType: MealType,
    val eatenAt: Instant,
    val zoneOffset: ZoneOffset,
    val values: NutritionValues,
)

/** A `NutritionRecord` Snackshot wrote earlier, read back from Health Connect. */
data class RemoteNutrition(
    val recordId: String,
    val clientRecordId: String?,
    val clientRecordVersion: Long,
    val name: String?,
    val mealType: MealType?,
    val eatenAt: Instant,
    val zoneOffset: ZoneOffset?,
    val values: NutritionValues,
    val lastModified: Instant,
)

/** One page of `getChanges`, limited to Snackshot's own nutrition records. */
data class RemoteChanges(
    val upserts: List<RemoteNutrition>,
    val deletedRecordIds: List<String>,
    val nextToken: String,
    val hasMore: Boolean,
    /** The token is too old (about 30 days): start again with a full read. */
    val tokenExpired: Boolean,
)

/** The Health Connect SDK behind an interface, so the sync logic is tested without a device. */
interface HealthConnectGateway {
    fun availability(): HealthConnectAvailability

    suspend fun granted(): Set<HealthPermission>

    /** Inserts or updates the records; returns the Health Connect record ids in the same order. */
    suspend fun upsert(records: List<NutritionUpload>): List<String>

    suspend fun delete(clientRecordIds: List<String>)

    /** Every nutrition record Snackshot itself wrote (bootstrap import). */
    suspend fun readOwn(): List<RemoteNutrition>

    suspend fun changesToken(): String

    suspend fun changes(token: String): RemoteChanges

    // No "revoke all permissions": Health Connect's revokeAllPermissions() only marks them one-time
    // and revokes them a minute after the app leaves the screen, also after a reconnect in between,
    // and on Android 17 it can leave the health app-op blocked after a later grant. Access is
    // removed in Health Connect itself.
}

/** What the user chose for Health Connect (S-10, Settings). */
enum class HealthConnectChoice {
    /** Not asked yet, or "Later": S-10 is offered at the next save. */
    UNDECIDED,

    /** "Keep on device only": local-only mode; connect any time in Settings. */
    LOCAL_ONLY,

    CONNECTED,
}

/** Health Connect state kept on the device. */
data class HealthConnectState(
    val choice: HealthConnectChoice = HealthConnectChoice.UNDECIDED,
    /** Null until the bootstrap import ran; cleared again when the token expires. */
    val changesToken: String? = null,
    val lastSyncAt: Instant? = null,
)

interface HealthConnectStateStore {
    val state: Flow<HealthConnectState>

    suspend fun update(transform: (HealthConnectState) -> HealthConnectState)
}

/** Asks for a Health Connect sync when one may be needed: after a save, edit, delete or app start. */
fun interface SyncRequester {
    fun requestSync()

    companion object {
        val NONE = SyncRequester { }
    }
}
