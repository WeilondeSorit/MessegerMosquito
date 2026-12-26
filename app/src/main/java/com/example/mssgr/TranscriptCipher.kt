package com.example.mssgr

import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.AeadKeyTemplates
import com.google.crypto.tink.integration.android.AndroidKeysetManager

/** Keep indexed fields queryable. Message bodies, previews and AI history use authenticated encryption. */
internal object TranscriptCipher {
    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(App.instance, "transcripts", "mosquito_keys")
            .withKeyTemplate(AeadKeyTemplates.AES256_GCM)
            .withMasterKeyUri("android-keystore://mosquito_transcripts")
            .build().keysetHandle.getPrimitive(Aead::class.java)
    }

    fun encrypt(value: String, field: String): String {
        if (value.isEmpty()) return ""
        val bytes = aead.encrypt(value.toByteArray(), field.toByteArray())
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun decrypt(value: String, field: String): String {
        if (value.isEmpty()) return ""
        return aead.decrypt(Base64.decode(value, Base64.NO_WRAP), field.toByteArray()).decodeToString()
    }

    // SQLiteOpenHelper wraps onUpgrade in a transaction. Read a bounded batch
    // before updating to avoid mutating rows under a live cursor.
    fun migrate(db: SQLiteDatabase, table: String, field: String) {
        var after = Long.MIN_VALUE
        while (true) {
            val rows = db.rawQuery(
                "SELECT rowid, $field FROM $table WHERE rowid > ? ORDER BY rowid LIMIT 128",
                arrayOf(after.toString())
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1))
                }
            }
            if (rows.isEmpty()) return
            rows.forEach { (id, value) ->
                db.execSQL("UPDATE $table SET $field=? WHERE rowid=?", arrayOf<Any>(encrypt(value, field), id))
            }
            after = rows.last().first
        }
    }
}
