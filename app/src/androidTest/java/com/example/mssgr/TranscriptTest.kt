package com.example.mssgr

import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.*
import org.junit.Test

class TranscriptTest {
    @Test fun migrateMultipleBatchesWithoutChangingOrderOrText() {
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("CREATE TABLE messages(body TEXT NOT NULL)")
            repeat(260) { db.execSQL("INSERT INTO messages VALUES(?)", arrayOf("сообщение $it")) }
            TranscriptCipher.migrate(db, "messages", "body")
            db.rawQuery("SELECT body FROM messages ORDER BY rowid", null).use { rows ->
                assertEquals(260, rows.count)
                while (rows.moveToNext()) {
                    val raw = rows.getString(0)
                    assertFalse(raw.contains("сообщение"))
                    assertEquals("сообщение ${rows.position}", TranscriptCipher.decrypt(raw, "body"))
                }
            }
        }
    }

    @Test fun rejectWrongField() {
        val raw = TranscriptCipher.encrypt("test", "body")
        assertTrue(runCatching { TranscriptCipher.decrypt(raw, "last_message") }.isFailure)
    }
}
