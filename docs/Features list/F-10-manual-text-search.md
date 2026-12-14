# F-10 | Manual Text Search

## Overview
Provide a fallback where the user can search for a food item manually if AI recognition is uncertain or incorrect.

## User story
As a user, I want a quick text search fallback so I can still log my meal when recognition does not match the food I ate.

## Acceptance criteria
- The user can search a food database by name.
- Search results include common matching items and nutrition values.
- The user can select a result and save it to the log.
- The flow is faster than full manual entry.

## MVP status
Necessary for MVP: No (post-MVP)

## Implementation (14 December 2026)
Built as S-08 Manual food search, following [the prototype](../UX_UI/Prototype/s08_manual_food_search.html). It is opened from **Search food** in the Home entry carousel.

- **No online food database:** the search covers what the phone already knows, so it works offline and without AI access:
  - My foods (F-13);
  - meals logged in the last 90 days, one per name, with their last portion.
- **Start view:**
  - a Quick add card;
  - **Recent**: the last 5 named meals;
  - **My foods**: the most used foods first.
- **Search:**
  - Names are matched ignoring case and accents. A name that starts with the query comes first, then a word that starts with it, then any other match.
  - A saved food comes before a meal with the same rank, and hides a meal with the same name.
  - Results show "N results for …" and the matched text in bold. "Can't find your food?" leads to Quick add.
  - With no results, the screen offers Quick add and Clear search.
- **Portion sheet:**
  - The portion is in grams when the weight is known: ±10 g, presets of 100 g, the serving or last portion, and 150 or 200 g. Without a weight it is in servings: ±0.5, presets of 1 or 2.
  - It shows the calories for the portion, "Today after saving", and the macros. Each macro has a share of its goal when a goal is set.
  - For a recent meal, "Save to My foods" keeps that portion as a food.
  - **Save to log** saves a manual entry (source Quick add, no AI) at the current time. The meal type follows the time. The save goes through the shared save path, so Health Connect sync and the Home confirmation work as for Quick add.
