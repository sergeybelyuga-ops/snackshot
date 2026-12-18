package app.snackshot.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import app.snackshot.domain.nutrition.CalorieRange
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.sync.HealthConnectSync
import app.snackshot.ui.FakeAccess
import app.snackshot.ui.FakeCustomFoods
import app.snackshot.ui.FakeEntryMethods
import app.snackshot.ui.FakeFoodPhotos
import app.snackshot.ui.FakeGoals
import app.snackshot.ui.FakeHealthConnectGateway
import app.snackshot.ui.FakeHealthConnectStore
import app.snackshot.ui.FakeImages
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.FakeMetricsStore
import app.snackshot.ui.FakePendingMeals
import app.snackshot.ui.FakePendingReports
import app.snackshot.ui.FakePhotoPreprocessor
import app.snackshot.ui.FakePhotoStorage
import app.snackshot.ui.FakeSettings
import app.snackshot.ui.FakeSyncProgress
import app.snackshot.ui.FakeSyncStates
import app.snackshot.ui.FakeTrialNotices
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_ZONE
import app.snackshot.ui.access.AiStatusViewModel
import app.snackshot.ui.assertActionsAccessible
import app.snackshot.ui.capture.CameraViewModel
import app.snackshot.ui.capture.RecognitionViewModel
import app.snackshot.ui.dashboard.DashboardViewModel
import app.snackshot.ui.food.FoodSaver
import app.snackshot.ui.food.FoodSearchViewModel
import app.snackshot.ui.food.MyFoodsViewModel
import app.snackshot.ui.goals.GoalDetailViewModel
import app.snackshot.ui.goals.NutritionPreferencesViewModel
import app.snackshot.ui.healthconnect.HealthConnectSyncCoordinator
import app.snackshot.ui.healthconnect.HealthConnectViewModel
import app.snackshot.ui.history.HistoryViewModel
import app.snackshot.ui.home.HomeViewModel
import app.snackshot.ui.meal.MealDeleter
import app.snackshot.ui.meal.MealSaver
import app.snackshot.ui.meal.PictureReporter
import app.snackshot.ui.quickAddMeal
import app.snackshot.ui.quickadd.QuickAddViewModel
import app.snackshot.ui.review.MealReviewViewModel
import app.snackshot.ui.settings.PreferencesViewModel
import app.snackshot.ui.settings.ProductMetricsViewModel
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.tmpDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Global navigation for I-0: S-01 → S-02, tabs, S-01A (doc 10 §2.2, WBS §7.5 I-0). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class NavigationTest {
    @get:Rule val compose = createComposeRule()

    private var completed = 0
    private lateinit var nav: NavHostController

    private fun launch(welcomeCompleted: Boolean) {
        compose.setContent {
            nav = rememberNavController()
            SnackshotTheme {
                SnackshotNavHost(
                    welcomeCompleted = welcomeCompleted,
                    onWelcomeCompleted = { completed++ },
                    environmentName = "local",
                    navController = nav,
                    viewModels = fakeViewModels,
                )
            }
        }
    }

    private val meals = FakeMealRepository()
    private val clock = MutableClock()
    private val goals = FakeGoals()
    private val hcStore = FakeHealthConnectStore()

    private val fakeViewModels = object : ScreenViewModels {
        @Composable
        override fun home(): HomeViewModel = viewModel {
            HomeViewModel(
                meals, goals, FakeAccess(), clock,
                FakeImages(
                    tmpDir(),
                ),
                MealDeleter(meals), hcStore, FakeSyncProgress(), FakeTrialNotices(),
                PictureReporter(FakeAccess(), FakePendingReports()), FakeEntryMethods(),
            ) {
                TEST_ZONE
            }
        }

        @Composable
        override fun quickAdd(): QuickAddViewModel = viewModel {
            QuickAddViewModel(createSavedStateHandle(), MealSaver(meals, clock), clock, FakePendingMeals(), FakeCustomFoods()) { TEST_ZONE }
        }

        @Composable
        override fun nutritionPreferences(): NutritionPreferencesViewModel = viewModel { NutritionPreferencesViewModel(goals) }

        @Composable
        override fun goalDetail(): GoalDetailViewModel = viewModel { GoalDetailViewModel(createSavedStateHandle(), goals) }

        // The camera flow has its own tests; navigation here never opens it.
        @Composable
        override fun camera(): CameraViewModel = error("not used")

        @Composable
        override fun recognition(): RecognitionViewModel = error("not used")

        @Composable
        override fun review(): MealReviewViewModel = viewModel {
            MealReviewViewModel(
                createSavedStateHandle(),
                meals,
                MealDeleter(meals),
                FakePendingMeals(),
                FakeImages(tmpDir()),
                MealSaver(meals, clock),
                clock,
                FoodSaver(FakeCustomFoods(), FakeFoodPhotos(), FakeImages(tmpDir())),
            ) {
                TEST_ZONE
            }
        }

        @Composable
        override fun dashboard(): DashboardViewModel = viewModel {
            DashboardViewModel(createSavedStateHandle(), meals, goals, FakeImages(tmpDir()), clock) { TEST_ZONE }
        }

        @Composable
        override fun healthConnect(): HealthConnectViewModel = viewModel {
            val gateway = FakeHealthConnectGateway()
            val sync = HealthConnectSync(gateway, meals, FakeSyncStates(), hcStore, clock) { TEST_ZONE }
            HealthConnectViewModel(gateway, hcStore, HealthConnectSyncCoordinator(sync))
        }

        @Composable
        override fun aiStatus(): AiStatusViewModel = viewModel { AiStatusViewModel(FakeAccess()) }

        @Composable
        override fun productMetrics(): ProductMetricsViewModel = viewModel { ProductMetricsViewModel(FakeSettings(), FakeMetricsStore()) }

        @Composable
        override fun preferences(): PreferencesViewModel = viewModel {
            PreferencesViewModel(
                FakeSettings(),
                { app.snackshot.domain.access.RecognitionLocale("eng", "RS") },
                FakeAccess(),
                { app.snackshot.domain.meal.RetentionReport(0, 0, 0, 0) },
                FakePhotoStorage(),
                {},
            )
        }

        @Composable
        override fun myFoods(): MyFoodsViewModel = viewModel {
            MyFoodsViewModel(FakeCustomFoods(), FakeFoodPhotos(), FakeImages(tmpDir()), FakePhotoPreprocessor())
        }

        @Composable
        override fun foodSearch(): FoodSearchViewModel = viewModel {
            FoodSearchViewModel(meals, FakeCustomFoods(), goals, MealSaver(meals, clock), clock, FakeFoodPhotos(), FakeImages(tmpDir())) {
                TEST_ZONE
            }
        }

        @Composable
        override fun history(): HistoryViewModel = viewModel {
            HistoryViewModel(createSavedStateHandle(), meals, FakeImages(tmpDir()), MealDeleter(meals), clock) { TEST_ZONE }
        }
    }

    private fun tab(label: String) = compose.onNode(hasText(label) and hasClickAction())

    @Test
    fun `first run shows Welcome without bottom navigation`() {
        launch(welcomeCompleted = false)
        compose.onNodeWithText("Welcome to Snackshot").assertIsDisplayed()
        compose.onNodeWithText("Dashboard").assertDoesNotExist()
    }

    @Test
    fun `Continue opens Home and removes Welcome from the back stack`() {
        launch(welcomeCompleted = false)
        compose.onNodeWithText("Continue").performClick()
        compose.onNodeWithText("Recent meals").assertIsDisplayed()
        tab("Home").assertIsSelected()
        assertEquals(1, completed)
        assertNull("Back from Home must leave the app, not return to Welcome", nav.previousBackStackEntry)
    }

    @Test
    fun `Privacy details from Welcome and back`() {
        launch(welcomeCompleted = false)
        compose.onNodeWithText("Privacy details").performClick()
        compose.onNodeWithText("Your data stays on your phone").assertIsDisplayed()
        compose.onNodeWithText("Product metrics").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Welcome to Snackshot").assertIsDisplayed()
        assertEquals(0, completed)
    }

    @Test
    fun `returning user starts on Home and can switch tabs`() {
        launch(welcomeCompleted = true)
        compose.onNodeWithText("Recent meals").assertIsDisplayed()
        listOf("Dashboard", "History", "Settings").forEach { label ->
            tab(label).performClick()
            tab(label).assertIsSelected()
        }
        compose.onNodeWithText("Build: local").performScrollTo().assertIsDisplayed()
        tab("Home").performClick()
        compose.onNodeWithText("Recent meals").assertIsDisplayed()
    }

    @Test
    fun `Settings opens Privacy details without the bottom bar`() {
        launch(welcomeCompleted = true)
        tab("Settings").performClick()
        compose.onNodeWithText("Privacy details").performScrollTo().performClick()
        compose.onNodeWithText("Your data stays on your phone").assertIsDisplayed()
        compose.onNodeWithText("Dashboard").assertDoesNotExist()
        compose.onNodeWithText("Got it").performScrollTo().performClick()
        tab("Settings").assertIsSelected()
    }

    @Test
    fun `Manual add opens Quick add, and a saved meal shows on Home`() {
        launch(welcomeCompleted = true)
        compose.onNodeWithContentDescription(
            "Take a photo",
            substring = true,
        ).performCustomAccessibilityActionWithLabel("Switch to Manual add")
        compose.onNodeWithContentDescription("Manual add", substring = true).performClick()
        compose.onNodeWithText(
            "Log calories and macros you already know, or a food you saved to My foods. No photo needed.",
        ).assertIsDisplayed()
        compose.onNodeWithText("Dashboard").assertDoesNotExist()

        compose.onNodeWithText("Name").performTextInput("Protein bar")
        compose.onNodeWithText("Calories").performTextInput("210")
        compose.onNodeWithText("Save").performClick()

        compose.onNodeWithText("Recent meals").assertIsDisplayed()
        compose.onNodeWithContentDescription("Protein bar, Lunch at", substring = true).assertIsDisplayed()
        assertEquals(1, meals.meals.value.size)
        assertNull("Back from Home leaves the app", nav.previousBackStackEntry)
    }

    @Test
    fun `Back from Quick add returns Home without saving`() {
        launch(welcomeCompleted = true)
        compose.onNodeWithContentDescription(
            "Take a photo",
            substring = true,
        ).performCustomAccessibilityActionWithLabel("Switch to Manual add")
        compose.onNodeWithContentDescription("Manual add", substring = true).performClick()
        compose.onNodeWithText("Calories").performTextInput("210")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Recent meals").assertIsDisplayed()
        assertEquals(0, meals.meals.value.size)
    }

    @Test
    fun `Settings → Nutrition preferences sets a calorie goal that Home uses`() {
        launch(welcomeCompleted = true)
        tab("Settings").performClick()
        compose.onNodeWithText("Nutrition preferences").performClick()
        compose.onNodeWithText("Daily goals").assertIsDisplayed()
        compose.onNodeWithText("Calories").performClick()
        compose.onNodeWithContentDescription("Increase minimum by 10 kcal").performClick()
        compose.onNodeWithText("Set goal").performClick()

        compose.onNodeWithText("Range 2,080–2,530 kcal").assertIsDisplayed()
        assertEquals(CalorieRange(2080, 2530), goals.state.value.calories)

        compose.onNodeWithContentDescription("Back").performClick()
        tab("Home").performClick()
        compose.onNodeWithContentDescription("Today: 0 of 2,305 kcal", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a goal can be cleared, and Clear all asks first`() {
        goals.state.value = NutritionGoals(calories = CalorieRange(2000, 2400), proteinGrams = 120)
        launch(welcomeCompleted = true)
        tab("Settings").performClick()
        compose.onNodeWithText("Nutrition preferences").performClick()
        compose.onNodeWithText("Protein").performClick()
        compose.onNodeWithText("Clear goal").performClick()
        compose.onNodeWithText("Daily goals").assertIsDisplayed()
        assertNull(goals.state.value.proteinGrams)

        compose.onNodeWithText("Clear all goals").performClick()
        compose.onNodeWithText("Clear all goals?").assertIsDisplayed()
        compose.onNodeWithText("Clear goal").performClick()
        assertTrue(goals.state.value.isEmpty)
    }

    /**
     * WBS 11.2 (doc 10 §5.1): on every screen reachable from the tabs, each clickable element has a
     * label for TalkBack and a touch target of at least 48 × 48 dp.
     */
    @Test
    fun `every action on the main screens has a label and a 48 dp touch target`() {
        meals.meals.value = listOf(quickAddMeal("a", clock.instant().minusSeconds(3_600), kcal = 420.0, name = "Soup"))
        launch(welcomeCompleted = false)
        compose.assertActionsAccessible("Welcome")
        compose.onNodeWithText("Privacy details").performClick()
        compose.assertActionsAccessible("Privacy details")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Continue").performClick()
        compose.assertActionsAccessible("Home")
        compose.onNodeWithContentDescription("Soup", substring = true).performClick()
        compose.assertActionsAccessible("Meal review (saved)")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription(
            "Take a photo",
            substring = true,
        ).performCustomAccessibilityActionWithLabel("Switch to Manual add")
        compose.onNodeWithContentDescription("Manual add", substring = true).performClick()
        compose.assertActionsAccessible("Quick add")
        compose.onNodeWithText("Cancel").performClick()
        for (label in listOf("Dashboard", "History", "Settings")) {
            tab(label).performClick()
            compose.assertActionsAccessible(label)
        }
        for (page in listOf(
            "Google Health Connect",
            "Image retention policy",
            "Theme",
            "Recognition language and region",
            "Nutrition preferences",
        )) {
            compose.onNodeWithText(page).performScrollTo().performClick()
            compose.assertActionsAccessible(page)
            compose.onNodeWithContentDescription("Back").performClick()
        }
    }
}
