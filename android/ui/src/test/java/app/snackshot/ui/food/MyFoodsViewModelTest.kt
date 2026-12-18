package app.snackshot.ui.food

import app.snackshot.domain.meal.InvalidPhoto
import app.snackshot.domain.meal.PhotoSource
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.FakeCustomFoods
import app.snackshot.ui.FakeFoodPhotos
import app.snackshot.ui.FakeImages
import app.snackshot.ui.FakePhotoPreprocessor
import app.snackshot.ui.tmpDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyFoodsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val foods = FakeCustomFoods()
    private val photos = FakeFoodPhotos()
    private val preprocessor = FakePhotoPreprocessor()
    private val vm by lazy { MyFoodsViewModel(foods, photos, FakeImages(tmpDir()), preprocessor) }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun kefir() =
        foods.save("Kefir", 250.0, NutritionValues(100.0, 8.5, 10.0, 2.5), photoRef = photos.save(byteArrayOf(-1, -40, 1, 1)))

    @Test
    fun `an edit saves the typed name, serving and values`() = runTest(dispatcher) {
        val food = kefir()
        vm.edit(food)
        assertEquals("250", vm.editing.value!!.serving)
        vm.onField(FoodField.NAME, "Kefir 1%")
        vm.onField(FoodField.ENERGY, "95")
        vm.onField(FoodField.PROTEIN, "8,7")
        vm.saveEdit()
        advanceUntilIdle()

        assertNull(vm.editing.value)
        val saved = foods.foods.value.single()
        assertEquals("Kefir 1%", saved.name)
        assertEquals(95.0, saved.values.energyKcal!!, 0.0)
        assertEquals(8.7, saved.values.proteinGrams!!, 1e-9)
        assertEquals("the photo stays", food.photoRef, saved.photoRef)
    }

    @Test
    fun `a missing name, bad numbers, no values or a taken name keep the dialog open`() = runTest(dispatcher) {
        foods.save("Apple", 180.0, NutritionValues(energyKcal = 94.0))
        val food = kefir()
        vm.edit(food)

        vm.onField(FoodField.NAME, " ")
        vm.saveEdit()
        assertTrue(vm.editing.value!!.nameMissing)

        vm.onField(FoodField.NAME, "Kefir")
        vm.onField(FoodField.FAT, "-1")
        vm.saveEdit()
        assertTrue(FoodField.FAT in vm.editing.value!!.errors)

        listOf(FoodField.ENERGY, FoodField.PROTEIN, FoodField.CARBS, FoodField.FAT).forEach { vm.onField(it, "") }
        vm.saveEdit()
        assertEquals(FoodEditProblem.NO_VALUES, vm.editing.value!!.problem)

        vm.onField(FoodField.ENERGY, "100")
        vm.onField(FoodField.NAME, "apple")
        vm.saveEdit()
        advanceUntilIdle()
        assertEquals(FoodEditProblem.NAME_TAKEN, vm.editing.value!!.problem)
        assertEquals("Kefir", foods.foods.value.first { it.id == food.id }.name)
    }

    @Test
    fun `a new photo replaces the old one only when saved`() = runTest(dispatcher) {
        val food = kefir()
        val old = food.photoRef!!
        vm.edit(food)
        vm.setPhoto(PhotoSource.Picked("content://picked/1"))
        advanceUntilIdle()
        val shown = vm.editing.value!!.photoRef!!
        assertTrue(shown != old)
        assertTrue("the old photo is kept until Save", old in photos.photos)

        vm.saveEdit()
        advanceUntilIdle()
        assertEquals(shown, foods.foods.value.single().photoRef)
        assertTrue("the old photo is deleted with the save", old !in photos.photos)
    }

    @Test
    fun `closing the dialog drops a photo taken in it, and removing a photo saves without one`() = runTest(dispatcher) {
        val food = kefir()
        vm.edit(food)
        vm.setPhoto(PhotoSource.Picked("content://picked/1"))
        advanceUntilIdle()
        val taken = vm.editing.value!!.photoRef!!
        vm.closeEdit()
        advanceUntilIdle()
        assertTrue(taken !in photos.photos)
        assertEquals(food.photoRef, foods.foods.value.single().photoRef)

        vm.edit(foods.foods.value.single())
        vm.removePhoto()
        vm.saveEdit()
        advanceUntilIdle()
        assertNull(foods.foods.value.single().photoRef)
        assertTrue(photos.photos.isEmpty())
    }

    @Test
    fun `a photo that can't be used says so and keeps the current one`() = runTest(dispatcher) {
        val food = kefir()
        preprocessor.invalid = InvalidPhoto.TOO_SMALL
        vm.edit(food)
        vm.setPhoto(PhotoSource.Picked("content://picked/tiny"))
        advanceUntilIdle()
        assertEquals(FoodEditProblem.PHOTO_FAILED, vm.editing.value!!.problem)
        assertEquals(food.photoRef, vm.editing.value!!.photoRef)
    }
}
