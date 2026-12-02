package app.snackshot.metrics

import app.snackshot.domain.metrics.ProductMetrics
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class MetricsModule {
    @Binds
    abstract fun productMetrics(impl: RecordingProductMetrics): ProductMetrics
}
