package app.snackshot.healthconnect

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission as HcPermission
import androidx.health.connect.client.records.MealType as HcMealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.domain.sync.HealthConnectAvailability
import app.snackshot.domain.sync.HealthConnectGateway
import app.snackshot.domain.sync.HealthPermission
import app.snackshot.domain.sync.NutritionUpload
import app.snackshot.domain.sync.RemoteChanges
import app.snackshot.domain.sync.RemoteNutrition
import java.time.Duration
import java.time.Instant

/**
 * [HealthConnectGateway] on the Health Connect SDK (doc 02 §4.5, `HC_sync_data.md`). Every meal is
 * one `NutritionRecord` of [RECORD_LENGTH] starting at the meal time, a manual entry with the meal's
 * `clientRecordId` and `clientRecordVersion`. Reads are limited to Snackshot's own records.
 */
class HealthConnectClientGateway(private val context: Context) : HealthConnectGateway {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    private val own by lazy { setOf(DataOrigin(context.packageName)) }

    override fun availability(): HealthConnectAvailability = availability(context)

    override suspend fun granted(): Set<HealthPermission> = fromStrings(client.permissionController.getGrantedPermissions())

    override suspend fun upsert(records: List<NutritionUpload>): List<String> =
        client.insertRecords(records.map { it.toRecord() }).recordIdsList

    override suspend fun delete(clientRecordIds: List<String>) {
        client.deleteRecords(NutritionRecord::class, recordIdsList = emptyList(), clientRecordIdsList = clientRecordIds)
    }

    override suspend fun readOwn(): List<RemoteNutrition> {
        val all = mutableListOf<RemoteNutrition>()
        var page: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = NutritionRecord::class,
                    timeRangeFilter = TimeRangeFilter.after(Instant.EPOCH),
                    dataOriginFilter = own,
                    pageToken = page,
                ),
            )
            all += response.records.map { it.toRemote() }
            page = response.pageToken
        } while (page != null)
        return all
    }

    override suspend fun changesToken(): String = client.getChangesToken(ChangesTokenRequest(setOf(NutritionRecord::class), own))

    override suspend fun changes(token: String): RemoteChanges {
        val response = client.getChanges(token)
        return RemoteChanges(
            upserts = response.changes.filterIsInstance<UpsertionChange>()
                .mapNotNull { (it.record as? NutritionRecord)?.toRemote() },
            deletedRecordIds = response.changes.filterIsInstance<DeletionChange>().map { it.recordId },
            nextToken = response.nextChangesToken,
            hasMore = response.hasMore,
            tokenExpired = response.changesTokenExpired,
        )
    }

    override suspend fun revokeAll() = client.permissionController.revokeAllPermissions()

    private fun NutritionUpload.toRecord() = NutritionRecord(
        startTime = eatenAt,
        startZoneOffset = zoneOffset,
        endTime = eatenAt.plus(RECORD_LENGTH),
        endZoneOffset = zoneOffset,
        metadata = Metadata.manualEntry(clientRecordId = clientRecordId, clientRecordVersion = clientRecordVersion),
        energy = values.energyKcal?.let(Energy::kilocalories),
        protein = values.proteinGrams?.let(Mass::grams),
        totalCarbohydrate = values.carbsGrams?.let(Mass::grams),
        totalFat = values.fatGrams?.let(Mass::grams),
        name = name.ifBlank { null },
        mealType = when (mealType) {
            MealType.BREAKFAST -> HcMealType.MEAL_TYPE_BREAKFAST
            MealType.LUNCH -> HcMealType.MEAL_TYPE_LUNCH
            MealType.DINNER -> HcMealType.MEAL_TYPE_DINNER
            MealType.SNACK -> HcMealType.MEAL_TYPE_SNACK
        },
    )

    private fun NutritionRecord.toRemote() = RemoteNutrition(
        recordId = metadata.id,
        clientRecordId = metadata.clientRecordId,
        clientRecordVersion = metadata.clientRecordVersion,
        name = name,
        mealType = when (mealType) {
            HcMealType.MEAL_TYPE_BREAKFAST -> MealType.BREAKFAST
            HcMealType.MEAL_TYPE_LUNCH -> MealType.LUNCH
            HcMealType.MEAL_TYPE_DINNER -> MealType.DINNER
            HcMealType.MEAL_TYPE_SNACK -> MealType.SNACK
            else -> null
        },
        eatenAt = startTime,
        zoneOffset = startZoneOffset,
        values = NutritionValues(
            energyKcal = energy?.inKilocalories,
            proteinGrams = protein?.inGrams,
            carbsGrams = totalCarbohydrate?.inGrams,
            fatGrams = totalFat?.inGrams,
        ),
        lastModified = metadata.lastModifiedTime,
    )

    companion object {
        /** The Health Connect app on Android 13 and earlier. */
        const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"

        /** A meal is a moment; Health Connect needs an interval, so each record lasts one minute. */
        val RECORD_LENGTH: Duration = Duration.ofMinutes(1)

        private val WRITE = HcPermission.getWritePermission(NutritionRecord::class)
        private val READ = HcPermission.getReadPermission(NutritionRecord::class)

        /** What Snackshot asks for in the system dialog: save and read meals. */
        val PERMISSIONS: Set<String> = setOf(WRITE, READ)

        fun availability(context: Context): HealthConnectAvailability = when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
            else -> HealthConnectAvailability.UNAVAILABLE
        }

        /** The system permission dialog; the result is what the user allowed. */
        fun permissionContract(): ActivityResultContract<Set<String>, Set<String>> =
            PermissionController.createRequestPermissionResultContract()

        fun fromStrings(granted: Set<String>): Set<HealthPermission> = buildSet {
            if (WRITE in granted) add(HealthPermission.WRITE_NUTRITION)
            if (READ in granted) add(HealthPermission.READ_NUTRITION)
        }

        /** Health Connect's data and access screen, where the user manages Snackshot's permissions. */
        fun manageIntent(context: Context): Intent = HealthConnectClient.getHealthConnectManageDataIntent(context)

        /**
         * Android 14 and later: Health Connect's home, which lists "Your health apps" with
         * Snackshot and a Connect button. It is the way back after the permission dialog was
         * declined twice: the system then stops showing the dialog, and the screen for one app's
         * permissions is reserved for the system. Null on earlier versions; use [manageIntent].
         */
        fun appPermissionsIntent(context: Context): Intent? =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                Intent(HEALTH_HOME_SETTINGS)
            } else {
                null
            }

        private const val HEALTH_HOME_SETTINGS = "android.health.connect.action.HEALTH_HOME_SETTINGS"

        /** Google Play page of the Health Connect app, for Android 13 and earlier when it needs an update. */
        fun installIntent(): Intent = Intent(Intent.ACTION_VIEW).apply {
            data = android.net.Uri.parse(
                "market://details?id=$PROVIDER_PACKAGE&url=healthconnect%3A%2F%2Fonboarding",
            )
            setPackage("com.android.vending")
            putExtra("overlay", true)
            putExtra("callerId", "app.snackshot")
        }
    }
}
