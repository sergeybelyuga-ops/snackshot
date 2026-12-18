# F-13 | Custom Recipes / Meals

## Overview
Allow the user to save reusable meal combinations and ingredients as a single recipe template.

## User story
As a user, I want to save a recurring meal so I can log it faster in the future.

## Acceptance criteria
- The user can create a custom recipe with ingredients and portion values.
- The app can save and recall the recipe later.
- The saved recipe can be logged with one action.

## Implemented: My foods (December 2026)
The first part of this feature is in the app as **My foods**: single foods, not multi-ingredient recipes.

- **Save:**
  - Quick add (S-09): an entry with a name is saved to My foods automatically (there is no switch since 18 December 2026); a nameless entry is only a meal.
  - Meal screen (S-15): a bookmark icon before Edit saves the meal's food as shown (name, grams, values) with a copy of its photo.
  - Search food (S-08) does not save: logging a recent meal again doesn't add it to My foods.
  - The name, serving size (optional) and the calories and macros are kept on this phone. Saving a name that already exists (any case) updates that food and keeps its photo.
- **Search and choose:** Quick add offers "Choose from My foods" once a food is saved: a search over the names (any part, any case), the most used first. Choosing fills the form; while no value is typed, changing the serving size rescales the values (150 g of a 100 g food is 1.5 times).
- **Manage:** Settings → My foods lists and searches the foods and deletes them, with Undo. Tapping a food opens an edit dialog: name (unique), serving size, calories and macros per serving, and a photo taken with the camera app or chosen from the gallery (processed like a meal photo: orientation fixed, at most 1000 px, no metadata). A new photo replaces the old one only when the edit is saved.
- **Photos:** kept in `files/food-images/`, apart from meal photos, so the meal photo retention policy never deletes them. Photos no food refers to are deleted by the cleanup at app start after a day. Food photos are shown in My foods and Search food.
- **Storage:** the local Room table `custom_foods` (schema 3 adds `photo_ref`); never synced to Health Connect (the meals logged from a food are). Delete all data removes the foods and their photos.

Still open for a later phase: recipes made of several ingredients.

## MVP status
Necessary for MVP: No (My foods added after the MVP pilot feedback)
