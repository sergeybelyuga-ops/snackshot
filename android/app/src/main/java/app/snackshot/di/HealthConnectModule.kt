package app.snackshot.di

import android.content.Context
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.SyncStateRepository
import app.snackshot.domain.sync.HealthConnectGateway
import app.snackshot.domain.sync.HealthConnectStateStore
import app.snackshot.domain.sync.HealthConnectSync
import app.snackshot.domain.sync.SyncRequester
import app.snackshot.healthconnect.HealthConnectClientGateway
import app.snackshot.ui.healthconnect.HealthConnectSyncCoordinator
import app.snackshot.ui.healthconnect.SyncProgressSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.ZoneId
import javax.inject.Provider
import javax.inject.Singleton

/** Google Health Connect sync (WBS 8). The SDK adapter and the sync logic live in modules without Hilt. */
@Module
@InstallIn(SingletonComponent::class)
object HealthConnectModule {
    @Provides
    @Singleton
    fun gateway(@ApplicationContext context: Context): HealthConnectGateway = HealthConnectClientGateway(context)

    @Provides
    @Singleton
    fun sync(
        gateway: HealthConnectGateway,
        meals: MealRepository,
        syncStates: SyncStateRepository,
        store: HealthConnectStateStore,
        clock: Clock,
        zone: Provider<ZoneId>,
    ): HealthConnectSync = HealthConnectSync(gateway, meals, syncStates, store, clock) { zone.get() }

    @Provides
    fun syncRequester(coordinator: HealthConnectSyncCoordinator): SyncRequester = coordinator

    @Provides
    fun syncProgress(coordinator: HealthConnectSyncCoordinator): SyncProgressSource = coordinator
}
