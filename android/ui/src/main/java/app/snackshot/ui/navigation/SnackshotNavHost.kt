package app.snackshot.ui.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.ui.R
import app.snackshot.ui.access.AiAccessSheet
import app.snackshot.ui.capture.CameraRoute as CameraScreenRoute
import app.snackshot.ui.capture.RecognitionRoute as RecognitionScreenRoute
import app.snackshot.ui.dashboard.DashboardRoute as DashboardScreenRoute
import app.snackshot.ui.food.FoodSearchScreenRoute
import app.snackshot.ui.food.MyFoodsScreenRoute
import app.snackshot.ui.goals.GoalDetailRoute as GoalDetailScreenRoute
import app.snackshot.ui.goals.NutritionPreferencesRoute as NutritionPreferencesScreenRoute
import app.snackshot.ui.healthconnect.HealthConnectRoute as HealthConnectScreenRoute
import app.snackshot.ui.history.HistoryRoute as HistoryScreenRoute
import app.snackshot.ui.home.HomeRoute
import app.snackshot.ui.privacy.PrivacyDetailsScreen
import app.snackshot.ui.quickadd.QuickAddRoute as QuickAddScreenRoute
import app.snackshot.ui.review.MealReviewRoute as MealReviewScreenRoute
import app.snackshot.ui.settings.AppLanguageScreenRoute
import app.snackshot.ui.settings.DeleteAllDialog
import app.snackshot.ui.settings.DeleteState
import app.snackshot.ui.settings.RecognitionLocaleScreenRoute
import app.snackshot.ui.settings.RetentionScreenRoute
import app.snackshot.ui.settings.SettingsScreen
import app.snackshot.ui.settings.ThemeScreenRoute
import app.snackshot.ui.welcome.WelcomeScreen
import kotlin.reflect.KClass

internal enum class Tab(val route: Any, @StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    HOME(HomeRoute, R.string.nav_home, R.drawable.ic_nav_home, R.drawable.ic_nav_home_filled),
    DASHBOARD(DashboardRoute, R.string.nav_dashboard, R.drawable.ic_nav_bar_chart, R.drawable.ic_nav_bar_chart_filled),
    HISTORY(HistoryRoute, R.string.nav_history, R.drawable.ic_nav_history, R.drawable.ic_nav_history_filled),
    SETTINGS(SettingsRoute, R.string.nav_settings, R.drawable.ic_nav_settings, R.drawable.ic_nav_settings_filled),
    ;

    val routeClass: KClass<*> get() = route::class
}

/**
 * Global navigation (doc 10 §2.2): S-01 Welcome → S-02 Home; Home, Dashboard, History and
 * Settings as NavigationBar tabs; S-01A Privacy details from Welcome and Settings.
 *
 * @param welcomeCompleted decides the start destination once; it is not observed afterwards.
 */
@Composable
fun SnackshotNavHost(
    welcomeCompleted: Boolean,
    onWelcomeCompleted: () -> Unit,
    environmentName: String,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    viewModels: ScreenViewModels = HiltScreenViewModels,
    openPrivacyDetails: Boolean = false,
) {
    // Opened from Health Connect's "privacy policy" link: S-01A on top of the start screen.
    LaunchedEffect(openPrivacyDetails) { if (openPrivacyDetails) navController.navigate(PrivacyDetailsRoute) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val currentTab = Tab.entries.firstOrNull { tab -> destination?.hasRoute(tab.routeClass) == true }

    Column(modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = if (welcomeCompleted) HomeRoute else WelcomeRoute,
            modifier = Modifier.weight(1f),
            // Screens switch instantly: no fade, slide or scale between destinations.
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
            // The Back gesture has its own transitions with a non-empty default; switch them off too.
            predictivePopEnterTransition = { EnterTransition.None },
            predictivePopExitTransition = { ExitTransition.None },
            sizeTransform = null,
        ) {
            composable<WelcomeRoute> {
                WelcomeScreen(
                    onContinue = {
                        onWelcomeCompleted()
                        navController.navigate(HomeRoute) { popUpTo<WelcomeRoute> { inclusive = true } }
                    },
                    onPrivacyDetails = { navController.navigate(PrivacyDetailsRoute) },
                )
            }
            composable<PrivacyDetailsRoute> { PrivacyDetailsScreen(onBack = { navController.popBackStack() }) }
            composable<HomeRoute> { entry ->
                val saved by entry.savedStateHandle.getStateFlow<String?>(SAVED_MEAL_ID, null).collectAsStateWithLifecycle()
                val edited by entry.savedStateHandle.getStateFlow<String?>(EDITED_MEAL_ID, null).collectAsStateWithLifecycle()
                HomeRoute(
                    viewModel = viewModels.home(),
                    savedMealId = saved?.let(::MealId),
                    editedMealId = edited?.let(::MealId),
                    onSavedMealConsumed = {
                        entry.savedStateHandle[SAVED_MEAL_ID] = null
                        entry.savedStateHandle[EDITED_MEAL_ID] = null
                    },
                    onOpenMeal = { id -> navController.navigate(MealReviewRoute(id.value)) },
                    onConnectHealthConnect = { navController.navigate(HealthConnectRoute(request = true)) },
                    onHealthConnect = { navController.navigate(HealthConnectRoute()) },
                    onPrivacyDetails = { navController.navigate(PrivacyDetailsRoute) },
                    onManualAdd = { navController.navigate(QuickAddRoute()) },
                    onSearchFood = { navController.navigate(FoodSearchRoute) },
                    onTakePhoto = { navController.navigate(CameraRoute) },
                    onPicked = { uri -> navController.navigate(RecognitionRoute(MealSource.GALLERY.name, pickedUri = uri.toString())) },
                    onOpenDashboard = { navController.navigateToTab(Tab.DASHBOARD) },
                    onOpenHistory = { navController.navigateToTab(Tab.HISTORY) },
                )
            }
            composable<NutritionPreferencesRoute> {
                NutritionPreferencesScreenRoute(
                    viewModel = viewModels.nutritionPreferences(),
                    onGoal = { navController.navigate(GoalRoute(it.name)) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable<GoalRoute> {
                GoalDetailScreenRoute(
                    viewModel = viewModels.goalDetail(),
                    onDone = { navController.popBackStack<NutritionPreferencesRoute>(inclusive = false) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable<QuickAddRoute> {
                QuickAddScreenRoute(
                    viewModel = viewModels.quickAdd(),
                    onSaved = { id -> navController.backToHomeWith(id) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable<FoodSearchRoute> {
                FoodSearchScreenRoute(
                    viewModel = viewModels.foodSearch(),
                    onSaved = { id -> navController.backToHomeWith(id) },
                    onQuickAdd = {
                        navController.navigate(QuickAddRoute()) { popUpTo<FoodSearchRoute> { inclusive = true } }
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable<CameraRoute> {
                val gallery = rememberGalleryPicker { uri ->
                    navController.navigate(RecognitionRoute(MealSource.GALLERY.name, pickedUri = uri.toString())) {
                        popUpTo<CameraRoute> { inclusive = true }
                    }
                }
                CameraScreenRoute(
                    viewModel = viewModels.camera(),
                    onCaptured = { file, crop ->
                        navController.navigate(RecognitionRoute(MealSource.PHOTO.name, capturePath = file.path, crop = crop?.encode())) {
                            popUpTo<CameraRoute> { inclusive = true }
                        }
                    },
                    onGallery = gallery,
                    onClose = { navController.popBackStack() },
                )
            }
            composable<RecognitionRoute> {
                val viewModel = viewModels.recognition()
                val gallery = rememberGalleryPicker { uri ->
                    navController.navigate(RecognitionRoute(MealSource.GALLERY.name, pickedUri = uri.toString())) {
                        popUpTo<HomeRoute> { inclusive = false }
                    }
                }
                RecognitionScreenRoute(
                    viewModel = viewModel,
                    onRecognized = {
                        navController.navigate(MealReviewRoute()) { popUpTo<RecognitionRoute> { inclusive = true } }
                    },
                    // "Cancel and keep draft": the pending photo stays on the device.
                    onClose = { navController.popBackStack<HomeRoute>(inclusive = false) },
                    onQuickAdd = { navController.navigate(QuickAddRoute(fromDraft = true)) },
                    onRetake = {
                        viewModel.discard {
                            navController.navigate(CameraRoute) { popUpTo<HomeRoute> { inclusive = false } }
                        }
                    },
                    onGallery = { viewModel.discard(gallery) },
                )
            }
            composable<MealReviewRoute> { entry ->
                // Saved mode returns to where the meal was opened (History or Home); a new result returns Home.
                val savedMode = entry.toRoute<MealReviewRoute>().mealId != null
                MealReviewScreenRoute(
                    viewModel = viewModels.review(),
                    onSaved = { id -> navController.backToHomeWith(id) },
                    onEdited = { id ->
                        navController.previousBackStackEntry?.savedStateHandle?.set(EDITED_MEAL_ID, id.value)
                        navController.popBackStack()
                    },
                    onDeleted = { navController.popBackStack() },
                    onClosed = {
                        if (savedMode) navController.popBackStack() else navController.popBackStack<HomeRoute>(inclusive = false)
                    },
                    onRetake = { navController.navigate(CameraRoute) { popUpTo<HomeRoute> { inclusive = false } } },
                    onQuickAdd = { navController.navigate(QuickAddRoute(fromDraft = true)) },
                )
            }
            composable<DashboardRoute> {
                DashboardScreenRoute(
                    viewModel = viewModels.dashboard(),
                    onOpenMeal = { id -> navController.navigate(MealReviewRoute(id.value)) },
                    onOpenHistory = { navController.navigateToTab(Tab.HISTORY) },
                    onQuickAdd = { navController.navigate(QuickAddRoute()) },
                )
            }
            composable<HistoryRoute> { entry ->
                val edited by entry.savedStateHandle.getStateFlow<String?>(EDITED_MEAL_ID, null).collectAsStateWithLifecycle()
                HistoryScreenRoute(
                    viewModel = viewModels.history(),
                    editedMealId = edited?.let(::MealId),
                    onEditedMealConsumed = { entry.savedStateHandle[EDITED_MEAL_ID] = null },
                    onOpenMeal = { id -> navController.navigate(MealReviewRoute(id.value)) },
                    onQuickAdd = { navController.navigate(QuickAddRoute()) },
                )
            }
            composable<HealthConnectRoute> { entry ->
                HealthConnectScreenRoute(
                    viewModel = viewModels.healthConnect(),
                    requestOnOpen = entry.toRoute<HealthConnectRoute>().request,
                    onBack = { navController.popBackStack() },
                    onPrivacyDetails = { navController.navigate(PrivacyDetailsRoute) },
                )
            }
            composable<ThemeRoute> { ThemeScreenRoute(viewModels.preferences(), onBack = { navController.popBackStack() }) }
            composable<LanguageRoute> { AppLanguageScreenRoute(onBack = { navController.popBackStack() }) }
            composable<MyFoodsRoute> { MyFoodsScreenRoute(viewModels.myFoods(), onBack = { navController.popBackStack() }) }
            composable<RetentionRoute> { RetentionScreenRoute(viewModels.preferences(), onBack = { navController.popBackStack() }) }
            composable<RecognitionLocaleRoute> {
                RecognitionLocaleScreenRoute(viewModels.preferences(), onBack = { navController.popBackStack() })
            }
            composable<SettingsRoute> {
                val goals by viewModels.nutritionPreferences().goals.collectAsStateWithLifecycle()
                val healthConnect by viewModels.healthConnect().state.collectAsStateWithLifecycle()
                val ai = viewModels.aiStatus()
                val aiStatus by ai.status.collectAsStateWithLifecycle()
                val aiSheet by ai.sheet.collectAsStateWithLifecycle()
                val metrics = viewModels.productMetrics()
                val metricsEnabled by metrics.enabled.collectAsStateWithLifecycle()
                val prefs = viewModels.preferences()
                val preferences by prefs.state.collectAsStateWithLifecycle()
                val recognitionLocale by prefs.effectiveLocale.collectAsStateWithLifecycle()
                val deleteState by prefs.delete.collectAsStateWithLifecycle()
                var confirmDelete by rememberSaveable { mutableStateOf(false) }
                val context = LocalContext.current
                // Everything is gone: start again as a new install, at Welcome.
                LaunchedEffect(deleteState) { if (deleteState == DeleteState.DONE) restartApp(context) }
                if (confirmDelete || deleteState == DeleteState.DELETING || deleteState == DeleteState.FAILED) {
                    DeleteAllDialog(
                        state = deleteState,
                        onConfirm = prefs::deleteAll,
                        onDismiss = {
                            confirmDelete = false
                            prefs.deleteDismissed()
                        },
                    )
                }
                aiSheet?.let { sheet ->
                    AiAccessSheet(
                        sheet = sheet,
                        onQuickAdd = {
                            ai.close()
                            navController.navigate(QuickAddRoute())
                        },
                        onRetry = ai::open,
                        onClose = ai::close,
                    )
                }
                SettingsScreen(
                    goals = goals,
                    healthConnect = healthConnect,
                    onHealthConnect = { navController.navigate(HealthConnectRoute()) },
                    aiStatus = aiStatus,
                    onAiStatus = ai::open,
                    metricsEnabled = metricsEnabled,
                    onMetricsEnabled = metrics::setEnabled,
                    preferences = preferences,
                    recognitionLocale = recognitionLocale,
                    onRetention = { navController.navigate(RetentionRoute) },
                    onMyFoods = { navController.navigate(MyFoodsRoute) },
                    onLanguage = { navController.navigate(LanguageRoute) },
                    onTheme = { navController.navigate(ThemeRoute) },
                    onRecognitionLocale = { navController.navigate(RecognitionLocaleRoute) },
                    onDeleteAll = { confirmDelete = true },
                    environmentName = environmentName,
                    onPrivacyDetails = { navController.navigate(PrivacyDetailsRoute) },
                    onNutritionPreferences = { navController.navigate(NutritionPreferencesRoute) },
                )
            }
        }
        if (currentTab != null) {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    val selected = tab == currentTab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { navController.navigateToTab(tab) },
                        icon = { Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null) },
                        // One line at any font size: shrinks instead of wrapping or running off (doc 10 §5.2).
                        label = {
                            Text(
                                stringResource(tab.label),
                                maxLines = 1,
                                autoSize = TextAutoSize.StepBased(
                                    minFontSize = 8.sp,
                                    maxFontSize = MaterialTheme.typography.labelMedium.fontSize,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

/** Set on Home's back stack entry by a screen that saved a meal, so Home can highlight it. */
internal const val SAVED_MEAL_ID = "saved_meal_id"

/** Set on the previous entry (History or Home) by S-15 saved mode after "Save changes". */
internal const val EDITED_MEAL_ID = "edited_meal_id"

/** Back to Home, which highlights the meal just saved (doc 10 §4.4). */
private fun NavHostController.backToHomeWith(id: MealId) {
    getBackStackEntry<HomeRoute>().savedStateHandle[SAVED_MEAL_ID] = id.value
    popBackStack<HomeRoute>(inclusive = false)
}

/** S-04: the system Photo Picker, images only; no storage permission is needed. */
@Composable
private fun rememberGalleryPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onPicked) }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Standard tab switching: one copy of each tab, state saved and restored, Back from a tab returns to Home. */
private fun NavHostController.navigateToTab(tab: Tab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** After "Delete all data": a fresh process, so no screen or cache keeps anything from before. */
private fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    Runtime.getRuntime().exit(0)
}
