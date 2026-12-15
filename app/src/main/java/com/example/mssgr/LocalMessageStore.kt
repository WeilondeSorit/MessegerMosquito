package com.example.mssgr

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

/** Device-side cache for regular messenger conversations. The server remains the source of truth. */
class LocalMessageStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    "mosquito_local_cache.db",
    null,
    1
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE conversations (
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
            )"""
        )
        db.execSQL(
            """CREATE TABLE messages (
                account TEXT NOT NULL,
                peer TEXT NOT NULL,
                server_id INTEGER NOT NULL DEFAULT 0,
                local_key TEXT NOT NULL,
                sender TEXT NOT NULL,
                recipient TEXT NOT NULL,
                body TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                PRIMARY KEY(account, peer, local_key)
            )"""
        )
        db.execSQL("CREATE INDEX idx_messages_account_peer_server ON messages(account, peer, server_id)")
        db.execSQL("CREATE INDEX idx_conversations_recent ON conversations(account, last_opened_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun loadConversations(account: String, includeHidden: Boolean = false): List<Conversation> {
        val result = mutableListOf<Conversation>()
        val whereHidden = if (includeHidden) "" else " AND hidden=0"
        readableDatabase.rawQuery(
            """SELECT peer,last_message,timestamp,message_count,title,last_opened_at,read_position,hidden
               FROM conversations WHERE account=?$whereHidden
               ORDER BY timestamp DESC, last_opened_at DESC""",
            arrayOf(account)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += Conversation(
                    with = cursor.getString(0),
                    lastMessage = cursor.getString(1),
                    timestamp = cursor.getLong(2),
                    messageCount = cursor.getInt(3),
                    title = cursor.getString(4).takeIf { it.isNotBlank() },
                    lastOpenedAt = cursor.getLong(5),
                    readPosition = cursor.getInt(6),
                    isHidden = cursor.getInt(7) != 0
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
                        timestamp,rowid""",
            arrayOf(account, peer)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sender = cursor.getString(1)
                result += ChatMessage(
                    from = sender,
                    to = cursor.getString(2),
                    text = cursor.getString(3),
                    timestamp = cursor.getLong(4),
                    isMine = sender == account,
                    serverId = cursor.getLong(0)
                )
            }
        }
        return result
    }

    fun lastServerMessageId(account: String, peer: String): Long =
        readableDatabase.rawQuery(
            "SELECT COALESCE(MAX(server_id),0) FROM messages WHERE account=? AND peer=?",
            arrayOf(account, peer)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }

    fun firstServerMessageId(account: String, peer: String): Long =
        readableDatabase.rawQuery(
            "SELECT COALESCE(MIN(server_id),0) FROM messages WHERE account=? AND peer=? AND server_id>0",
            arrayOf(account, peer)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }

    fun saveMessages(account: String, peer: String, messages: List<ChatMessage>, updateSummary: Boolean = false) {
        if (account.isBlank() || peer.isBlank() || messages.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            ensureConversation(db, account, peer)
            val previousMinimumId = db.rawQuery(
                "SELECT COALESCE(MIN(server_id),0) FROM messages WHERE account=? AND peer=? AND server_id>0",
                arrayOf(account, peer)
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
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
                    put("body", message.text)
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
                    "UPDATE conversations SET read_position=read_position+? WHERE account=? AND peer=? AND read_position>=0",
                    arrayOf(insertedEarlierCount, account, peer)
                )
            }
            if (updateSummary && insertedCount > 0) {
                val newest = messages.maxWithOrNull(compareBy<ChatMessage> { it.timestamp }.thenBy { it.serverId })
                if (newest != null) {
                    ensureConversation(db, account, peer)
                    db.execSQL(
                        "UPDATE conversations SET last_message=?, timestamp=?, message_count=message_count+?, last_server_id=MAX(last_server_id,?), hidden=0 WHERE account=? AND peer=?",
                        arrayOf(newest.text, newest.timestamp, insertedCount, lastServerMessageIdInTransaction(db, account, peer), account, peer)
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun syncConversations(account: String, conversations: List<Conversation>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            conversations.forEach { item ->
                ensureConversation(db, account, item.with)
                val existing = db.rawQuery(
                    "SELECT timestamp FROM conversations WHERE account=? AND peer=?",
                    arrayOf(account, item.with)
                ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
                val values = ContentValues().apply {
                    put("last_message", item.lastMessage)
                    put("timestamp", item.timestamp)
                    put("message_count", item.messageCount)
                    put("last_server_id", maxOf(item.lastServerId, lastServerMessageIdInTransaction(db, account, item.with)))
                    if (item.timestamp > existing) put("hidden", 0)
                }
                db.update("conversations", values, "account=? AND peer=?", arrayOf(account, item.with))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun markOpened(account: String, peer: String) {
        val db = writableDatabase
        ensureConversation(db, account, peer)
        db.update(
            "conversations",
            ContentValues().apply { put("last_opened_at", System.currentTimeMillis()); put("hidden", 0) },
            "account=? AND peer=?",
            arrayOf(account, peer)
        )
    }

    fun saveReadPosition(account: String, peer: String, position: Int) {
        val db = writableDatabase
        ensureConversation(db, account, peer)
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

    /** Hides a conversation from this device's list; server history is intentionally untouched. */
    fun hideConversation(account: String, peer: String) {
        writableDatabase.update(
            "conversations",
            ContentValues().apply { put("hidden", 1) },
            "account=? AND peer=?",
            arrayOf(account, peer)
        )
    }

    fun hideSingleMessageConversations(account: String): Int = writableDatabase.update(
        "conversations",
        ContentValues().apply { put("hidden", 1) },
        "account=? AND message_count=1 AND hidden=0",
        arrayOf(account)
    )

    private fun ensureConversation(db: SQLiteDatabase, account: String, peer: String) {
        db.insertWithOnConflict(
            "conversations",
            null,
            ContentValues().apply { put("account", account); put("peer", peer) },
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    private fun lastServerMessageIdInTransaction(db: SQLiteDatabase, account: String, peer: String): Long =
        db.rawQuery(
            "SELECT COALESCE(MAX(server_id),0) FROM messages WHERE account=? AND peer=?",
            arrayOf(account, peer)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }

    private fun messageKey(message: ChatMessage): String {
        val raw = "${message.from}\u0000${message.to}\u0000${message.timestamp}\u0000${message.text}"
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
