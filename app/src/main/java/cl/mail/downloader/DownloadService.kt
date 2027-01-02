package cl.mail.downloader

import android.app.*
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.*
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

// Estado compartido entre el servicio y la pantalla
object Descarga {
    @Volatile var activa = false
    @Volatile var cancelado = false
    @Volatile var progreso = 0
    @Volatile var restante = -1L  // segundos
    @Volatile var numero = 0
    var mensaje = ""
    var uri: Uri? = null
    var mime = "video/*"
    var requiereSesion: String? = null
    var pendiente: Intent? = null  // espera que aceptes la marca de agua

    fun empezar() { activa = true; cancelado = false; progreso = 0; restante = -1; uri = null; pendiente = null; requiereSesion = null }
}

class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    private val avisos by lazy { getSystemService(NOTIFICATION_SERVICE) as NotificationManager }

    private fun aviso(canal: String, texto: String, avance: Int? = null, abrir: Intent? = null): Notification {
        val constructor = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, canal)
            else @Suppress("DEPRECATION") Notification.Builder(this)
        val destino = abrir ?: Intent(this, MainActivity::class.java)
        constructor.setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Mali").setContentText(texto).setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setStyle(Notification.BigTextStyle().bigText(texto))
            .setContentIntent(PendingIntent.getActivity(this, 0, destino, PendingIntent.FLAG_IMMUTABLE))
        if (avance != null) constructor.setProgress(100, avance, false)
        return constructor.build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) {
            avisos.createNotificationChannel(
                NotificationChannel("avance", "Descargando", NotificationManager.IMPORTANCE_LOW))
            avisos.createNotificationChannel(
                NotificationChannel("fin", "Descarga terminada", NotificationManager.IMPORTANCE_HIGH)
                    .apply { enableVibration(true) })
        }
        avisos.cancel(2)
        startForeground(1, aviso("avance", "Descargando...", 0))
        if (intent == null) { stopSelf(); return START_NOT_STICKY }

        // Mantiene el procesador despierto con la pantalla apagada (máximo 2 horas)
        val despierto = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mali:descarga")
        despierto.acquire(2 * 60 * 60 * 1000L)

        thread {
            val temporal = File(cacheDir, "job").apply { deleteRecursively(); mkdirs() }
            try {
                descargar(intent, temporal)
            } catch (e: Exception) {
                val host = Uri.parse(intent.getStringExtra("enlace")).host?.lowercase() ?: ""
                val sinLimpia = !Descarga.cancelado && host.endsWith("tiktok.com") &&
                    !intent.getBooleanExtra("audio", false) && !intent.getBooleanExtra("marca", false) &&
                    e.message?.contains("Requested format is not available") == true
                val cuenta = when {
                    host.endsWith("instagram.com") -> "instagram"
                    host == "x.com" || host.endsWith(".x.com") || host.endsWith("twitter.com") -> "x"
                    host.endsWith("tiktok.com") -> "tiktok"
                    else -> null
                }
                val privado = !Descarga.cancelado && cuenta != null &&
                    Regex("private|protected|log ?in|cookies|authenticat|registered users|empty media response|not authorized|nsfw", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
                // X responde "unavailable" en videos con restricción de edad si no hay sesión
                val quizaCuenta = !Descarga.cancelado && cuenta == "x" && !File(filesDir, "x.txt").exists() &&
                    e.message.orEmpty().contains("unavailable", ignoreCase = true)
                if (privado || quizaCuenta) {
                    Descarga.requiereSesion = cuenta
                    terminar("Video privado o que requiere cuenta. Abre Mali para iniciar sesión.")
                } else if (sinLimpia) {
                    Descarga.pendiente = Intent(intent)
                    terminar("Este TikTok solo está con marca de agua. Abre Mali para decidir.")
                } else {
                    val temporal403 = Regex("HTTP Error (403|429|5\\d\\d)|timed out|connection (reset|refused|aborted)|unable to resolve host",
                        RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
                    terminar(when {
                        Descarga.cancelado -> "Descarga cancelada."
                        Regex("No space left|ENOSPC", RegexOption.IGNORE_CASE)
                            .containsMatchIn(e.message.orEmpty()) -> "Falló la descarga: no hay espacio libre."
                        Regex("timed out|connection|resolve|network|IncompleteRead|Errno (7|101|104|110)",
                            RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty()) ->
                            "Falló la descarga por la conexión. Revisa tu internet e inténtalo de nuevo."
                        temporal403 -> "Falló la descarga. Espera unos segundos y vuelve a intentarlo, " +
                            "o cierra y vuelve a abrir la app."
                        else -> "Error: ${e.message}"
                    })
                }
            } finally {
                temporal.deleteRecursively()
                File(cacheDir, "entrada.mp4").delete()
                if (despierto.isHeld) despierto.release()
            }
        }
        return START_NOT_STICKY
    }

    private fun descargar(datos: Intent, temporal: File) {
        val enlace = datos.getStringExtra("enlace")!!
        val propio = datos.getStringExtra("nombre").orEmpty()
        val soloAudio = datos.getBooleanExtra("audio", false)
        val res = datos.getStringExtra("res")!!
        val host = Uri.parse(enlace).host?.lowercase() ?: ""

        val gif = datos.getBooleanExtra("gif", false)
        // Para convertir, se copia el video del teléfono y yt-dlp lo lee como archivo local
        val local = datos.data?.let { origen ->
            File(cacheDir, "entrada.mp4").also { copia ->
                contentResolver.openInputStream(origen)!!.use { e -> copia.outputStream().use { e.copyTo(it) } }
            }
        }
        val pedido = YoutubeDLRequest(if (local != null) "file://${local.path}" else enlace)
        if (local != null) pedido.addOption("--enable-file-urls")
        if (gif) pedido.addOption("--recode-video", "gif")
        pedido.addOption("--no-playlist")
        pedido.addOption("-o", "${temporal.path}/%(title).60s %(autonumber)s.%(ext)s")
        if (soloAudio) {
            pedido.addOption("-x")
            pedido.addOption("--audio-format", datos.getStringExtra("formato")!!)
            datos.getStringExtra("kbps")?.let { pedido.addOption("--audio-quality", "${it}K") }
        } else if (!gif) {
            val limite = if (res == "Mejor") "res" else "res:$res"
            pedido.addOption("-f", if (datos.getBooleanExtra("marca", false)) "bv*+ba/b"
                else "bv*[format_note!*=?watermarked]+ba/b[format_note!*=?watermarked]")
            pedido.addOption("-S", "$limite,vcodec:h264,acodec:aac")
            pedido.addOption("--merge-output-format", "mp4")
        }
        val cuenta = when {
            host.endsWith("instagram.com") -> "instagram"
            host == "x.com" || host.endsWith(".x.com") || host.endsWith("twitter.com") -> "x"
            host.endsWith("tiktok.com") -> "tiktok"
            else -> null
        }
        val cookies = cuenta?.let { File(filesDir, "$it.txt") }
        if (cookies?.exists() == true) pedido.addOption("--cookies", cookies.path)

        YoutubeDL.getInstance().execute(pedido, "job") { p, segundos, _ ->
            Descarga.restante = segundos
            val nuevo = p.toInt().coerceIn(0, 100)
            if (nuevo != Descarga.progreso) {
                Descarga.progreso = nuevo
                avisos.notify(1, aviso("avance", "Descargando... $nuevo%", nuevo))
            }
        }

        val carpeta = File(Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS), "Mali").apply { mkdirs() }
        val archivos = temporal.listFiles().orEmpty()
        check(archivos.isNotEmpty()) { "no se obtuvo ningún archivo" }
        var final = archivos[0]
        for (a in archivos) {
            val base = propio.ifEmpty { a.nameWithoutExtension.substringBeforeLast(" ") }
            var destino = File(carpeta, "$base.${a.extension}")
            var n = 2
            while (destino.exists()) destino = File(carpeta, "$base (${n++}).${a.extension}")
            a.copyTo(destino)
            final = destino
        }
        Descarga.mime = if (soloAudio) "audio/*" else if (gif) "image/gif" else "video/*"
        MediaScannerConnection.scanFile(this, arrayOf(final.path), null) { _, uri ->
            local?.delete()
            runCatching {
                Historial.agregar(this, final, uri, enlace,
                    if (soloAudio) "AUDIO" else if (gif) "GIF" else "VIDEO", datos.getStringExtra("mini"))
            }
            terminar("¡Descarga Terminada!\n${final.name}", uri)
        }
    }

    private fun terminar(texto: String, uri: Uri? = null) {
        Descarga.mensaje = texto
        Descarga.uri = uri
        Descarga.numero++
        Descarga.activa = false
        val abrir = uri?.let { Intent(Intent.ACTION_VIEW).setDataAndType(it, Descarga.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        stopForeground(true)
        avisos.notify(2, aviso("fin", texto.replace("\n", " "), abrir = abrir))
        stopSelf()
    }
}
