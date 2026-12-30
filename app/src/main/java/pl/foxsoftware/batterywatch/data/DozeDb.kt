package pl.foxsoftware.batterywatch.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** A recorded Doze sleep session (Deep Doze, Forced Deep Doze, or Light Doze). */
data class DozeSessionRecord(
    val id: Long = 0,
    val startTs: Long,
    val endTs: Long,
    /** "FORCED_DEEP" | "DEEP" | "LIGHT" | "AWAKE_BLOCKED" */
    val mode: String,
    val startLevel: Int,
    val endLevel: Int,
    val mahUsed: Double,
    val breakerReason: String,
    /** Comma-separated wakelock tags seen resisting or breaking Doze. */
    val breakerWakelocks: String,
    /** Comma-separated packages exempt or holding wakelocks that resisted Deep Doze. */
    val resistingApps: String,
) {
    val durationMs: Long get() = (endTs - startTs).coerceAtLeast(0L)
    val levelDrop: Int get() = (startLevel - endLevel).coerceAtLeast(0)
}

/** A discrete Doze or Auto-Close event for the forensic timeline. */
data class DozeEventRecord(
    val id: Long = 0,
    val timestamp: Long,
    /** "SCREEN_OFF" | "FORCED_DEEP" | "ENTER_DEEP" | "ENTER_LIGHT" | "MAINTENANCE" | "EXIT_DOZE" | "AUTO_CLOSE" | "UNFORCE" */
    val eventType: String,
    val state: String,
    val detail: String,
)

/** SQLite persistence for Doze sessions, wake/breaker attribution, and auto-close event logs. */
class DozeDb(context: Context) : SQLiteOpenHelper(context, "doze.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE doze_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                mode TEXT NOT NULL,
                start_level INTEGER NOT NULL,
                end_level INTEGER NOT NULL,
                mah_used REAL NOT NULL,
                breaker_reason TEXT NOT NULL,
                breaker_wakelocks TEXT NOT NULL,
                resisting_apps TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE doze_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                event_type TEXT NOT NULL,
                state TEXT NOT NULL,
                detail TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_doze_sessions_ts ON doze_sessions(start_ts DESC)")
        db.execSQL("CREATE INDEX idx_doze_events_ts ON doze_events(ts DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun saveSession(s: DozeSessionRecord): Long {
        val cutoff = (System.currentTimeMillis() - 30 * 86_400_000L).toString()
        writableDatabase.delete("doze_sessions", "start_ts < ?", arrayOf(cutoff))
        return writableDatabase.insert(
            "doze_sessions", null,
            ContentValues().apply {
                put("start_ts", s.startTs)
                put("end_ts", s.endTs)
                put("mode", s.mode)
                put("start_level", s.startLevel)
                put("end_level", s.endLevel)
                put("mah_used", s.mahUsed)
                put("breaker_reason", s.breakerReason)
                put("breaker_wakelocks", s.breakerWakelocks)
                put("resisting_apps", s.resistingApps)
            },
        )
    }

    fun sessions(limit: Int = 40): List<DozeSessionRecord> = readableDatabase.rawQuery(
        "SELECT id, start_ts, end_ts, mode, start_level, end_level, mah_used, breaker_reason, breaker_wakelocks, resisting_apps " +
            "FROM doze_sessions ORDER BY start_ts DESC LIMIT ?",
        arrayOf(limit.toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                DozeSessionRecord(
                    id = c.getLong(0),
                    startTs = c.getLong(1),
                    endTs = c.getLong(2),
                    mode = c.getString(3),
                    startLevel = c.getInt(4),
                    endLevel = c.getInt(5),
                    mahUsed = c.getDouble(6),
                    breakerReason = c.getString(7),
                    breakerWakelocks = c.getString(8),
                    resistingApps = c.getString(9),
                ),
            )
        }
    }

    fun logEvent(eventType: String, state: String, detail: String, ts: Long = System.currentTimeMillis()) {
        val cutoff = (ts - 14 * 86_400_000L).toString()
        writableDatabase.delete("doze_events", "ts < ?", arrayOf(cutoff))
        writableDatabase.insert(
            "doze_events", null,
            ContentValues().apply {
                put("ts", ts)
                put("event_type", eventType)
                put("state", state)
                put("detail", detail)
            },
        )
    }

    fun events(limit: Int = 80): List<DozeEventRecord> = readableDatabase.rawQuery(
        "SELECT id, ts, event_type, state, detail FROM doze_events ORDER BY ts DESC LIMIT ?",
        arrayOf(limit.toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                DozeEventRecord(
                    id = c.getLong(0),
                    timestamp = c.getLong(1),
                    eventType = c.getString(2),
                    state = c.getString(3),
                    detail = c.getString(4),
                ),
            )
        }
    }

    fun clearAll() {
        writableDatabase.delete("doze_sessions", null, null)
        writableDatabase.delete("doze_events", null, null)
    }
}

/** Preferences for EnforceDoze automation and per-app Auto-Close on leave / recents removal. */
class DozePrefs(context: Context) {
    private val sp = context.getSharedPreferences("enforce_doze_prefs", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** Delay after screen turns off before forcing Deep Doze (seconds). 0 = Immediate. */
    var delaySeconds: Int
        get() = sp.getInt("delay_s", 0).coerceIn(0, 1800)
        set(v) = sp.edit().putInt("delay_s", v.coerceIn(0, 1800)).apply()

    /** Disable motion sensors so device movement does not break Deep Doze (from EnforceDoze). */
    var disableMotion: Boolean
        get() = sp.getBoolean("disable_motion", true)
        set(v) = sp.edit().putBoolean("disable_motion", v).apply()

    /** Allow forcing Deep Doze while plugged in to a charger. */
    var allowWhileCharging: Boolean
        get() = sp.getBoolean("allow_charging", false)
        set(v) = sp.edit().putBoolean("allow_charging", v).apply()

    /** Apply Android version-aware Doze timeouts (Comatose+ style) so Deep Doze sticks on OriginOS 7. */
    var tuneDozeConstants: Boolean
        get() = sp.getBoolean("tune_doze_constants", true)
        set(v) = sp.edit().putBoolean("tune_doze_constants", v).apply()

    /** Keep Forced Deep Doze active even while screen is on / unlocked until the user taps Exit Doze or disables it. */
    var keepForcedOnUnlock: Boolean
        get() = sp.getBoolean("keep_forced_on_unlock", true)
        set(v) = sp.edit().putBoolean("keep_forced_on_unlock", v).apply()

    /** Persisted flag so START_STICKY restarts on OriginOS remember Force Deep Doze was active. */
    var forcedActive: Boolean
        get() = sp.getBoolean("forced_active", false)
        set(v) = sp.edit().putBoolean("forced_active", v).apply()

    /** Tracks whether we wrote device_idle_constants / device_config so we can cleanly restore defaults. */
    var constantsApplied: Boolean
        get() = sp.getBoolean("constants_applied", false)
        set(v) = sp.edit().putBoolean("constants_applied", v).apply()

    /** Auto-close user-selected apps when left or swiped away from recents (via Shizuku). */
    var autoCloseEnabled: Boolean
        get() = sp.getBoolean("auto_close_on", false)
        set(v) = sp.edit().putBoolean("auto_close_on", v).apply()

    /** Grace delay in seconds after leaving a selected app before force-stopping it (0 = screen-off only). */
    var autoCloseDelaySeconds: Int
        get() = sp.getInt("auto_close_delay_s", 10)
        set(v) = sp.edit().putInt("auto_close_delay_s", v).apply()

    var autoClosePackages: Set<String>
        get() = sp.getStringSet("auto_close_pkgs", emptySet())?.toSet().orEmpty()
        set(v) = sp.edit().putStringSet("auto_close_pkgs", v.toSet()).apply()

    fun setAutoClosePackage(pkg: String, enable: Boolean): Set<String> {
        val next = if (enable) autoClosePackages + pkg else autoClosePackages - pkg
        autoClosePackages = next
        return next
    }

    /** Apps explicitly restricted by the user inside AritraBatt (quarantine presets, bg/wakelock off, restrict). */
    var enforcedRestrictedPackages: Set<String>
        get() = sp.getStringSet("enforced_restricted_pkgs", emptySet())?.toSet().orEmpty()
        set(v) = sp.edit().putStringSet("enforced_restricted_pkgs", v.toSet()).apply()

    fun setEnforcedRestrictedPackage(pkg: String, enable: Boolean): Set<String> {
        val next = if (enable) enforcedRestrictedPackages + pkg else enforcedRestrictedPackages - pkg
        enforcedRestrictedPackages = next
        return next
    }

    /** Automatically stop & re-enforce manually restricted apps (AritraBatt + System Settings) on screen off. */
    var enforceRestrictedOnScreenOff: Boolean
        get() = sp.getBoolean("enforce_restricted_screen_off", true)
        set(v) = sp.edit().putBoolean("enforce_restricted_screen_off", v).apply()

    /** Send a detailed morning overnight drain notification (piggybacks on screen-on / 15m HistoryWorker). */
    var morningReportEnabled: Boolean
        get() = sp.getBoolean("morning_report_enabled", true)
        set(v) = sp.edit().putBoolean("morning_report_enabled", v).apply()

    /** Local YYYY-MM-DD key of the last morning overnight report delivered (prevents duplicates). */
    var lastMorningReportDay: String
        get() = sp.getString("last_morning_report_day", "") ?: ""
        set(v) = sp.edit().putString("last_morning_report_day", v).apply()

    /** Timestamp of last "EnforceDoze was turned off by phone" alert (for 15m rate-limiting). */
    var dozeOffAlertShownAt: Long
        get() = sp.getLong("doze_off_alert_at", 0L)
        set(v) = sp.edit().putLong("doze_off_alert_at", v).apply()

    /** Backoff counter for rapid restarts after OEM kills / Recents swipes (resets once stable >= 2m). */
    var rapidKillCount: Int
        get() = sp.getInt("rapid_kill_count", 0)
        set(v) = sp.edit().putInt("rapid_kill_count", v.coerceAtLeast(0)).apply()

    var lastServiceStartTs: Long
        get() = sp.getLong("last_service_start_ts", 0L)
        set(v) = sp.edit().putLong("last_service_start_ts", v).apply()
}
