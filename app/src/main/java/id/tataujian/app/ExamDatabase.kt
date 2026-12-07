package id.tataujian.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.util.UUID

data class ExamRecord(val id: Long, val title: String, val subject: String, val accessCode: String, val durationMinutes: Int, val isPublished: Boolean)
data class QuestionRecord(val id: Long, val examId: Long, val question: String, val optionA: String, val optionB: String, val optionC: String, val optionD: String, val correctAnswer: String, val questionType: String = "MCQ", val maxPoints: Int = 1)
data class SubmissionResult(val id: Long, val score: Int, val correct: Int, val total: Int)
data class SubmissionRecord(val id: Long, val examId: Long, val studentName: String, val correct: Int, val total: Int, val score: Int, val submittedAt: Long, val isGraded: Boolean = true)
data class SubmissionAnswerDetail(val number: Int, val question: String, val selectedKey: String, val selectedText: String, val correctKey: String, val correctText: String, val isCorrect: Boolean, val questionType: String = "MCQ", val maxPoints: Int = 1, val awardedPoints: Int? = null, val questionId: Long = 0)
data class SharedStudentProgress(val studentName: String, val subject: String, val examTitle: String, val status: String, val score: Int?)

class ExamDatabase(context: Context) : SQLiteOpenHelper(context, "tata_ujian.db", null, 12) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE exams (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, subject TEXT NOT NULL DEFAULT 'Umum', access_code TEXT NOT NULL UNIQUE,
            duration_minutes INTEGER NOT NULL DEFAULT 60, is_published INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL
        )""")
        createQuestionsTable(db)
        createSubmissionsTable(db)
        createAttemptsTable(db)
        createSharedSessionTables(db)
        createSharedAttemptLinks(db)
    }
    private fun createQuestionsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS questions (
            id INTEGER PRIMARY KEY AUTOINCREMENT, exam_id INTEGER NOT NULL,
            question TEXT NOT NULL, option_a TEXT NOT NULL, option_b TEXT NOT NULL,
            option_c TEXT NOT NULL, option_d TEXT NOT NULL, correct_answer TEXT NOT NULL, question_type TEXT NOT NULL DEFAULT 'MCQ', max_points INTEGER NOT NULL DEFAULT 1,
            FOREIGN KEY(exam_id) REFERENCES exams(id) ON DELETE CASCADE
        )""")
    }
    private fun createSubmissionsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS submissions (
            id INTEGER PRIMARY KEY AUTOINCREMENT, exam_id INTEGER NOT NULL, student_name TEXT NOT NULL,
            answers TEXT NOT NULL, correct_count INTEGER NOT NULL, total_questions INTEGER NOT NULL,
            score INTEGER NOT NULL, submitted_at INTEGER NOT NULL, grading_json TEXT NOT NULL DEFAULT '{}', is_graded INTEGER NOT NULL DEFAULT 1
        )""")
    }
    private fun createAttemptsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS exam_attempts (
            token TEXT PRIMARY KEY, exam_id INTEGER NOT NULL, student_name TEXT NOT NULL,
            started_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, submitted_at INTEGER, answers_json TEXT NOT NULL DEFAULT '{}', auto_submitted INTEGER NOT NULL DEFAULT 0
        )""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createQuestionsTable(db)
        if (oldVersion < 3) createSubmissionsTable(db)
        if (oldVersion < 4) createAttemptsTable(db)
        if (oldVersion < 5) db.execSQL("ALTER TABLE exams ADD COLUMN subject TEXT NOT NULL DEFAULT 'Umum'")
        if (oldVersion < 6) createSharedSessionTables(db)
        if (oldVersion < 7) createSharedAttemptLinks(db)
        if (oldVersion < 8) createSharedAttemptLinks(db)
        if (oldVersion < 9) db.execSQL("ALTER TABLE exam_attempts ADD COLUMN answers_json TEXT NOT NULL DEFAULT '{}'")
        if (oldVersion < 10) db.execSQL("ALTER TABLE exam_attempts ADD COLUMN auto_submitted INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 11) {
            db.execSQL("ALTER TABLE questions ADD COLUMN question_type TEXT NOT NULL DEFAULT 'MCQ'")
            db.execSQL("ALTER TABLE questions ADD COLUMN max_points INTEGER NOT NULL DEFAULT 1")
        }
        if (oldVersion < 12) {
            db.execSQL("ALTER TABLE submissions ADD COLUMN grading_json TEXT NOT NULL DEFAULT '{}'")
            db.execSQL("ALTER TABLE submissions ADD COLUMN is_graded INTEGER NOT NULL DEFAULT 1")
        }
    }
    private fun createSharedSessionTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS shared_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, access_code TEXT NOT NULL UNIQUE, status TEXT NOT NULL DEFAULT 'DRAFT', started_at INTEGER, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS session_assignments (id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, student_name TEXT NOT NULL, exam_id INTEGER NOT NULL, UNIQUE(session_id, student_name), FOREIGN KEY(session_id) REFERENCES shared_sessions(id) ON DELETE CASCADE, FOREIGN KEY(exam_id) REFERENCES exams(id) ON DELETE CASCADE)")
    }
    private fun createSharedAttemptLinks(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS session_attempt_links (id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, student_name TEXT NOT NULL, attempt_token TEXT NOT NULL UNIQUE, UNIQUE(session_id, student_name))")
    }
    fun startOrResumeSharedAttempt(sessionId: Long, examId: Long, studentName: String, startedAt: Long, durationMinutes: Int): Pair<String, Long> {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existing = db.rawQuery("SELECT l.attempt_token,a.exam_id,a.expires_at,a.submitted_at FROM session_attempt_links l JOIN exam_attempts a ON a.token=l.attempt_token WHERE l.session_id=? AND l.student_name=? COLLATE NOCASE", arrayOf(sessionId.toString(), studentName.trim())).use { cur ->
                if (!cur.moveToFirst()) null else arrayOf(cur.getString(0), cur.getLong(1).toString(), cur.getLong(2).toString(), if(cur.isNull(3)) "" else cur.getLong(3).toString())
            }
            if (existing != null) {
                require(existing[1].toLong() == examId) { "Penugasan mata pelajaran siswa ini telah berubah. Hubungi guru." }
                require(existing[3].isEmpty()) { "Ujian Anda sudah dikirim. Anda tidak dapat mengerjakan ulang." }
                require(System.currentTimeMillis() <= existing[2].toLong() + 30_000L) { "Waktu ujian telah habis." }
                db.setTransactionSuccessful()
                return existing[0] to startedAt
            }
            val now = System.currentTimeMillis()
            val expiresAt = startedAt + durationMinutes * 60_000L
            require(now <= expiresAt) { "Waktu ujian untuk sesi ini telah habis" }
            val token = UUID.randomUUID().toString()
            db.insertOrThrow("exam_attempts", null, ContentValues().apply {
                put("token", token); put("exam_id", examId); put("student_name", studentName.trim())
                put("started_at", startedAt); put("expires_at", expiresAt)
            })
            db.insertOrThrow("session_attempt_links", null, ContentValues().apply {
                put("session_id", sessionId); put("student_name", studentName.trim()); put("attempt_token", token)
            })
            db.setTransactionSuccessful()
            return token to startedAt
        } finally { db.endTransaction() }
    }
    data class SharedSession(val id: Long, val title: String, val accessCode: String, val status: String, val startedAt: Long?)
    data class SessionAssignment(val id: Long, val studentName: String, val examId: Long, val examTitle: String, val subject: String)
    fun createSharedSession(title: String, accessCode: String): Long {
        require(title.isNotBlank()) { "Nama sesi wajib diisi" }
        require(accessCode.matches(Regex("[A-Za-z0-9]{4,12}"))) { "Kode sesi harus 4-12 karakter" }
        return writableDatabase.insertOrThrow("shared_sessions", null, ContentValues().apply {
            put("title", title.trim()); put("access_code", accessCode.uppercase()); put("created_at", System.currentTimeMillis())
        })
    }
    fun assignStudent(sessionId: Long, studentName: String, examId: Long) {
        require(studentName.trim().length in 2..60) { "Nama siswa harus 2-60 karakter" }
        require(listExams().any { it.id == examId && it.isPublished && listQuestions(it.id).isNotEmpty() }) { "Pilih ujian yang sudah dipublikasikan dan memiliki soal" }
        val session = getSharedSession(sessionId) ?: throw IllegalArgumentException("Sesi tidak ditemukan")
        require(session.status == "DRAFT") { "Penugasan tidak dapat diubah setelah sesi dimulai" }
        val duplicate = readableDatabase.rawQuery(
            "SELECT 1 FROM session_assignments WHERE session_id=? AND student_name=? COLLATE NOCASE LIMIT 1",
            arrayOf(sessionId.toString(), studentName.trim())
        ).use { it.moveToFirst() }
        require(!duplicate) { "Nama siswa sudah terdaftar pada sesi ini. Gunakan satu nama unik untuk setiap peserta." }
        writableDatabase.insertOrThrow("session_assignments", null, ContentValues().apply {
            put("session_id", sessionId); put("student_name", studentName.trim()); put("exam_id", examId)
        })
    }
    fun listSharedSessions(): List<SharedSession> {
        val out = mutableListOf<SharedSession>()
        readableDatabase.query("shared_sessions", arrayOf("id","title","access_code","status","started_at"), null,null,null,null,"id DESC").use { c ->
            while(c.moveToNext()) out += SharedSession(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),if(c.isNull(4)) null else c.getLong(4))
        }
        return out
    }
    fun getSharedSession(id: Long): SharedSession? = listSharedSessions().firstOrNull { it.id == id }
    fun listSessionAssignments(sessionId: Long): List<SessionAssignment> {
        val out = mutableListOf<SessionAssignment>()
        readableDatabase.rawQuery("SELECT a.id,a.student_name,a.exam_id,e.title,e.subject FROM session_assignments a JOIN exams e ON e.id=a.exam_id WHERE a.session_id=? ORDER BY a.student_name COLLATE NOCASE", arrayOf(sessionId.toString())).use { c ->
            while(c.moveToNext()) out += SessionAssignment(c.getLong(0),c.getString(1),c.getLong(2),c.getString(3),c.getString(4))
        }
        return out
    }
    fun startSharedSession(sessionId: Long) {
        val available = listPublishedExams().filter { listQuestions(it.id).isNotEmpty() }
        require(available.isNotEmpty()) { "Publikasikan minimal satu ujian yang sudah memiliki soal sebelum memulai sesi." }
        val values = ContentValues().apply { put("status", "RUNNING"); put("started_at", System.currentTimeMillis()) }
        require(writableDatabase.update("shared_sessions", values, "id=? AND status='DRAFT'", arrayOf(sessionId.toString())) == 1) { "Sesi sudah dimulai atau tidak ditemukan" }
    }
    fun runningSharedSession(sessionCode: String): SharedSession? =
        listSharedSessions().firstOrNull { it.accessCode.equals(sessionCode.trim(), true) && it.status == "RUNNING" }
    fun listSharedProgress(sessionId: Long): List<SharedStudentProgress> {
        val out = mutableListOf<SharedStudentProgress>()
        val now = System.currentTimeMillis()
        readableDatabase.rawQuery("""
            SELECT t.student_name,e.subject,e.title,t.expires_at,t.submitted_at,s.score,t.auto_submitted
            FROM session_attempt_links l
            JOIN exam_attempts t ON t.token=l.attempt_token
            JOIN exams e ON e.id=t.exam_id
            LEFT JOIN submissions s ON s.exam_id=t.exam_id AND s.student_name=t.student_name COLLATE NOCASE AND s.submitted_at=t.submitted_at
            WHERE l.session_id=? ORDER BY t.student_name COLLATE NOCASE
        """.trimIndent(), arrayOf(sessionId.toString())).use { c ->
            while (c.moveToNext()) {
                val submitted = if (c.isNull(4)) null else c.getLong(4)
                val expires = if (c.isNull(3)) null else c.getLong(3)
                val autoSubmitted = c.getInt(6) == 1
                val status = when {
                    submitted != null && autoSubmitted -> "Selesai – Waktu Habis"
                    submitted != null -> "Selesai"
                    expires != null && now > expires + 30_000L -> "Waktu habis"
                    expires != null -> "Sedang mengerjakan"
                    else -> "Belum mulai"
                }
                out += SharedStudentProgress(c.getString(0), c.getString(1), c.getString(2), status,
                    if (c.isNull(5)) null else c.getInt(5))
            }
        }
        return out
    }
    fun assignedExam(sessionCode: String, studentName: String): Pair<SharedSession, ExamRecord>? {
        val session = listSharedSessions().firstOrNull { it.accessCode.equals(sessionCode.trim(), true) && it.status == "RUNNING" } ?: return null
        val assignment = listSessionAssignments(session.id).firstOrNull { it.studentName.equals(studentName.trim(), true) } ?: return null
        val exam = listExams().firstOrNull { it.id == assignment.examId && it.isPublished } ?: return null
        return session to exam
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

    private fun requireExamEditable(examId: Long) {
        val published = readableDatabase.query("exams", arrayOf("is_published"), "id=?", arrayOf(examId.toString()), null, null, null).use {
            if (!it.moveToFirst()) throw IllegalArgumentException("Ujian tidak ditemukan")
            it.getInt(0) == 1
        }
        require(!published) { "Tarik publikasi ujian terlebih dahulu sebelum mengubah soal atau data ujian." }
        val hasHistory = readableDatabase.rawQuery(
            "SELECT 1 FROM submissions WHERE exam_id=? UNION ALL SELECT 1 FROM exam_attempts WHERE exam_id=? LIMIT 1",
            arrayOf(examId.toString(), examId.toString())
        ).use { it.moveToFirst() }
        require(!hasHistory) { "Ujian sudah memiliki riwayat pengerjaan. Duplikasi ujian jika ingin mengubah soal agar laporan lama tetap akurat." }
    }
    fun updateExam(id: Long, title: String, subject: String, accessCode: String, durationMinutes: Int) {
        require(title.isNotBlank()) { "Judul ujian wajib diisi" }
        require(subject.isNotBlank()) { "Mata pelajaran wajib dipilih" }
        require(accessCode.matches(Regex("[A-Za-z0-9]{4,12}"))) { "Kode harus 4-12 karakter alfanumerik" }
        require(durationMinutes in 1..600) { "Durasi harus 1-600 menit" }
        requireExamEditable(id)
        val values = ContentValues().apply {
            put("title", title.trim()); put("subject", subject.trim()); put("access_code", accessCode.uppercase())
            put("duration_minutes", durationMinutes)
        }
        require(writableDatabase.update("exams", values, "id=?", arrayOf(id.toString())) == 1) { "Ujian tidak ditemukan" }
    }
    fun deleteExam(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val tokens = mutableListOf<String>()
            db.query("exam_attempts", arrayOf("token"), "exam_id=?", arrayOf(id.toString()), null, null, null).use { cur ->
                while (cur.moveToNext()) tokens += cur.getString(0)
            }
            tokens.forEach { token ->
                db.delete("session_attempt_links", "attempt_token=?", arrayOf(token))
            }
            db.delete("exam_attempts", "exam_id=?", arrayOf(id.toString()))
            db.delete("submissions", "exam_id=?", arrayOf(id.toString()))
            db.delete("session_assignments", "exam_id=?", arrayOf(id.toString()))
            db.delete("questions", "exam_id=?", arrayOf(id.toString()))
            require(db.delete("exams", "id=?", arrayOf(id.toString())) == 1) { "Ujian tidak ditemukan" }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun updateQuestion(id: Long, question: String, a: String, b: String, c: String, d: String, correct: String, questionType: String = "MCQ", maxPoints: Int = 1) {
        val examId = readableDatabase.query("questions", arrayOf("exam_id"), "id=?", arrayOf(id.toString()), null, null, null).use {
            if (!it.moveToFirst()) throw IllegalArgumentException("Soal tidak ditemukan")
            it.getLong(0)
        }
        requireExamEditable(examId)
        require(question.isNotBlank()) { "Pertanyaan wajib diisi" }
        require(questionType in listOf("MCQ","ESSAY")) { "Jenis soal tidak valid" }
        require(maxPoints in 1..100) { "Nilai maksimal harus 1-100" }
        if (questionType == "MCQ") {
            require(listOf(a,b,c,d).all { it.isNotBlank() }) { "Semua pilihan jawaban wajib diisi" }
            require(correct in listOf("A","B","C","D")) { "Kunci jawaban tidak valid" }
        }
        val values = ContentValues().apply {
            put("question", question.trim()); put("option_a", if(questionType=="MCQ") a.trim() else ""); put("option_b", if(questionType=="MCQ") b.trim() else "")
            put("option_c", if(questionType=="MCQ") c.trim() else ""); put("option_d", if(questionType=="MCQ") d.trim() else ""); put("correct_answer", if(questionType=="MCQ") correct else "")
            put("question_type", questionType); put("max_points", if(questionType=="MCQ") 1 else maxPoints)
        }
        require(writableDatabase.update("questions", values, "id=?", arrayOf(id.toString())) == 1) { "Soal tidak ditemukan" }
    }
    fun deleteQuestion(id: Long) {
        val examId = readableDatabase.query("questions", arrayOf("exam_id"), "id=?", arrayOf(id.toString()), null, null, null).use {
            if (!it.moveToFirst()) throw IllegalArgumentException("Soal tidak ditemukan")
            it.getLong(0)
        }
        requireExamEditable(examId)
        require(writableDatabase.delete("questions", "id=?", arrayOf(id.toString())) == 1) { "Soal tidak ditemukan" }
    }
    fun endSharedSession(sessionId: Long, cancelled: Boolean = false) {
        val status = if (cancelled) "CANCELLED" else "ENDED"
        val updated = writableDatabase.update("shared_sessions", ContentValues().apply { put("status", status) },
            "id=? AND status IN ('DRAFT','RUNNING')", arrayOf(sessionId.toString()))
        require(updated == 1) { "Sesi sudah ditutup atau tidak ditemukan" }
    }
    fun startOrResumeDirectAttempt(examId: Long, studentName: String, durationMinutes: Int, resumeToken: String? = null): Triple<String, Long, Long> {
        val db = writableDatabase
        if (!resumeToken.isNullOrBlank()) {
            val existing = db.rawQuery(
                "SELECT token,started_at,expires_at,submitted_at FROM exam_attempts WHERE token=? AND exam_id=? AND student_name=? COLLATE NOCASE LIMIT 1",
                arrayOf(resumeToken, examId.toString(), studentName.trim())
            ).use { cur ->
                if (!cur.moveToFirst()) null else arrayOf(cur.getString(0),cur.getLong(1).toString(),cur.getLong(2).toString(),if(cur.isNull(3)) "" else "submitted")
            } ?: throw IllegalArgumentException("Sesi pemulihan tidak ditemukan. Mulai ujian baru atau hubungi guru.")
            require(existing[3].isEmpty()) { "Ujian ini sudah dikirim dan tidak dapat dilanjutkan." }
            val expiresAt = existing[2].toLong()
            require(System.currentTimeMillis() <= expiresAt + 30_000L) { "Waktu ujian sebelumnya sudah habis. Ujian tidak dapat dilanjutkan." }
            return Triple(existing[0], existing[1].toLong(), expiresAt)
        }
        val now = System.currentTimeMillis()
        val expiresAt = now + durationMinutes * 60_000L
        val token = UUID.randomUUID().toString()
        db.insertOrThrow("exam_attempts", null, ContentValues().apply {
            put("token", token); put("exam_id", examId); put("student_name", studentName.trim())
            put("started_at", now); put("expires_at", expiresAt)
        })
        return Triple(token, now, expiresAt)
    }

    fun createQuestion(examId: Long, question: String, a: String, b: String, c: String, d: String, correct: String, questionType: String = "MCQ", maxPoints: Int = 1): Long {
        requireExamEditable(examId)
        require(question.isNotBlank()) { "Pertanyaan wajib diisi" }
        require(questionType in listOf("MCQ","ESSAY")) { "Jenis soal tidak valid" }
        require(maxPoints in 1..100) { "Nilai maksimal harus 1-100" }
        if (questionType == "MCQ") {
            require(listOf(a,b,c,d).all { it.isNotBlank() }) { "Semua pilihan jawaban wajib diisi" }
            require(correct in listOf("A","B","C","D")) { "Kunci jawaban tidak valid" }
        }
        val values = ContentValues().apply {
            put("exam_id", examId); put("question", question.trim())
            put("option_a", if(questionType=="MCQ") a.trim() else ""); put("option_b", if(questionType=="MCQ") b.trim() else "")
            put("option_c", if(questionType=="MCQ") c.trim() else ""); put("option_d", if(questionType=="MCQ") d.trim() else "")
            put("correct_answer", if(questionType=="MCQ") correct else "")
            put("question_type", questionType); put("max_points", if(questionType=="MCQ") 1 else maxPoints)
        }
        return writableDatabase.insertOrThrow("questions", null, values)
    }
    fun listQuestions(examId: Long): List<QuestionRecord> {
        val result = mutableListOf<QuestionRecord>()
        readableDatabase.query("questions", arrayOf("id","exam_id","question","option_a","option_b","option_c","option_d","correct_answer","question_type","max_points"),
            "exam_id = ?", arrayOf(examId.toString()), null, null, "id ASC").use { c ->
            while (c.moveToNext()) result += QuestionRecord(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getString(7),c.getString(8),c.getInt(9))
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
    fun startAttemptAt(examId: Long, studentName: String, startedAt: Long, durationMinutes: Int): Pair<String, Long> {
        val now = System.currentTimeMillis()
        val expiresAt = startedAt + durationMinutes * 60_000L
        require(now <= expiresAt) { "Waktu ujian untuk sesi ini telah habis" }
        val token = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("token", token); put("exam_id", examId); put("student_name", studentName.trim())
            put("started_at", startedAt); put("expires_at", expiresAt)
        }
        writableDatabase.insertOrThrow("exam_attempts", null, values)
        return token to startedAt
    }
    fun saveAttemptAnswers(token: String, examId: Long, studentName: String, answers: JSONObject) {
        val values = ContentValues().apply { put("answers_json", answers.toString()) }
        val updated = writableDatabase.update("exam_attempts", values,
            "token=? AND exam_id=? AND student_name=? COLLATE NOCASE AND submitted_at IS NULL AND expires_at>=?",
            arrayOf(token, examId.toString(), studentName.trim(), (System.currentTimeMillis()-30_000L).toString()))
        require(updated == 1) { "Sesi tidak aktif atau waktu ujian telah habis" }
    }
    fun loadAttemptAnswers(token: String, examId: Long, studentName: String): JSONObject =
        readableDatabase.query("exam_attempts", arrayOf("answers_json"),
            "token=? AND exam_id=? AND student_name=? COLLATE NOCASE AND submitted_at IS NULL",
            arrayOf(token, examId.toString(), studentName.trim()), null, null, null).use { c ->
            if (!c.moveToFirst()) JSONObject() else JSONObject(c.getString(0) ?: "{}")
        }
    fun submitAnswers(token: String, examId: Long, studentName: String, answers: JSONObject, autoSubmitted: Boolean = false): SubmissionResult {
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
            if (autoSubmitted) require(System.currentTimeMillis() >= attempt.third.first - 2_000L) { "Pengiriman otomatis hanya dapat dilakukan saat waktu habis" }
            val questions = listQuestions(examId)
            require(questions.isNotEmpty()) { "Ujian belum memiliki soal" }
            var correct = 0
            var objectivePoints = 0
            questions.filter { it.questionType == "MCQ" }.forEach { q ->
                if (answers.optString(q.id.toString()).uppercase() == q.correctAnswer) { correct++; objectivePoints += q.maxPoints }
            }
            val totalPoints = questions.sumOf { it.maxPoints }.coerceAtLeast(1)
            val hasEssay = questions.any { it.questionType == "ESSAY" }
            val score = (objectivePoints * 100) / totalPoints
            val now = System.currentTimeMillis()
            val values = ContentValues().apply {
                put("exam_id", examId); put("student_name", studentName.trim()); put("answers", answers.toString())
                put("correct_count", correct); put("total_questions", questions.size); put("score", score); put("submitted_at", now)
                put("grading_json", "{}"); put("is_graded", if (hasEssay) 0 else 1)
            }
            val id = db.insertOrThrow("submissions", null, values)
            val update = ContentValues().apply { put("submitted_at", now); put("auto_submitted", if (autoSubmitted) 1 else 0) }
            require(db.update("exam_attempts", update, "token = ? AND submitted_at IS NULL", arrayOf(token)) == 1) { "Sesi sudah ditutup" }
            db.setTransactionSuccessful()
            return SubmissionResult(id, score, correct, questions.size)
        } finally { db.endTransaction() }
    }
    fun listSubmissions(examId: Long): List<SubmissionRecord> {
        val result = mutableListOf<SubmissionRecord>()
        readableDatabase.query("submissions",
            arrayOf("id","exam_id","student_name","correct_count","total_questions","score","submitted_at","is_graded"),
            "exam_id = ?", arrayOf(examId.toString()), null, null, "submitted_at DESC").use { c ->
            while (c.moveToNext()) result += SubmissionRecord(
                c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getLong(6), c.getInt(7)==1
            )
        }
        return result
    }
    fun gradeEssay(submissionId: Long, questionId: Long, awardedPoints: Int) {
        val db = writableDatabase
        val submission = db.query("submissions", arrayOf("exam_id","answers","grading_json"), "id=?", arrayOf(submissionId.toString()), null, null, null).use { cur ->
            if (!cur.moveToFirst()) throw IllegalArgumentException("Hasil ujian tidak ditemukan")
            Triple(cur.getLong(0), JSONObject(cur.getString(1)), JSONObject(cur.getString(2) ?: "{}"))
        }
        val question = listQuestions(submission.first).firstOrNull { it.id == questionId && it.questionType == "ESSAY" }
            ?: throw IllegalArgumentException("Soal esai tidak ditemukan")
        require(awardedPoints in 0..question.maxPoints) { "Nilai harus 0 sampai " + question.maxPoints }
        val grades = submission.third.put(questionId.toString(), awardedPoints)
        val questions = listQuestions(submission.first)
        val essayQuestions = questions.filter { it.questionType == "ESSAY" }
        val fullyGraded = essayQuestions.all { grades.has(it.id.toString()) }
        var earned = 0
        questions.forEach { q ->
            if (q.questionType == "MCQ") {
                if (submission.second.optString(q.id.toString()).uppercase() == q.correctAnswer) earned += q.maxPoints
            } else if (grades.has(q.id.toString())) earned += grades.optInt(q.id.toString())
        }
        val totalPoints = questions.sumOf { it.maxPoints }.coerceAtLeast(1)
        val score = (earned * 100) / totalPoints
        val correct = questions.count { it.questionType == "MCQ" && submission.second.optString(it.id.toString()).uppercase() == it.correctAnswer }
        db.update("submissions", ContentValues().apply {
            put("grading_json", grades.toString()); put("is_graded", if (fullyGraded) 1 else 0)
            put("score", score); put("correct_count", correct)
        }, "id=?", arrayOf(submissionId.toString()))
    }
    fun submissionDetails(submissionId: Long): List<SubmissionAnswerDetail> {
        val submissionAnswers = readableDatabase.query("submissions", arrayOf("exam_id", "answers", "grading_json"),
            "id = ?", arrayOf(submissionId.toString()), null, null, null).use { cur ->
            if (!cur.moveToFirst()) return emptyList()
            Triple(cur.getLong(0), JSONObject(cur.getString(1)), JSONObject(cur.getString(2) ?: "{}"))
        }
        return listQuestions(submissionAnswers.first).mapIndexed { index, q ->
            val selected = submissionAnswers.second.optString(q.id.toString(), "")
            if (q.questionType == "ESSAY") {
                SubmissionAnswerDetail(index + 1, q.question, "", selected.ifBlank { "Tidak dijawab" }, "", "", false,
                    "ESSAY", q.maxPoints, if (submissionAnswers.third.has(q.id.toString())) submissionAnswers.third.optInt(q.id.toString()) else null, q.id)
            } else {
                val selectedText = when (selected.uppercase()) { "A" -> q.optionA; "B" -> q.optionB; "C" -> q.optionC; "D" -> q.optionD; else -> "Tidak dijawab" }
                val correctText = when (q.correctAnswer) { "A" -> q.optionA; "B" -> q.optionB; "C" -> q.optionC; else -> q.optionD }
                SubmissionAnswerDetail(index + 1, q.question, selected, selectedText, q.correctAnswer, correctText,
                    selected.uppercase() == q.correctAnswer, "MCQ", q.maxPoints, if(selected.uppercase()==q.correctAnswer) q.maxPoints else 0, q.id)
            }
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
