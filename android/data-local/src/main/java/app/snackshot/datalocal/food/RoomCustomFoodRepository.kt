package app.snackshot.datalocal.food

import androidx.room.withTransaction
import app.snackshot.datalocal.db.CustomFoodEntity
import app.snackshot.datalocal.db.SnackshotDatabase
import app.snackshot.domain.food.CustomFood
import app.snackshot.domain.food.CustomFoodRepository
import app.snackshot.domain.food.FoodId
import app.snackshot.domain.food.FoodNameTaken
import app.snackshot.domain.nutrition.NutritionValues
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** [CustomFoodRepository] on the `custom_foods` table. */
class RoomCustomFoodRepository @Inject constructor(private val db: SnackshotDatabase, private val clock: Clock) : CustomFoodRepository {
    private val foods get() = db.customFoods()

    override fun search(query: String): Flow<List<CustomFood>> =
        foods.search("%${escape(CustomFood.keyOf(query))}%").map { list -> list.map { it.toDomain() } }

    override suspend fun save(name: String, servingGrams: Double?, values: NutritionValues, photoRef: String?): CustomFood =
        db.withTransaction {
            val key = CustomFood.keyOf(name)
            require(key.isNotEmpty()) { "A food needs a name" }
            val now = clock.instant().toEpochMilli()
            val existing = foods.byKey(key)
            val entity = CustomFoodEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                name = CustomFood.displayName(name),
                nameKey = key,
                servingGrams = servingGrams,
                energyKcal = values.energyKcal,
                proteinGrams = values.proteinGrams,
                carbsGrams = values.carbsGrams,
                fatGrams = values.fatGrams,
                createdAt = existing?.createdAt ?: now,
                lastUsedAt = now,
                timesUsed = existing?.timesUsed ?: 0,
                photoRef = photoRef ?: existing?.photoRef,
            )
            foods.upsert(entity)
            entity.toDomain()
        }

    override suspend fun update(id: FoodId, name: String, servingGrams: Double?, values: NutritionValues, photoRef: String?): CustomFood =
        db.withTransaction {
            val key = CustomFood.keyOf(name)
            require(key.isNotEmpty()) { "A food needs a name" }
            val current = requireNotNull(foods.byId(id.value)) { "No food ${id.value}" }
            val other = foods.byKey(key)
            if (other != null && other.id != current.id) throw FoodNameTaken(CustomFood.displayName(name))
            val entity = current.copy(
                name = CustomFood.displayName(name),
                nameKey = key,
                servingGrams = servingGrams,
                energyKcal = values.energyKcal,
                proteinGrams = values.proteinGrams,
                carbsGrams = values.carbsGrams,
                fatGrams = values.fatGrams,
                photoRef = photoRef,
            )
            foods.upsert(entity)
            entity.toDomain()
        }

    override suspend fun photoRefs(): Set<String> = foods.photoRefs().toSet()

    override suspend fun markUsed(id: FoodId) = foods.markUsed(id.value, clock.instant().toEpochMilli())

    override suspend fun delete(id: FoodId) = foods.delete(id.value)

    override suspend fun restore(food: CustomFood) = foods.upsert(
        CustomFoodEntity(
            id = food.id.value,
            name = food.name,
            nameKey = CustomFood.keyOf(food.name),
            servingGrams = food.servingGrams,
            energyKcal = food.values.energyKcal,
            proteinGrams = food.values.proteinGrams,
            carbsGrams = food.values.carbsGrams,
            fatGrams = food.values.fatGrams,
            createdAt = food.createdAt.toEpochMilli(),
            lastUsedAt = food.lastUsedAt.toEpochMilli(),
            timesUsed = food.timesUsed,
            photoRef = food.photoRef,
        ),
    )

    private fun CustomFoodEntity.toDomain() = CustomFood(
        id = FoodId(id),
        name = name,
        servingGrams = servingGrams,
        values = NutritionValues(energyKcal, proteinGrams, carbsGrams, fatGrams),
        createdAt = Instant.ofEpochMilli(createdAt),
        lastUsedAt = Instant.ofEpochMilli(lastUsedAt),
        timesUsed = timesUsed,
        photoRef = photoRef,
    )

    private companion object {
        /** The query is matched literally: `%` and `_` are not wildcards. */
        fun escape(text: String) = text.replace("!", "!!").replace("%", "!%").replace("_", "!_")
    }
}
