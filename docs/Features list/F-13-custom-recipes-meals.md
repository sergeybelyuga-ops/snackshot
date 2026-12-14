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

- **Save:** Quick add (S-09) has "Save to My foods". The name, serving size (optional) and the calories and macros are kept on this phone. Saving a name that already exists (any case) updates that food.
- **Search and choose:** Quick add offers "Choose from My foods" once a food is saved: a search over the names (any part, any case), the most used first. Choosing fills the form; while no value is typed, changing the serving size rescales the values (150 g of a 100 g food is 1.5 times).
- **Manage:** Settings → My foods lists and searches the foods and deletes them, with Undo.
- **Storage:** the local Room table `custom_foods` (schema 2); never synced to Health Connect (the meals logged from a food are). Delete all data removes it.

Still open for a later phase: recipes made of several ingredients, and saving a food from an AI-recognized meal.

## MVP status
Necessary for MVP: No (My foods added after the MVP pilot feedback)
