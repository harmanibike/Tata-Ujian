package id.tataujian.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class ExamRecord(val id: Long, val title: String, val accessCode: String, val durationMinutes: Int, val isPublished: Boolean)
data class QuestionRecord(val id: Long, val examId: Long, val question: String, val optionA: String, val optionB: String, val optionC: String, val optionD: String, val correctAnswer: String)

class ExamDatabase(context: Context) : SQLiteOpenHelper(context, "tata_ujian.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE exams (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, access_code TEXT NOT NULL UNIQUE,
            duration_minutes INTEGER NOT NULL DEFAULT 60, is_published INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL
        )""")
        createQuestionsTable(db)
    }
    private fun createQuestionsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS questions (
            id INTEGER PRIMARY KEY AUTOINCREMENT, exam_id INTEGER NOT NULL,
            question TEXT NOT NULL, option_a TEXT NOT NULL, option_b TEXT NOT NULL,
            option_c TEXT NOT NULL, option_d TEXT NOT NULL, correct_answer TEXT NOT NULL,
            FOREIGN KEY(exam_id) REFERENCES exams(id) ON DELETE CASCADE
        )""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createQuestionsTable(db)
    }
    fun createExam(title: String, accessCode: String, durationMinutes: Int): Long {
        require(title.isNotBlank()) { "Judul ujian wajib diisi" }
        require(accessCode.matches(Regex("[A-Za-z0-9]{4,12}"))) { "Kode harus 4-12 karakter alfanumerik" }
        require(durationMinutes in 1..600) { "Durasi harus 1-600 menit" }
        val values = ContentValues().apply {
            put("title", title.trim()); put("access_code", accessCode.uppercase())
            put("duration_minutes", durationMinutes); put("is_published", 0); put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("exams", null, values)
    }
    fun createQuestion(examId: Long, question: String, a: String, b: String, c: String, d: String, correct: String): Long {
        require(question.isNotBlank()) { "Pertanyaan wajib diisi" }
        require(listOf(a,b,c,d).all { it.isNotBlank() }) { "Semua pilihan jawaban wajib diisi" }
        require(correct in listOf("A","B","C","D")) { "Kunci jawaban tidak valid" }
        val values = ContentValues().apply {
            put("exam_id", examId); put("question", question.trim())
            put("option_a", a.trim()); put("option_b", b.trim()); put("option_c", c.trim()); put("option_d", d.trim())
            put("correct_answer", correct)
        }
        return writableDatabase.insertOrThrow("questions", null, values)
    }
    fun listQuestions(examId: Long): List<QuestionRecord> {
        val result = mutableListOf<QuestionRecord>()
        readableDatabase.query("questions", arrayOf("id","exam_id","question","option_a","option_b","option_c","option_d","correct_answer"),
            "exam_id = ?", arrayOf(examId.toString()), null, null, "id ASC").use { c ->
            while (c.moveToNext()) result += QuestionRecord(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getString(7))
        }
        return result
    }
    fun setPublished(id: Long, published: Boolean) {
        val values = ContentValues().apply { put("is_published", if (published) 1 else 0) }
        writableDatabase.update("exams", values, "id = ?", arrayOf(id.toString()))
    }
    fun listExams(): List<ExamRecord> {
        val result = mutableListOf<ExamRecord>()
        readableDatabase.query("exams", arrayOf("id","title","access_code","duration_minutes","is_published"),null,null,null,null,"id DESC").use { c ->
            while (c.moveToNext()) result += ExamRecord(c.getLong(0),c.getString(1),c.getString(2),c.getInt(3),c.getInt(4)==1)
        }
        return result
    }
    fun listPublishedExams(): List<ExamRecord> = listExams().filter { it.isPublished }
}
