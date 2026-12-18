package app.snackshot.datalocal.db

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Migration strategy check (module README): every released schema version is exported, and the
 * oldest one migrates to the current version with the registered migrations and validates
 * against the exported current schema.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SnackshotDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `every schema version is exported`() {
        val dir = File("schemas/${SnackshotDatabase::class.java.name}")
        (1..SnackshotDatabase.VERSION).forEach { version ->
            assertTrue("Missing exported schema $version.json: commit the schemas directory", dir.resolve("$version.json").isFile)
        }
    }

    @Test
    fun `oldest schema migrates to the current one`() {
        helper.createDatabase(dbPath, 1).close()
        helper.runMigrationsAndValidate(dbPath, SnackshotDatabase.VERSION, true, *SnackshotDatabase.MIGRATIONS).close()
    }

    @Test
    fun `saved foods keep their values when the photo column is added (2 to 3)`() {
        helper.createDatabase(dbPath, 2).use { db ->
            db.execSQL(
                "INSERT INTO custom_foods " +
                    "(id, name, name_key, serving_g, energy_kcal, protein_g, carbs_g, fat_g, created_at, last_used_at, times_used) " +
                    "VALUES ('f1', 'Kefir', 'kefir', 250.0, 100.0, 8.5, 10.0, 2.5, 1, 2, 3)",
            )
        }
        helper.runMigrationsAndValidate(dbPath, 3, true, *SnackshotDatabase.MIGRATIONS).use { db ->
            db.query("SELECT name, energy_kcal, times_used, photo_ref FROM custom_foods").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Kefir", c.getString(0))
                assertEquals(100.0, c.getDouble(1), 0.0)
                assertEquals(3, c.getInt(2))
                assertTrue(c.isNull(3))
            }
        }
    }

    // An absolute path: with a bare name Room 2.8's helper resolves the file twice under
    // Robolectric and rejects the mismatch ("driver is configured to open a database named …").
    private val dbPath = ApplicationProvider.getApplicationContext<Context>().getDatabasePath("migration-test.db").absolutePath
}
