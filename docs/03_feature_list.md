# Feature List

This file is the master index for all product features. Every item below links to its own detailed Markdown document in the Features list folder.

| Feature ID | Group Name | Feature name | Short description | Detailed description | Necessary for MVP | Necessary after MVP |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| F-01 | **1. AI & Image Processing** | AI Food Identification | Capture a food photo and get AI-based recognition, portion estimation, and calories/macros. | [Open](Features%20list/F-01-ai-food-identification.md) | Yes | Yes |
| F-02 | **1. AI & Image Processing** | Volume / Portion Estimation | Estimate the amount of food visually and convert it into grams or servings. | [Open](Features%20list/F-02-volume-portion-estimation.md) | Yes | Yes |
| F-03 | **1. AI & Image Processing** | Fast Fix of Recognized Values | Let users quickly correct the AI’s food name or portion estimate before saving. | [Open](Features%20list/F-03-fast-fix-of-recognized-values.md) | Yes | Yes |
| F-04 | **1. AI & Image Processing** | Mixed Plate Breakdown | Detect multiple ingredients from one meal and assign separate portions. | [Open](Features%20list/F-04-mixed-plate-breakdown.md) | No | Yes |
| F-05 | **1. AI & Image Processing** | AI Chat | Log a meal using a simple conversational AI prompt instead of manual entry. | [Open](Features%20list/F-05-ai-chat.md) | No | Yes |
| F-06 | **1. AI & Image Processing** | AI Chat / Voice Logging | Use voice input to log meals naturally through conversational AI. | [Open](Features%20list/F-06-ai-chat-voice-logging.md) | No | Yes |
| F-07 | **1. AI & Image Processing** | Best Photo Practices | Show quick tips to improve image quality and recognition accuracy. | [Open](Features%20list/F-07-best-photo-practices.md) | No | Yes |
| F-08 | **1. AI & Image Processing** | AI Product Identification | Match a product image to a packaged food and estimate its nutrition. | [Open](Features%20list/F-08-ai-product-identification.md) | No | Yes |
| F-09 | **1. AI & Image Processing** | Phone Gallery Usage | Use an existing photo from the phone gallery instead of taking a new one. | [Open](Features%20list/F-09-phone-gallery-usage.md) | Yes | Yes |
| F-10 | **2. Data Input & Logging** | Manual Text Search | Search My foods and recent meals by name and log a portion (S-08); an online food database is not connected. | [Open](Features%20list/F-10-manual-text-search.md) | No | Yes |
| F-11 | **2. Data Input & Logging** | Quick Add Calories | Add calories and macros manually without choosing an item from a database. Always free; the fallback when AI is unavailable. | [Open](Features%20list/F-11-quick-add-calories.md) | Yes | Yes |
| F-12 | **2. Data Input & Logging** | Barcode Scanner | Scan a product barcode to find its exact nutrition details. | [Open](Features%20list/F-12-barcode-scanner.md) | No | No |
| F-13 | **2. Data Input & Logging** | Custom Recipes / Meals | Save reusable meal combinations as a custom recipe. **My foods** (save, search and choose single foods in Quick add) is implemented; multi-ingredient recipes are still open. | [Open](Features%20list/F-13-custom-recipes-meals.md) | No | Yes |
| F-14 | **2. Data Input & Logging** | Copy Previous | Repeat a previously logged meal with one tap. | [Open](Features%20list/F-14-copy-previous.md) | No | Yes |
| F-15 | **3. Nutritional Analysis** | Calorie Tracking | Show the total consumed calories for the current day compared to a target. | [Open](Features%20list/F-15-calorie-tracking.md) | No | Yes |
| F-16 | **3. Nutritional Analysis** | Macronutrient Dashboard | Display the intake of protein, carbs, fat, and calories for day, week, month, three months, and year, compared with optional goals stored only on the device. | [Open](Features%20list/F-16-macronutrient-dashboard.md) | Yes | Yes |
| F-17 | **3. Nutritional Analysis** | Micronutrient Tracking | Track additional nutrition details such as vitamins and minerals. | [Open](Features%20list/F-17-micronutrient-tracking.md) | No | No |
| F-18 | **3. Nutritional Analysis** | Adaptive Target Algorithm | Automatically update the daily calorie target as the user's trends change. | [Open](Features%20list/F-18-adaptive-target-algorithm.md) | No | No |
| F-19 | **4. Ecosystem & Storage** | Connect to Google Health Connect | Optionally connect to Google Health Connect (the user signs in to the Google Health app and links Snackshot) to keep a synchronized copy of meal logs. Managed in Settings. | [Open](Features%20list/F-19-connect-health-connect.md) | Yes | Yes |
| F-20 | **4. Ecosystem & Storage** | Google Health Connect Sync | Read and write meal nutrition records with Google Health Connect (goals are not synchronized in the MVP). | [Open](Features%20list/F-20-google-health-connect-sync.md) | Yes | Yes |
| F-21 | **4. Ecosystem & Storage** | Auto-Import Burned Calories | Import burned calories from other fitness apps to improve daily totals. | [Open](Features%20list/F-21-auto-import-burned-calories.md) | No | Yes |
| F-22 | **4. Ecosystem & Storage** | Wear OS App | Provide a smartwatch version for quick, lightweight logging. | [Open](Features%20list/F-22-wear-os-app.md) | No | No |
| F-23 | **5. Progress & Tracking** | Calories & Macros Log Feed | Show a diary of meals with photos, timestamps, and macro totals. | [Open](Features%20list/F-23-calories-macros-log-feed.md) | Yes | Yes |
| F-24 | **5. Progress & Tracking** | Visual Daily Timeline | Display meals on a day timeline separated by breakfast, lunch, dinner, and snacks. | [Open](Features%20list/F-24-visual-daily-timeline.md) | No | Maybe |
| F-25 | **5. Progress & Tracking** | Statistic Dashboard | Show historical trends for calories and macros over time. | [Open](Features%20list/F-25-statistic-dashboard.md) | No | Yes |
| F-26 | **5. Progress & Tracking** | Weight & Body Logging | Track changes in body metrics and weight over time. | [Open](Features%20list/F-26-weight-body-logging.md) | No | No |
| F-27 | **5. Progress & Tracking** | Water Tracker | Log daily hydration as part of the health routine. | [Open](Features%20list/F-27-water-tracker.md) | No | Yes |
| F-28 | **5. Progress & Tracking** | Intermittent Fasting Timer | Track fasting windows and eating schedules. | [Open](Features%20list/F-28-intermittent-fasting-timer.md) | No | No |
| F-29 | **5. Progress & Tracking** | Daily AI Health Recap | Give a brief AI summary of yesterday’s nutrition and habits. | [Open](Features%20list/F-29-daily-ai-health-recap.md) | No | No |
| F-30 | **6. Account & Profile** | Account-free App Access | Use the app and AI immediately without registration; a silent anonymous identity is tied to the device. Replaces Google sign-in. | [Open](Features%20list/F-30-google-account-registration-login.md) | Yes | Yes |
| F-31 | **6. Account & Profile** | User Profile Show & Configure | View and manage profile information and user preferences. | [Open](Features%20list/F-31-user-profile-show-configure.md) | No | No |
| F-32 | **6. Account & Profile** | Free AI Trial & Paywall | 90 free AI-recognized pictures per user, a remaining-pictures counter, then a subscription paywall (screen only in MVP). | [Open](Features%20list/F-32-free-ai-trial-paywall.md) | Yes | Yes |
| F-33 | **7. Operations** | Broker Admin Console | Internal web console to manage each user's LogMeal access: trial, pause, cancel, token rotation, waitlist, test clients, usage, product metrics, and cost alarms. | [Open](Features%20list/F-33-broker-admin-console.md) | Yes (minimal) | Yes |
| F-34 | **3. Nutritional Analysis** | Calorie & Macro Goal Calculator | Suggest daily calorie and macro goals from a few answers (age, height, weight, activity, aim); the user adjusts and saves them locally. | [Open](Features%20list/F-34-calorie-macro-goal-calculator.md) | No | Yes |
| F-35 | **2. Data Input & Logging** | Remember the Meal-Entry Action | Choosing an action in the Home entry carousel opens it at once and becomes the default next time. | [Open](Features%20list/F-35-remember-entry-action.md) | No | Yes |
| F-36 | **1. AI & Image Processing** | Save a Recognized Meal as a Named Food | Save an AI-recognized product or dish under the user's name in My foods, to log it later without a new photo. | [Open](Features%20list/F-36-save-recognized-meal-as-food.md) | No | Yes |
