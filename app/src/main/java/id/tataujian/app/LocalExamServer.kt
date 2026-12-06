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
            database.listPublishedExams().forEach { exam ->
                exams.put(JSONObject().apply {
                    put("id", exam.id)
                    put("title", exam.title)
                    put("durationMinutes", exam.durationMinutes)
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
            header{background:#173f75;color:white;padding:26px 20px}main{max-width:680px;margin:24px auto;padding:0 16px}
            .card{background:white;border-radius:16px;padding:22px;margin-bottom:14px;box-shadow:0 5px 24px #10204012}
            .tag{display:inline-block;background:#e7f6ed;color:#167442;padding:7px 12px;border-radius:20px;font-size:13px}
            .exam{border:1px solid #e3e9f2;border-radius:12px;padding:15px;margin-top:12px}
            h1{margin:0 0 5px}h2{margin-top:18px}button{background:#173f75;color:#fff;border:0;border-radius:9px;padding:12px 16px;font-weight:bold}
            .muted{color:#68778d;font-size:14px}
            </style></head><body><header><h1>Tata Ujian</h1><div>Portal ujian sekolah</div></header>
            <main><section class="card"><span class="tag">Server terhubung</span><h2>Daftar ujian</h2>
            <p class="muted">Pilih ujian yang diumumkan oleh pengawas.</p><div id="exams">Memuat daftar ujian...</div></section></main>
            <script>
            fetch('/api/exams').then(r=>r.json()).then(items=>{
              const root=document.getElementById('exams');
              if(!items.length){root.innerHTML='<p>Belum ada ujian yang dipublikasikan.</p>';return;}
              root.innerHTML=items.map(x=>'<div class="exam"><strong>'+escapeText(x.title)+'</strong><p class="muted">Durasi '+x.durationMinutes+' menit</p><button disabled>Masuk ujian (segera tersedia)</button></div>').join('');
            }).catch(()=>{document.getElementById('exams').textContent='Gagal memuat ujian. Muat ulang halaman.'});
            function escapeText(s){return String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
            </script></body></html>
        """.trimIndent()
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
    }
}
