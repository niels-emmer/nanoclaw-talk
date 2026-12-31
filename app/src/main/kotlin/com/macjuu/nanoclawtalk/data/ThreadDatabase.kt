package com.macjuu.nanoclawtalk.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * The session key of rows cached before the host's active session id was known (a v4 database
 * migrated to v5, or a turn queued offline before the session list loaded). The repository
 * moves every `''` row onto the active session id the first time the host reports it
 * (`adoptUnscoped`), so no row stays unscoped on a connected device.
 */
const val UNSCOPED_SESSION: String = ""

/**
 * A message that exists on the server, keyed by its session and the session's monotonic seq.
 * A `user` event that was a reaction is stored too, with [reactionEmoji] and
 * [reactionTargetSeq] set; the conversation renders it as a badge on the target instead of a
 * bubble. An image message carries the attachment [attachmentName] / [attachmentMime] (bytes
 * are fetched by seq).
 */
@Entity(tableName = "messages", primaryKeys = ["sessionId", "seq"])
data class MessageEntity(
    val seq: Long,
    val type: String,
    val text: String,
    val timestamp: String,
    val clientKey: String? = null,
    val reactionEmoji: String? = null,
    val reactionTargetSeq: Long? = null,
    val attachmentName: String? = null,
    val attachmentMime: String? = null,
    /** An agent question (type `question`): its id, title and JSON-encoded options. */
    val questionId: String? = null,
    val questionTitle: String? = null,
    val questionOptions: String? = null,
    /** The option value this device answered with, and how the answer went (AnswerState name). */
    val answeredValue: String? = null,
    val answerState: String? = null,
    /** The host session this row belongs to (D33); `''` until the active session id is known. */
    val sessionId: String = UNSCOPED_SESSION,
)

/**
 * A turn the user sent (or is about to send), kept until the server's user event replaces it.
 * A reaction turn carries the emoji and target seq; it is not shown as a bubble. The turn
 * remembers the [sessionId] it was queued for (D33), which is the session id its submit carries.
 */
@Entity(tableName = "pending_turns")
data class PendingTurnEntity(
    @PrimaryKey val idempotencyKey: String,
    val text: String,
    val createdAt: String,
    val status: String,
    val jobId: String? = null,
    val error: String? = null,
    val reactionEmoji: String? = null,
    val reactionTargetSeq: Long? = null,
    /** A photo turn: the compressed JPEG on disk, its upload name and MIME type (D19). */
    val imagePath: String? = null,
    val imageName: String? = null,
    val imageMime: String? = null,
    val sessionId: String = UNSCOPED_SESSION,
)

/** One cursor row per session (D33): the last event seq applied to that session's cache. */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val sessionId: String = UNSCOPED_SESSION,
    val cursor: Long = 0,
)

/** Projection of a cached reply, for the speech path (seq is the dedupe key). */
data class ReplyRow(
    val seq: Long,
    val text: String,
)

object PendingStatus {
    const val QUEUED = "queued"
    const val SUBMITTED = "submitted"
    const val FAILED = "failed"
}

@Dao
interface ThreadDao {
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY seq ASC")
    fun messages(sessionId: String = UNSCOPED_SESSION): Flow<List<MessageEntity>>

    @Query("SELECT * FROM pending_turns WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    fun pendingTurns(sessionId: String): Flow<List<PendingTurnEntity>>

    @Query("SELECT seq, text FROM messages WHERE sessionId = :sessionId AND type = 'reply' ORDER BY seq ASC")
    suspend fun replies(sessionId: String = UNSCOPED_SESSION): List<ReplyRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("SELECT * FROM pending_turns WHERE idempotencyKey = :key")
    suspend fun pendingTurn(key: String): PendingTurnEntity?

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId AND seq = :seq LIMIT 1")
    suspend fun message(
        seq: Long,
        sessionId: String = UNSCOPED_SESSION,
    ): MessageEntity?

    @Query(
        "SELECT * FROM messages WHERE sessionId = :sessionId AND reactionTargetSeq = :targetSeq " +
            "ORDER BY seq DESC LIMIT 1",
    )
    suspend fun latestReactionEvent(
        targetSeq: Long,
        sessionId: String = UNSCOPED_SESSION,
    ): MessageEntity?

    /** The newest question event of the session (for the push notification's answer buttons). */
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId AND type = 'question' ORDER BY seq DESC LIMIT 1")
    suspend fun latestQuestion(sessionId: String = UNSCOPED_SESSION): MessageEntity?

    @Query("SELECT * FROM messages WHERE type = 'question' AND questionId = :questionId LIMIT 1")
    suspend fun question(questionId: String): MessageEntity?

    @Query("SELECT MAX(seq) FROM messages WHERE sessionId = :sessionId")
    suspend fun newestSeq(sessionId: String = UNSCOPED_SESSION): Long?

    @Query(
        "UPDATE messages SET answeredValue = :value, answerState = :state " +
            "WHERE type = 'question' AND questionId = :questionId",
    )
    suspend fun setQuestionAnswer(
        questionId: String,
        value: String,
        state: String,
    )

    /** Free a question whose answer was still in flight when the process died. */
    @Query("UPDATE messages SET answerState = 'FAILED' WHERE type = 'question' AND answerState = 'SENDING'")
    suspend fun resetSendingAnswers()

    /**
     * Every pending turn, or only one session's (the outbox worker and retry sweep look at
     * all of them; the thread view looks at its own).
     */
    @Query("SELECT * FROM pending_turns WHERE (:sessionId IS NULL OR sessionId = :sessionId) ORDER BY createdAt ASC")
    suspend fun pendingTurnsOnce(sessionId: String? = null): List<PendingTurnEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingTurn(turn: PendingTurnEntity)

    @Query("UPDATE pending_turns SET status = :status, jobId = :jobId, error = :error WHERE idempotencyKey = :key")
    suspend fun updatePendingTurn(
        key: String,
        status: String,
        jobId: String?,
        error: String?,
    )

    @Query("DELETE FROM pending_turns WHERE idempotencyKey = :key")
    suspend fun deletePendingTurn(key: String)

    @Query("SELECT cursor FROM sync_state WHERE sessionId = :sessionId")
    suspend fun cursor(sessionId: String = UNSCOPED_SESSION): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setCursor(state: SyncStateEntity)

    /** Move rows cached before the active session id was known onto that id (D33). */
    @Query("UPDATE OR REPLACE messages SET sessionId = :sessionId WHERE sessionId = ''")
    suspend fun adoptMessages(sessionId: String)

    @Query("UPDATE OR REPLACE pending_turns SET sessionId = :sessionId WHERE sessionId = ''")
    suspend fun adoptPendingTurns(sessionId: String)

    @Query("UPDATE OR REPLACE sync_state SET sessionId = :sessionId WHERE sessionId = ''")
    suspend fun adoptCursor(sessionId: String)
}

@Database(
    entities = [MessageEntity::class, PendingTurnEntity::class, SyncStateEntity::class],
    version = 5,
    exportSchema = false,
)
abstract class ThreadDatabase : RoomDatabase() {
    abstract fun threadDao(): ThreadDao

    companion object {
        /** v2 adds the reaction columns; existing rows keep null (no reaction). */
        val MIGRATION_1_2: Migration =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE messages ADD COLUMN reactionEmoji TEXT")
                    db.execSQL("ALTER TABLE messages ADD COLUMN reactionTargetSeq INTEGER")
                    db.execSQL("ALTER TABLE pending_turns ADD COLUMN reactionEmoji TEXT")
                    db.execSQL("ALTER TABLE pending_turns ADD COLUMN reactionTargetSeq INTEGER")
                }
            }

        /** v3 adds image attachment columns (D19); existing rows keep null (no image). */
        val MIGRATION_2_3: Migration =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE messages ADD COLUMN attachmentName TEXT")
                    db.execSQL("ALTER TABLE messages ADD COLUMN attachmentMime TEXT")
                    db.execSQL("ALTER TABLE pending_turns ADD COLUMN imagePath TEXT")
                    db.execSQL("ALTER TABLE pending_turns ADD COLUMN imageName TEXT")
                    db.execSQL("ALTER TABLE pending_turns ADD COLUMN imageMime TEXT")
                }
            }

        /** v4 adds the question card columns; existing rows keep null (not a question). */
        val MIGRATION_3_4: Migration =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE messages ADD COLUMN questionId TEXT")
                    db.execSQL("ALTER TABLE messages ADD COLUMN questionTitle TEXT")
                    db.execSQL("ALTER TABLE messages ADD COLUMN questionOptions TEXT")
                    db.execSQL("ALTER TABLE messages ADD COLUMN answeredValue TEXT")
                    db.execSQL("ALTER TABLE messages ADD COLUMN answerState TEXT")
                }
            }

        /**
         * v5 scopes the cache, the outbox and the cursor to a session (D33): messages get a
         * composite (sessionId, seq) key, pending turns and sync_state get a sessionId column.
         * The rows a v4 database holds are the active thread's, so they are kept under the
         * unscoped `''` key; the repository moves them onto the active session id as soon as
         * the host reports it (adoptUnscoped).
         */
        val MIGRATION_4_5: Migration =
            object : Migration(4, 5) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `messages_new` (`sessionId` TEXT NOT NULL, `seq` INTEGER NOT NULL, " +
                            "`type` TEXT NOT NULL, `text` TEXT NOT NULL, `timestamp` TEXT NOT NULL, " +
                            "`clientKey` TEXT, `reactionEmoji` TEXT, `reactionTargetSeq` INTEGER, " +
                            "`attachmentName` TEXT, `attachmentMime` TEXT, `questionId` TEXT, " +
                            "`questionTitle` TEXT, `questionOptions` TEXT, `answeredValue` TEXT, " +
                            "`answerState` TEXT, PRIMARY KEY(`sessionId`, `seq`))",
                    )
                    db.execSQL(
                        "INSERT INTO `messages_new` (`sessionId`, `seq`, `type`, `text`, `timestamp`, " +
                            "`clientKey`, `reactionEmoji`, `reactionTargetSeq`, `attachmentName`, " +
                            "`attachmentMime`, `questionId`, `questionTitle`, `questionOptions`, " +
                            "`answeredValue`, `answerState`) SELECT '', `seq`, `type`, `text`, `timestamp`, " +
                            "`clientKey`, `reactionEmoji`, `reactionTargetSeq`, `attachmentName`, " +
                            "`attachmentMime`, `questionId`, `questionTitle`, `questionOptions`, " +
                            "`answeredValue`, `answerState` FROM `messages`",
                    )
                    db.execSQL("DROP TABLE `messages`")
                    db.execSQL("ALTER TABLE `messages_new` RENAME TO `messages`")

                    db.execSQL(
                        "CREATE TABLE `pending_turns_new` (`idempotencyKey` TEXT NOT NULL, " +
                            "`text` TEXT NOT NULL, `createdAt` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                            "`jobId` TEXT, `error` TEXT, `reactionEmoji` TEXT, `reactionTargetSeq` INTEGER, " +
                            "`imagePath` TEXT, `imageName` TEXT, `imageMime` TEXT, `sessionId` TEXT NOT NULL, " +
                            "PRIMARY KEY(`idempotencyKey`))",
                    )
                    db.execSQL(
                        "INSERT INTO `pending_turns_new` (`idempotencyKey`, `text`, `createdAt`, `status`, " +
                            "`jobId`, `error`, `reactionEmoji`, `reactionTargetSeq`, `imagePath`, " +
                            "`imageName`, `imageMime`, `sessionId`) SELECT `idempotencyKey`, `text`, " +
                            "`createdAt`, `status`, `jobId`, `error`, `reactionEmoji`, `reactionTargetSeq`, " +
                            "`imagePath`, `imageName`, `imageMime`, '' FROM `pending_turns`",
                    )
                    db.execSQL("DROP TABLE `pending_turns`")
                    db.execSQL("ALTER TABLE `pending_turns_new` RENAME TO `pending_turns`")

                    db.execSQL(
                        "CREATE TABLE `sync_state_new` (`sessionId` TEXT NOT NULL, `cursor` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`sessionId`))",
                    )
                    db.execSQL(
                        "INSERT INTO `sync_state_new` (`sessionId`, `cursor`) SELECT '', `cursor` FROM `sync_state`",
                    )
                    db.execSQL("DROP TABLE `sync_state`")
                    db.execSQL("ALTER TABLE `sync_state_new` RENAME TO `sync_state`")
                }
            }
    }
}
