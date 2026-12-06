package id.tataujian.app

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject

class LocalExamServer(context: Context) : NanoHTTPD(8080) {
    private val database = ExamDatabase(context.applicationContext)

    override fun serve(session: IHTTPSession): Response {
        if (session.uri == "/api/exams" && session.method == Method.GET) {
            val exams = JSONArray()
            database.listExams().forEach { exam ->
                exams.put(JSONObject().apply {
                    put("id", exam.id)
                    put("title", exam.title)
                    put("durationMinutes", exam.durationMinutes)
                    put("published", exam.isPublished)
                })
            }
            return newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", exams.toString())
        }
        if (session.uri == "/health") {
            return newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", "{\"status\":\"ok\",\"app\":\"Tata Ujian\"}")
        }
        val html = """
            <!doctype html><html lang="id"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Tata Ujian</title><style>
            *{box-sizing:border-box}body{margin:0;background:#f3f6fb;color:#17243a;font-family:Arial,sans-serif}
            header{background:#173f75;color:white;padding:26px 20px}main{max-width:620px;margin:24px auto;padding:0 16px}
            .card{background:white;border-radius:16px;padding:22px;box-shadow:0 5px 24px #10204012}
            .tag{display:inline-block;background:#e7f6ed;color:#167442;padding:7px 12px;border-radius:20px;font-size:13px}
            </style></head><body><header><h1>Tata Ujian</h1><div>Portal ujian sekolah</div></header>
            <main><section class="card"><span class="tag">Server terhubung</span><h2>Selamat datang</h2>
            <p>Server Tata Ujian berhasil diakses melalui jaringan lokal.</p>
            <p>Halaman login peserta dan daftar ujian akan ditambahkan pada tahap berikutnya.</p></section></main></body></html>
        """.trimIndent()
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
    }
}
