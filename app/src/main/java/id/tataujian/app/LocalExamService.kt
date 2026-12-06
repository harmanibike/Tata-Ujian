package id.tataujian.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

class LocalExamService : Service() {
    private var server: LocalExamServer? = null
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServer()
                setState(false, "Server dihentikan")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                setState(false, "Sedang menyiapkan server...")
                try {
                    createNotificationChannel()
                    startForeground(NOTIFICATION_ID, buildNotification())
                    if (server == null) {
                        val newServer = LocalExamServer(applicationContext)
                        newServer.start(5_000, false)
                        server = newServer
                    }
                    setState(true, "Server aktif dan siap menerima peserta.")
                } catch (e: Exception) {
                    stopServer()
                    val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    setState(false, "Server gagal aktif: $reason")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun setState(running: Boolean, status: String) {
        prefs.edit().putBoolean("running", running).putString("status", status).apply()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Server Tata Ujian", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder.setContentTitle("Tata Ujian aktif")
            .setContentText("Server ujian lokal sedang berjalan melalui Wi-Fi")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setOngoing(true)
            .build()
    }

    private fun stopServer() {
        server?.stop()
        server = null
    }

    override fun onDestroy() {
        stopServer()
        setState(false, "Server tidak berjalan.")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "id.tataujian.app.START_SERVER"
        const val ACTION_STOP = "id.tataujian.app.STOP_SERVER"
        private const val PREFS = "tata_ujian_server"
        private const val CHANNEL_ID = "tata_ujian_server"
        private const val NOTIFICATION_ID = 8080
    }
}
