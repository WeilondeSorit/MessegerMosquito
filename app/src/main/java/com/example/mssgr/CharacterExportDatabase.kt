package com.example.mssgr

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStreamReader
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Metadata for one imported message.json file. */
data class CharacterExportInfo(
    val id: String,
    val displayName: String,
    val importedAt: Long,
    val messageCount: Long,
    val chatCount: Long
)

/** A chat_id grouped inside one imported export. */
data class CharacterChatInfo(
    val chatId: String,
    val messageCount: Long,
    val firstTimestampMicros: Long,
    val lastTimestampMicros: Long
)

/** A single Character.AI export message, in chronological order. */
data class CharacterExportMessage(
    val rowId: Long,
    val chatId: String,
    val candidateId: String,
    val content: String,
    val createdAt: String,
    val timestampMicros: Long,
    val imageRelativePath: String?
)

/**
 * Stores imported exports and their messages in SQLite.
 * The file is streamed directly from Android's document picker into SQLite.
 * The original SAF URI is not retained and broad storage permissions are unnecessary.
 */
class CharacterExportRepository(context: Context) {
    private val appContext = context.applicationContext
    private val helper = CharacterExportDbHelper(appContext)

    suspend fun importExport(uri: Uri, displayName: String): CharacterExportInfo =
        withContext(Dispatchers.IO) {
            val exportId = UUID.randomUUID().toString()
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                val exportValues = ContentValues().apply {
                    put("id", exportId)
                    put("display_name", displayName.ifBlank { "message.json" })
                    put("imported_at", System.currentTimeMillis())
                }
                db.insertOrThrow("exports", null, exportValues)

                val messageCount = appContext.contentResolver.openInputStream(uri)?.use { source ->
                    InputStreamReader(source, Charsets.UTF_8).use { inputReader ->
                        JsonReader(inputReader).use { jsonReader ->
                            jsonReader.isLenient = true
                            insertJsonMessages(jsonReader, db, exportId)
                        }
                    }
                } ?: throw IllegalArgumentException("Android could not open the selected file.")

                if (messageCount == 0L) {
                    throw IllegalArgumentException(
                        "No messages were found. Select the message.json file from your Character export."
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            getExports().firstOrNull { it.id == exportId }
                ?: throw IllegalStateException("The imported export could not be indexed.")
        }

    suspend fun getExports(): List<CharacterExportInfo> = withContext(Dispatchers.IO) {
        val result = mutableListOf<CharacterExportInfo>()
        val sql = """
            SELECT e.id, e.display_name, e.imported_at,
                   COUNT(m._id) AS message_count,
                   COUNT(DISTINCT m.chat_id) AS chat_count
            FROM exports e
            LEFT JOIN messages m ON m.export_id = e.id
            GROUP BY e.id
            ORDER BY e.imported_at DESC
        """.trimIndent()
        helper.readableDatabase.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                result += CharacterExportInfo(
                    id = cursor.getString(0),
                    displayName = cursor.getString(1),
                    importedAt = cursor.getLong(2),
                    messageCount = cursor.getLong(3),
                    chatCount = cursor.getLong(4)
                )
            }
        }
        result
    }

    suspend fun getChats(exportId: String): List<CharacterChatInfo> = withContext(Dispatchers.IO) {
        val result = mutableListOf<CharacterChatInfo>()
        val sql = """
            SELECT chat_id, COUNT(*) AS message_count,
                   MIN(timestamp_micros) AS first_timestamp,
                   MAX(timestamp_micros) AS last_timestamp
            FROM messages
            WHERE export_id = ?
            GROUP BY chat_id
            ORDER BY first_timestamp ASC, chat_id ASC
        """.trimIndent()
        helper.readableDatabase.rawQuery(sql, arrayOf(exportId)).use { cursor ->
            while (cursor.moveToNext()) {
                result += CharacterChatInfo(
                    chatId = cursor.getString(0),
                    messageCount = cursor.getLong(1),
                    firstTimestampMicros = cursor.getLong(2),
                    lastTimestampMicros = cursor.getLong(3)
                )
            }
        }
        result
    }

    /** Returns the first message, or the next message after [after]. */
    suspend fun getNextMessage(
        exportId: String,
        chatId: String,
        after: CharacterExportMessage? = null
    ): CharacterExportMessage? = withContext(Dispatchers.IO) {
        val sql = if (after == null) {
            """
                SELECT _id, chat_id, candidate_id, raw_content, create_time,
                       timestamp_micros, image_relative_path
                FROM messages
                WHERE export_id = ? AND chat_id = ?
                ORDER BY timestamp_micros ASC, _id ASC
                LIMIT 1
            """.trimIndent()
        } else {
            """
                SELECT _id, chat_id, candidate_id, raw_content, create_time,
                       timestamp_micros, image_relative_path
                FROM messages
                WHERE export_id = ? AND chat_id = ?
                  AND (timestamp_micros > ? OR (timestamp_micros = ? AND _id > ?))
                ORDER BY timestamp_micros ASC, _id ASC
                LIMIT 1
            """.trimIndent()
        }
        val args = if (after == null) {
            arrayOf(exportId, chatId)
        } else {
            arrayOf(
                exportId,
                chatId,
                after.timestampMicros.toString(),
                after.timestampMicros.toString(),
                after.rowId.toString()
            )
        }

        helper.readableDatabase.rawQuery(sql, args).use { cursor ->
            if (!cursor.moveToFirst()) return@withContext null
            CharacterExportMessage(
                rowId = cursor.getLong(0),
                chatId = cursor.getString(1),
                candidateId = cursor.getString(2),
                content = cursor.getString(3),
                createdAt = cursor.getString(4),
                timestampMicros = cursor.getLong(5),
                imageRelativePath = if (cursor.isNull(6)) null else cursor.getString(6)
            )
        }
    }

    /** Returns the previous message before [before], in chronological order. */
    suspend fun getPreviousMessage(
        exportId: String,
        chatId: String,
        before: CharacterExportMessage
    ): CharacterExportMessage? = withContext(Dispatchers.IO) {
        val sql = """
            SELECT _id, chat_id, candidate_id, raw_content, create_time,
                   timestamp_micros, image_relative_path
            FROM messages
            WHERE export_id = ? AND chat_id = ?
              AND (timestamp_micros < ? OR (timestamp_micros = ? AND _id < ?))
            ORDER BY timestamp_micros DESC, _id DESC
            LIMIT 1
        """.trimIndent()
        val args = arrayOf(
            exportId, chatId,
            before.timestampMicros.toString(),
            before.timestampMicros.toString(),
            before.rowId.toString()
        )
        helper.readableDatabase.rawQuery(sql, args).use { cursor ->
            if (!cursor.moveToFirst()) return@withContext null
            CharacterExportMessage(
                rowId = cursor.getLong(0),
                chatId = cursor.getString(1),
                candidateId = cursor.getString(2),
                content = cursor.getString(3),
                createdAt = cursor.getString(4),
                timestampMicros = cursor.getLong(5),
                imageRelativePath = if (cursor.isNull(6)) null else cursor.getString(6)
            )
        }
    }

    private fun insertJsonMessages(
        reader: JsonReader,
        db: SQLiteDatabase,
        exportId: String
    ): Long {
        var inserted = 0L
        while (reader.peek() != JsonToken.END_DOCUMENT) {
            when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> inserted += readMessageArray(reader, db, exportId)
                JsonToken.BEGIN_OBJECT -> inserted += readRootObject(reader, db, exportId)
                else -> reader.skipValue()
            }
        }
        return inserted
    }

    /** Supports the usual JSON array and wrapper objects with a messages/data array. */
    private fun readRootObject(reader: JsonReader, db: SQLiteDatabase, exportId: String): Long {
        val rootFields = linkedMapOf<String, String?>()
        var inserted = 0L
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if ((name == "messages" || name == "data") && reader.peek() == JsonToken.BEGIN_ARRAY) {
                inserted += readMessageArray(reader, db, exportId)
            } else {
                readScalar(reader)?.let { rootFields[name] = it }
            }
        }
        reader.endObject()
        if (rootFields.containsKey("chat_id")) {
            if (insertMessage(rootFields, db, exportId)) inserted++
        }
        return inserted
    }

    private fun readMessageArray(reader: JsonReader, db: SQLiteDatabase, exportId: String): Long {
        var inserted = 0L
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                if (insertMessage(readMessageObject(reader), db, exportId)) inserted++
            } else {
                reader.skipValue()
            }
        }
        reader.endArray()
        return inserted
    }

    private fun readMessageObject(reader: JsonReader): Map<String, String?> {
        val fields = linkedMapOf<String, String?>()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            val value = readScalar(reader)
            if (value != null) fields[name] = value
        }
        reader.endObject()
        return fields
    }

    /** JsonReader decodes JSON escapes (for example \\u201c) to real Unicode. */
    private fun readScalar(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
            JsonToken.BOOLEAN -> reader.nextBoolean().toString()
            JsonToken.NULL -> {
                reader.nextNull()
                null
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun insertMessage(fields: Map<String, String?>, db: SQLiteDatabase, exportId: String): Boolean {
        val chatId = fields["chat_id"]?.trim().orEmpty()
        if (chatId.isEmpty()) return false

        val createdAt = fields["create_time"].orEmpty()
        val imagePath = fields["tti_image_rel_path"]?.takeUnless { it.isBlank() || it == "null" }
        val values = ContentValues().apply {
            put("export_id", exportId)
            put("chat_id", chatId)
            put("candidate_id", fields["candidate_id"].orEmpty())
            put("raw_content", fields["raw_content"].orEmpty())
            put("create_time", createdAt)
            put("timestamp_micros", parseTimestampMicros(createdAt))
            if (imagePath == null) putNull("image_relative_path") else put("image_relative_path", imagePath)
        }
        db.insertOrThrow("messages", null, values)
        return true
    }

    /**
     * Parses timestamps like 2026-08-17 12:23:02.998597+00:00 without java.time,
     * so this works with the project's minSdk 24 and preserves microsecond ordering.
     */
    private fun parseTimestampMicros(value: String): Long {
        val match = TIMESTAMP_REGEX.matchEntire(value.trim()) ?: return 0L
        return try {
            val year = match.groupValues[1].toInt()
            val month = match.groupValues[2].toInt()
            val day = match.groupValues[3].toInt()
            val hour = match.groupValues[4].toInt()
            val minute = match.groupValues[5].toInt()
            val second = match.groupValues[6].toInt()
            val fraction = match.groupValues[7].padEnd(6, '0').take(6).toLongOrNull() ?: 0L
            val zone = match.groupValues[8]

            val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
                isLenient = false
                clear()
                set(year, month - 1, day, hour, minute, second)
            }
            val offsetMinutes = if (zone == "Z") {
                0
            } else {
                val digits = zone.drop(1).replace(":", "")
                val sign = if (zone[0] == '-') -1 else 1
                sign * (digits.substring(0, 2).toInt() * 60 + digits.substring(2, 4).toInt())
            }
            calendar.timeInMillis * 1_000L + fraction - offsetMinutes * 60_000_000L
        } catch (_: Exception) {
            0L
        }
    }

    private class CharacterExportDbHelper(context: Context) :
        SQLiteOpenHelper(context, "character_export_reader.db", null, DATABASE_VERSION) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE exports (
                    id TEXT PRIMARY KEY NOT NULL,
                    display_name TEXT NOT NULL,
                    imported_at INTEGER NOT NULL
                )""".trimIndent()
            )
            db.execSQL(
                """CREATE TABLE messages (
                    _id INTEGER PRIMARY KEY AUTOINCREMENT,
                    export_id TEXT NOT NULL,
                    chat_id TEXT NOT NULL,
                    candidate_id TEXT NOT NULL,
                    raw_content TEXT NOT NULL,
                    create_time TEXT NOT NULL,
                    timestamp_micros INTEGER NOT NULL,
                    image_relative_path TEXT,
                    FOREIGN KEY(export_id) REFERENCES exports(id) ON DELETE CASCADE
                )""".trimIndent()
            )
            db.execSQL(
                "CREATE INDEX idx_messages_export_chat_time " +
                        "ON messages(export_id, chat_id, timestamp_micros, _id)"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // No released schema migrations yet. Future versions should migrate, not drop data.
        }

        companion object {
            private const val DATABASE_VERSION = 1
        }
    }

    companion object {
        private val TIMESTAMP_REGEX = Regex(
            "^(\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?(Z|[+-]\\d{2}:?\\d{2})$"
        )
    }
}
