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
                val resumeToken = body.optString("resumeToken").trim().takeIf { it.isNotBlank() }
                require(name.length in 2..60) { "Nama peserta harus 2-60 karakter" }
                val exam = database.publishedExam(examId, code) ?: throw IllegalArgumentException("Kode ujian salah atau ujian tidak tersedia")
                val questions = database.listQuestions(exam.id)
                require(questions.isNotEmpty()) { "Ujian belum memiliki soal" }
                val attempt = database.startOrResumeDirectAttempt(exam.id, name, exam.durationMinutes, resumeToken)
                val items = JSONArray()
                questions.forEach { q ->
                    items.put(JSONObject().apply {
                        put("id", q.id); put("question", q.question); put("type", q.questionType); put("maxPoints", q.maxPoints)
                        put("options", JSONArray().put(q.optionA).put(q.optionB).put(q.optionC).put(q.optionD))
                    })
                }
                json(Response.Status.OK, JSONObject().put("examId", exam.id).put("title", exam.title)
                    .put("durationMinutes", exam.durationMinutes).put("attemptToken", attempt.first).put("startedAt", attempt.second).put("expiresAt", attempt.third).put("serverNow", System.currentTimeMillis()).put("savedAnswers", database.loadAttemptAnswers(attempt.first, exam.id, name)).put("questions", items))
            } catch (e: Exception) {
                json(Response.Status.BAD_REQUEST, JSONObject().put("error", e.message ?: "Tidak dapat memulai ujian"))
            }
        }
        if (session.uri == "/api/session-exams" && session.method == Method.GET) {
            return try {
                val code = session.parameters["code"]?.firstOrNull().orEmpty()
                val shared = database.runningSharedSession(code) ?: throw IllegalArgumentException("Kode sesi salah atau sesi belum dimulai")
                val exams = JSONArray()
                database.listPublishedExams().filter { database.listQuestions(it.id).isNotEmpty() }.forEach { exam ->
                    exams.put(JSONObject().apply {
                        put("id", exam.id); put("title", exam.title); put("subject", exam.subject)
                        put("durationMinutes", exam.durationMinutes)
                    })
                }
                json(Response.Status.OK, JSONObject().put("sessionTitle", shared.title).put("exams", exams))
            } catch (e: Exception) {
                json(Response.Status.BAD_REQUEST, JSONObject().put("error", e.message ?: "Tidak dapat memuat pilihan ujian"))
            }
        }
        if (session.uri == "/api/session-start" && session.method == Method.POST) {
            return try {
                val body = readBody(session)
                val name = body.optString("name").trim()
                val sessionCode = body.optString("sessionCode").trim()
                val examId = body.optLong("examId")
                require(name.length in 2..60) { "Nama peserta harus 2-60 karakter" }
                val sharedSession = database.runningSharedSession(sessionCode)
                    ?: throw IllegalArgumentException("Kode sesi salah atau sesi belum dimulai")
                val exam = database.listPublishedExams().firstOrNull { it.id == examId }
                    ?: throw IllegalArgumentException("Mata pelajaran tidak tersedia dalam sesi ini")
                require(database.listQuestions(exam.id).isNotEmpty()) { "Ujian belum memiliki soal" }
                val startedAt = sharedSession.startedAt ?: throw IllegalArgumentException("Waktu mulai sesi belum tersedia")
                val questions = database.listQuestions(exam.id)
                require(questions.isNotEmpty()) { "Ujian belum memiliki soal" }
                val attempt = database.startOrResumeSharedAttempt(sharedSession.id, exam.id, name, startedAt, exam.durationMinutes)
                val items = JSONArray()
                questions.forEach { q ->
                    items.put(JSONObject().apply {
                        put("id", q.id); put("question", q.question); put("type", q.questionType); put("maxPoints", q.maxPoints)
                        put("options", JSONArray().put(q.optionA).put(q.optionB).put(q.optionC).put(q.optionD))
                    })
                }
                json(Response.Status.OK, JSONObject().put("examId", exam.id).put("title", exam.title)
                    .put("subject", exam.subject).put("durationMinutes", exam.durationMinutes)
                    .put("attemptToken", attempt.first).put("startedAt", attempt.second).put("serverNow", System.currentTimeMillis()).put("savedAnswers", database.loadAttemptAnswers(attempt.first, exam.id, name)).put("questions", items))
            } catch (e: Exception) {
                json(Response.Status.BAD_REQUEST, JSONObject().put("error", e.message ?: "Tidak dapat masuk sesi bersama"))
            }
        }
        if (session.uri == "/api/save-answer" && session.method == Method.POST) {
            return try {
                val body = readBody(session)
                val examId = body.optLong("examId")
                val name = body.optString("name").trim()
                val token = body.optString("attemptToken").trim()
                require(token.length == 36) { "Token sesi tidak valid" }
                database.saveAttemptAnswers(token, examId, name, body.optJSONObject("answers") ?: JSONObject())
                json(Response.Status.OK, JSONObject().put("saved", true).put("savedAt", System.currentTimeMillis()))
            } catch (e: Exception) {
                json(Response.Status.BAD_REQUEST, JSONObject().put("error", e.message ?: "Jawaban gagal disimpan"))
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
                val result = database.submitAnswers(token, examId, name, answers, body.optBoolean("autoSubmit", false))
                val review = JSONArray()
                database.listQuestions(examId).forEach { q ->
                    val selected = answers.optString(q.id.toString(), "")
                    val correctText = when (q.correctAnswer) { "A" -> q.optionA; "B" -> q.optionB; "C" -> q.optionC; "D" -> q.optionD; else -> "" }
                    review.put(JSONObject().apply {
                        put("question", q.question); put("type", q.questionType); put("maxPoints", q.maxPoints)
                        put("options", JSONArray().put(q.optionA).put(q.optionB).put(q.optionC).put(q.optionD))
                        put("selected", if(q.questionType=="MCQ") selected.uppercase() else selected)
                        put("correct", q.correctAnswer); put("correctText", correctText)
                    })
                }
                val examRecord = database.listExams().firstOrNull { it.id == examId }
                json(Response.Status.OK, JSONObject().put("submissionId", result.id).put("score", result.score)
                    .put("correct", result.correct).put("total", result.total).put("graded", !database.listSubmissions(examId).firstOrNull { it.id == result.id }?.isGraded.let { it == false })
                    .put("examTitle", examRecord?.title ?: "Ujian").put("subject", examRecord?.subject ?: "")
                    .put("review", review))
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
        header{background:linear-gradient(135deg,#173f75,#2463a5);color:white;padding:25px 18px}
        header h1{margin:0 0 6px;font-size:25px}header p{margin:0;color:#dce9f8}
        main{max-width:760px;margin:22px auto;padding:0 14px 32px}.card{background:white;border-radius:16px;padding:20px;margin-bottom:14px;box-shadow:0 5px 24px #10204012}
        h2{font-size:20px;margin:0 0 10px}.muted{color:#68778d;font-size:14px;line-height:1.5}
        input{width:100%;padding:13px;border:1px solid #ccd6e4;border-radius:9px;margin:7px 0 14px;font-size:16px}
        button{background:#173f75;color:white;border:0;border-radius:10px;padding:13px 17px;font-weight:bold;font-size:15px;cursor:pointer}
        button:disabled{opacity:.5}.secondary{background:#eaf0f8;color:#173f75}.full{width:100%}
        .mode{display:flex;gap:12px;flex-wrap:wrap;margin-top:18px}.mode button{flex:1;min-width:210px;text-align:left;padding:18px;background:white;color:#173f75;border:1px solid #d8e2ef;box-shadow:0 4px 14px #1020400b}
        .mode strong{display:block;font-size:17px;margin-bottom:7px}.mode span{display:block;font-size:13px;color:#68778d;font-weight:normal;line-height:1.4}
        .exam{border:1px solid #e3e9f2;border-radius:12px;padding:15px;margin-top:12px}
        .question{border-bottom:1px solid #e8edf4;padding:16px 0;scroll-margin-top:72px}.navigator{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:7px;margin:12px 0 18px}.navq{padding:10px 4px;background:#edf1f7;color:#33445c}.navq.done{background:#dff4e7;color:#176b43}.navq.current{outline:3px solid #2463a5}.saveState{font-size:12px;color:#68778d;margin:8px 0}.option{display:block;padding:11px;margin:7px 0;background:#f5f7fb;border-radius:8px;line-height:1.4}
        .option input{width:auto;margin:0 8px 0 0}.timer{position:sticky;top:8px;z-index:2;background:#fff3d8;color:#805500;padding:12px;border-radius:10px;font-weight:bold}
        .correct{border-left:4px solid #16834a;padding:10px;background:#effaf3;border-radius:8px;margin:10px 0}
        .wrong{border-left:4px solid #c43c3c;padding:10px;background:#fff1f1;border-radius:8px;margin:10px 0}
        [hidden]{display:none!important}
        </style></head><body><header><h1>Tata Ujian</h1><p>Portal peserta ujian</p></header>
        <main>
        <section class="card" id="modeCard"><h2>Selamat datang</h2><p class="muted">Silakan pilih jenis ujian yang diarahkan oleh guru.</p>
          <div class="mode">
            <button onclick="openMode('direct')"><strong>📝 Ujian Langsung</strong><span>Mengerjakan ujian yang dipublikasikan guru menggunakan kode ujian.</span></button>
            <button onclick="openMode('shared')"><strong>👥 Ujian Bersama</strong><span>Mengerjakan ujian kelompok sesuai mata pelajaran yang ditugaskan guru.</span></button>
          </div>
        </section>
        <section class="card" id="directCard" hidden><button class="secondary" onclick="backHome()">← Menu utama</button><h2 style="margin-top:16px">Ujian Langsung</h2><p class="muted">Pilih ujian yang diberikan guru.</p><div id="exams">Memuat daftar ujian...</div></section>
        <section class="card" id="sharedCard" hidden><button class="secondary" onclick="backHome()">← Menu utama</button><h2 style="margin-top:16px">Ujian Bersama</h2><p class="muted">Masukkan nama sendiri dan kode sesi dari guru. Setelah itu pilih satu mata pelajaran.</p>
          <label>Nama siswa</label><input id="sessionStudentName" maxlength="60" placeholder="Masukkan nama lengkap">
          <label>Kode sesi</label><input id="sessionCode" maxlength="12" placeholder="Kode sesi dari guru">
          <button class="full" onclick="loadSharedChoices()">Lihat Mata Pelajaran</button><p class="muted" id="sessionError"></p>
          <div id="sharedChoices"></div>
        </section>
        <section class="card" id="loginCard" hidden><button class="secondary" onclick="backDirect()">← Kembali ke daftar ujian</button><h2 id="loginTitle" style="margin-top:16px">Masuk ujian</h2>
          <label>Nama siswa</label><input id="studentName" maxlength="60" placeholder="Masukkan nama lengkap siswa">
          <label>Kode ujian</label><input id="accessCode" maxlength="12" placeholder="Kode dari guru">
          <button class="full" onclick="startExam()">Mulai Ujian</button><p class="muted" id="loginError"></p>
        </section>
        <section class="card" id="examCard" hidden><div class="timer" id="timer">Sisa waktu: --:--</div><div id="timeWarning" hidden style="margin-top:8px;padding:12px;border-radius:9px;background:#fff0cf;color:#805500;font-weight:bold">⚠️ Waktu ujian tersisa 3 menit!</div><h2 id="examTitle" style="margin-top:16px"></h2>
          <div id="questionNav" class="navigator"></div><div id="saveState" class="saveState">Jawaban tersimpan otomatis ke server.</div><div id="questions"></div><button class="full" onclick="submitExam()">Kirim Jawaban</button><p class="muted">Periksa jawaban sebelum dikirim. Setelah dikirim, ujian tidak dapat diulang.</p>
        </section>
        <section class="card" id="resultCard" hidden><h2>Ujian Selesai</h2><div id="result"></div>
          <button class="full" id="downloadBtn" onclick="downloadReport()">⬇ Unduh Hasil & Pembahasan</button>
          <p class="muted">Simpan laporan ini untuk belajar kembali. Laporan berisi soal, jawaban Anda, kunci jawaban, dan penanda benar/salah.</p>
          <button class="secondary full" onclick="location.reload()">Kembali ke Menu Utama</button>
        </section>
        </main>
        <script>
        let selected=null,exam=null,seconds=0,timerId=null,submitted=false,reviewData=null,resultData=null,warningShown=false,saveTimer=null,saveBusy=false,savePending=false;
        const $=id=>document.getElementById(id);
        function esc(s){return String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
        function escAttr(s){return String(s).replace(/\\/g,'\\\\').replace(/'/g,"\\'");}
        function openMode(mode){$('modeCard').hidden=true;$('directCard').hidden=mode!=='direct';$('sharedCard').hidden=mode!=='shared';if(mode==='direct')loadExams();}
        function backHome(){ $('modeCard').hidden=false;['directCard','sharedCard','loginCard','examCard','resultCard'].forEach(id=>$(id).hidden=true);}
        function backDirect(){$('loginCard').hidden=true;$('directCard').hidden=false;}
        async function loadExams(){
          $('exams').textContent='Memuat daftar ujian...';
          try{const r=await fetch('/api/exams');const items=await r.json();
            $('exams').innerHTML=items.length?items.map(x=>'<div class="exam"><strong>'+esc(x.title)+'</strong><p class="muted">'+esc(x.subject)+' • Durasi '+x.durationMinutes+' menit</p><button onclick="choose('+x.id+',\''+escAttr(x.title)+'\')">Pilih Ujian</button></div>').join(''):'<p class="muted">Belum ada ujian langsung yang dipublikasikan.</p>';
          }catch(e){$('exams').textContent='Gagal memuat daftar ujian.';}
        }
        function choose(id,title){selected=id;$('loginTitle').textContent=title;$('directCard').hidden=true;$('loginCard').hidden=false;}
        function draftKey(){return exam?'tata-ujian-draft-'+exam.attemptToken:'';}
        function saveDraft(){if(!exam)return;try{localStorage.setItem(draftKey(),JSON.stringify(collectAnswers()));}catch(e){}}
        function collectAnswers(){const a={};if(!exam)return a;exam.questions.forEach(q=>{if(q.type==='ESSAY'){const el=document.querySelector('textarea[name="q'+q.id+'"]');if(el&&el.value.trim())a[q.id]=el.value;}else{const v=document.querySelector('input[name="q'+q.id+'"]:checked');if(v)a[q.id]=v.value;}});return a;}
        function paintNavigator(current=-1){const answers=collectAnswers();$('questionNav').innerHTML=exam.questions.map((q,i)=>'<button type="button" class="navq '+(answers[q.id]?'done ':'')+(i===current?'current':'')+'" onclick="goQuestion('+i+')">'+(i+1)+'</button>').join('');}
        function goQuestion(i){const el=document.querySelectorAll('#questions .question')[i];if(el){el.scrollIntoView({behavior:'smooth',block:'start'});paintNavigator(i);}}
        function queueServerSave(){saveDraft();$('saveState').textContent='Menyimpan jawaban ke server...';clearTimeout(saveTimer);saveTimer=setTimeout(syncAnswers,350);}
        async function syncAnswers(){if(!exam||submitted)return;if(saveBusy){savePending=true;return;}saveBusy=true;try{const r=await fetch('/api/save-answer',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({examId:exam.examId,name:exam.name,attemptToken:exam.attemptToken,answers:collectAnswers()})});const d=await r.json();if(!r.ok)throw Error(d.error||'Gagal');$('saveState').textContent='✓ Jawaban tersimpan di server';}catch(e){$('saveState').textContent='Koneksi terganggu. Jawaban sementara tersimpan di perangkat dan akan dicoba lagi.';}finally{saveBusy=false;if(savePending&&!submitted){savePending=false;setTimeout(syncAnswers,100);}}
        function renderQuestions(data){$('questions').innerHTML=data.questions.map((q,i)=>{const input=q.type==='ESSAY'?'<label class="muted">Jawaban esai • Maksimal '+q.maxPoints+' poin</label><textarea name="q'+q.id+'" rows="5" placeholder="Ketik jawaban Anda di sini" style="width:100%;padding:12px;border:1px solid #ccd6e4;border-radius:9px;font:inherit;resize:vertical"></textarea>':q.options.map((o,j)=>'<label class="option"><input type="radio" name="q'+q.id+'" value="'+String.fromCharCode(65+j)+'"> '+String.fromCharCode(65+j)+'. '+esc(o)+'</label>').join('');return '<div class="question"><strong>'+(i+1)+'. '+esc(q.question)+'</strong>'+input+'</div>';}).join('');
          const saved=data.savedAnswers||{};Object.keys(saved).forEach(id=>{const q=data.questions.find(x=>String(x.id)===String(id));if(q&&q.type==='ESSAY'){const el=document.querySelector('textarea[name="q'+id+'"]');if(el)el.value=saved[id];}else{const el=document.querySelector('input[name="q'+id+'"][value="'+saved[id]+'"]');if(el)el.checked=true;}});
          try{const local=JSON.parse(localStorage.getItem(draftKey())||'{}');Object.keys(local).forEach(id=>{if(saved[id])return;const q=data.questions.find(x=>String(x.id)===String(id));if(q&&q.type==='ESSAY'){const el=document.querySelector('textarea[name="q'+id+'"]');if(el)el.value=local[id];}else{const el=document.querySelector('input[name="q'+id+'"][value="'+local[id]+'"]');if(el)el.checked=true;}});}catch(e){}
          document.querySelectorAll('#questions input[type=radio]').forEach(el=>el.addEventListener('change',()=>{queueServerSave();paintNavigator();}));
          document.querySelectorAll('#questions textarea').forEach(el=>el.addEventListener('input',()=>{queueServerSave();paintNavigator();}));
          paintNavigator();syncAnswers();setInterval(()=>{if(exam&&!submitted)syncAnswers();},12000);
        }
        function beginExam(data,name){exam={...data,name};$('loginCard').hidden=true;$('sharedCard').hidden=true;$('directCard').hidden=true;$('examCard').hidden=false;$('examTitle').textContent=(data.subject?data.subject+' • ':'')+data.title;renderQuestions(data);}
        async function startExam(){
          $('loginError').textContent='';const name=$('studentName').value.trim(),code=$('accessCode').value.trim();
          const recoveryKey='tata-ujian-token-'+selected+'-'+name.toLowerCase();
          let resumeToken='';try{resumeToken=localStorage.getItem(recoveryKey)||'';}catch(e){}
          try{const r=await fetch('/api/start',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({examId:selected,name,code,resumeToken})});const data=await r.json();if(!r.ok)throw Error(data.error||'Gagal masuk');
            try{localStorage.setItem(recoveryKey,data.attemptToken);}catch(e){}
            data.recoveryKey=recoveryKey;
            beginExam(data,name);const offset=data.serverNow-Date.now();seconds=Math.max(0,Math.ceil((data.expiresAt-(Date.now()+offset))/1000));startClock();
          }catch(e){$('loginError').textContent=e.message;}
        }
        async function loadSharedChoices(){
          $('sessionError').textContent='';const code=$('sessionCode').value.trim(),name=$('sessionStudentName').value.trim();
          if(name.length<2||code.length<4){$('sessionError').textContent='Masukkan nama dan kode sesi dengan benar.';return;}
          try{const r=await fetch('/api/session-exams?code='+encodeURIComponent(code));const data=await r.json();if(!r.ok)throw Error(data.error||'Gagal memuat mata pelajaran');
            $('sharedChoices').innerHTML='<h3>'+esc(data.sessionTitle)+'</h3><p class="muted">Pilih satu ujian. Pilihan akan terkunci setelah mulai.</p>'+
              data.exams.map(e=>'<div class="exam"><strong>'+esc(e.subject)+' • '+esc(e.title)+'</strong><p class="muted">Durasi '+e.durationMinutes+' menit</p><button class="full" onclick="startChosenShared('+e.id+')">Pilih dan Mulai</button></div>').join('');
            if(!data.exams.length)$('sharedChoices').innerHTML='<p class="muted">Belum ada ujian yang dipublikasikan guru.</p>';
          }catch(e){$('sessionError').textContent=e.message;}
        }
        async function startChosenShared(examId){
          $('sessionError').textContent='';const name=$('sessionStudentName').value.trim(),sessionCode=$('sessionCode').value.trim();
          try{const r=await fetch('/api/session-start',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({name,sessionCode,examId})});const data=await r.json();if(!r.ok)throw Error(data.error||'Gagal masuk sesi');
            beginExam(data,name);const offset=data.serverNow-Date.now();seconds=Math.max(0,Math.ceil((data.startedAt+data.durationMinutes*60000-(Date.now()+offset))/1000));startClock();
          }catch(e){$('sessionError').textContent=e.message;}
        }
        function startClock(){warningShown=false;$('timeWarning').hidden=true;updateTimer();timerId=setInterval(()=>{seconds=Math.max(0,seconds-1);updateTimer();if(seconds<=0)submitExam(true);},1000);}
        function updateTimer(){const m=Math.floor(seconds/60),s=seconds%60;$('timer').textContent='Sisa waktu: '+String(m).padStart(2,'0')+':'+String(s).padStart(2,'0');if(seconds<=60)$('timer').style.background='#ffe1e1';
          if(seconds<=180&&seconds>0&&!warningShown){warningShown=true;$('timeWarning').hidden=false;if(navigator.vibrate)navigator.vibrate([250,120,250]);}
        }
        async function submitExam(autoSubmit=false){
          if(!exam||submitted)return;
          if(!autoSubmit){const unanswered=exam.questions.length-Object.keys(collectAnswers()).length;if(!confirm('Kirim jawaban sekarang? '+unanswered+' soal belum dijawab.'))return;}
          submitted=true;clearInterval(timerId);
          const answers={};exam.questions.forEach(q=>{const a=document.querySelector('input[name="q'+q.id+'"]:checked');if(a)answers[q.id]=a.value;});
          try{
            let r=null,data=null,lastError=null;
            for(let attempt=0;attempt<3;attempt++){
              try{r=await fetch('/api/submit',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({examId:exam.examId,name:exam.name,attemptToken:exam.attemptToken,answers,autoSubmit})});
                data=await r.json();if(!r.ok)throw Error(data.error||'Pengiriman gagal');lastError=null;break;
              }catch(e){lastError=e;if(attempt<2)await new Promise(resolve=>setTimeout(resolve,900));}
            }
            if(lastError)throw lastError;
            try{localStorage.removeItem(draftKey());if(exam.recoveryKey)localStorage.removeItem(exam.recoveryKey);}catch(e){}
            reviewData=data.review||[];resultData=data;$('examCard').hidden=true;$('resultCard').hidden=false;
            $('result').innerHTML='<p><strong>'+esc(data.subject)+' • '+esc(data.examTitle)+'</strong></p><h2>'+(data.graded?'Nilai akhir: ':'Nilai sementara: ')+data.score+'</h2><p class="muted">'+(data.graded?'Penilaian sudah lengkap.':'Menunggu guru memeriksa jawaban esai sebelum nilai akhir ditetapkan.')+'</p><p>Jawaban benar: '+data.correct+' dari '+data.total+' soal.</p><p class="muted">'+(autoSubmit?'Waktu habis. Jawaban yang sudah diisi berhasil dikirim otomatis.':'Jawaban telah tersimpan.')+' Soal kosong tetap belum dijawab.</p>'+
              reviewData.map((q,i)=>{if(q.type==='ESSAY')return '<div class="exam"><strong>'+(i+1)+'. '+esc(q.question)+'</strong><p class="muted">ESAI • Maksimal '+q.maxPoints+' poin</p><p>Jawaban Anda: '+(q.selected?esc(q.selected):'Tidak dijawab')+'</p><strong>MENUNGGU PENILAIAN GURU</strong></div>';const ok=q.selected===q.correct;return '<div class="'+(!q.selected?'wrong':ok?'correct':'wrong')+'"><strong>'+(i+1)+'. '+esc(q.question)+'</strong><p>Jawaban Anda: '+(q.selected?esc(q.selected)+'. '+esc(q.options[q.selected.charCodeAt(0)-65]):'Tidak dijawab')+'</p><p>Kunci: '+esc(q.correct)+'. '+esc(q.correctText)+'</p><strong>'+(!q.selected?'BELUM DIJAWAB':ok?'BENAR':'SALAH')+'</strong></div>';}).join('');
          }catch(e){submitted=false;$('timer').textContent='Pengiriman gagal: '+e.message+'. Jawaban tersimpan di perangkat; tekan Kirim Jawaban untuk mencoba lagi.';}
        }
        function downloadReport(){
          if(!resultData||!reviewData)return;
          const rows=reviewData.map((q,i)=>{if(q.type==='ESSAY')return '<article class="bad"><h3>Soal '+(i+1)+' • Esai</h3><p>'+esc(q.question)+'</p><p>Jawaban: '+(q.selected?esc(q.selected):'Tidak dijawab')+'</p><p>Nilai maksimal: '+q.maxPoints+' poin</p><b>Menunggu penilaian guru</b></article>';const ok=q.selected===q.correct;return '<article class="'+(ok?'ok':'bad')+'"><h3>Soal '+(i+1)+'</h3><p>'+esc(q.question)+'</p><ol type="A">'+q.options.map(o=>'<li>'+esc(o)+'</li>').join('')+'</ol><p>Jawaban Anda: <b>'+(q.selected?esc(q.selected)+'. '+esc(q.options[q.selected.charCodeAt(0)-65]):'Tidak dijawab')+'</b></p><p>Kunci jawaban: <b>'+esc(q.correct)+'. '+esc(q.correctText)+'</b></p><b>'+(ok?'BENAR':'SALAH')+'</b></article>';}).join('');
          const html='<!doctype html><html lang="id"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Laporan Hasil Ujian</title><style>body{font-family:Arial,sans-serif;max-width:800px;margin:24px auto;padding:0 16px;color:#17243a}article{padding:14px;margin:14px 0;border-radius:10px}.ok{background:#effaf3;border-left:5px solid #16834a}.bad{background:#fff1f1;border-left:5px solid #c43c3c}li{margin:6px 0}.meta{background:#f1f5fa;padding:14px;border-radius:10px}</style><h1>Laporan Hasil Ujian - Tata Ujian</h1><div class="meta"><p>Nama: '+esc(exam.name)+'</p><p>Mata pelajaran: '+esc(resultData.subject)+'</p><p>Ujian: '+esc(resultData.examTitle)+'</p><p>Nilai: <b>'+resultData.score+'</b></p><p>Benar: '+resultData.correct+' dari '+resultData.total+'</p></div><h2>Soal dan Pembahasan</h2>'+rows+'<p>Dokumen ini dapat dicetak atau disimpan sebagai PDF melalui menu cetak browser.</p></html>';
          const blob=new Blob([html],{type:'text/html;charset=utf-8'}),url=URL.createObjectURL(blob),a=document.createElement('a');
          a.href=url;a.download='Hasil-Ujian-'+(exam.name||'Siswa').replace(/[^a-z0-9_-]/gi,'_')+'.html';document.body.appendChild(a);a.click();a.remove();URL.revokeObjectURL(url);
        }
        </script></body></html>
    """.trimIndent()
}
