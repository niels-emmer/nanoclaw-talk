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
                    .addMigrations(
                        ThreadDatabase.MIGRATION_1_2,
                        ThreadDatabase.MIGRATION_2_3,
                        ThreadDatabase.MIGRATION_3_4,
                    ).allowMainThreadQueries()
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
                assertNull(message.attachmentName)
                assertNull(message.attachmentMime)
                val turn = dao.pendingTurn("k1")!!
                assertEquals("queued text", turn.text)
                assertNull(turn.reactionEmoji)
                assertNull(turn.reactionTargetSeq)
                assertNull(turn.imagePath)
                assertNull(turn.imageName)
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

    @Test
    fun `v2 database migrates to v3 keeping rows and adding the image columns`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val name = "migration-v2-test.db"
            val file = context.getDatabasePath(name)
            file.parentFile?.mkdirs()
            context.deleteDatabase(name)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL(
                    "CREATE TABLE `messages` (`seq` INTEGER NOT NULL, `type` TEXT NOT NULL, " +
                        "`text` TEXT NOT NULL, `timestamp` TEXT NOT NULL, `clientKey` TEXT, " +
                        "`reactionEmoji` TEXT, `reactionTargetSeq` INTEGER, PRIMARY KEY(`seq`))",
                )
                db.execSQL(
                    "CREATE TABLE `pending_turns` (`idempotencyKey` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                        "`createdAt` TEXT NOT NULL, `status` TEXT NOT NULL, `jobId` TEXT, `error` TEXT, " +
                        "`reactionEmoji` TEXT, `reactionTargetSeq` INTEGER, PRIMARY KEY(`idempotencyKey`))",
                )
                db.execSQL(
                    "CREATE TABLE `sync_state` (`id` INTEGER NOT NULL, `cursor` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO messages (seq, type, text, timestamp) VALUES (3, 'reply', 'hello there', 't3')",
                )
                db.execSQL(
                    "INSERT INTO messages (seq, type, text, timestamp, reactionEmoji, reactionTargetSeq) " +
                        "VALUES (4, 'user', 'Reacted ✅', 't4', '✅', 3)",
                )
                db.execSQL(
                    "INSERT INTO pending_turns (idempotencyKey, text, createdAt, status) " +
                        "VALUES ('k1', 'queued text', 't1', 'queued')",
                )
                db.execSQL("INSERT INTO sync_state (id, cursor) VALUES (1, 4)")
                db.version = 2
                assertEquals(2, count(db, "messages"))
            }

            val database =
                Room
                    .databaseBuilder(context, ThreadDatabase::class.java, name)
                    .addMigrations(
                        ThreadDatabase.MIGRATION_1_2,
                        ThreadDatabase.MIGRATION_2_3,
                        ThreadDatabase.MIGRATION_3_4,
                    ).allowMainThreadQueries()
                    .build()
            try {
                val db = database.openHelper.writableDatabase
                assertEquals(2, count(db, "messages"))
                db.query("PRAGMA integrity_check").use { cursor ->
                    cursor.moveToFirst()
                    assertEquals("ok", cursor.getString(0))
                }
                val dao = database.threadDao()
                assertEquals("hello there", dao.message(3)?.text)
                assertEquals("✅", dao.latestReactionEvent(3)?.reactionEmoji)
                assertNull(dao.message(3)?.attachmentName)
                assertNull(dao.pendingTurn("k1")?.imagePath)

                dao.upsertMessages(
                    listOf(
                        MessageEntity(
                            seq = 5,
                            type = "user",
                            text = "",
                            timestamp = "t5",
                            attachmentName = "photo-1.jpg",
                            attachmentMime = "image/jpeg",
                        ),
                    ),
                )
                assertEquals("photo-1.jpg", dao.message(5)?.attachmentName)
                dao.upsertPendingTurn(
                    PendingTurnEntity(
                        idempotencyKey = "k2",
                        text = "",
                        createdAt = "t6",
                        status = PendingStatus.QUEUED,
                        imagePath = "/tmp/photo-x.jpg",
                        imageName = "photo-x.jpg",
                        imageMime = "image/jpeg",
                    ),
                )
                assertEquals("/tmp/photo-x.jpg", dao.pendingTurn("k2")?.imagePath)
            } finally {
                database.close()
            }
        }

    @Test
    fun `v3 database migrates to v4 keeping rows and adding the question columns`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val name = "migration-v3-test.db"
            val file = context.getDatabasePath(name)
            file.parentFile?.mkdirs()
            context.deleteDatabase(name)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL(
                    "CREATE TABLE `messages` (`seq` INTEGER NOT NULL, `type` TEXT NOT NULL, " +
                        "`text` TEXT NOT NULL, `timestamp` TEXT NOT NULL, `clientKey` TEXT, " +
                        "`reactionEmoji` TEXT, `reactionTargetSeq` INTEGER, `attachmentName` TEXT, " +
                        "`attachmentMime` TEXT, PRIMARY KEY(`seq`))",
                )
                db.execSQL(
                    "CREATE TABLE `pending_turns` (`idempotencyKey` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                        "`createdAt` TEXT NOT NULL, `status` TEXT NOT NULL, `jobId` TEXT, `error` TEXT, " +
                        "`reactionEmoji` TEXT, `reactionTargetSeq` INTEGER, `imagePath` TEXT, " +
                        "`imageName` TEXT, `imageMime` TEXT, PRIMARY KEY(`idempotencyKey`))",
                )
                db.execSQL(
                    "CREATE TABLE `sync_state` (`id` INTEGER NOT NULL, `cursor` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO messages (seq, type, text, timestamp) VALUES (3, 'reply', 'hello there', 't3')",
                )
                db.execSQL(
                    "INSERT INTO messages (seq, type, text, timestamp, attachmentName, attachmentMime) " +
                        "VALUES (5, 'user', '', 't5', 'photo-1.jpg', 'image/jpeg')",
                )
                db.execSQL("INSERT INTO sync_state (id, cursor) VALUES (1, 5)")
                db.version = 3
                assertEquals(2, count(db, "messages"))
            }

            val database =
                Room
                    .databaseBuilder(context, ThreadDatabase::class.java, name)
                    .addMigrations(
                        ThreadDatabase.MIGRATION_1_2,
                        ThreadDatabase.MIGRATION_2_3,
                        ThreadDatabase.MIGRATION_3_4,
                    ).allowMainThreadQueries()
                    .build()
            try {
                val db = database.openHelper.writableDatabase
                assertEquals(2, count(db, "messages"))
                db.query("PRAGMA integrity_check").use { cursor ->
                    cursor.moveToFirst()
                    assertEquals("ok", cursor.getString(0))
                }
                val dao = database.threadDao()
                assertEquals("hello there", dao.message(3)?.text)
                assertEquals("photo-1.jpg", dao.message(5)?.attachmentName)
                assertNull(dao.message(3)?.questionId)
                assertNull(dao.message(3)?.questionOptions)
                assertNull(dao.latestQuestion())
                assertEquals(5L, dao.cursor())

                // The new columns are writable and queryable after the migration.
                dao.upsertMessages(
                    listOf(
                        MessageEntity(
                            seq = 6,
                            type = "question",
                            text = "Which repo?",
                            timestamp = "t6",
                            questionId = "msg-1",
                            questionTitle = "Pick a repo",
                            questionOptions =
                                Questions.encode(
                                    listOf(QuestionOption("Talk", "Talk"), QuestionOption("Other", "other")),
                                ),
                        ),
                    ),
                )
                val question = dao.latestQuestion()!!
                assertEquals("msg-1", question.questionId)
                assertEquals("Pick a repo", question.questionTitle)
                assertEquals(2, Questions.decode(question.questionOptions).size)

                dao.setQuestionAnswer("msg-1", "Talk", AnswerState.SENT.name)
                val answered = dao.latestQuestion()!!
                assertEquals("Talk", answered.answeredValue)
                assertEquals(AnswerState.SENT.name, answered.answerState)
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
