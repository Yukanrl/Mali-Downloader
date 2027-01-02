package cl.mail.downloader

import android.app.Activity
import android.app.DownloadManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import androidx.drawerlayout.widget.DrawerLayout
import android.view.View
import android.webkit.CookieManager
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.OpenableColumns
import android.os.*
import android.view.WindowManager
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.widget.*
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var url: EditText
    private lateinit var nombre: EditText
    private var modoAudio = false
    private var seccion = "video"
    private var elegido: Uri? = null
    private var nombreElegido = ""
    private lateinit var mp3: Selector
    private lateinit var elegir: Button
    private lateinit var tiempo: TextView
    private lateinit var formato: Selector
    private lateinit var titulo: TextView
    private lateinit var calidad: Selector
    private lateinit var previa: Previa
    private lateinit var barra: CatBar
    private lateinit var estado: TextView
    private lateinit var descargar: Button
    private lateinit var cancelar: Button
    private lateinit var abrir: Button
    private var ultimo: Uri? = null
    private lateinit var cajon: DrawerLayout
    private lateinit var gestos: GestureDetector
    private var tipoMime = "video/*"
    private var listo = false
    private val sitios = listOf("youtube.com", "youtu.be", "twitter.com", "x.com", "instagram.com", "tiktok.com")
    private val calidades = listOf("Seleccionar calidad", "Mejor", "1080", "720", "480", "360")

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
        fun forma(color: String, radio: Int = 24, borde: String = "#262626") = cristal(this, color, radio, borde)
        fun columna() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun poner(en: LinearLayout, v: View, arriba: Int = 10, alto: Int = -2) =
            en.addView(v, LinearLayout.LayoutParams(-1, alto).apply { topMargin = dp(arriba) })
        fun tarjeta(en: LinearLayout) = columna().also {
            it.background = forma("#121212", 28)
            it.setPadding(dp(16), dp(10), dp(16), dp(16))
            poner(en, it, 14)
        }
        fun texto(t: String, tam: Float, color: String = "#FFFFFF") = TextView(this).apply {
            text = t; textSize = tam; setTextColor(Color.parseColor(color))
        }
        fun boton(t: String, color: String = "#1F1F1F", accion: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; textSize = 15f
            background = forma(color, 30, color)
            stateListAnimator = null
            setOnClickListener { accion() }
        }
        fun campo(pista: String) = EditText(this).apply {
            hint = pista; textSize = 15f; isSingleLine = true
            background = forma("#1A1A1A", 20)
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        fun lista(opciones: List<String>) = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, opciones)
            background = forma("#1A1A1A", 20)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        // Pantalla principal
        val caja = columna().apply { setPadding(dp(18), dp(28), dp(18), dp(28)) }
        val cabecera = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        cabecera.addView(boton("☰") { cajon.openDrawer(Gravity.START) }.apply {
            textSize = 22f; contentDescription = "Abrir menú"
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        cabecera.addView(texto("Hola, soy Mali", 22f).apply { setPadding(dp(14), 0, 0, 0) })
        poner(caja, cabecera, 0)

        val portada = tarjeta(caja).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        portada.addView(ImageView(this).apply { setImageResource(R.drawable.gato) },
            LinearLayout.LayoutParams(dp(84), dp(84)))
        val saludo = columna().apply { setPadding(dp(14), 0, 0, 0) }
        titulo = texto("", 22f)
        saludo.addView(titulo)
        saludo.addView(texto("YouTube · X · Instagram · TikTok", 13f, "#D9772B"))
        portada.addView(saludo, LinearLayout.LayoutParams(0, -2, 1f))

        val datos = tarjeta(caja)
        url = campo("Pega tu enlace aquí")
        nombre = campo("Nombre (opcional)")
        calidad = Selector(this, "Calidad del video", listOf("Seleccionar calidad", "Mejor", "1080", "720", "480", "360"))
        formato = Selector(this, "Calidad del audio", listOf("Seleccionar calidad", "MP3 320 kbps",
            "MP3 256 kbps", "MP3 192 kbps", "MP3 128 kbps", "FLAC"))
        previa = Previa(this, calidad, formato)
        mp3 = Selector(this, "Calidad del MP3", listOf("Seleccionar calidad", "MP3 320 kbps",
            "MP3 256 kbps", "MP3 192 kbps", "MP3 128 kbps"))
        elegir = boton("Elegir video del teléfono") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*")
                .addCategory(Intent.CATEGORY_OPENABLE), 5)
        }
        listOf(url, previa, elegir, nombre, calidad, formato, mp3).forEach { poner(datos, it) }
        descargar = boton("Descargar", "#D9772B") { iniciar() }
        // Naranjo cuando se puede descargar y gris cuando está bloqueado
        descargar.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_enabled), forma("#D9772B", 30, "#D9772B"))
            addState(intArrayOf(), forma("#3A3A3A", 30, "#3A3A3A"))
        }
        poner(datos, descargar, 14, dp(54))

        val avance = tarjeta(caja)
        barra = CatBar(this)
        poner(avance, barra, 0, dp(58))
        tiempo = texto("", 12f, "#999999").apply { gravity = Gravity.END }
        poner(avance, tiempo, 2)
        estado = texto("Preparando y buscando actualizaciones...", 14f, "#CCCCCC")
        poner(avance, estado)
        cancelar = boton("✕  Cancelar") { Descarga.cancelado = true; YoutubeDL.getInstance().destroyProcessById("job") }
        abrir = boton("Abrir archivo") {
            ultimo?.let { lanzar(Intent(Intent.ACTION_VIEW).setDataAndType(it, tipoMime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        }
        poner(avance, cancelar)
        poner(avance, abrir)
        poner(avance, boton("Carpeta de descargas") { lanzar(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) })

        // Menú lateral
        val menu = columna().apply { setPadding(dp(16), dp(36), dp(16), dp(20)); isClickable = true }
        val marca = tarjeta(menu).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        marca.addView(ImageView(this).apply { setImageResource(R.drawable.gato) },
            LinearLayout.LayoutParams(dp(56), dp(56)))
        marca.addView(texto("Mali", 26f).apply { setPadding(dp(12), 0, 0, 0) })

        fun item(t: String, icono: Int) = boton(t, "#101010") {}.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setCompoundDrawablesRelativeWithIntrinsicBounds(icono, 0, 0, 0)
            compoundDrawablePadding = dp(14)
            setPadding(dp(16), 0, dp(16), 0)
            poner(menu, this, 8, dp(56))
        }
        val video = item("Descargar video", R.drawable.ic_video)
        val audio = item("Descargar audio", R.drawable.ic_audio)
        val gif = item("Descargar GIF (X)", R.drawable.ic_gif)
        val convertidor = item("Convertir a MP3", R.drawable.ic_conv)
        // El historial va siempre al final de las secciones
        val historial = item("Historial", R.drawable.ic_hist)
        val secciones = mapOf("video" to video, "audio" to audio, "gif" to gif, "convertir" to convertidor)
        fun modo(nueva: String) {
            if (nueva != seccion) { url.text.clear(); nombre.text.clear(); previa.limpiar() }
            seccion = nueva
            modoAudio = nueva == "audio"
            fun ver(v: View, si: Boolean) { v.visibility = if (si) View.VISIBLE else View.GONE }
            ver(url, nueva != "convertir")
            ver(calidad, nueva == "video")
            ver(formato, nueva == "audio")
            ver(elegir, nueva == "convertir")
            ver(mp3, nueva == "convertir")
            descargar.text = if (nueva == "convertir") "Convertir" else "Descargar"
            titulo.text = when (nueva) {
                "audio" -> "Descargar audio"; "gif" -> "Descargar GIF"
                "convertir" -> "Convertir a MP3"; else -> "Descargar video"
            }
            // Resalta el menú que está abierto
            for ((clave, b) in secciones) {
                val activo = clave == nueva
                b.background = if (activo) forma("#3D2512", 30, "#D9772B") else forma("#101010", 30, "#101010")
                b.setTextColor(Color.parseColor(if (activo) "#FFB066" else "#BBBBBB"))
            }
            cajon.closeDrawers()
        }
        secciones.forEach { (clave, b) -> b.setOnClickListener { modo(clave) } }
        historial.setOnClickListener {
            cajon.closeDrawers()
            startActivity(Intent(this, HistorialActivity::class.java))
        }

        menu.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        fun cuenta(t: String, accion: () -> Unit) =
            boton(t) { cajon.closeDrawers(); accion() }.also { poner(menu, it, 8, dp(52)) }
        botonesSesion = listOf("instagram" to "Instagram", "x" to "Twitter / X", "tiktok" to "TikTok")
            .map { (sitio, etiqueta) -> cuenta("Iniciar sesión en $etiqueta") {
                startActivity(Intent(this, LoginActivity::class.java).putExtra("sitio", sitio))
            } }
        botonCerrar = cuenta("Cerrar sesión") {
            listOf("instagram", "x", "tiktok").forEach { File(filesDir, "$it.txt").delete() }
            CookieManager.getInstance().removeAllCookies(null)
            aviso("Sesiones cerradas")
        }
        botonCerrar.visibility = View.GONE

        cajon = DrawerLayout(this)
        cajon.addView(ScrollView(this).apply { background = fondo(context); addView(caja) },
            DrawerLayout.LayoutParams(-1, -1))
        cajon.addView(ScrollView(this).apply {
            isFillViewport = true
            background = forma("#0C0C0C", 0)
            addView(menu)
        }, DrawerLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.8).toInt(), -1, Gravity.START))
        setContentView(cajon)
        modo("video")

        // Deslizar a la derecha abre el menú y a la izquierda lo cierra
        gestos = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: return false)
                if (Math.abs(dx) < 150 || Math.abs(dx) < 2 * Math.abs(e2.y - e1.y)) return false
                if (dx > 0) cajon.openDrawer(Gravity.START) else cajon.closeDrawer(Gravity.START)
                return false
            }
        })
        descargar.isEnabled = false
        recibir(intent)

        if (Build.VERSION.SDK_INT in 23..29)
            requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 2)

        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 3)

        thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
            } catch (e: Exception) {
                runOnUiThread { estado.text = "No se pudo iniciar: ${e.message}" }
                return@thread
            }
            // Busca actualizaciones de yt-dlp cada vez que se abre
            if (!Descarga.activa) runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
            }
            runOnUiThread { listo = true; if (!Descarga.activa) estado.text = "Listo." }
        }
    }

    // Permite usar "Compartir > Mali" desde otras apps
    private fun recibir(i: Intent) {
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { texto ->
            url.setText(Regex("https?://\\S+").find(texto)?.value ?: texto)
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); recibir(intent) }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestos.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (cajon.isDrawerOpen(Gravity.START)) cajon.closeDrawers() else super.onBackPressed()
    }

    private fun aviso(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun lanzar(i: Intent) {
        runCatching { startActivity(i) }.onFailure { aviso("No hay una app para abrirlo") }
    }

    private fun iniciar() {
        if (seccion == "convertir") return convertir()
        val enlace = url.text.toString().trim()
        val host = Uri.parse(enlace).host?.lowercase() ?: ""
        if (sitios.none { host == it || host.endsWith(".$it") }) {
            aviso("Pega un enlace de YouTube, Twitter/X, Instagram o TikTok")
            return
        }
        if (previa.ocupada(url.text.toString())) return
        if (seccion == "gif" && !(host == "x.com" || host.endsWith(".x.com") || host.endsWith("twitter.com"))) {
            aviso("Los GIF son solo de Twitter / X")
            return
        }
        val elegida = if (modoAudio) formato else calidad
        if (seccion != "gif" && elegida.selectedItemPosition == 0) {
            Ventana(this)
                .setTitle("Falta la calidad")
                .setMessage("Debes seleccionar una calidad antes de descargar.")
                .setPositiveButton("Entendido", null)
                .show()
            return
        }
        // Se necesita el doble del peso: archivo temporal y copia final
        val estimado = elegida.pesos[elegida.selectedItem.toString()] ?: 0L
        val libre = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        val necesario = maxOf(estimado * 2, 200L * 1024 * 1024)
        if (libre < necesario) {
            Ventana(this)
                .setTitle("No hay espacio suficiente")
                .setMessage("Se necesitan cerca de ${peso(necesario)} y quedan ${peso(libre)}. " +
                    "Libera espacio o elige una calidad menor.")
                .setPositiveButton("Entendido", null)
                .show()
            return
        }
        val soloAudio = modoAudio
        val partes = formato.selectedItem.toString().split(" ")
        val res = calidad.selectedItem.toString()
        val propio = nombre.text.toString().trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)

        val servicio = (Intent(this, DownloadService::class.java).apply {
            putExtra("enlace", enlace); putExtra("nombre", propio)
            putExtra("audio", soloAudio); putExtra("gif", seccion == "gif")
            putExtra("mini", previa.miniatura); putExtra("res", res)
            putExtra("formato", partes[0].lowercase()); putExtra("kbps", partes.getOrNull(1))
        })
        Descarga.empezar()
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(servicio) else startService(servicio)
        estado.clearAnimation()
    }

    private fun convertir() {
        val origen = elegido ?: return
        if (mp3.selectedItemPosition == 0) {
            Ventana(this).setTitle("Falta la calidad")
                .setMessage("Elige la calidad del MP3 antes de convertir.")
                .setPositiveButton("Entendido", null).show()
            return
        }
        val propio = nombre.text.toString().trim().ifEmpty { nombreElegido.substringBeforeLast(".") }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)
        val servicio = Intent(this, DownloadService::class.java).setData(origen)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra("enlace", "Archivo del teléfono").putExtra("nombre", propio)
            .putExtra("audio", true).putExtra("res", "")
            .putExtra("formato", "mp3").putExtra("kbps", mp3.selectedItem.toString().split(" ")[1])
        Descarga.empezar()
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(servicio) else startService(servicio)
    }

    override fun onActivityResult(codigo: Int, resultado: Int, data: Intent?) {
        val origen = data?.data ?: return
        if (codigo != 5 || resultado != RESULT_OK) return
        elegido = origen
        nombreElegido = contentResolver.query(origen, null, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
        } ?: "video.mp4"
        elegir.text = "✔ " + nombreElegido.take(28)
    }

    // Muestra el avance del servicio, aunque la app se haya cerrado y vuelto a abrir
    private val reloj = Handler(Looper.getMainLooper())
    private var visto = 0
    private lateinit var botonCerrar: View
    private var botonesSesion = listOf<Button>()
    private val revisar = object : Runnable {
        override fun run() {
            val haySesion = listOf("instagram", "x", "tiktok").any { File(filesDir, "$it.txt").exists() }
            botonCerrar.visibility = if (haySesion) View.VISIBLE else View.GONE
            listOf("instagram" to "Instagram", "x" to "Twitter / X", "tiktok" to "TikTok")
                .zip(botonesSesion).forEach { (sitio, boton) ->
                    val (archivo, etiqueta) = sitio
                    val texto = if (File(filesDir, "$archivo.txt").exists()) "✔ Sesión iniciada en $etiqueta"
                        else "Iniciar sesión en $etiqueta"
                    if (boton.text.toString() != texto) boton.text = texto
                }
            descargar.isEnabled = listo && !Descarga.activa &&
                (if (seccion == "convertir") elegido != null else !previa.ocupada(url.text.toString()))
            cancelar.visibility = if (Descarga.activa) View.VISIBLE else View.GONE
            abrir.visibility = if (!Descarga.activa && ultimo != null) View.VISIBLE else View.GONE
            barra.corriendo = Descarga.activa
            val s = Descarga.restante
            tiempo.text = when {
                !Descarga.activa -> ""
                Descarga.progreso >= 100 -> "Procesando..."
                s <= 0 -> "Calculando tiempo..."
                s >= 3600 -> "Quedan ≈ %d h %02d min".format(s / 3600, s % 3600 / 60)
                else -> "Quedan ≈ %d:%02d".format(s / 60, s % 60)
            }
            if (!Descarga.activa && seccion != "convertir") previa.revisar(url.text.toString(), listo)
            if (Descarga.activa) {
                barra.progress = Descarga.progreso
                estado.text = "Descargando... ${Descarga.progreso}%"
                abrir.isEnabled = false
            } else if (visto != Descarga.numero) {
                visto = Descarga.numero
                ultimo = Descarga.uri
                tipoMime = Descarga.mime
                abrir.isEnabled = Descarga.uri != null
                barra.progress = if (Descarga.uri != null) 100 else 0
                estado.text = Descarga.mensaje
                if (Descarga.uri != null) estado.startAnimation(AlphaAnimation(1f, 0.1f).apply {
                    duration = 400; repeatMode = Animation.REVERSE; repeatCount = 9
                })
            }
            Descarga.requiereSesion?.let {
                Descarga.requiereSesion = null
                preguntarSesion(it)
            }
            Descarga.pendiente?.let {
                Descarga.pendiente = null
                preguntarMarca(it)
            }
            reloj.postDelayed(this, 500)
        }
    }

    private fun preguntarMarca(pedido: Intent) {
        Ventana(this)
            .setTitle("Video con marca de agua")
            .setMessage("TikTok no ofrece una versión limpia de este video. " +
                "Se descargará con la marca de agua. ¿Deseas continuar?")
            .setPositiveButton("Continuar") { _, _ ->
                pedido.putExtra("marca", true)
                Descarga.empezar()
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(pedido) else startService(pedido)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun preguntarSesion(sitio: String) {
        Ventana(this)
            .setTitle("Inicia sesión")
            .setMessage("Este video es privado o puede requerir una cuenta. ¿Quieres iniciar sesión para continuar? " +
                "Después presiona Descargar otra vez.")
            .setPositiveButton("Iniciar sesión") { _, _ ->
                startActivity(Intent(this, LoginActivity::class.java).putExtra("sitio", sitio))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    override fun onResume() { super.onResume(); reloj.post(revisar) }
    override fun onPause() { super.onPause(); reloj.removeCallbacks(revisar) }
}
