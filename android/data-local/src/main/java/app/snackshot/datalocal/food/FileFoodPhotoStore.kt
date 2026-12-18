package app.snackshot.datalocal.food

import app.snackshot.datalocal.images.ImageDirectories
import app.snackshot.domain.food.FoodPhotoStore
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Food photos in `files/food-images/<uuid>.jpg` (app-private, excluded from backup). A reference
 * is the path relative to `files/`, for example `food-images/<uuid>.jpg`. Photos no food refers to
 * are deleted by the image cleanup at app start.
 */
class FileFoodPhotoStore @Inject constructor(private val dirs: ImageDirectories) : FoodPhotoStore {
    override suspend fun save(jpeg: ByteArray): String = withContext(Dispatchers.IO) {
        require(jpeg.size >= 4 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "Not a JPEG" }
        if (!dirs.foods.isDirectory && !dirs.foods.mkdirs()) throw IOException("Could not create ${dirs.foods.name}")
        val name = "${UUID.randomUUID()}.jpg"
        val tmp = File(dirs.foods, "$name.tmp")
        tmp.writeBytes(jpeg)
        if (!tmp.renameTo(File(dirs.foods, name))) {
            tmp.delete()
            throw IOException("Could not store the food photo")
        }
        refFor(name)
    }

    override fun fileFor(ref: String): File? = nameOf(ref)?.let { File(dirs.foods, it) }?.takeIf { it.isFile }

    override suspend fun delete(ref: String) = withContext(Dispatchers.IO) {
        nameOf(ref)?.let { File(dirs.foods, it).delete() }
        Unit
    }

    companion object {
        const val DIR = "food-images"
        private val NAME = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg")

        fun refFor(fileName: String) = "$DIR/$fileName"

        /** The file name in a well-formed reference; anything else (paths, `..`) is rejected. */
        fun nameOf(ref: String): String? = ref.removePrefix("$DIR/").takeIf { ref.startsWith("$DIR/") && NAME.matches(it) }
    }
}
