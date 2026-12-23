package pl.foxsoftware.batterywatch.domain

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.ShizukuShell

/** Wpis w dzienniku zmian, z danymi do cofnięcia. */
data class AppliedAction(
    val id: Long,
    val description: String,
    val kind: String, // "global" | "system" | "shell"
    val key: String,
    val undoValue: String,
)

class ActionExecutor(private val context: Context) {

    private val prefs = context.getSharedPreferences("actions", Context.MODE_PRIVATE)

    private fun str(id: Int, vararg args: Any): String = context.getString(id, *args)
    private fun error(output: String) = str(R.string.msg_error, output.take(200))

    /** @return komunikat dla użytkownika. */
    suspend fun execute(action: FixAction): String = execute(action, action.label.resolve(context))

    private suspend fun execute(action: FixAction, label: String): String = when (action) {
        is FixAction.SetGlobal -> {
            val cr = context.contentResolver
            val old = Settings.Global.getString(cr, action.key) ?: UNSET
            try {
                Settings.Global.putInt(cr, action.key, action.value)
                log(label, "global", action.key, old)
                str(R.string.msg_done, label)
            } catch (_: SecurityException) {
                str(R.string.msg_no_write_secure)
            }
        }

        is FixAction.SetSystem -> {
            if (!Settings.System.canWrite(context)) {
                open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
                str(R.string.msg_allow_modify_settings)
            } else {
                val cr = context.contentResolver
                val old = Settings.System.getString(cr, action.key) ?: UNSET
                Settings.System.putInt(cr, action.key, action.value)
                log(label, "system", action.key, old)
                str(R.string.msg_done, label)
            }
        }

        is FixAction.ShellCommand -> {
            if (ShizukuShell.hasPermission()) {
                val r = ShizukuShell.run(action.command)
                if (r.ok) {
                    action.undoCommand?.let { log(label, "shell", action.command, it) }
                    str(R.string.msg_done, label)
                } else {
                    error(r.output)
                }
            } else {
                action.fallback?.let { execute(it) } ?: str(R.string.msg_needs_shizuku)
            }
        }

        is FixAction.OpenSettings -> {
            val intent = Intent(action.intentAction)
            action.packageName?.let { intent.data = Uri.parse("package:$it") }
            action.component?.let { intent.component = ComponentName.unflattenFromString(it) }
            open(intent)
            str(R.string.msg_opening, label)
        }

        is FixAction.RestrictApp -> restrict(action.packageName)
    }

    private suspend fun restrict(pkg: String): String {
        if (!ShizukuShell.hasPermission()) {
            openAppBattery(pkg)
            return str(R.string.msg_restrict_no_shizuku)
        }
        val p = AppControlCodec.quote(pkg)
        val oldBucket = ShizukuShell.run("am get-standby-bucket $p").output.trim().toIntOrNull() ?: 10
        val oldOp = Regex("""RUN_ANY_IN_BACKGROUND: (\w+)""")
            .find(ShizukuShell.run("cmd appops get $p RUN_ANY_IN_BACKGROUND").output)?.groupValues?.get(1) ?: "allow"
        val oldWl = Regex("""WAKE_LOCK: (\w+)""")
            .find(ShizukuShell.run("cmd appops get $p WAKE_LOCK").output)?.groupValues?.get(1) ?: "allow"
        val cmd = "cmd appops set $p RUN_ANY_IN_BACKGROUND ignore; " +
            "cmd appops set --user 0 $p RUN_ANY_IN_BACKGROUND ignore; " +
            "cmd appops set $p RUN_IN_BACKGROUND ignore; " +
            "cmd appops set $p WAKE_LOCK ignore; " +
            "cmd appops set --user 0 $p WAKE_LOCK ignore; " +
            "am set-standby-bucket $p restricted; " +
            "dumpsys deviceidle whitelist -$p; " +
            "am force-stop $p"
        val r = ShizukuShell.run(cmd)
        if (!r.ok && r.output.isNotBlank()) return error(r.output)
        pl.foxsoftware.batterywatch.data.DozePrefs(context).setEnforcedRestrictedPackage(pkg, true)
        pl.foxsoftware.batterywatch.doze.EnforceDozeService.sync(context)
        log(
            str(R.string.log_restricted, pkg), "shell", pkg,
            "cmd appops set $p RUN_ANY_IN_BACKGROUND $oldOp; " +
                "cmd appops set --user 0 $p RUN_ANY_IN_BACKGROUND $oldOp; " +
                "cmd appops set $p RUN_IN_BACKGROUND $oldOp; " +
                "cmd appops set $p WAKE_LOCK $oldWl; " +
                "cmd appops set --user 0 $p WAKE_LOCK $oldWl; " +
                "am set-standby-bucket $p $oldBucket",
        )
        return str(R.string.msg_restricted, pkg)
    }

    suspend fun forceStop(pkg: String): String {
        if (!ShizukuShell.hasPermission()) {
            openAppBattery(pkg)
            return str(R.string.msg_force_stop_no_shizuku)
        }
        val r = ShizukuShell.run("am force-stop ${AppControlCodec.quote(pkg)}")
        return if (r.ok) str(R.string.msg_stopped, pkg) else error(r.output)
    }

    suspend fun undo(a: AppliedAction): String {
        val cr = context.contentResolver
        val msg = try {
            when (a.kind) {
                "global" -> { Settings.Global.putString(cr, a.key, a.undoValue.takeIf { it != UNSET }); str(R.string.msg_undone, a.description) }
                "system" -> {
                    if (!Settings.System.canWrite(context)) return str(R.string.msg_no_system_settings_perm)
                    Settings.System.putString(cr, a.key, a.undoValue.takeIf { it != UNSET }); str(R.string.msg_undone, a.description)
                }
                "shell" -> {
                    if (!ShizukuShell.hasPermission()) return str(R.string.msg_undo_needs_shizuku)
                    val r = ShizukuShell.run(a.undoValue)
                    if (r.ok || r.output.isBlank()) {
                        pl.foxsoftware.batterywatch.data.DozePrefs(context).setEnforcedRestrictedPackage(a.key, false)
                        str(R.string.msg_undone, a.description)
                    } else return error(r.output)
                }
                else -> return str(R.string.msg_unknown_action)
            }
        } catch (e: SecurityException) {
            return str(R.string.msg_no_permission, e.message.orEmpty())
        } catch (e: IllegalArgumentException) {
            // Walidator ustawienia odrzucił wartość (np. skasowanie klucza, który musi mieć wartość)
            return str(R.string.msg_error, e.message.orEmpty())
        }
        save(history().filterNot { it.id == a.id })
        return msg
    }

    fun history(): List<AppliedAction> {
        val arr = JSONArray(prefs.getString("log", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            AppliedAction(o.getLong("id"), o.getString("d"), o.getString("k"), o.getString("key"), o.getString("u"))
        }
    }

    private fun log(description: String, kind: String, key: String, undoValue: String) {
        // Przy powtórzeniu tej samej zmiany zachowujemy pierwotną wartość do cofnięcia
        val existing = history()
        if (existing.any { it.kind == kind && it.key == key }) return
        save(existing + AppliedAction(System.currentTimeMillis(), description, kind, key, undoValue))
    }

    private fun save(list: List<AppliedAction>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("d", it.description).put("k", it.kind).put("key", it.key).put("u", it.undoValue))
        }
        prefs.edit().putString("log", arr.toString()).apply()
    }

    /**
     * Strona „Wykorzystanie baterii” aplikacji: wybór Ograniczone / Nie zezwalaj i Wymuś zatrzymanie w jednym miejscu.
     * Akcja nie ma stałej w publicznym SDK, ale Ustawienia ją eksportują (AdvancedPowerUsageDetailActivity);
     * gdy producent jej nie ma, zostają Informacje o aplikacji.
     */
    private fun openAppBattery(pkg: String) {
        val uri = Uri.parse("package:$pkg")
        try {
            context.startActivity(Intent(ACTION_APP_BATTERY_USAGE, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
        }
    }

    private fun open(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: SecurityException) {
            // Aktywność producenta bywa nieeksportowana mimo sprawdzenia (np. po aktualizacji systemu)
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private companion object {
        const val ACTION_APP_BATTERY_USAGE = "android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL"

        /** Klucz nie był ustawiony przed zmianą: cofnięcie go kasuje (wraca wartość domyślna systemu), zamiast wpisywać 0. */
        const val UNSET = "<unset>"
    }
}
