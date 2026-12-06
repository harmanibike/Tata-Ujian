package id.tataujian.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class ExamRecord(
    val id: Long,
    val title: String,
    val accessCode: String,
    val durationMinutes: Int,
    val isPublished: Boolean
)

class ExamDatabase(context: Context) : SQLiteOpenHelper(context, "tata_ujian.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE exams (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL,
            access_code TEXT NOT NULL UNIQUE,
            duration_minutes INTEGER NOT NULL DEFAULT 60,
            is_published INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL
        )""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Tambahkan migrasi skema secara eksplisit saat versi database berubah.
    }
    fun createExam(title: String, accessCode: String, durationMinutes: Int): Long {
        require(title.isNotBlank()) { "Judul ujian wajib diisi" }
        require(accessCode.matches(Regex("[A-Za-z0-9]{4,12}"))) { "Kode harus 4-12 karakter alfanumerik" }
        require(durationMinutes in 1..600) { "Durasi harus 1-600 menit" }
        val values = ContentValues().apply {
            put("title", title.trim())
            put("access_code", accessCode.uppercase())
            put("duration_minutes", durationMinutes)
            put("is_published", 0)
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("exams", null, values)
    }
    fun setPublished(id: Long, published: Boolean) {
        val values = ContentValues().apply { put("is_published", if (published) 1 else 0) }
        writableDatabase.update("exams", values, "id = ?", arrayOf(id.toString()))
    }
    fun listExams(): List<ExamRecord> {
        val result = mutableListOf<ExamRecord>()
        readableDatabase.query("exams", arrayOf("id", "title", "access_code", "duration_minutes", "is_published"),
            null, null, null, null, "id DESC").use { cursor ->
            while (cursor.moveToNext()) {
                result += ExamRecord(cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                    cursor.getInt(3), cursor.getInt(4) == 1)
            }
        }
        return result
    }
    fun listPublishedExams(): List<ExamRecord> = listExams().filter { it.isPublished }
}
