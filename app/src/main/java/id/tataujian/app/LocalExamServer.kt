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
                    put("id", exam.id); put("title", exam.title); put("subject", exam.subject); put("durationMinutes", exam.durationMinutes)
                })
            }
            return json(Response.Status.OK, exams)
        }
        if (session.uri == "/api/start" && session.method == Method.POST) {
            return try {
                val body = readBody(session)
                val examId = body.optLong("examId")
                val name = body.optString("name").trim()
                val code = body.optString("code").trim()
                require(name.length in 2..60) { "Nama peserta harus 2-60 karakter" }
                val exam = database.publishedExam(examId, code) ?: throw IllegalArgumentException("Kode ujian salah atau ujian tidak tersedia")
                val questions = database.listQuestions(exam.id)
                require(questions.isNotEmpty()) { "Ujian belum memiliki soal" }
                val attempt = database.startAttempt(exam.id, name, exam.durationMinutes)
                val items = JSONArray()
                questions.forEach { q ->
                    items.put(JSONObject().apply {
                        put("id", q.id); put("question", q.question)
                        put("options", JSONArray().put(q.optionA).put(q.optionB).put(q.optionC).put(q.optionD))
                    })
                }
                json(Response.Status.OK, JSONObject().put("examId", exam.id).put("title", exam.title)
                    .put("durationMinutes", exam.durationMinutes).put("attemptToken", attempt.first).put("startedAt", attempt.second).put("serverNow", System.currentTimeMillis()).put("questions", items))
            } catch (e: Exception) {
                json(Response.Status.BAD_REQUEST, JSONObject().put("error", e.message ?: "Tidak dapat memulai ujian"))
            }
        }
        if (session.uri == "/api/session-start" && session.method == Method.POST) {
            return try {
                val body = readBody(session)
                val name = body.optString("name").trim()
                val sessionCode = body.optString("sessionCode").trim()
                require(name.length in 2..60) { "Nama peserta harus 2-60 karakter" }
                val assigned = database.assignedExam(sessionCode, name)
                    ?: throw IllegalArgumentException("Sesi belum dimulai, nama belum ditugaskan, atau kode sesi salah")
                val sharedSession = assigned.first
                val exam = assigned.second
                val startedAt = sharedSession.startedAt ?: throw IllegalArgumentException("Waktu mulai sesi belum tersedia")
                val questions = database.listQuestions(exam.id)
                require(questions.isNotEmpty()) { "Ujian belum memiliki soal" }
                val attempt = database.startOrResumeSharedAttempt(sharedSession.id, exam.id, name, startedAt, exam.durationMinutes)
                val items = JSONArray()
                questions.forEach { q ->
                    items.put(JSONObject().apply {
                        put("id", q.id); put("question", q.question)
                        put("options", JSONArray().put(q.optionA).put(q.optionB).put(q.optionC).put(q.optionD))
                    })
                }
                json(Response.Status.OK, JSONObject().put("examId", exam.id).put("title", exam.title)
                    .put("subject", exam.subject).put("durationMinutes", exam.durationMinutes)
                    .put("attemptToken", attempt.first).put("startedAt", attempt.second).put("serverNow", System.currentTimeMillis()).put("questions", items))
            } catch (e: Exception) {
                json(Response.Status.BAD_REQUEST, JSONObject().put("error", e.message ?: "Tidak dapat masuk sesi bersama"))
            }
        }
        if (session.uri == "/api/submit" && session.method == Method.POST) {
            return try {
                val body = readBody(session)
                val examId = body.optLong("examId")
                val name = body.optString("name").trim()
                val token = body.optString("attemptToken").trim()
                require(name.length in 2..60) { "Nama peserta tidak valid" }
                require(token.length == 36) { "Token sesi tidak valid" }
                val answers = body.optJSONObject("answers") ?: JSONObject()
                val result = database.submitAnswers(token, examId, name, answers)
                json(Response.Status.OK, JSONObject().put("submissionId", result.id).put("score", result.score)
                    .put("correct", result.correct).put("total", result.total))
            } catch (e: Exception) {
                json(Response.Status.BAD_REQUEST, JSONObject().put("error", e.message ?: "Jawaban gagal dikirim"))
            }
        }
        if (session.uri == "/health") {
            return newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", "{\"status\":\"ok\",\"app\":\"Tata Ujian\"}")
        }
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", participantPage())
    }

    private fun readBody(session: IHTTPSession): JSONObject {
        val files = HashMap<String, String>()
        session.parseBody(files)
        return JSONObject(files["postData"] ?: "{}")
    }
    private fun json(status: Response.Status, value: JSONObject): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", value.toString())
    private fun json(status: Response.Status, value: JSONArray): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", value.toString())

    private fun participantPage(): String = """
        <!doctype html><html lang="id"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>Tata Ujian</title><style>
        *{box-sizing:border-box}body{margin:0;background:#f3f6fb;color:#17243a;font-family:Arial,sans-serif}
        header{background:#173f75;color:white;padding:24px 20px}main{max-width:760px;margin:22px auto;padding:0 14px}
        .card{background:white;border-radius:16px;padding:20px;margin-bottom:14px;box-shadow:0 5px 24px #10204012}
        input{width:100%;padding:13px;border:1px solid #ccd6e4;border-radius:9px;margin:7px 0 12px;font-size:16px}
        button{background:#173f75;color:white;border:0;border-radius:9px;padding:13px 17px;font-weight:bold;font-size:15px;cursor:pointer}
        button:disabled{opacity:.5}.muted{color:#68778d;font-size:14px}.exam{border:1px solid #e3e9f2;border-radius:12px;padding:15px;margin-top:12px}
        .question{border-bottom:1px solid #e8edf4;padding:16px 0}.option{display:block;padding:10px;margin:7px 0;background:#f5f7fb;border-radius:8px}
        .option input{width:auto;margin:0 8px 0 0}.timer{position:sticky;top:0;background:#fff3d8;color:#805500;padding:12px;border-radius:10px;font-weight:bold}
        </style></head><body><header><h1>Tata Ujian</h1><div>Portal ujian peserta</div></header>
        <main><section class="card" id="sessionCard"><h2>Ujian bersama</h2><p class="muted">Masuk menggunakan nama yang telah didaftarkan guru dan kode sesi bersama.</p>
        <label>Nama siswa</label><input id="sessionStudentName" maxlength="60" placeholder="Nama lengkap sesuai daftar guru">
        <label>Kode sesi</label><input id="sessionCode" maxlength="12" placeholder="Kode sesi dari guru">
        <button onclick="startSessionExam()">Masuk sesi bersama</button><p class="muted" id="sessionError"></p></section>
        <section class="card" id="listCard"><h2>Daftar ujian</h2><p class="muted">Pilih ujian, masukkan nama dan kode dari pengawas.</p><div id="exams">Memuat ujian...</div></section>
        <section class="card" id="loginCard" hidden><button onclick="showList()">← Kembali</button><h2 id="loginTitle">Masuk ujian</h2>
        <label>Nama siswa / murid</label><input id="studentName" maxlength="60" placeholder="Masukkan nama lengkap siswa">
        <label>Kode ujian</label><input id="accessCode" maxlength="12" placeholder="Kode dari pengawas">
        <button onclick="startExam()">Mulai ujian</button><p class="muted" id="loginError"></p></section>
        <section class="card" id="examCard" hidden><div class="timer" id="timer">Sisa waktu: --:--</div><h2 id="examTitle"></h2>
        <div id="questions"></div><button onclick="submitExam()">Kirim jawaban</button><p class="muted">Pastikan jawaban sudah benar sebelum dikirim.</p></section>
        <section class="card" id="resultCard" hidden><h2>Ujian selesai</h2><div id="result"></div></section></main>
        <script>
        let selected=null,exam=null,seconds=0,timerId=null,submitted=false;
        const $=id=>document.getElementById(id);
        fetch('/api/exams').then(r=>r.json()).then(items=>{
          $('exams').innerHTML=items.length?items.map(x=>'<div class="exam"><strong>'+esc(x.title)+'</strong><p class="muted">'+esc(x.subject)+' • Durasi '+x.durationMinutes+' menit</p><button onclick="choose('+x.id+',\''+escAttr(x.title)+'\')">Masuk ujian</button></div>').join(''):'<p>Belum ada ujian yang dipublikasikan.</p>';
        }).catch(()=>$('exams').textContent='Gagal memuat daftar ujian.');
        function esc(s){return String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
        function escAttr(s){return String(s).replace(/\\/g,'\\\\').replace(/'/g,"\\'");}
        function choose(id,title){selected=id;$('loginTitle').textContent=title;$('listCard').hidden=true;$('loginCard').hidden=false;}
        function showList(){$('loginCard').hidden=true;$('listCard').hidden=false;}
        async function startExam(){
          $('loginError').textContent='';const name=$('studentName').value.trim(),code=$('accessCode').value.trim();
          try{const r=await fetch('/api/start',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({examId:selected,name,code})});const data=await r.json();if(!r.ok)throw Error(data.error||'Gagal masuk');
            exam={...data,name,code};$('loginCard').hidden=true;$('examCard').hidden=false;$('examTitle').textContent=data.subject+' • '+data.title;
            $('questions').innerHTML=data.questions.map((q,i)=>'<div class="question"><strong>'+ (i+1)+'. '+esc(q.question)+'</strong>'+q.options.map((o,j)=>'<label class="option"><input type="radio" name="q'+q.id+'" value="'+String.fromCharCode(65+j)+'"> '+String.fromCharCode(65+j)+'. '+esc(o)+'</label>').join('')+'</div>').join('');
            seconds=data.durationMinutes*60;updateTimer();timerId=setInterval(()=>{seconds--;updateTimer();if(seconds<=0)submitExam();},1000);
          }catch(e){$('loginError').textContent=e.message;}
        }
        async function startSessionExam(){
          $('sessionError').textContent='';
          const name=$('sessionStudentName').value.trim(),sessionCode=$('sessionCode').value.trim();
          try{
            const r=await fetch('/api/session-start',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({name,sessionCode})});
            const data=await r.json();if(!r.ok)throw Error(data.error||'Gagal masuk sesi');
            exam={...data,name};$('sessionCard').hidden=true;$('listCard').hidden=true;$('examCard').hidden=false;
            $('examTitle').textContent=data.subject+' • '+data.title;
            $('questions').innerHTML=data.questions.map((q,i)=>'<div class="question"><strong>'+(i+1)+'. '+esc(q.question)+'</strong>'+q.options.map((o,j)=>'<label class="option"><input type="radio" name="q'+q.id+'" value="'+String.fromCharCode(65+j)+'"> '+String.fromCharCode(65+j)+'. '+esc(o)+'</label>').join('')+'</div>').join('');
            const clockOffset=data.serverNow-Date.now();seconds=Math.max(0,Math.ceil((data.startedAt+data.durationMinutes*60000-(Date.now()+clockOffset))/1000));updateTimer();
            timerId=setInterval(()=>{seconds--;updateTimer();if(seconds<=0)submitExam();},1000);
          }catch(e){$('sessionError').textContent=e.message;}
        }
        function updateTimer(){const m=Math.floor(seconds/60),s=seconds%60;$('timer').textContent='Sisa waktu: '+String(m).padStart(2,'0')+':'+String(s).padStart(2,'0');if(seconds<=60)$('timer').style.background='#ffe1e1';}
        async function submitExam(){
          if(!exam||submitted)return;submitted=true;clearInterval(timerId);
          const answers={};exam.questions.forEach(q=>{const a=document.querySelector('input[name="q'+q.id+'"]:checked');if(a)answers[q.id]=a.value;});
          try{const r=await fetch('/api/submit',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({examId:exam.examId,name:exam.name,attemptToken:exam.attemptToken,answers})});const data=await r.json();if(!r.ok)throw Error(data.error||'Pengiriman gagal');
            $('examCard').hidden=true;$('resultCard').hidden=false;$('result').innerHTML='<h2>Nilai: '+data.score+'</h2><p>Jawaban benar: '+data.correct+' dari '+data.total+' soal.</p><p class="muted">Jawaban berhasil disimpan di perangkat pengawas.</p>';
          }catch(e){submitted=false;$('timer').textContent=e.message;}
        }
        </script></body></html>
    """.trimIndent()
}
