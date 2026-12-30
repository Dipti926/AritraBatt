package pl.foxsoftware.batterywatch.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import pl.foxsoftware.batterywatch.domain.HealthReading
import pl.foxsoftware.batterywatch.domain.TopologyMode

/** Saved charger & cable speed benchmark result. */
data class ChargerTestResult(
    val id: Long = 0,
    val name: String,
    val timestamp: Long,
    val peakW: Double,
    val avgW: Double,
    val avgCurrentMa: Int,
    val startLevel: Int,
    val endLevel: Int,
    val maxTempC: Double,
    val plugType: String?,
)

enum class AppThemeMode {
    DYNAMIC_AMOLED,
    DYNAMIC_SYSTEM,
    EXPRESSIVE_LIGHT,
    AMOLED_AMBER,
}

/** Active full-discharge capacity test state. */
data class DischargeTestState(
    val startTs: Long,
    val startLevel: Int,
    val startCounterUah: Long?,
)

/** SQLite storage for saved full-charge health readings and charger/cable tests. */
class HealthDb(context: Context) : SQLiteOpenHelper(context, "health.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE health_readings (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                start_level INTEGER NOT NULL,
                end_level INTEGER NOT NULL,
                full_mah REAL NOT NULL,
                mah_added REAL NOT NULL,
                avg_temp REAL NOT NULL,
                r_squared REAL,
                source TEXT NOT NULL,
                multiplier REAL NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE charger_tests (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                ts INTEGER NOT NULL,
                peak_w REAL NOT NULL,
                avg_w REAL NOT NULL,
                avg_ma INTEGER NOT NULL,
                start_level INTEGER NOT NULL,
                end_level INTEGER NOT NULL,
                max_temp REAL NOT NULL,
                plug TEXT
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun saveReading(r: HealthReading): Long = writableDatabase.insert(
        "health_readings", null,
        ContentValues().apply {
            put("ts", r.timestamp)
            put("start_level", r.startLevelPct)
            put("end_level", r.endLevelPct)
            put("full_mah", r.measuredFullMah)
            put("mah_added", r.mahAdded)
            put("avg_temp", r.avgTempC)
            r.rSquared?.let { put("r_squared", it) }
            put("source", r.source)
            put("multiplier", r.topologyMultiplier)
        },
    )

    fun readings(limit: Int = 50): List<HealthReading> = readableDatabase.rawQuery(
        "SELECT id, ts, start_level, end_level, full_mah, mah_added, avg_temp, r_squared, source, multiplier " +
            "FROM health_readings ORDER BY ts DESC LIMIT ?",
        arrayOf(limit.toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                HealthReading(
                    id = c.getLong(0),
                    timestamp = c.getLong(1),
                    startLevelPct = c.getInt(2),
                    endLevelPct = c.getInt(3),
                    measuredFullMah = c.getDouble(4),
                    mahAdded = c.getDouble(5),
                    avgTempC = c.getDouble(6),
                    rSquared = if (c.isNull(7)) null else c.getDouble(7),
                    source = c.getString(8),
                    topologyMultiplier = c.getDouble(9),
                ),
            )
        }
    }

    fun clearReadings() {
        writableDatabase.delete("health_readings", null, null)
    }

    fun saveChargerTest(t: ChargerTestResult): Long = writableDatabase.insert(
        "charger_tests", null,
        ContentValues().apply {
            put("name", t.name)
            put("ts", t.timestamp)
            put("peak_w", t.peakW)
            put("avg_w", t.avgW)
            put("avg_ma", t.avgCurrentMa)
            put("start_level", t.startLevel)
            put("end_level", t.endLevel)
            put("max_temp", t.maxTempC)
            put("plug", t.plugType)
        },
    )

    fun chargerTests(limit: Int = 30): List<ChargerTestResult> = readableDatabase.rawQuery(
        "SELECT id, name, ts, peak_w, avg_w, avg_ma, start_level, end_level, max_temp, plug " +
            "FROM charger_tests ORDER BY ts DESC LIMIT ?",
        arrayOf(limit.toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                ChargerTestResult(
                    id = c.getLong(0),
                    name = c.getString(1),
                    timestamp = c.getLong(2),
                    peakW = c.getDouble(3),
                    avgW = c.getDouble(4),
                    avgCurrentMa = c.getInt(5),
                    startLevel = c.getInt(6),
                    endLevel = c.getInt(7),
                    maxTempC = c.getDouble(8),
                    plugType = c.getString(9),
                ),
            )
        }
    }

    fun deleteChargerTest(id: Long) {
        writableDatabase.delete("charger_tests", "id = ?", arrayOf(id.toString()))
    }
}

/** Preferences for battery calibration, dual-cell topology override, theme, and benchmarks. */
class BatteryAppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("battery_app_prefs", Context.MODE_PRIVATE)

    var topologyMode: TopologyMode
        get() = runCatching { TopologyMode.valueOf(sp.getString("topology_mode", TopologyMode.AUTO.name)!!) }
            .getOrDefault(TopologyMode.AUTO)
        set(v) = sp.edit().putString("topology_mode", v.name).apply()

    /** 0 = auto-detect from device database / batterystats / sysfs. */
    var designCapacityOverrideMah: Int
        get() = sp.getInt("design_cap_override", 0)
        set(v) = sp.edit().putInt("design_cap_override", v.coerceIn(0, 15000)).apply()

    var themeMode: AppThemeMode
        get() {
            val migrated = sp.getBoolean("v230_dynamic_theme_migrated", false)
            val stored = sp.getString("theme_mode", null)
            if (!migrated) {
                sp.edit().putBoolean("v230_dynamic_theme_migrated", true).apply()
                if (stored == null || stored == AppThemeMode.AMOLED_AMBER.name) {
                    sp.edit().putString("theme_mode", AppThemeMode.DYNAMIC_AMOLED.name).apply()
                    return AppThemeMode.DYNAMIC_AMOLED
                }
            }
            return runCatching { AppThemeMode.valueOf(stored ?: AppThemeMode.DYNAMIC_AMOLED.name) }
                .getOrDefault(AppThemeMode.DYNAMIC_AMOLED)
        }
        set(v) = sp.edit()
            .putBoolean("v230_dynamic_theme_migrated", true)
            .putString("theme_mode", v.name)
            .apply()

    var overnightDetectEnabled: Boolean
        get() = sp.getBoolean("overnight_enabled", true)
        set(v) = sp.edit().putBoolean("overnight_enabled", v).apply()

    /** Remind once per week to charge continuously for at least 65% for accurate battery health calibration. */
    var calibrationReminderEnabled: Boolean
        get() = sp.getBoolean("cal_reminder_enabled", true)
        set(v) = sp.edit().putBoolean("cal_reminder_enabled", v).apply()

    var lastFullChargeCalibrationTs: Long
        get() = sp.getLong("last_full_cal_ts", 0L)
        set(v) = sp.edit().putLong("last_full_cal_ts", v).apply()

    var lastCalibrationReminderTs: Long
        get() = sp.getLong("last_cal_reminder_ts", 0L)
        set(v) = sp.edit().putLong("last_cal_reminder_ts", v).apply()

    var appCountSinceTs: Long
        get() = sp.getLong("app_count_since_ts", 0L).let {
            if (it == 0L) {
                val now = System.currentTimeMillis()
                sp.edit().putLong("app_count_since_ts", now).apply()
                now
            } else it
        }
        set(v) = sp.edit().putLong("app_count_since_ts", v).apply()

    var dischargeTest: DischargeTestState?
        get() {
            val ts = sp.getLong("dt_start_ts", 0L)
            if (ts <= 0L) return null
            val lvl = sp.getInt("dt_start_lvl", -1)
            if (lvl < 0) return null
            val c = sp.getLong("dt_start_counter", -1L).takeIf { it > 0 }
            return DischargeTestState(ts, lvl, c)
        }
        set(v) = sp.edit().apply {
            if (v == null) {
                remove("dt_start_ts").remove("dt_start_lvl").remove("dt_start_counter")
            } else {
                putLong("dt_start_ts", v.startTs)
                putInt("dt_start_lvl", v.startLevel)
                putLong("dt_start_counter", v.startCounterUah ?: -1L)
            }
        }.apply()

    fun resetCurrentConvention(context: Context) {
        context.getSharedPreferences("current_convention", Context.MODE_PRIVATE).edit().clear().apply()
    }
}
