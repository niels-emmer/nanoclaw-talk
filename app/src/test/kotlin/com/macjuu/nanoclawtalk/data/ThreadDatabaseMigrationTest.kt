package com.macjuu.nanoclawtalk.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Proves the v1 → v2 migration on a real prior-version database file: the v1 schema and rows
 * are written by hand (exportSchema = false), then Room opens the file with [MIGRATION_1_2]
 * and validates the resulting schema. The fresh-database path is covered by every other DAO
 * test (in-memory builder at version 2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ThreadDatabaseMigrationTest {
    private val dbName = "migration-test.db"

    @Test
    fun `v1 database migrates to v2 keeping rows and adding the reaction columns`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = context.getDatabasePath(dbName)
            file.parentFile?.mkdirs()
            context.deleteDatabase(dbName)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL(
                    "CREATE TABLE `messages` (`seq` INTEGER NOT NULL, `type` TEXT NOT NULL, " +
                        "`text` TEXT NOT NULL, `timestamp` TEXT NOT NULL, `clientKey` TEXT, PRIMARY KEY(`seq`))",
                )
                db.execSQL(
                    "CREATE TABLE `pending_turns` (`idempotencyKey` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                        "`createdAt` TEXT NOT NULL, `status` TEXT NOT NULL, `jobId` TEXT, `error` TEXT, " +
                        "PRIMARY KEY(`idempotencyKey`))",
                )
                db.execSQL(
                    "CREATE TABLE `sync_state` (`id` INTEGER NOT NULL, `cursor` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO messages (seq, type, text, timestamp) VALUES (3, 'reply', 'hello there', 't3')",
                )
                db.execSQL(
                    "INSERT INTO pending_turns (idempotencyKey, text, createdAt, status) " +
                        "VALUES ('k1', 'queued text', 't1', 'queued')",
                )
                db.execSQL("INSERT INTO sync_state (id, cursor) VALUES (1, 3)")
                db.version = 1
                assertEquals(1, count(db, "messages"))
                assertEquals(1, count(db, "pending_turns"))
            }

            val database =
                Room
                    .databaseBuilder(context, ThreadDatabase::class.java, dbName)
                    .addMigrations(ThreadDatabase.MIGRATION_1_2)
                    .allowMainThreadQueries()
                    .build()
            try {
                val db = database.openHelper.writableDatabase
                assertEquals(1, count(db, "messages"))
                assertEquals(1, count(db, "pending_turns"))
                db.query("PRAGMA integrity_check").use { cursor ->
                    cursor.moveToFirst()
                    assertEquals("ok", cursor.getString(0))
                }
                val dao = database.threadDao()
                val message = dao.message(3)!!
                assertEquals("hello there", message.text)
                assertNull(message.reactionEmoji)
                assertNull(message.reactionTargetSeq)
                val turn = dao.pendingTurn("k1")!!
                assertEquals("queued text", turn.text)
                assertNull(turn.reactionEmoji)
                assertNull(turn.reactionTargetSeq)
                assertEquals(3L, dao.cursor())

                // The new columns are writable and queryable after the migration.
                dao.upsertMessages(
                    listOf(
                        MessageEntity(
                            seq = 4,
                            type = "user",
                            text = "Reacted 👍",
                            timestamp = "t4",
                            reactionEmoji = "👍",
                            reactionTargetSeq = 3,
                        ),
                    ),
                )
                assertEquals("👍", dao.latestReactionEvent(3)?.reactionEmoji)
                dao.upsertPendingTurn(
                    PendingTurnEntity(
                        idempotencyKey = "k2",
                        text = "Reacted ✅",
                        createdAt = "t5",
                        status = PendingStatus.QUEUED,
                        reactionEmoji = "✅",
                        reactionTargetSeq = 3,
                    ),
                )
                assertEquals("✅", dao.pendingTurn("k2")?.reactionEmoji)
            } finally {
                database.close()
            }
        }

    private fun count(
        db: SQLiteDatabase,
        table: String,
    ): Int =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private fun count(
        db: SupportSQLiteDatabase,
        table: String,
    ): Int =
        db.query("SELECT COUNT(*) FROM $table").use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }
}
