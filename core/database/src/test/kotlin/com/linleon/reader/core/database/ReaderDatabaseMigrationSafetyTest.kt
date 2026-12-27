package com.linleon.reader.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReaderDatabaseMigrationSafetyTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun supportedVersionsKeepBooksAndBookmarks() {
        for (version in 1..5) {
            val name = "migration-safety-$version.db"
            context.deleteDatabase(name)
            try {
                seedDatabase(name, version)
                val database = ReaderDatabase.open(context, name)
                try {
                    val db = database.openHelper.writableDatabase
                    db.query("SELECT title FROM books WHERE id = 'book'").use {
                        assertTrue("Missing book after migration from $version", it.moveToFirst())
                        assertEquals("Original", it.getString(0))
                    }
                    db.query("SELECT excerpt FROM bookmarks WHERE id = 'mark' AND book_id = 'book'").use {
                        assertTrue("Missing bookmark after migration from $version", it.moveToFirst())
                        assertEquals("Saved", it.getString(0))
                    }
                    assertEquals(6, db.version)
                } finally {
                    database.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }

    @Test
    fun unsupportedVersionFailsWithoutDeletingData() {
        val name = "migration-safety-unknown.db"
        context.deleteDatabase(name)
        try {
            seedDatabase(name, 6)
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { it.version = 99 }
            val database = ReaderDatabase.open(context, name)
            try {
                val failure = runCatching { database.openHelper.writableDatabase }.exceptionOrNull()
                assertTrue("Unknown version must fail to open", failure is IllegalStateException)
            } finally {
                database.close()
            }
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                assertEquals(99, db.version)
                db.rawQuery("SELECT title FROM books WHERE id = 'book'", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("Original", it.getString(0))
                }
                db.rawQuery("SELECT excerpt FROM bookmarks WHERE id = 'mark'", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("Saved", it.getString(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun seedDatabase(
        name: String,
        version: Int,
    ) {
        val path = File("schemas/com.linleon.reader.core.database.ReaderDatabase/$version.json")
        val schema = JSONObject(path.readText()).getJSONObject("database")
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices")
                if (indices != null) {
                    for (indexIndex in 0 until indices.length()) {
                        db.execSQL(indices.getJSONObject(indexIndex).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) db.execSQL(setup.getString(index))
            db.execSQL(
                """INSERT INTO books (id, source_type, source_uri, format, title, author, download_state,
                    download_progress, file_size_bytes, added_at, access_revoked)
                    VALUES ('book', 'LOCAL_SAF', 'content://test/book', 'TXT', 'Original', '', 'LOCAL', 0, 0, 1, 0)""",
            )
            db.execSQL(
                """INSERT INTO bookmarks (id, book_id, locator_json, chapter_title, excerpt, progression, created_at)
                    VALUES ('mark', 'book', '{}', '', 'Saved', 0, 1)""",
            )
            db.version = version
        }
    }
}
