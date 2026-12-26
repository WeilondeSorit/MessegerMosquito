package com.example.mssgr

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import java.security.MessageDigest

/**
 * Device-side cache for regular messenger conversations.
 * The server remains the source of truth. A deletion tombstone stores only the peer and
 * last known server message ID, so old server history is not downloaded again immediately.
 */
class LocalMessageStore internal constructor(context: Context, databaseName: String?) : SQLiteOpenHelper(
    context.applicationContext,
    databaseName,
    null,
    DATABASE_VERSION
) {
    constructor(context: Context) : this(context, DATABASE_NAME)

    override fun onCreate(db: SQLiteDatabase) {
        createSchema(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createTombstonesTable(db)

            // Older versions only hid a conversation and retained all its messages.
            // Convert those hidden rows into minimal tombstones and purge their cache.
            db.execSQL(
                """INSERT OR REPLACE INTO conversation_tombstones(account, peer, last_server_id, deleted_at)
                   SELECT c.account, c.peer,
                          MAX(c.last_server_id, COALESCE((
                              SELECT MAX(m.server_id) FROM messages m
                              WHERE m.account=c.account AND m.peer=c.peer
                          ), 0)),
                          CAST(strftime('%s','now') AS INTEGER)
                   FROM conversations c
                   WHERE c.hidden=1""".trimIndent()
            )
            db.execSQL(
                """DELETE FROM messages
                   WHERE EXISTS (
                       SELECT 1 FROM conversations c
                       WHERE c.account=messages.account
                         AND c.peer=messages.peer
                         AND c.hidden=1
                   )""".trimIndent()
            )
            db.delete("conversations", "hidden=1", null)
        }
        if (oldVersion < 3) {
            TranscriptCipher.migrate(db, "messages", "body")
            TranscriptCipher.migrate(db, "conversations", "last_message")
        }
    }

    private fun createSchema(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS conversations (
                account TEXT NOT NULL,
                peer TEXT NOT NULL,
                title TEXT NOT NULL DEFAULT '',
                last_message TEXT NOT NULL DEFAULT '',
                timestamp INTEGER NOT NULL DEFAULT 0,
                last_opened_at INTEGER NOT NULL DEFAULT 0,
                read_position INTEGER NOT NULL DEFAULT -1,
                hidden INTEGER NOT NULL DEFAULT 0,
                message_count INTEGER NOT NULL DEFAULT 0,
                last_server_id INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(account, peer)
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS messages (
                account TEXT NOT NULL,
                peer TEXT NOT NULL,
                server_id INTEGER NOT NULL DEFAULT 0,
                local_key TEXT NOT NULL,
                sender TEXT NOT NULL,
                recipient TEXT NOT NULL,
                body TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                PRIMARY KEY(account, peer, local_key)
            )""".trimIndent()
        )
        createTombstonesTable(db)
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_messages_account_peer_server " +
                "ON messages(account, peer, server_id)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_conversations_recent " +
                "ON conversations(account, last_opened_at DESC)"
        )
    }

    private fun createTombstonesTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS conversation_tombstones (
                account TEXT NOT NULL,
                peer TEXT NOT NULL,
                last_server_id INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(account, peer)
            )""".trimIndent()
        )
    }

    fun loadConversations(
        account: String,
        includeHidden: Boolean = false,
        peer: String? = null
    ): List<Conversation> {
        val result = mutableListOf<Conversation>()
        val wherePeer = if (peer == null) "" else " AND peer=?"
        val whereHidden = if (includeHidden) "" else " AND hidden=0"
        readableDatabase.rawQuery(
            """SELECT peer,last_message,timestamp,message_count,title,last_opened_at,read_position,hidden,last_server_id
               FROM conversations WHERE account=?$whereHidden$wherePeer
               ORDER BY timestamp DESC, last_opened_at DESC""".trimIndent(),
            if (peer == null) arrayOf(account) else arrayOf(account, peer)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += Conversation(
                    with = cursor.getString(0),
                    lastMessage = TranscriptCipher.decrypt(cursor.getString(1), "last_message"),
                    timestamp = cursor.getLong(2),
                    messageCount = cursor.getInt(3),
                    title = cursor.getString(4).takeIf { it.isNotBlank() },
                    lastOpenedAt = cursor.getLong(5),
                    readPosition = cursor.getInt(6),
                    isHidden = cursor.getInt(7) != 0,
                    lastServerId = cursor.getLong(8)
                )
            }
        }
        return result
    }

    fun loadMessages(account: String, peer: String): List<ChatMessage> {
        val result = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(
            """SELECT server_id,sender,recipient,body,timestamp FROM messages
               WHERE account=? AND peer=?
               ORDER BY CASE WHEN server_id>0 THEN server_id ELSE 9223372036854775807 END,
                        timestamp,rowid""".trimIndent(),
            arrayOf(account, peer)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sender = cursor.getString(1)
                result += ChatMessage(
                    from = sender,
                    to = cursor.getString(2),
                    text = TranscriptCipher.decrypt(cursor.getString(3), "body"),
                    timestamp = cursor.getLong(4),
                    isMine = sender == account,
                    serverId = cursor.getLong(0)
                )
            }
        }
        return result
    }

    /** Returns the newest ID known either from cached messages, a conversation row, or a tombstone. */
    fun lastServerMessageId(account: String, peer: String): Long {
        val db = readableDatabase
        val cached = scalarLong(
            db,
            "SELECT COALESCE(MAX(server_id),0) FROM messages WHERE account=? AND peer=?",
            arrayOf(account, peer)
        )
        val tombstone = scalarLong(
            db,
            "SELECT COALESCE(MAX(last_server_id),0) FROM conversation_tombstones WHERE account=? AND peer=?",
            arrayOf(account, peer)
        )
        // For an active conversation, requestHistory must begin at the newest cached message.
        // Using conversations.last_server_id here would skip the initial history download.
        // Only a deletion tombstone is allowed to advance the cursor without cached messages.
        return maxOf(cached, tombstone)
    }

    fun firstServerMessageId(account: String, peer: String): Long = scalarLong(
        readableDatabase,
        "SELECT COALESCE(MIN(server_id),0) FROM messages WHERE account=? AND peer=? AND server_id>0",
        arrayOf(account, peer)
    )

    fun saveMessages(
        account: String,
        peer: String,
        messages: List<ChatMessage>,
        updateSummary: Boolean = false
    ): Int {
        if (account.isBlank() || peer.isBlank() || messages.isEmpty()) return 0

        val db = writableDatabase
        db.beginTransaction()
        try {
            val tombstone = readTombstone(db, account, peer)
            if (tombstone != null) {
                val hasNewServerActivity = messages.any { message ->
                    message.serverId > tombstone.lastServerId ||
                        (message.serverId <= 0L && message.timestamp > tombstone.deletedAt)
                }
                // Ignore a stale history response that was already in flight when the user deleted the chat.
                if (!hasNewServerActivity) {
                    db.setTransactionSuccessful()
                    return 0
                }
                db.delete(
                    "conversation_tombstones",
                    "account=? AND peer=?",
                    arrayOf(account, peer)
                )
            }

            ensureConversation(db, account, peer)
            val previousMinimumId = scalarLong(
                db,
                "SELECT COALESCE(MIN(server_id),0) FROM messages WHERE account=? AND peer=? AND server_id>0",
                arrayOf(account, peer)
            )

            var insertedCount = 0
            var insertedEarlierCount = 0
            messages.forEach { message ->
                val key = if (message.serverId > 0) "server:${message.serverId}" else messageKey(message)
                val values = ContentValues().apply {
                    put("account", account)
                    put("peer", peer)
                    put("server_id", message.serverId)
                    put("local_key", key)
                    put("sender", message.from)
                    put("recipient", message.to)
                    put("body", TranscriptCipher.encrypt(message.text, "body"))
                    put("timestamp", message.timestamp)
                }
                if (db.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L) {
                    insertedCount++
                    if (previousMinimumId > 0L && message.serverId in 1 until previousMinimumId) {
                        insertedEarlierCount++
                    }
                }
            }

            if (insertedEarlierCount > 0) {
                db.execSQL(
                    "UPDATE conversations SET read_position=read_position+? " +
                        "WHERE account=? AND peer=? AND read_position>=0",
                    arrayOf<Any>(insertedEarlierCount, account, peer)
                )
            }

            if (updateSummary && insertedCount > 0) {
                val newest = messages.maxWithOrNull(
                    compareBy<ChatMessage> { it.timestamp }.thenBy { it.serverId }
                )
                if (newest != null) {
                    db.execSQL(
                        """UPDATE conversations
                           SET last_message=?, timestamp=?, message_count=message_count+?,
                               last_server_id=MAX(last_server_id,?), hidden=0
                           WHERE account=? AND peer=?""".trimIndent(),
                        arrayOf<Any>(
                            TranscriptCipher.encrypt(newest.text, "last_message"),
                            newest.timestamp,
                            insertedCount,
                            lastServerMessageIdInTransaction(db, account, peer),
                            account,
                            peer
                        )
                    )
                }
            } else if (insertedCount > 0) {
                db.execSQL(
                    "UPDATE conversations SET last_server_id=MAX(last_server_id,?) WHERE account=? AND peer=?",
                    arrayOf<Any>(lastServerMessageIdInTransaction(db, account, peer), account, peer)
                )
            }

            db.setTransactionSuccessful()
            return insertedCount
        } finally {
            db.endTransaction()
        }
    }

    /** Return only committed previews. A rejected tombstone must never reappear in memory. */
    fun syncConversations(account: String, conversations: List<Conversation>): List<Conversation> {
        if (account.isBlank() || conversations.isEmpty()) return emptyList()
        val applied = ArrayList<Conversation>(conversations.size)
        val db = writableDatabase
        db.beginTransaction()
        try {
            conversations.forEach { item ->
                val tombstone = readTombstone(db, account, item.with)
                if (tombstone != null) {
                    val isNewActivity = item.lastServerId > tombstone.lastServerId ||
                        (item.lastServerId <= 0L && item.timestamp > tombstone.deletedAt)
                    if (!isNewActivity) return@forEach
                    db.delete(
                        "conversation_tombstones",
                        "account=? AND peer=?",
                        arrayOf(account, item.with)
                    )
                }

                ensureConversation(db, account, item.with)
                // Project the local fields in the same query used to check server activity.
                // The incoming plaintext is already available, so no preview needs decryption.
                val row = db.rawQuery(
                    """SELECT timestamp,last_server_id,title,last_opened_at,read_position,hidden,
                              (SELECT COALESCE(MAX(server_id),0) FROM messages WHERE account=? AND peer=?)
                       FROM conversations WHERE account=? AND peer=?""".trimIndent(),
                    arrayOf(account, item.with, account, item.with)
                ).use { cursor ->
                    check(cursor.moveToFirst())
                    val hasActivity = item.lastServerId > cursor.getLong(1) || item.timestamp > cursor.getLong(0)
                    item.copy(
                        title = cursor.getString(2).takeIf { it.isNotBlank() },
                        lastOpenedAt = cursor.getLong(3),
                        readPosition = cursor.getInt(4),
                        isHidden = cursor.getInt(5) != 0 && !hasActivity,
                        lastServerId = maxOf(item.lastServerId, cursor.getLong(1), cursor.getLong(6))
                    )
                }
                val values = ContentValues().apply {
                    put("last_message", TranscriptCipher.encrypt(row.lastMessage, "last_message"))
                    put("timestamp", row.timestamp)
                    put("message_count", row.messageCount)
                    put("last_server_id", row.lastServerId)
                    put("hidden", if (row.isHidden) 1 else 0)
                }
                db.update("conversations", values, "account=? AND peer=?", arrayOf(account, row.with))
                if (!row.isHidden) applied.add(row)
            }
            db.setTransactionSuccessful()
            return applied
        } finally {
            db.endTransaction()
        }
    }

    fun markOpened(account: String, peer: String) {
        if (account.isBlank() || peer.isBlank()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val tombstone = readTombstone(db, account, peer)
            ensureConversation(db, account, peer)
            val values = ContentValues().apply {
                put("last_opened_at", System.currentTimeMillis())
                put("hidden", 0)
                if (tombstone != null) put("last_server_id", tombstone.lastServerId)
            }
            db.update("conversations", values, "account=? AND peer=?", arrayOf(account, peer))
            db.delete("conversation_tombstones", "account=? AND peer=?", arrayOf(account, peer))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveReadPosition(account: String, peer: String, position: Int) {
        val db = writableDatabase
        db.update(
            "conversations",
            ContentValues().apply { put("read_position", position.coerceAtLeast(0)) },
            "account=? AND peer=?",
            arrayOf(account, peer)
        )
    }

    fun renameConversation(account: String, peer: String, title: String) {
        val db = writableDatabase
        ensureConversation(db, account, peer)
        db.update(
            "conversations",
            ContentValues().apply { put("title", title.trim()) },
            "account=? AND peer=?",
            arrayOf(account, peer)
        )
    }

    /** Permanently removes the local conversation row and all cached message content. */
    fun deleteConversation(account: String, peer: String) {
        if (account.isBlank() || peer.isBlank()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            deleteConversationInTransaction(db, account, peer)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Deletes every one-message human conversation from this device and returns the count. */
    fun deleteSingleMessageConversations(account: String, onDeleted: (List<String>) -> Unit = {}): Int {
        if (account.isBlank()) return 0
        val db = writableDatabase
        val peers = mutableListOf<String>()
        db.transaction {
            db.rawQuery(
                "SELECT peer FROM conversations WHERE account=? AND message_count=1 AND hidden=0",
                arrayOf(account)
            ).use { cursor ->
                while (cursor.moveToNext()) peers += cursor.getString(0)
            }
            peers.forEach { peer -> deleteConversationInTransaction(db, account, peer) }
        }
        onDeleted(peers)
        return peers.size
    }

    private fun deleteConversationInTransaction(db: SQLiteDatabase, account: String, peer: String) {
        val serverWatermark = maxOf(
            scalarLong(
                db,
                "SELECT COALESCE(MAX(server_id),0) FROM messages WHERE account=? AND peer=?",
                arrayOf(account, peer)
            ),
            scalarLong(
                db,
                "SELECT COALESCE(MAX(last_server_id),0) FROM conversations WHERE account=? AND peer=?",
                arrayOf(account, peer)
            ),
            scalarLong(
                db,
                "SELECT COALESCE(MAX(last_server_id),0) FROM conversation_tombstones WHERE account=? AND peer=?",
                arrayOf(account, peer)
            )
        )

        db.delete("messages", "account=? AND peer=?", arrayOf(account, peer))
        db.delete("conversations", "account=? AND peer=?", arrayOf(account, peer))

        db.insertWithOnConflict(
            "conversation_tombstones",
            null,
            ContentValues().apply {
                put("account", account)
                put("peer", peer)
                put("last_server_id", serverWatermark)
                put("deleted_at", System.currentTimeMillis() / 1000L)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    private data class Tombstone(val lastServerId: Long, val deletedAt: Long)

    private fun readTombstone(db: SQLiteDatabase, account: String, peer: String): Tombstone? =
        db.rawQuery(
            "SELECT last_server_id,deleted_at FROM conversation_tombstones WHERE account=? AND peer=?",
            arrayOf(account, peer)
        ).use { cursor ->
            if (cursor.moveToFirst()) Tombstone(cursor.getLong(0), cursor.getLong(1)) else null
        }

    private fun ensureConversation(db: SQLiteDatabase, account: String, peer: String) {
        db.insertWithOnConflict(
            "conversations",
            null,
            ContentValues().apply {
                put("account", account)
                put("peer", peer)
            },
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    private fun lastServerMessageIdInTransaction(db: SQLiteDatabase, account: String, peer: String): Long =
        maxOf(
            scalarLong(
                db,
                "SELECT COALESCE(MAX(server_id),0) FROM messages WHERE account=? AND peer=?",
                arrayOf(account, peer)
            ),
            scalarLong(
                db,
                "SELECT COALESCE(MAX(last_server_id),0) FROM conversations WHERE account=? AND peer=?",
                arrayOf(account, peer)
            )
        )

    private fun scalarLong(db: SQLiteDatabase, sql: String, args: Array<String>): Long =
        db.rawQuery(sql, args).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }

    private fun messageKey(message: ChatMessage): String {
        val raw = "${message.from}\u0000${message.to}\u0000${message.timestamp}\u0000${message.text}"
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val DATABASE_NAME = "mosquito_local_cache.db"
        private const val DATABASE_VERSION = 3
    }
}
