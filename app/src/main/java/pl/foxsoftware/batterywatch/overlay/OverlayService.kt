package pl.foxsoftware.batterywatch.overlay

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.LiveBattery
import kotlin.math.abs

/** Wartości, które użytkownik może pokazać w dymku (w tej kolejności). */
enum class OverlayField(val key: String, val unit: String, @StringRes val label: Int) {
    CURRENT("ma", "mA", R.string.overlay_field_current),
    POWER("w", "W", R.string.overlay_field_power),
    TEMPERATURE("c", "°C", R.string.overlay_field_temp),
    LEVEL("pct", "%", R.string.overlay_field_level),
    VOLTAGE("v", "V", R.string.overlay_field_voltage),
    ;

    companion object {
        val DEFAULT = setOf(CURRENT, POWER, TEMPERATURE)
    }
}

/** Ustawienia nakładki: włączona przez użytkownika, wybrane pola i ostatnia pozycja na ekranie (px). */
class OverlayPrefs(context: Context) {
    private val sp = context.getSharedPreferences("overlay", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** Pola pokazywane w dymku; nigdy puste (UI nie pozwala odznaczyć ostatniego). */
    var fields: Set<OverlayField>
        get() = sp.getStringSet("fields", null)
            ?.mapNotNull { k -> OverlayField.entries.firstOrNull { it.key == k } }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: OverlayField.DEFAULT
        set(v) = sp.edit().putStringSet("fields", v.map { it.key }.toSet()).apply()

    /** -1 = jeszcze nie ustawiono (domyślna pozycja). */
    var x: Int
        get() = sp.getInt("x", -1)
        set(v) = sp.edit().putInt("x", v).apply()

    var y: Int
        get() = sp.getInt("y", -1)
        set(v) = sp.edit().putInt("y", v).apply()
}

/**
 * Pływająca nakładka nad innymi aplikacjami: bieżący prąd ładowania/rozładowania, moc i temperatura.
 * Odświeża co 2 s, tylko przy włączonym ekranie (bez blokady CPU).
 *
 * Wyłączanie: długie przytrzymanie dymka pokazuje „✕”, akcja „Ukryj” w powiadomieniu albo przełącznik
 * na ekranie Na żywo. Każde z nich zapisuje `enabled = false`, więc nakładka nie wraca sama.
 */
class OverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: OverlayPrefs
    private lateinit var reader: DeviceReader
    private lateinit var wm: WindowManager

    private var root: LinearLayout? = null
    private lateinit var label: TextView
    private lateinit var close: TextView
    private lateinit var params: WindowManager.LayoutParams
    private var loop: Job? = null
    private var last: LiveBattery? = null

    private val hideClose = Runnable { if (::close.isInitialized) close.visibility = View.GONE }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> stopLoop()
                Intent.ACTION_SCREEN_ON -> startLoop()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = OverlayPrefs(this)
        reader = DeviceReader(this)
        wm = getSystemService(WindowManager::class.java)
        createChannel(this)
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Najpierw startForeground: usługa uruchomiona przez startForegroundService musi to zrobić zawsze
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        if (intent?.action == ACTION_STOP || !prefs.enabled || !Settings.canDrawOverlays(this)) {
            if (intent?.action == ACTION_STOP) prefs.enabled = false
            shutdown()
            return START_NOT_STICKY
        }
        if (root == null) {
            addOverlay()
            // Zmiana pól w aplikacji: przerysuj od razu, bez czekania na kolejny odczyt
            scope.launch { _fieldsChanged.collect { last?.let { render(it) } } }
        }
        _running.value = true
        if (getSystemService(PowerManager::class.java).isInteractive) startLoop()
        return START_STICKY
    }

    private fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun addOverlay() {
        label = TextView(this).apply {
            textSize = 13f
            setTextColor(COLOR_DISCHARGE)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            background = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat()
                setColor(BG)
            }
            text = "…"
        }
        close = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.overlay_close_desc)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE0C62828.toInt())
            }
            visibility = View.GONE
            setOnClickListener {
                prefs.enabled = false
                shutdown()
            }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label)
            addView(close, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginStart = dp(6f) })
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.x.takeIf { it >= 0 } ?: dp(12f)
            y = prefs.y.takeIf { it >= 0 } ?: dp(120f)
        }
        label.setOnTouchListener(DragListener())
        root = layout
        // Zapisana pozycja może leżeć poza ekranem (np. z orientacji poziomej) – sprowadź ją na ekran
        clampToScreen()
        // Dymek rośnie po pierwszym odczycie („…” → wartości) i przy zmianie pól: dosuń go wtedy na ekran
        layout.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
            if (r - l == or - ol && b - t == ob - ot) return@addOnLayoutChangeListener
            val oldX = params.x
            val oldY = params.y
            clampToScreen()
            if (params.x != oldX || params.y != oldY) runCatching { wm.updateViewLayout(v, params) }
        }
        wm.addView(layout, params)
    }

    /**
     * Pilnuje, żeby dymek był w całości na ekranie. Pozycja z ustawień mogła zostać zapisana w orientacji
     * poziomej albo po przeciągnięciu za krawędź; z FLAG_LAYOUT_NO_LIMITS okno leżałoby wtedy poza ekranem.
     */
    private fun clampToScreen() {
        val r = root ?: return
        val bounds = wm.currentWindowMetrics.bounds
        // Przed pierwszym rozmieszczeniem widok nie ma jeszcze rozmiaru, więc go mierzymy
        if (r.width == 0) r.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val w = r.width.takeIf { it > 0 } ?: r.measuredWidth
        val h = r.height.takeIf { it > 0 } ?: r.measuredHeight
        params.x = params.x.coerceIn(0, (bounds.width() - w).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (bounds.height() - h).coerceAtLeast(0))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val r = root ?: return
        // Po obrocie ekranu dymek mógłby wyjechać poza krawędź; przesuwamy go tylko w oknie, bez zapisu
        clampToScreen()
        runCatching { wm.updateViewLayout(r, params) }
    }

    /** Przeciąganie, dotknięcie (otwiera aplikację) i długie przytrzymanie (pokazuje „✕”). */
    private inner class DragListener : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@OverlayService).scaledTouchSlop
        private var startX = 0
        private var startY = 0
        private var downX = 0f
        private var downY = 0f
        private var moved = false
        private var longPressed = false
        private val longPress = Runnable {
            longPressed = true
            close.visibility = View.VISIBLE
            handler.removeCallbacks(hideClose)
            handler.postDelayed(hideClose, CLOSE_VISIBLE_MS)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downX = e.rawX
                    downY = e.rawY
                    moved = false
                    longPressed = false
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true
                        handler.removeCallbacks(longPress)
                    }
                    if (moved) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        clampToScreen()
                        root?.let { wm.updateViewLayout(it, params) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    when {
                        moved -> {
                            prefs.x = params.x
                            prefs.y = params.y
                        }
                        !longPressed -> openApp()
                    }
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
            }
            return true
        }
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_LIVE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    private fun startLoop() {
        if (root == null || loop?.isActive == true) return
        loop = scope.launch {
            while (isActive) {
                val live = withContext(Dispatchers.IO) { reader.live() }
                render(live)
                delay(REFRESH_MS)
            }
        }
    }

    private fun stopLoop() {
        loop?.cancel()
        loop = null
    }

    private fun render(b: LiveBattery) {
        if (root == null) return
        last = b
        val charging = b.dischargeMa < 0
        val sign = if (charging) "+" else "−"
        val fields = prefs.fields
        // Znak kierunku przy pierwszej wartości prądu/mocy
        val signOn = OverlayField.entries.firstOrNull { it in fields && (it == OverlayField.CURRENT || it == OverlayField.POWER) }
        val nextText = OverlayField.entries.filter { it in fields }.joinToString(" · ") { f ->
            val s = if (f == signOn) sign else ""
            when (f) {
                OverlayField.CURRENT -> "$s${abs(b.dischargeMa)} mA"
                OverlayField.POWER -> s + "%.1f W".format(abs(b.powerMw) / 1000)
                OverlayField.TEMPERATURE -> "%.1f °C".format(b.temperatureC)
                OverlayField.LEVEL -> "${b.levelPct}%"
                OverlayField.VOLTAGE -> "%.2f V".format(b.voltageMv / 1000.0)
            }
        }
        val nextColor = if (charging) COLOR_CHARGE else COLOR_DISCHARGE
        if (label.text != nextText) label.text = nextText
        if (label.currentTextColor != nextColor) label.setTextColor(nextColor)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_LIVE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val hide = PendingIntent.getService(
            this, 11, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
            .setContentTitle(getString(R.string.notif_overlay_title))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.overlay_hide), hide).build())
            .build()
    }

    private fun shutdown() {
        removeOverlay()
        _running.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun removeOverlay() {
        stopLoop()
        handler.removeCallbacksAndMessages(null)
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }

    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        removeOverlay()
        scope.cancel()
        _running.value = false
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "pl.foxsoftware.batterywatch.STOP_OVERLAY"
        private const val CHANNEL = "overlay"
        private const val NOTIF_ID = 110
        private const val REFRESH_MS = 2_000L
        private const val CLOSE_VISIBLE_MS = 3_000L
        private const val BG = 0xCC000000.toInt()
        private const val COLOR_CHARGE = 0xFF69F0AE.toInt()
        private const val COLOR_DISCHARGE = 0xFFFFAB40.toInt()

        private val _fieldsChanged = MutableStateFlow(0)

        /** Zapisuje wybrane pola i odświeża działającą nakładkę. */
        fun setFields(context: Context, fields: Set<OverlayField>) {
            if (fields.isEmpty()) return
            OverlayPrefs(context).fields = fields
            _fieldsChanged.value++
        }

        private val _running = MutableStateFlow(false)
        /** Czy nakładka jest teraz na ekranie (ten sam proces co UI). */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_overlay), NotificationManager.IMPORTANCE_MIN),
            )
        }

        /** Włącza nakładkę. @return false, gdy brak uprawnienia albo system nie pozwolił uruchomić usługi. */
        fun enable(context: Context): Boolean {
            OverlayPrefs(context).enabled = true
            if (!Settings.canDrawOverlays(context)) return false
            return try {
                context.startForegroundService(Intent(context, OverlayService::class.java))
                true
            } catch (_: ForegroundServiceStartNotAllowedException) {
                false
            } catch (_: IllegalStateException) {
                false
            }
        }

        /** Wyłącza nakładkę na stałe (do ponownego włączenia przełącznikiem). */
        fun disable(context: Context) {
            OverlayPrefs(context).enabled = false
            _running.value = false
            context.stopService(Intent(context, OverlayService::class.java))
        }

        /**
         * Przywraca nakładkę po restarcie procesu, jeśli użytkownik ją włączył.
         * Gdy uprawnienia brak (np. odmówił w ustawieniach), zapomina o włączeniu.
         */
        fun sync(context: Context) {
            val prefs = OverlayPrefs(context)
            if (!prefs.enabled) return
            if (!Settings.canDrawOverlays(context)) {
                prefs.enabled = false
            } else if (!_running.value) {
                enable(context)
            }
        }
    }
}
