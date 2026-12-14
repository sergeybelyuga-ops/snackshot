# F-35 | Remember the Meal-Entry Action

## Overview
The Home meal-entry carousel (Take a photo, Gallery, Manual add) always starts on Take a photo, and choosing another action takes a slide and then a tap. Choosing an action should open it at once, and the carousel should start on the user's last choice next time.

## User story
As a user who mostly logs meals one way, I want the entry button to remember my choice and open it right away, so logging takes one tap.

## Acceptance criteria
- Choosing an action in the carousel (lifting the finger on it) opens that action immediately, with no extra tap.
- The chosen action is saved on the phone and becomes the carousel's default: the next time Home opens, the button shows it and a tap opens it.
- If the remembered action can't be used (for example AI access ended, or there is no camera), the carousel falls back to the next available action and explains why, as today.
- TalkBack users can still pick any action from the button's actions menu; the choice is remembered the same way.

## MVP status
Necessary for MVP: No. Planned for a next phase (pilot feedback, 14 December 2026).

## Implementation (14 December 2026)
- Lifting the finger on an action of the fanned-out arc chooses it: it moves to the front, is saved, and opens at once. Lifting the finger back in the dead zone, where the hold started, cancels.
- The choice is kept in the settings DataStore (`entry_action`), so "Delete all data" resets it to Take a photo. A tap opens the front action as before.
- If AI access is missing, choosing Take a photo or Gallery shows the same paywall, waitlist or Quick add offer as before; the choice is still remembered.
- TalkBack "Switch to …" actions move to and remember an action; a double tap then opens it.
