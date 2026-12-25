package com.iqra.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * قاعدة محلية منظمة (من تحليل مشكاة): موضع وتقدم، جلسات قراءة،
 * أخطاء مصنفة (زيادة/نقص/تغيير)، وصفحات مصحف مكاشة.
 * تُستعاد فورًا عند الفتح حتى بلا نت، فلا يضيع موضع المستخدم أبدًا.
 */
class IqraDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "iqra.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE progress(username TEXT PRIMARY KEY, surah INT, " +
                "ayah INT, khatma INT, gems INT, total_gems INT, updated_at INT)"
        )
        db.execSQL(
            "CREATE TABLE sessions(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "username TEXT, started_at INT, ended_at INT, from_surah INT, " +
                "from_ayah INT, to_surah INT, to_ayah INT, ayahs_done INT)"
        )
        db.execSQL(
            "CREATE TABLE errors(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "username TEXT, surah INT, ayah INT, word INT, error_class TEXT, " +
                "state TEXT, created_at INT)"
        )
        db.execSQL(
            "CREATE TABLE cached_pages(page INT PRIMARY KEY, bytes INT, cached_at INT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    fun saveProgress(
        username: String, surah: Int, ayah: Int, khatma: Int,
        gems: Long, totalGems: Long,
    ) {
        if (username.isBlank()) return
        runCatching {
            writableDatabase.insertWithOnConflict(
                "progress", null,
                ContentValues().apply {
                    put("username", username); put("surah", surah)
                    put("ayah", ayah); put("khatma", khatma)
                    put("gems", gems); put("total_gems", totalGems)
                    put("updated_at", System.currentTimeMillis())
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    fun loadProgress(username: String): Triple<Int, Int, Int>? = runCatching {
        readableDatabase.query(
            "progress", arrayOf("surah", "ayah", "khatma"),
            "username=?", arrayOf(username), null, null, null,
        ).use { c ->
            if (c.moveToFirst()) Triple(c.getInt(0), c.getInt(1), c.getInt(2))
            else null
        }
    }.getOrNull()

    /** حذف بيانات حساب محلية عند تبديل هوية الحساب على الجهاز. */
    fun clearUser(username: String) {
        if (username.isBlank()) return
        runCatching {
            val db = writableDatabase
            db.delete("progress", "username=?", arrayOf(username))
            db.delete("sessions", "username=?", arrayOf(username))
            db.delete("errors", "username=?", arrayOf(username))
        }
    }

    fun startSession(username: String, surah: Int, ayah: Int): Long =
        runCatching {
            writableDatabase.insert(
                "sessions", null,
                ContentValues().apply {
                    put("username", username)
                    put("started_at", System.currentTimeMillis())
                    put("from_surah", surah); put("from_ayah", ayah)
                },
            )
        }.getOrDefault(-1L)

    fun endSession(id: Long, surah: Int, ayah: Int, ayahsDone: Int) {
        if (id < 0) return
        runCatching {
            writableDatabase.update(
                "sessions",
                ContentValues().apply {
                    put("ended_at", System.currentTimeMillis())
                    put("to_surah", surah); put("to_ayah", ayah)
                    put("ayahs_done", ayahsDone)
                },
                "id=?", arrayOf(id.toString()),
            )
        }
    }

    fun recordError(
        username: String, surah: Int, ayah: Int, word: Int,
        errorClass: String, state: String,
    ) {
        runCatching {
            writableDatabase.insert(
                "errors", null,
                ContentValues().apply {
                    put("username", username); put("surah", surah)
                    put("ayah", ayah); put("word", word)
                    put("error_class", errorClass); put("state", state)
                    put("created_at", System.currentTimeMillis())
                },
            )
        }
    }

    fun markPageCached(page: Int, bytes: Int) {
        runCatching {
            writableDatabase.insertWithOnConflict(
                "cached_pages", null,
                ContentValues().apply {
                    put("page", page); put("bytes", bytes)
                    put("cached_at", System.currentTimeMillis())
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }
}
