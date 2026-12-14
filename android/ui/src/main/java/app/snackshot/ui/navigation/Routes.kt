package app.snackshot.ui.navigation

import kotlinx.serialization.Serializable

// Type-safe destinations (doc 10 §2.2). Later increments add their screens here.

@Serializable data object WelcomeRoute

@Serializable data object PrivacyDetailsRoute

@Serializable data object HomeRoute

@Serializable data object DashboardRoute

@Serializable data object HistoryRoute

@Serializable data object SettingsRoute

/** S-16 sub-pages (WBS 11.1). */
@Serializable data object ThemeRoute

@Serializable data object RetentionRoute

@Serializable data object MyFoodsRoute

@Serializable data object LanguageRoute

@Serializable data object RecognitionLocaleRoute

/** S-09. [fromDraft]: opened from a failed recognition, keeping its photo and time (doc 10 §4.8). */
@Serializable data class QuickAddRoute(val fromDraft: Boolean = false)

/** S-08 Manual food search (F-10). */
@Serializable data object FoodSearchRoute

/** S-03 camera (WBS 6.1). */
@Serializable data object CameraRoute

/**
 * S-05 recognition progress (WBS 6.4). [capturePath] (a camera capture) or [pickedUri] (a Photo
 * Picker item) starts a new recognition; with neither, it resumes the pending one.
 */
@Serializable
data class RecognitionRoute(
    val source: String,
    val capturePath: String? = null,
    val pickedUri: String? = null,
    /** The viewfinder part of the capture ([app.snackshot.domain.meal.CropBox.encode]). */
    val crop: String? = null,
)

/** S-15 meal review: the pending draft, or a saved meal when [mealId] is set (saved mode, F-23). */
@Serializable data class MealReviewRoute(val mealId: String? = null)

@Serializable data object NutritionPreferencesRoute

/** S-11 Google Health Connect: result and management. [request] opens the permission dialog (S-10 Connect). */
@Serializable data class HealthConnectRoute(val request: Boolean = false)

/** One goal's detail; [goal] is a `GoalKind` name, read by `GoalDetailViewModel`. */
@Serializable data class GoalRoute(val goal: String)
