package app.snackshot.ui.navigation

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.snackshot.ui.access.AiStatusViewModel
import app.snackshot.ui.capture.CameraViewModel
import app.snackshot.ui.capture.RecognitionViewModel
import app.snackshot.ui.dashboard.DashboardViewModel
import app.snackshot.ui.food.FoodSearchViewModel
import app.snackshot.ui.food.MyFoodsViewModel
import app.snackshot.ui.goals.GoalDetailViewModel
import app.snackshot.ui.goals.NutritionPreferencesViewModel
import app.snackshot.ui.healthconnect.HealthConnectViewModel
import app.snackshot.ui.history.HistoryViewModel
import app.snackshot.ui.home.HomeViewModel
import app.snackshot.ui.quickadd.QuickAddViewModel
import app.snackshot.ui.review.MealReviewViewModel
import app.snackshot.ui.settings.PreferencesViewModel
import app.snackshot.ui.settings.ProductMetricsViewModel

/**
 * Where screens get their ViewModels: Hilt in the app, plain constructors with fakes in tests.
 * Each call is scoped to the current navigation destination.
 */
interface ScreenViewModels {
    @Composable
    fun home(): HomeViewModel

    @Composable
    fun quickAdd(): QuickAddViewModel

    @Composable
    fun nutritionPreferences(): NutritionPreferencesViewModel

    @Composable
    fun goalDetail(): GoalDetailViewModel

    @Composable
    fun camera(): CameraViewModel

    @Composable
    fun recognition(): RecognitionViewModel

    @Composable
    fun review(): MealReviewViewModel

    @Composable
    fun history(): HistoryViewModel

    @Composable
    fun dashboard(): DashboardViewModel

    @Composable
    fun healthConnect(): HealthConnectViewModel

    @Composable
    fun aiStatus(): AiStatusViewModel

    @Composable
    fun productMetrics(): ProductMetricsViewModel

    @Composable
    fun preferences(): PreferencesViewModel

    @Composable
    fun myFoods(): MyFoodsViewModel

    @Composable
    fun foodSearch(): FoodSearchViewModel
}

object HiltScreenViewModels : ScreenViewModels {
    @Composable
    override fun home(): HomeViewModel = hiltViewModel()

    @Composable
    override fun quickAdd(): QuickAddViewModel = hiltViewModel()

    @Composable
    override fun nutritionPreferences(): NutritionPreferencesViewModel = hiltViewModel()

    @Composable
    override fun goalDetail(): GoalDetailViewModel = hiltViewModel()

    @Composable
    override fun camera(): CameraViewModel = hiltViewModel()

    @Composable
    override fun recognition(): RecognitionViewModel = hiltViewModel()

    @Composable
    override fun review(): MealReviewViewModel = hiltViewModel()

    @Composable
    override fun history(): HistoryViewModel = hiltViewModel()

    @Composable
    override fun dashboard(): DashboardViewModel = hiltViewModel()

    @Composable
    override fun healthConnect(): HealthConnectViewModel = hiltViewModel()

    @Composable
    override fun aiStatus(): AiStatusViewModel = hiltViewModel()

    @Composable
    override fun productMetrics(): ProductMetricsViewModel = hiltViewModel()

    @Composable
    override fun preferences(): PreferencesViewModel = hiltViewModel()

    @Composable
    override fun myFoods(): MyFoodsViewModel = hiltViewModel()

    @Composable
    override fun foodSearch(): FoodSearchViewModel = hiltViewModel()
}
