package id.tataujian.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.util.UUID

data class ExamRecord(val id: Long, val title: String, val subject: String, val accessCode: String, val durationMinutes: Int, val isPublished: Boolean)
data class QuestionRecord(val id: Long, val examId: Long, val question: String, val optionA: String, val optionB: String, val optionC: String, val optionD: String, val correctAnswer: String)
data class SubmissionResult(val id: Long, val score: Int, val correct: Int, val total: Int)
data class SubmissionRecord(val id: Long, val examId: Long, val studentName: String, val correct: Int, val total: Int, val score: Int, val submittedAt: Long)
data class SubmissionAnswerDetail(val number: Int, val question: String, val selectedKey: String, val selectedText: String, val correctKey: String, val correctText: String, val isCorrect: Boolean)

class ExamDatabase(context: Context) : SQLiteOpenHelper(context, "tata_ujian.db", null, 5) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE exams (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, subject TEXT NOT NULL DEFAULT 'Umum', access_code TEXT NOT NULL UNIQUE,
            duration_minutes INTEGER NOT NULL DEFAULT 60, is_published INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL
        )""")
        createQuestionsTable(db)
        createSubmissionsTable(db)
        createAttemptsTable(db)
    }
    private fun createQuestionsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS questions (
            id INTEGER PRIMARY KEY AUTOINCREMENT, exam_id INTEGER NOT NULL,
            question TEXT NOT NULL, option_a TEXT NOT NULL, option_b TEXT NOT NULL,
            option_c TEXT NOT NULL, option_d TEXT NOT NULL, correct_answer TEXT NOT NULL,
            FOREIGN KEY(exam_id) REFERENCES exams(id) ON DELETE CASCADE
        )""")
    }
    private fun createSubmissionsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS submissions (
            id INTEGER PRIMARY KEY AUTOINCREMENT, exam_id INTEGER NOT NULL, student_name TEXT NOT NULL,
            answers TEXT NOT NULL, correct_count INTEGER NOT NULL, total_questions INTEGER NOT NULL,
            score INTEGER NOT NULL, submitted_at INTEGER NOT NULL
        )""")
    }
    private fun createAttemptsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS exam_attempts (
            token TEXT PRIMARY KEY, exam_id INTEGER NOT NULL, student_name TEXT NOT NULL,
            started_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, submitted_at INTEGER
        )""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createQuestionsTable(db)
        if (oldVersion < 3) createSubmissionsTable(db)
        if (oldVersion < 4) createAttemptsTable(db)
        if (oldVersion < 5) db.execSQL("ALTER TABLE exams ADD COLUMN subject TEXT NOT NULL DEFAULT 'Umum'")
    }
    fun createExam(title: String, subject: String, accessCode: String, durationMinutes: Int): Long {
        require(title.isNotBlank()) { "Judul ujian wajib diisi" }
        require(subject.isNotBlank()) { "Mata pelajaran wajib dipilih" }
        require(accessCode.matches(Regex("[A-Za-z0-9]{4,12}"))) { "Kode harus 4-12 karakter alfanumerik" }
        require(durationMinutes in 1..600) { "Durasi harus 1-600 menit" }
        val values = ContentValues().apply {
            put("title", title.trim()); put("subject", subject.trim()); put("access_code", accessCode.uppercase())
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
    fun publishedExam(id: Long, accessCode: String): ExamRecord? =
        listPublishedExams().firstOrNull { it.id == id && it.accessCode.equals(accessCode.trim(), true) }
    fun startAttempt(examId: Long, studentName: String, durationMinutes: Int): Pair<String, Long> {
        val now = System.currentTimeMillis()
        val token = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("token", token); put("exam_id", examId); put("student_name", studentName.trim())
            put("started_at", now); put("expires_at", now + durationMinutes * 60_000L)
        }
        writableDatabase.insertOrThrow("exam_attempts", null, values)
        return token to now
    }
    fun submitAnswers(token: String, examId: Long, studentName: String, answers: JSONObject): SubmissionResult {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val attempt = db.query("exam_attempts", arrayOf("exam_id","student_name","expires_at","submitted_at"),
                "token = ?", arrayOf(token), null, null, null).use { cur ->
                if (!cur.moveToFirst()) null else Triple(cur.getLong(0), cur.getString(1),
                    Pair(cur.getLong(2), if (cur.isNull(3)) null else cur.getLong(3)))
            } ?: throw IllegalArgumentException("Sesi ujian tidak ditemukan")
            require(attempt.first == examId && attempt.second.equals(studentName.trim(), true)) { "Sesi ujian tidak cocok" }
            require(attempt.third.second == null) { "Jawaban untuk sesi ini sudah pernah dikirim" }
            require(System.currentTimeMillis() <= attempt.third.first + 30_000L) { "Waktu ujian telah habis" }
            val questions = listQuestions(examId)
            require(questions.isNotEmpty()) { "Ujian belum memiliki soal" }
            var correct = 0
            questions.forEach { q -> if (answers.optString(q.id.toString()).uppercase() == q.correctAnswer) correct++ }
            val score = (correct * 100) / questions.size
            val now = System.currentTimeMillis()
            val values = ContentValues().apply {
                put("exam_id", examId); put("student_name", studentName.trim()); put("answers", answers.toString())
                put("correct_count", correct); put("total_questions", questions.size); put("score", score); put("submitted_at", now)
            }
            val id = db.insertOrThrow("submissions", null, values)
            val update = ContentValues().apply { put("submitted_at", now) }
            require(db.update("exam_attempts", update, "token = ? AND submitted_at IS NULL", arrayOf(token)) == 1) { "Sesi sudah ditutup" }
            db.setTransactionSuccessful()
            return SubmissionResult(id, score, correct, questions.size)
        } finally { db.endTransaction() }
    }
    fun listSubmissions(examId: Long): List<SubmissionRecord> {
        val result = mutableListOf<SubmissionRecord>()
        readableDatabase.query("submissions",
            arrayOf("id","exam_id","student_name","correct_count","total_questions","score","submitted_at"),
            "exam_id = ?", arrayOf(examId.toString()), null, null, "submitted_at DESC").use { c ->
            while (c.moveToNext()) result += SubmissionRecord(
                c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getLong(6)
            )
        }
        return result
    }
    fun submissionDetails(submissionId: Long): List<SubmissionAnswerDetail> {
        val submissionAnswers = readableDatabase.query("submissions", arrayOf("exam_id", "answers"),
            "id = ?", arrayOf(submissionId.toString()), null, null, null).use { c ->
            if (!c.moveToFirst()) return emptyList()
            c.getLong(0) to JSONObject(c.getString(1))
        }
        return listQuestions(submissionAnswers.first).mapIndexed { index, q ->
            val selected = submissionAnswers.second.optString(q.id.toString(), "")
            val selectedText = when (selected.uppercase()) {
                "A" -> q.optionA; "B" -> q.optionB; "C" -> q.optionC; "D" -> q.optionD
                else -> "Tidak dijawab"
            }
            val correctText = when (q.correctAnswer) {
                "A" -> q.optionA; "B" -> q.optionB; "C" -> q.optionC; else -> q.optionD
            }
            SubmissionAnswerDetail(index + 1, q.question, selected, selectedText, q.correctAnswer, correctText, selected.uppercase() == q.correctAnswer)
        }
    }
    fun setPublished(id: Long, published: Boolean) {
        val values = ContentValues().apply { put("is_published", if (published) 1 else 0) }
        writableDatabase.update("exams", values, "id = ?", arrayOf(id.toString()))
    }
    fun listExams(): List<ExamRecord> {
        val result = mutableListOf<ExamRecord>()
        readableDatabase.query("exams", arrayOf("id","title","subject","access_code","duration_minutes","is_published"),null,null,null,null,"id DESC").use { c ->
            while (c.moveToNext()) result += ExamRecord(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4),c.getInt(5)==1)
        }
        return result
    }
    fun listPublishedExams(): List<ExamRecord> = listExams().filter { it.isPublished }
}
