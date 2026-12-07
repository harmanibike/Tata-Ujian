package id.tataujian.app

import android.os.Bundle
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : ComponentActivity() {
    private lateinit var database: ExamDatabase
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        database = ExamDatabase(this)
        setContent {
            TataUjianScreen(
                onStart = { startLocalServer() }, onStop = { stopLocalServer() },
                getAddress = { localIpAddress() }, getServerState = { serverState() }, loadExams = { database.listExams() },
                createExam = { t,s,c,d -> database.createExam(t,s,c,d) },
                publishExam = { id,p -> database.setPublished(id,p) },
                createQuestion = { id,q,a,b,c,d,key,type,points -> database.createQuestion(id,q,a,b,c,d,key,type,points) },
                loadQuestions = { id -> database.listQuestions(id) },
                updateQuestion = { id,q,a,b,c,d,key,type,points -> database.updateQuestion(id,q,a,b,c,d,key,type,points) },
                deleteQuestion = { id -> database.deleteQuestion(id) },
                updateExam = { id,t,s,c,d -> database.updateExam(id,t,s,c,d) },
                deleteExam = { id -> database.deleteExam(id) },
                endSharedSession = { id,cancelled -> database.endSharedSession(id,cancelled) },
                countQuestions = { id -> database.listQuestions(id).size },
                loadResults = { id -> database.listSubmissions(id) },
                loadSubmissionDetails = { id -> database.submissionDetails(id) },
                gradeEssay = { submissionId, questionId, points -> database.gradeEssay(submissionId, questionId, points) },
                exportStudentPdf = { exam, student, details, minimum -> exportPdf("Laporan_\${student.studentName}", buildStudentReport(exam, student, details, minimum)) },
                exportSummaryPdf = { exam, rows, minimum -> exportPdf("Rekap_${exam.title}", buildSummaryReport(exam, rows, minimum)) },
                loadSharedSessions = { database.listSharedSessions() },
                createSharedSession = { t, code -> database.createSharedSession(t, code) },
                assignSharedStudent = { sessionId, name, examId -> database.assignStudent(sessionId, name, examId) },
                loadSharedAssignments = { id -> database.listSessionAssignments(id) },
                loadSharedProgress = { id -> database.listSharedProgress(id) },
                startSharedSession = { id -> database.startSharedSession(id) }
            )
        }
    }
    private fun buildStudentReport(exam: ExamRecord, student: SubmissionRecord, details: List<SubmissionAnswerDetail>, minimum: Int): List<String> {
        val lines = mutableListOf("TATA UJIAN - LAPORAN HASIL UJIAN", "Mata pelajaran: ${exam.subject}", "Ujian: ${exam.title}", "Nama peserta: ${student.studentName}", "Nilai: ${student.score}", "Benar: ${student.correct} dari ${student.total}", "Batas kelulusan: $minimum", "Status: ${if (student.score >= minimum) "LULUS" else "TIDAK LULUS"}", "")
        details.forEach { d ->
            lines += "Soal ${d.number}: ${d.question}"
            if (d.questionType == "ESSAY") {
                lines += "Jawaban esai: ${d.selectedText}"
                lines += "Nilai: ${d.awardedPoints?.toString() ?: "Belum dinilai"} / ${d.maxPoints}"
            } else {
                lines += "Jawaban peserta: ${if (d.selectedKey.isBlank()) "Tidak dijawab" else d.selectedKey + ". " + d.selectedText}"
                lines += "Jawaban benar: ${d.correctKey}. ${d.correctText}"
                lines += "Hasil: ${if (d.isCorrect) "BENAR" else "SALAH"}"
            }
            lines += ""
        }
        lines += "Dicetak: ${SimpleDateFormat("dd-MM-yyyy HH:mm", Locale("id","ID")).format(Date())}"
        return lines
    }
    private fun buildSummaryReport(exam: ExamRecord, rows: List<SubmissionRecord>, minimum: Int): List<String> {
        val lines = mutableListOf("TATA UJIAN - REKAP NILAI PESERTA", "Mata pelajaran: ${exam.subject}", "Ujian: ${exam.title}", "Batas kelulusan: $minimum", "Jumlah peserta: ${rows.size}", "Lulus: ${rows.count { it.score >= minimum }}", "Tidak lulus: ${rows.count { it.score < minimum }}", "")
        rows.sortedByDescending { it.score }.forEachIndexed { index, item ->
            lines += "${index + 1}. ${item.studentName} | Nilai: ${item.score} | Benar: ${item.correct}/${item.total} | ${if (!item.isGraded) "MENUNGGU PENILAIAN ESAI" else if (item.score >= minimum) "LULUS" else "TIDAK LULUS"}"
        }
        lines += ""
        lines += "Dicetak: ${SimpleDateFormat("dd-MM-yyyy HH:mm", Locale("id","ID")).format(Date())}"
        return lines
    }
    private fun exportPdf(fileName: String, lines: List<String>): String {
        val pdf = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = android.graphics.Color.BLACK }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16f; typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD); color = android.graphics.Color.rgb(23,63,117) }
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val contentWidth = pageWidth - margin * 2
        val lineHeight = 17f
        val wrapped = mutableListOf<String>()
        lines.forEach { raw ->
            if (raw.isBlank()) { wrapped += ""; return@forEach }
            var remaining = raw
            while (paint.measureText(remaining) > contentWidth) {
                var cut = remaining.length
                while (cut > 1 && paint.measureText(remaining.substring(0,cut)) > contentWidth) cut--
                val split = remaining.lastIndexOf(' ', cut).let { if (it > 0) it else cut }
                wrapped += remaining.substring(0,split)
                remaining = remaining.substring(split).trimStart()
            }
            wrapped += remaining
        }
        var pageNumber = 0
        var page: PdfDocument.Page? = null
        var canvas: android.graphics.Canvas? = null
        var y = 0f
        fun newPage() {
            page?.let { pdf.finishPage(it) }
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth,pageHeight,pageNumber).create())
            canvas = page!!.canvas
            y = margin
            canvas!!.drawText("TATA UJIAN", margin, y, titlePaint)
            y += 30f
        }
        newPage()
        wrapped.forEachIndexed { index, line ->
            if (y > pageHeight - margin) newPage()
            canvas!!.drawText(line, margin, y, if (index == 0) titlePaint else paint)
            y += lineHeight
        }
        page?.let { pdf.finishPage(it) }
        val safeName = fileName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(50) + ".pdf"
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tata Ujian")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Tidak dapat membuat file PDF")
            contentResolver.openOutputStream(uri)?.use { pdf.writeTo(it) } ?: throw IllegalStateException("Tidak dapat menyimpan PDF")
            "PDF berhasil disimpan di folder Download/Tata Ujian: $safeName"
        } catch (e: Exception) {
            "Gagal membuat PDF: ${e.message ?: "kesalahan penyimpanan"}"
        } finally { pdf.close() }
    }
    private fun startLocalServer(): String = try {
        val intent = Intent(this, LocalExamService::class.java).setAction(LocalExamService.ACTION_START)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        "Server sedang dimulai..."
    } catch (e: Exception) { "Gagal menjalankan server: " + (e.message ?: "periksa izin aplikasi") }
    private fun stopLocalServer() { startService(Intent(this, LocalExamService::class.java).setAction(LocalExamService.ACTION_STOP)) }
    private fun serverState(): Pair<Boolean, String> {
        val prefs = getSharedPreferences("tata_ujian_server", MODE_PRIVATE)
        return prefs.getBoolean("running", false) to prefs.getString("status", "Server belum dijalankan").orEmpty()
    }
    private fun localIpAddress(): String = try {
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifiNetworks = connectivity.allNetworks.filter { network ->
            connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val activeNetwork = connectivity.activeNetwork
        val orderedNetworks = (wifiNetworks + listOfNotNull(activeNetwork)).distinct()
        val addressFromNetwork = orderedNetworks.asSequence()
            .flatMap { network -> connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().asSequence() }
            .mapNotNull { it.address as? Inet4Address }
            .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress && it.isSiteLocalAddress }
        val addressFromInterface = NetworkInterface.getNetworkInterfaces().toList()
            .sortedBy { iface ->
                when {
                    iface.name.startsWith("wlan") || iface.name.startsWith("ap") -> 0
                    iface.name.startsWith("eth") -> 1
                    else -> 2
                }
            }
            .asSequence().flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress && it.isSiteLocalAddress }
        @Suppress("DEPRECATION")
        val wifiIp = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager).connectionInfo.ipAddress
        val addressFromWifiInfo = if (wifiIp == 0) null else Inet4Address.getByAddress(
            byteArrayOf((wifiIp and 0xff).toByte(), (wifiIp shr 8 and 0xff).toByte(),
                (wifiIp shr 16 and 0xff).toByte(), (wifiIp shr 24 and 0xff).toByte())
        )
        (addressFromNetwork ?: addressFromInterface ?: addressFromWifiInfo)
            ?.takeIf { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress ?: "IP belum tersedia. Pastikan Wi-Fi tersambung, bukan hanya data seluler."
    } catch (_: Exception) { "IP belum tersedia. Sambungkan HP ke Wi-Fi lalu tekan Perbarui IP." }
    override fun onDestroy() { database.close(); super.onDestroy() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TataUjianScreen(
    onStart: () -> String, onStop: () -> Unit, getAddress: () -> String, getServerState: () -> Pair<Boolean,String>,
    loadExams: () -> List<ExamRecord>, createExam: (String,String,String,Int) -> Long,
    publishExam: (Long,Boolean) -> Unit,
    createQuestion: (Long,String,String,String,String,String,String,String,Int) -> Long,
    loadQuestions: (Long) -> List<QuestionRecord>,
    updateQuestion: (Long,String,String,String,String,String,String,String,Int) -> Unit,
    deleteQuestion: (Long) -> Unit,
    updateExam: (Long,String,String,String,Int) -> Unit,
    deleteExam: (Long) -> Unit,
    endSharedSession: (Long,Boolean) -> Unit,
    countQuestions: (Long) -> Int,
    loadResults: (Long) -> List<SubmissionRecord>,
    loadSubmissionDetails: (Long) -> List<SubmissionAnswerDetail>,
    gradeEssay: (Long,Long,Int) -> Unit,
    exportStudentPdf: (ExamRecord, SubmissionRecord, List<SubmissionAnswerDetail>, Int) -> String,
    exportSummaryPdf: (ExamRecord, List<SubmissionRecord>, Int) -> String,
    loadSharedSessions: () -> List<ExamDatabase.SharedSession>,
    createSharedSession: (String,String) -> Long,
    assignSharedStudent: (Long,String,Long) -> Unit,
    loadSharedAssignments: (Long) -> List<ExamDatabase.SessionAssignment>,
    loadSharedProgress: (Long) -> List<SharedStudentProgress>,
    startSharedSession: (Long) -> Unit
) {
    var page by remember { mutableStateOf("home") }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Server belum dijalankan") }
    var ip by remember { mutableStateOf("IP belum tersedia") }
    var title by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("Matematika") }
    var subjectExpanded by remember { mutableStateOf(false) }
    val subjects = listOf("Pendidikan Agama","PPKn","Bahasa Indonesia","Bahasa Inggris","Matematika","IPA","IPS","Informatika","PJOK","Seni Budaya","Sejarah","Geografi","Ekonomi","Fisika","Kimia","Biologi","Tema Tematik","Lainnya")
    var code by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("60") }
    var message by remember { mutableStateOf("") }
    var messageIsError by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        if (message.isNotBlank()) snackbarHostState.showSnackbar(message)
    }
    var exams by remember { mutableStateOf(emptyList<ExamRecord>()) }
    var selectedExam by remember { mutableStateOf<Long?>(null) }
    var managedQuestions by remember { mutableStateOf(emptyList<QuestionRecord>()) }
    var editingQuestionId by remember { mutableStateOf<Long?>(null) }
    var editingExamId by remember { mutableStateOf<Long?>(null) }
    var editExamTitle by remember { mutableStateOf("") }
    var editExamSubject by remember { mutableStateOf("") }
    var editExamCode by remember { mutableStateOf("") }
    var editExamDuration by remember { mutableStateOf("60") }
    var deleteExamId by remember { mutableStateOf<Long?>(null) }
    var deleteQuestionId by remember { mutableStateOf<Long?>(null) }
    var closeSessionId by remember { mutableStateOf<Long?>(null) }
    var cancelSessionId by remember { mutableStateOf<Long?>(null) }
    var question by remember { mutableStateOf("") }
    var optionA by remember { mutableStateOf("") }
    var optionB by remember { mutableStateOf("") }
    var optionC by remember { mutableStateOf("") }
    var optionD by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("A") }
    var questionType by remember { mutableStateOf("MCQ") }
    var maxPoints by remember { mutableStateOf("10") }
    var essayGradeInputs by remember { mutableStateOf(mapOf<Long,String>()) }
    var bulkQuestions by remember { mutableStateOf("") }
    var bulkPreview by remember { mutableStateOf(emptyList<ParsedQuestion>()) }
    var resultsExam by remember { mutableStateOf<Long?>(null) }
    var results by remember { mutableStateOf(emptyList<SubmissionRecord>()) }
    var selectedSubmission by remember { mutableStateOf<Long?>(null) }
    var reportDetails by remember { mutableStateOf(emptyList<SubmissionAnswerDetail>()) }
    var passingScore by remember { mutableStateOf("75") }
    var sharedSessions by remember { mutableStateOf(emptyList<ExamDatabase.SharedSession>()) }
    var sharedTitle by remember { mutableStateOf("") }
    var sharedCode by remember { mutableStateOf("") }
    var selectedSharedSession by remember { mutableStateOf<Long?>(null) }
    var assignedStudentName by remember { mutableStateOf("") }
    var assignedExamId by remember { mutableStateOf<Long?>(null) }
    var sharedAssignments by remember { mutableStateOf(emptyList<ExamDatabase.SessionAssignment>()) }
    var sharedProgress by remember { mutableStateOf(emptyList<SharedStudentProgress>()) }
    fun refreshExams() { exams = loadExams() }
    LaunchedEffect(selectedExam) {
        managedQuestions = selectedExam?.let { loadQuestions(it) } ?: emptyList()
        editingQuestionId = null
    }
    LaunchedEffect(Unit) {
        refreshExams()
        sharedSessions = loadSharedSessions()
        while (true) {
            val state = getServerState()
            running = state.first
            status = state.second
            if (running) ip = getAddress()
            delay(700)
        }
    }

    LaunchedEffect(selectedSharedSession) {
        val sessionId = selectedSharedSession
        if (sessionId != null && sharedSessions.any { it.id == sessionId && it.status == "RUNNING" }) {
            while (true) {
                sharedProgress = loadSharedProgress(sessionId)
                delay(5000)
            }
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF173F75))) {
        Scaffold(topBar = { TopAppBar(title = { Text("Tata Ujian") }) }, snackbarHost = { SnackbarHost(hostState = snackbarHostState) { data ->
            val failed = data.visuals.message.contains("gagal", true) || data.visuals.message.contains("tidak dapat", true) || data.visuals.message.contains("belum", true) || data.visuals.message.contains("error", true)
            Snackbar(snackbarData = data, containerColor = if (failed) MaterialTheme.colorScheme.errorContainer else Color(0xFF176B43), contentColor = if (failed) MaterialTheme.colorScheme.onErrorContainer else Color.White)
        } }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
                    Column(Modifier.fillMaxWidth().padding(22.dp)) {
                        Icon(Icons.Default.School, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(38.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("Sistem Ujian Lokal", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimary)
                        Text("Kelola ujian dari HP admin. Peserta menggunakan browser di Wi-Fi yang sama.", color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                if (page == "home") {
                Text("Server lokal", style = MaterialTheme.typography.titleLarge)
                Card {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Wifi, null); Spacer(Modifier.width(8.dp)); Text(if (running) "SERVER AKTIF" else "SERVER NONAKTIF") }
                        Text(status)
                        if (running) {
                            Text("Alamat peserta", style = MaterialTheme.typography.labelLarge)
                            Text(if (ip.startsWith("IP belum tersedia")) ip else "http://$ip:8080", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                            OutlinedButton(onClick = { ip=getAddress() }, modifier=Modifier.fillMaxWidth()) { Text("Perbarui IP") }
                            OutlinedButton(onClick = { onStop(); running=false; status="Server dihentikan" }, modifier=Modifier.fillMaxWidth()) { Text("Hentikan Server") }
                        } else Button(onClick={ status=onStart(); running=false }, modifier=Modifier.fillMaxWidth()) { Text("Mulai Server") }
                    }
                }
                }
                if (page == "home") {
                    Text("Menu utama", style = MaterialTheme.typography.titleLarge)
                    Text("Pilih pekerjaan yang ingin dilakukan.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Card(onClick = { page = "create" }) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.School, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Buat Ujian Baru", style = MaterialTheme.typography.titleMedium)
                                Text("Buat satu ujian untuk satu mata pelajaran.", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Card(onClick = { page = "shared" }) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Wifi, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Ujian Bersama", style = MaterialTheme.typography.titleMedium)
                                Text("Satu sesi untuk banyak siswa dan mata pelajaran berbeda.", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Card(onClick = { refreshExams(); page = "list" }) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.School, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Daftar Ujian", style = MaterialTheme.typography.titleMedium)
                                Text("${exams.size} ujian tersimpan • kelola soal, publikasi, dan nilai.", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (page != "home") {
                    OutlinedButton(onClick = { page = "home"; selectedExam = null; resultsExam = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("← Kembali ke Dashboard")
                    }
                }
                if (page == "create") {
                Text("Buat ujian baru", style = MaterialTheme.typography.titleLarge)
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(title,{title=it},label={Text("Nama ujian / tema")},singleLine=true,modifier=Modifier.fillMaxWidth())
                        ExposedDropdownMenuBox(expanded=subjectExpanded,onExpandedChange={subjectExpanded=it}) {
                            OutlinedTextField(value=subject,onValueChange={subject=it;subjectExpanded=true},label={Text("Pilih mata pelajaran")},singleLine=true,modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded=subjectExpanded)})
                            ExposedDropdownMenu(expanded=subjectExpanded,onDismissRequest={subjectExpanded=false}) {
                                subjects.forEach { item ->
                                    DropdownMenuItem(text={Text(item)},onClick={subject=item;subjectExpanded=false})
                                }
                            }
                        }
                        OutlinedTextField(code,{code=it.filter(Char::isLetterOrDigit).take(12).uppercase()},label={Text("Kode akses (4-12 karakter)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                        OutlinedTextField(duration,{duration=it.filter(Char::isDigit).take(3)},label={Text("Durasi (menit)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                        Button(onClick={
                            try { createExam(title,subject,code,duration.toInt()); message="Ujian berhasil dibuat."; title="";subject="Matematika";code="";duration="60";refreshExams() }
                            catch(e:Exception){message=e.message ?: "Tidak dapat membuat ujian."}
                        },enabled=title.isNotBlank() && code.length in 4..12 && (duration.toIntOrNull()?:0) in 1..600,modifier=Modifier.fillMaxWidth()){Text("Simpan Ujian")}
                    }
                }
                }
                if (page == "shared") {
                Text("Ujian Bersama • Pilihan Mandiri", style = MaterialTheme.typography.titleLarge)
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("1. Buat sesi bersama", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(sharedTitle,{sharedTitle=it},label={Text("Nama sesi, contoh: Ujian Akhir Semester")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        OutlinedTextField(sharedCode,{sharedCode=it.filter(Char::isLetterOrDigit).take(12).uppercase()},label={Text("Kode sesi bersama (4-12 karakter)")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        Button(onClick={
                            try { createSharedSession(sharedTitle,sharedCode); sharedTitle="";sharedCode="";sharedSessions=loadSharedSessions();message="Sesi bersama berhasil dibuat." }
                            catch(e:Exception){message=e.message ?: "Gagal membuat sesi"}
                        },enabled=sharedTitle.isNotBlank() && sharedCode.length in 4..12,modifier=Modifier.fillMaxWidth()){Text("Buat Sesi")}
                        HorizontalDivider()
                        Text("2. Kelola sesi ujian bersama", style = MaterialTheme.typography.titleMedium)
                        sharedSessions.forEach { shared ->
                            Card(colors=CardDefaults.cardColors(containerColor=if(selectedSharedSession==shared.id) Color(0xFFEAF1FA) else MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                    Text(shared.title,style=MaterialTheme.typography.titleMedium)
                                    Text("Kode: ${shared.accessCode} • Status: ${when(shared.status) { "RUNNING" -> "BERJALAN"; "ENDED" -> "SELESAI"; "CANCELLED" -> "DIBATALKAN"; else -> "DRAFT" }}")
                                    OutlinedButton(onClick={selectedSharedSession=shared.id;sharedAssignments=loadSharedAssignments(shared.id);sharedProgress=loadSharedProgress(shared.id)},modifier=Modifier.fillMaxWidth()){Text(if(shared.status=="DRAFT") "Atur peserta dan mapel" else "Lihat perkembangan peserta")}
                                    if(selectedSharedSession==shared.id && shared.status=="RUNNING") {
                                        Text("Perkembangan peserta yang sudah masuk",style=MaterialTheme.typography.titleSmall)
                                        Text("Siswa yang belum masuk belum muncul dalam daftar karena tidak ada pendaftaran nama di awal.",style=MaterialTheme.typography.bodySmall)
                                        Text("Ringkasan peserta yang sudah masuk",style=MaterialTheme.typography.titleSmall)
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                            listOf(
                                                Triple("Berjalan",sharedProgress.count { it.status == "Sedang mengerjakan" },Color(0xFF2463A5)),
                                                Triple("Selesai",sharedProgress.count { it.status == "Selesai" },Color(0xFF16834A)),
                                                Triple("Waktu habis",sharedProgress.count { it.status == "Waktu habis" || it.status == "Selesai – Waktu Habis" },MaterialTheme.colorScheme.error)
                                            ).forEach { item ->
                                                Card(Modifier.weight(1f),colors=CardDefaults.cardColors(containerColor=item.third.copy(alpha=0.10f))) {
                                                    Column(Modifier.padding(8.dp)) {
                                                        Text(item.second.toString(),style=MaterialTheme.typography.titleLarge,color=item.third)
                                                        Text(item.first,style=MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                            }
                                        }
                                        Text("Total peserta yang telah masuk: ${sharedProgress.size}")
                                        sharedProgress.forEach { p ->
                                            Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant)) {
                                                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                                    Text(p.studentName,style=MaterialTheme.typography.titleSmall)
                                                    Text("${p.subject} • ${p.examTitle}",style=MaterialTheme.typography.bodySmall)
                                                    Text(if(p.score != null) "${p.status} • Nilai: ${p.score}" else p.status,
                                                        color=when(p.status) { "Selesai" -> Color(0xFF16834A); "Waktu habis", "Selesai – Waktu Habis" -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSurface })
                                                }
                                            }
                                        }
                                        OutlinedButton(onClick={sharedProgress=loadSharedProgress(shared.id)},modifier=Modifier.fillMaxWidth()){Text("Perbarui status peserta")}
                                        OutlinedButton(onClick={closeSessionId=shared.id},modifier=Modifier.fillMaxWidth()){Text("Akhiri sesi bersama",color=MaterialTheme.colorScheme.error)}
                                    }
                                    if(selectedSharedSession==shared.id && shared.status=="DRAFT") {
                                        Text("3. Pilihan ujian untuk siswa",style=MaterialTheme.typography.titleSmall)
                                        Text("Guru tidak perlu membuat daftar nama atau membagi mapel per siswa. Semua ujian yang sudah dipublikasikan dan memiliki soal akan tampil sebagai pilihan bagi siswa.",style=MaterialTheme.typography.bodyMedium)
                                        val availableSharedExams = exams.filter { it.isPublished && countQuestions(it.id)>0 }
                                        availableSharedExams.forEach { e ->
                                            Text("• ${e.subject} — ${e.title} (${countQuestions(e.id)} soal)",style=MaterialTheme.typography.bodySmall)
                                        }
                                        Button(onClick={
                                            try { startSharedSession(shared.id);sharedSessions=loadSharedSessions();message="Sesi dimulai. Siswa dapat masuk dengan nama sendiri, kode sesi, lalu memilih satu mata pelajaran." }
                                            catch(e:Exception){message=e.message ?: "Gagal memulai sesi"}
                                        },enabled=availableSharedExams.isNotEmpty(),modifier=Modifier.fillMaxWidth()){Text("MULAI UJIAN BERSAMA")}
                                        TextButton(onClick={cancelSessionId=shared.id},modifier=Modifier.fillMaxWidth()){Text("Batalkan sesi",color=MaterialTheme.colorScheme.error)}
                                    }
                                }
                            }
                        }
                        if(sharedSessions.isEmpty()) Text("Belum ada sesi bersama.")
                    }
                }
                }
                if (page == "list") {
                    Text("Daftar ujian (${exams.size})", style = MaterialTheme.typography.titleLarge)
                    Text("Pilih tindakan pada setiap kartu ujian. Status publikasi menunjukkan apakah ujian terlihat oleh siswa.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (exams.isEmpty()) {
                        Card {
                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Belum ada ujian", style = MaterialTheme.typography.titleMedium)
                                Text("Buat ujian baru terlebih dahulu agar dapat dikelola dan dibagikan kepada siswa.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    exams.forEach { exam ->
                        Card {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(exam.title, style = MaterialTheme.typography.titleMedium)
                                Text("Mata pelajaran: ${exam.subject}", style = MaterialTheme.typography.bodyMedium)
                                Text("${countQuestions(exam.id)} soal  •  ${exam.durationMinutes} menit  •  Kode: ${exam.accessCode}", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    if (exam.isPublished) "Status: SUDAH DITERBITKAN — dapat dipilih siswa"
                                    else "Status: DRAFT — belum terlihat oleh siswa",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (exam.isPublished) Color(0xFF16834A) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text("TINDAKAN UJIAN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            editExamTitle = exam.title
                                            editExamSubject = exam.subject
                                            editExamCode = exam.accessCode
                                            editExamDuration = exam.durationMinutes.toString()
                                            editingExamId = exam.id
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Ubah data ujian") }
                                    OutlinedButton(
                                        onClick = { selectedExam = exam.id },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Atur soal") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            publishExam(exam.id, !exam.isPublished)
                                            refreshExams()
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (exam.isPublished) "Tarik dari siswa" else "Terbitkan ke siswa")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            resultsExam = exam.id
                                            results = loadResults(exam.id)
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Lihat nilai peserta") }
                                }
                                TextButton(
                                    onClick = { deleteExamId = exam.id },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Hapus ujian dan seluruh datanya", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
                if (resultsExam != null) {
                    val resultExam = exams.firstOrNull { it.id == resultsExam }
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Laporan hasil ujian: ${resultExam?.title ?: ""}", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(value=passingScore,onValueChange={passingScore=it.filter(Char::isDigit).take(3)},label={Text("Batas nilai kelulusan")},suffix={Text("/ 100")},singleLine=true,modifier=Modifier.fillMaxWidth())
                            val minimum = (passingScore.toIntOrNull() ?: 75).coerceIn(0,100)
                            Text("Daftar nilai peserta • batas lulus: $minimum", style=MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick={ resultExam?.let { message=exportSummaryPdf(it,results,minimum) } },enabled=resultExam != null && results.isNotEmpty(),modifier=Modifier.fillMaxWidth()){Text("Ekspor rekap seluruh peserta ke PDF")}
                            if (results.isEmpty()) Text("Belum ada peserta yang mengirim jawaban.")
                            results.sortedByDescending { it.score }.forEach { item ->
                                HorizontalDivider()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.studentName, style = MaterialTheme.typography.titleMedium)
                                        Text("Benar ${item.correct}/${item.total} • Nilai ${item.score}${if(item.isGraded) "" else " • Menunggu penilaian esai"}", style = MaterialTheme.typography.bodySmall)
                                        Text(if(!item.isGraded) "MENUNGGU PENILAIAN ESAI" else if(item.score >= minimum) "LULUS" else "TIDAK LULUS", color=if(!item.isGraded) MaterialTheme.colorScheme.primary else if(item.score >= minimum) Color(0xFF16834A) else MaterialTheme.colorScheme.error, style=MaterialTheme.typography.labelLarge)
                                    }
                                    OutlinedButton(onClick={selectedSubmission=item.id;reportDetails=loadSubmissionDetails(item.id)}) { Text("Lihat laporan") }
                                }
                            }
                            if(selectedSubmission != null) {
                                val student = results.firstOrNull { it.id == selectedSubmission }
                                HorizontalDivider()
                                Text("Detail laporan: ${student?.studentName ?: "Peserta"}",style=MaterialTheme.typography.titleMedium)
                                Text("Nilai ${student?.score ?: 0} • ${if(student?.isGraded==false) "MENUNGGU PENILAIAN ESAI" else if((student?.score ?: 0) >= minimum) "LULUS" else "TIDAK LULUS"}",style=MaterialTheme.typography.titleMedium,color=if(student?.isGraded==false) MaterialTheme.colorScheme.primary else if((student?.score ?: 0) >= minimum) Color(0xFF16834A) else MaterialTheme.colorScheme.error)
                                OutlinedButton(onClick={ if(resultExam != null && student != null) message=exportStudentPdf(resultExam,student,reportDetails,minimum) },enabled=student != null,modifier=Modifier.fillMaxWidth()){Text("Ekspor laporan peserta ke PDF")}
                                 reportDetails.forEach { detail ->
                                     Card(colors=CardDefaults.cardColors(containerColor=Color(0xFFF5F7FA))) {
                                         Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                             Text("Soal ${detail.number}. ${detail.question}",style=MaterialTheme.typography.bodyLarge)
                                             if(detail.questionType=="ESSAY") {
                                                 Text("JAWABAN ESAI • Maksimal ${detail.maxPoints} poin",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                                                 Text(detail.selectedText,style=MaterialTheme.typography.bodyMedium)
                                                 OutlinedTextField(value=essayGradeInputs[detail.questionId] ?: (detail.awardedPoints?.toString() ?: ""),onValueChange={essayGradeInputs=essayGradeInputs + (detail.questionId to it.filter(Char::isDigit).take(3))},label={Text("Nilai siswa (0-${detail.maxPoints})")},singleLine=true,modifier=Modifier.fillMaxWidth())
                                                 Button(onClick={
                                                     try {
                                                         val points=essayGradeInputs[detail.questionId]?.toIntOrNull() ?: throw IllegalArgumentException("Masukkan nilai esai terlebih dahulu.")
                                                         gradeEssay(student!!.id,detail.questionId,points)
                                                         reportDetails=loadSubmissionDetails(student.id);results=loadResults(student.examId)
                                                         message="Nilai esai berhasil disimpan."
                                                     } catch(e:Exception){message=e.message ?: "Gagal menyimpan nilai esai"}
                                                 },enabled=student!=null && (essayGradeInputs[detail.questionId]?.toIntOrNull() ?: detail.awardedPoints ?: -1) in 0..detail.maxPoints,modifier=Modifier.fillMaxWidth()){Text(if(detail.awardedPoints==null) "Simpan nilai esai" else "Perbarui nilai esai")}
                                                 Text(if(detail.awardedPoints==null) "Belum dinilai" else "Nilai: ${detail.awardedPoints}/${detail.maxPoints}",style=MaterialTheme.typography.labelSmall)
                                             } else {
                                                 Text("Jawaban peserta: ${if(detail.selectedKey.isBlank()) "Belum dijawab" else detail.selectedKey + ". " + detail.selectedText}",color=if(detail.isCorrect) Color(0xFF16834A) else MaterialTheme.colorScheme.error)
                                                 Text("Jawaban benar: ${detail.correctKey}. ${detail.correctText}",color=Color(0xFF16834A))
                                                 Text(if(detail.isCorrect) "BENAR" else "SALAH",style=MaterialTheme.typography.labelSmall,color=if(detail.isCorrect) Color(0xFF16834A) else MaterialTheme.colorScheme.error)
                                             }
                                         }
                                     }
                                 }
                            }
                            TextButton(onClick={resultsExam=null;results=emptyList();selectedSubmission=null;reportDetails=emptyList()},modifier=Modifier.fillMaxWidth()){Text("Tutup laporan")}
                        }
                    }
                }
                if (selectedExam != null) {
                    val current = exams.firstOrNull { it.id == selectedExam }
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                            Text("Kelola soal: ${current?.title ?: ""}",style=MaterialTheme.typography.titleLarge)
                            Text("Daftar soal (${managedQuestions.size})",style=MaterialTheme.typography.titleMedium)
                            managedQuestions.forEachIndexed { index, item ->
                                Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant)) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Text("${index+1}. ${item.question}",style=MaterialTheme.typography.bodyMedium)
                                        Text(if(item.questionType=="ESSAY") "ESAI • Maksimal ${item.maxPoints} poin" else "PILIHAN GANDA • Kunci: ${item.correctAnswer}",style=MaterialTheme.typography.bodySmall)
                                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick={
                                                editingQuestionId=item.id;question=item.question;optionA=item.optionA;optionB=item.optionB;optionC=item.optionC;optionD=item.optionD;answer=item.correctAnswer;questionType=item.questionType;maxPoints=item.maxPoints.toString()
                                            }){Text("Edit soal")}
                                            TextButton(onClick={deleteQuestionId=item.id}){Text("Hapus",color=MaterialTheme.colorScheme.error)}
                                        }
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text(if(editingQuestionId==null) "Tambah soal baru" else "Edit soal",style=MaterialTheme.typography.titleMedium)
                            Text("Jenis soal",style=MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected=questionType=="MCQ",onClick={questionType="MCQ"},label={Text("Pilihan ganda")})
                                FilterChip(selected=questionType=="ESSAY",onClick={questionType="ESSAY"},label={Text("Esai")})
                            }
                            OutlinedTextField(question,{question=it},label={Text("Pertanyaan")},modifier=Modifier.fillMaxWidth(),minLines=2)
                            if(questionType=="MCQ") {
                                OutlinedTextField(optionA,{optionA=it},label={Text("Pilihan A")},modifier=Modifier.fillMaxWidth())
                                OutlinedTextField(optionB,{optionB=it},label={Text("Pilihan B")},modifier=Modifier.fillMaxWidth())
                                OutlinedTextField(optionC,{optionC=it},label={Text("Pilihan C")},modifier=Modifier.fillMaxWidth())
                                OutlinedTextField(optionD,{optionD=it},label={Text("Pilihan D")},modifier=Modifier.fillMaxWidth())
                            } else {
                                OutlinedTextField(maxPoints,{maxPoints=it.filter(Char::isDigit).take(3)},label={Text("Nilai maksimal (1-100 poin)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                                Text("Siswa akan mengetik jawaban. Guru memberi nilai setelah ujian dikirim.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("Impor banyak soal sekaligus", style=MaterialTheme.typography.titleMedium)
                            Text("Salin 30 soal atau lebih dari Word/Notepad, lalu tempel di sini. Setiap soal memakai nomor, pilihan A-D, dan Kunci: B.", style=MaterialTheme.typography.bodySmall)
                            OutlinedTextField(bulkQuestions,{bulkQuestions=it},label={Text("Tempel kumpulan soal")},modifier=Modifier.fillMaxWidth(),minLines=6,maxLines=14)
                            Button(onClick={
                                try {
                                    bulkPreview = parseBulkQuestions(bulkQuestions)
                                    require(bulkPreview.isNotEmpty()) { "Belum ada soal yang terbaca." }
                                    message="Pratinjau ${bulkPreview.size} soal siap. Periksa lalu tekan Simpan semua."
                                } catch(e:Exception) { message=e.message ?: "Impor soal gagal" }
                            },enabled=bulkQuestions.isNotBlank(),modifier=Modifier.fillMaxWidth()){Text("Periksa format soal")}
                            if (bulkPreview.isNotEmpty()) {
                                Text("Pratinjau: ${bulkPreview.size} soal terbaca", style=MaterialTheme.typography.titleMedium, color=MaterialTheme.colorScheme.primary)
                                bulkPreview.take(3).forEachIndexed { index, item ->
                                    Text("${index+1}. ${item.question}", style=MaterialTheme.typography.bodyMedium)
                                    Text("A. ${item.a}   B. ${item.b}   C. ${item.c}   D. ${item.d} • Kunci ${item.key}", style=MaterialTheme.typography.bodySmall)
                                }
                                if (bulkPreview.size > 3) Text("dan ${bulkPreview.size-3} soal lainnya…", style=MaterialTheme.typography.bodySmall)
                                Button(onClick={
                                    try {
                                        bulkPreview.forEach { item -> createQuestion(selectedExam!!,item.question,item.a,item.b,item.c,item.d,item.key,"MCQ",1) }
                                        message="${bulkPreview.size} soal berhasil disimpan."
                                        bulkPreview=emptyList()
                                        bulkQuestions=""
                                        refreshExams()
                                    } catch(e:Exception) { message=e.message ?: "Gagal menyimpan soal" }
                                },modifier=Modifier.fillMaxWidth()){Text("Simpan semua ${bulkPreview.size} soal")}
                            }
                            HorizontalDivider()
                            Text("Input satu soal secara manual", style=MaterialTheme.typography.titleMedium)
                            if(questionType=="MCQ") {
                                Text("Kunci jawaban")
                                Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                                    listOf("A","B","C","D").forEach { key -> Row(verticalAlignment=Alignment.CenterVertically) { RadioButton(selected=answer==key,onClick={answer=key});Text(key) } }
                                }
                            }
                            Button(onClick={
                                try {
                                    if(editingQuestionId==null) createQuestion(selectedExam!!,question,optionA,optionB,optionC,optionD,answer,questionType,maxPoints.toIntOrNull() ?: 10)
                                    else updateQuestion(editingQuestionId!!,question,optionA,optionB,optionC,optionD,answer,questionType,maxPoints.toIntOrNull() ?: 10)
                                    message=if(editingQuestionId==null) "Soal berhasil disimpan." else "Soal berhasil diperbarui."
                                    editingQuestionId=null;question="";optionA="";optionB="";optionC="";optionD="";questionType="MCQ";maxPoints="10";answer="A";managedQuestions=loadQuestions(selectedExam!!);refreshExams()
                                } catch(e:Exception){message=e.message ?: "Gagal menyimpan soal"}
                            },enabled=question.isNotBlank() && (if(questionType=="MCQ") listOf(optionA,optionB,optionC,optionD).all{it.isNotBlank()} else (maxPoints.toIntOrNull()?:0) in 1..100),modifier=Modifier.fillMaxWidth()){Text(if(editingQuestionId==null) "Simpan Soal" else "Simpan Perubahan")}
                            TextButton(onClick={selectedExam=null;editingQuestionId=null;question="";optionA="";optionB="";optionC="";optionD="";questionType="MCQ";maxPoints="10"},modifier=Modifier.fillMaxWidth()){Text("Tutup pengelolaan soal")}
                        }
                    }
                }

                editingExamId?.let { id ->
                    AlertDialog(onDismissRequest={editingExamId=null},title={Text("Edit data ujian")},
                        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(editExamTitle,{editExamTitle=it},label={Text("Judul ujian")},singleLine=true)
                            OutlinedTextField(editExamSubject,{editExamSubject=it},label={Text("Mata pelajaran")},singleLine=true)
                            OutlinedTextField(editExamCode,{editExamCode=it.filter(Char::isLetterOrDigit).take(12).uppercase()},label={Text("Kode akses")},singleLine=true)
                            OutlinedTextField(editExamDuration,{editExamDuration=it.filter(Char::isDigit).take(3)},label={Text("Durasi menit")},singleLine=true)
                        }},
                        confirmButton={TextButton(onClick={
                            try { updateExam(id,editExamTitle,editExamSubject,editExamCode,editExamDuration.toInt());message="Data ujian diperbarui.";editingExamId=null;refreshExams() }
                            catch(e:Exception){message=e.message ?: "Gagal mengubah ujian"}
                        }){Text("Simpan")}},
                        dismissButton={TextButton(onClick={editingExamId=null}){Text("Batal")}})
                }
                deleteExamId?.let { id ->
                    AlertDialog(
                        onDismissRequest = { deleteExamId = null },
                        title = { Text("Hapus ujian?") },
                        text = { Text("Seluruh soal, hasil, dan riwayat percobaan ujian ini akan dihapus permanen.") },
                        confirmButton = {
                            TextButton(onClick = {
                                try {
                                    deleteExam(id)
                                    deleteExamId = null
                                    refreshExams()
                                    message = "Ujian dan seluruh datanya dihapus."
                                } catch (e: Exception) {
                                    deleteExamId = null
                                    message = e.message ?: "Gagal menghapus ujian"
                                }
                            }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                        },
                        dismissButton = { TextButton(onClick = { deleteExamId = null }) { Text("Batal") } }
                    )
                }
                deleteQuestionId?.let { id ->
                    AlertDialog(
                        onDismissRequest = { deleteQuestionId = null },
                        title = { Text("Hapus soal?") },
                        text = { Text("Soal ini akan dihapus dari ujian.") },
                        confirmButton = {
                            TextButton(onClick = {
                                try {
                                    deleteQuestion(id)
                                    deleteQuestionId = null
                                    managedQuestions = selectedExam?.let { loadQuestions(it) } ?: emptyList()
                                    refreshExams()
                                    message = "Soal dihapus."
                                } catch (e: Exception) {
                                    deleteQuestionId = null
                                    message = e.message ?: "Gagal menghapus soal"
                                }
                            }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                        },
                        dismissButton = { TextButton(onClick = { deleteQuestionId = null }) { Text("Batal") } }
                    )
                }
                closeSessionId?.let { id ->
                    AlertDialog(
                        onDismissRequest = { closeSessionId = null },
                        title = { Text("Akhiri sesi bersama?") },
                        text = { Text("Peserta baru tidak dapat masuk lagi. Peserta yang sudah mulai tetap dapat mengirim jawaban sampai batas waktunya.") },
                        confirmButton = {
                            TextButton(onClick = {
                                try {
                                    endSharedSession(id, false)
                                    closeSessionId = null
                                    sharedSessions = loadSharedSessions()
                                    message = "Sesi berhasil diakhiri."
                                } catch (e: Exception) {
                                    closeSessionId = null
                                    message = e.message ?: "Gagal mengakhiri sesi"
                                }
                            }) { Text("Akhiri") }
                        },
                        dismissButton = { TextButton(onClick = { closeSessionId = null }) { Text("Batal") } }
                    )
                }
                cancelSessionId?.let { id ->
                    AlertDialog(
                        onDismissRequest = { cancelSessionId = null },
                        title = { Text("Batalkan sesi?") },
                        text = { Text("Sesi draft ini akan dibatalkan dan tidak dapat digunakan peserta.") },
                        confirmButton = {
                            TextButton(onClick = {
                                try {
                                    endSharedSession(id, true)
                                    cancelSessionId = null
                                    sharedSessions = loadSharedSessions()
                                    message = "Sesi dibatalkan."
                                } catch (e: Exception) {
                                    cancelSessionId = null
                                    message = e.message ?: "Gagal membatalkan sesi"
                                }
                            }) { Text("Batalkan", color = MaterialTheme.colorScheme.error) }
                        },
                        dismissButton = { TextButton(onClick = { cancelSessionId = null }) { Text("Kembali") } }
                    )
                }
            }
        }
    }
}

private data class ParsedQuestion(val question:String,val a:String,val b:String,val c:String,val d:String,val key:String)

private fun parseBulkQuestions(raw:String): List<ParsedQuestion> {
    val normalized = raw.replace("\r\n","\n").replace("\r","\n")
    val starts = Regex("(?m)^\\s*\\d+\\s*[.)]\\s*").findAll(normalized).toList()
    require(starts.isNotEmpty()) { "Gunakan nomor soal seperti 1. Pertanyaan" }
    val result = mutableListOf<ParsedQuestion>()
    starts.forEachIndexed { index, match ->
        val end = if (index + 1 < starts.size) starts[index + 1].range.first else normalized.length
        val block = normalized.substring(match.range.last + 1, end).trim()
        val optionMatches = Regex("(?im)^\\s*([A-D])[.)]\\s*(.*)$").findAll(block).toList()
        val keyMatch = Regex("(?im)^\\s*(?:Kunci(?:\\s*jawaban)?|Jawaban)\\s*[:= -]\\s*([A-D])\\s*$").find(block)
        require(optionMatches.size == 4) { "Soal ${index+1}: harus memiliki pilihan A, B, C, dan D." }
        require(keyMatch != null) { "Soal ${index+1}: tambahkan Kunci: A/B/C/D." }
        val question = block.substring(0, optionMatches.first().range.first).trim()
        require(question.isNotBlank()) { "Soal ${index+1}: pertanyaan kosong." }
        val options = optionMatches.associate { it.groupValues[1].uppercase() to it.groupValues[2].trim() }
        require(listOf("A","B","C","D").all { !options[it].isNullOrBlank() }) { "Soal ${index+1}: pilihan jawaban tidak boleh kosong." }
        result += ParsedQuestion(question,options["A"]!!,options["B"]!!,options["C"]!!,options["D"]!!,keyMatch!!.groupValues[1].uppercase())
    }
    return result
}
