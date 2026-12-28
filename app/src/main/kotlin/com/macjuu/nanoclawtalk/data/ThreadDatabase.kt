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
 * A message that exists on the server, keyed by the session's monotonic seq. A `user` event
 * that was a reaction is stored too, with [reactionEmoji] and [reactionTargetSeq] set; the
 * conversation renders it as a badge on the target instead of a bubble. An image message
 * carries the attachment [attachmentName] / [attachmentMime] (bytes are fetched by seq).
 */
@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val seq: Long,
    val type: String,
    val text: String,
    val timestamp: String,
    val clientKey: String? = null,
    val reactionEmoji: String? = null,
    val reactionTargetSeq: Long? = null,
    val attachmentName: String? = null,
    val attachmentMime: String? = null,
)

/**
 * A turn the user sent (or is about to send), kept until the server's user event replaces it.
 * A reaction turn carries the emoji and target seq; it is not shown as a bubble.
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
)

/** Single-row cursor of the last event seq applied to the local thread. */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 1,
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
    @Query("SELECT * FROM messages ORDER BY seq ASC")
    fun messages(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM pending_turns ORDER BY createdAt ASC")
    fun pendingTurns(): Flow<List<PendingTurnEntity>>

    @Query("SELECT seq, text FROM messages WHERE type = 'reply' ORDER BY seq ASC")
    suspend fun replies(): List<ReplyRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("SELECT * FROM pending_turns WHERE idempotencyKey = :key")
    suspend fun pendingTurn(key: String): PendingTurnEntity?

    @Query("SELECT * FROM messages WHERE seq = :seq LIMIT 1")
    suspend fun message(seq: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE reactionTargetSeq = :targetSeq ORDER BY seq DESC LIMIT 1")
    suspend fun latestReactionEvent(targetSeq: Long): MessageEntity?

    @Query("SELECT * FROM pending_turns ORDER BY createdAt ASC")
    suspend fun pendingTurnsOnce(): List<PendingTurnEntity>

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

    @Query("SELECT cursor FROM sync_state WHERE id = 1")
    suspend fun cursor(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setCursor(state: SyncStateEntity)
}

@Database(
    entities = [MessageEntity::class, PendingTurnEntity::class, SyncStateEntity::class],
    version = 3,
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
    }
}
