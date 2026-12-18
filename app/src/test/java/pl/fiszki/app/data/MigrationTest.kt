package pl.fiszki.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.app.data.db.FiszkiDatabase

/**
 * The exported schema of the current version must be committed and match the entities, so the next
 * version's migration test has its starting point. AGP does not package test-source-set assets for
 * local unit tests, so the schema is read from the module directory rather than through
 * MigrationTestHelper's asset loading.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test
    fun exportedSchemaOfCurrentVersionMatchesTheDatabase() {
        val schema = File("schemas/${FiszkiDatabase::class.java.name}/${FiszkiDatabase.VERSION}.json")
        assertTrue("missing ${schema.absolutePath}", schema.isFile)
        val exportedHash = Json.parseToJsonElement(schema.readText()).jsonObject
            .getValue("database").jsonObject.getValue("identityHash").jsonPrimitive.content

        DataTestHarness().use { h ->
            val runtimeHash = h.db.openHelper.readableDatabase
                .query("SELECT identity_hash FROM room_master_table").use { c ->
                    c.moveToFirst()
                    c.getString(0)
                }
            assertEquals(exportedHash, runtimeHash)
        }
    }
}
