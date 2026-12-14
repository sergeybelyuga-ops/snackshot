# Recognition quality analysis

**Date:** 14 December 2026, after two weeks of pilot use on the owner's phone.

**Question:** why AI recognition is often wrong for complex meals, why a food in the middle of the photo can lose to one in a corner, and how the weight (grams) is estimated.

**Data:** the 28 AI-recognized meals on the pilot phone, 14 of them with grams the user corrected. 17 of their processed photos were sent again to LogMeal with the test APIUser to read the full answers (19 credits).

## 1. Products and meals: one recognition method

LogMeal v2 has one image recognition method, `POST /v2/image/segmentation/complete`. It finds **every** food region in the photo and gives each one:

- a bounding box, center and polygon;
- up to about ten candidate dishes with probabilities, each with a food type (`food`, `drinks`, `ingredients`…);
- in `nutritionalInfo`, its own `serving_size` and nutrients.

There is no separate method for packaged products on our plan; product and barcode recognition are F-08 and F-12. Quantity estimation (`segmentation/complete/quantity`, with the LogMeal Depth SDK) needs the **Recommend** plan or higher.

## 2. What went wrong in the app

Until now the app kept **only the most probable item anywhere in the photo** and dropped the rest.

| Photo | LogMeal found | App logged |
| --- | --- | --- |
| Cola can in the middle | cola 0.68 (25 % of the photo, center); french fries 0.69 (4 %, corner) | French fries |
| Boiled potatoes and slaw | boiled potatoes 0.41 (61 %); slaw; a small potato piece 0.76 (11 %) | Potatoes with garlic and parsley |
| Fried egg, bacon, lettuce | 6 items | Fried egg only |
| Bread with cheese and salad | 7 items | Bread with cheese only |

The camera also sent the **whole 4:3 photo**, although a tall phone screen shows only its middle part and the viewfinder is smaller still: food the user never saw at the edges was recognized.

**Cropping test:** the same two photos cropped to the central square. The cola can grew from 25 % to 45 % of the photo and the fries fell from 0.69 to 0.41; the main potatoes covered 75 % and became "boiled potatoes 0.58".

## 3. How grams are estimated

The starting grams of a review come from, in order ([PortionCalibration.kt](../../android/domain/src/main/kotlin/app/snackshot/domain/meal/PortionCalibration.kt)):

1. the grams the user saved last time for the same food name;
2. LogMeal's grams, when the confidence is at least 80 %;
3. a reference weight for single foods (apple 182 g, banana 118 g…);
4. LogMeal's grams anyway;
5. 100 g.

On our plan **LogMeal's grams are a standard portion per dish, not a measurement**: salad is always 220.5 g, fried egg 63.2 g, boiled potatoes 200.5 g, bacon 30 g, and a 2 % speck of "ratatouille" in a corner got 503 g. This matches the spike (about 80 % mean error, [13](13_spike-1.1-results.md) §3).

**Size-based estimate, measured and rejected.** Scaling the standard portion by the share of the photo the item covers was fitted on the 13 photos with corrected grams: grams/standard ≈ 0.87 × area^0.10, so the area explains almost nothing. The distance to the plate varies too much (a 96 g fried egg and a 160 g salad each covered 45 % of their photos). Leave-one-out median error was 53 %, against 40 % for the standard portion, so it was not implemented.

## 4. Changes (December 2026)

- **Camera:** the photo is what the preview shows (CameraX `ViewPort`) and is cropped to the viewfinder with a 15 % margin. Capture resolution rose to about 8 MP so the crop still reaches 1000 px.
- **Main item:** chosen by probability × √area × centrality instead of probability alone.
- **Mixed plates:** the other items on the plate (at least 5 % of the photo, not at the edge, probability at least 0.3, not a drink beside a meal) are logged with the main one as **one meal** named after them ("Fried egg, bacon meat, lettuce"), with summed grams and values. The same food found twice is one entry. The review lists the foods; unticking one takes it out of the meal.
- Gallery photos are not cropped; the new choice of items applies to them.

## 5. Options for the weights

| Option | Effect | Cost |
| --- | --- | --- |
| Portion buttons in the review (Small / Normal / Large, last time) | Faster correction; the user's own grams are remembered per food already | Free |
| LogMeal Recommend plan with the Depth SDK | A real volume measurement (180° capture, about 10 s) | Plan price; ARCore phones only |
| A reference object in the photo (plate size, hand) | Scale for a size estimate | Research; unreliable without depth |
