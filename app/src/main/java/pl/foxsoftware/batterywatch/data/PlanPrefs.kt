package pl.foxsoftware.batterywatch.data

import android.content.Context

/** Wynik zużycia przy zgaszonym ekranie z poprzedniego cyklu ładowania, do porównania „przed i po”. */
data class PreviousCycle(val analyzedAt: Long, val offPctPerHour: Double)

/**
 * Stan planu naprawy między uruchomieniami: kroki oznaczone ręcznie i ostatnia analiza każdego cyklu ładowania.
 * batterystats liczy od ostatniego pełnego ładowania, więc „po zmianach” da się zmierzyć dopiero w następnym cyklu.
 */
class PlanPrefs(context: Context) {

    private val p = context.getSharedPreferences("plan", Context.MODE_PRIVATE)

    val markedDone: Set<String> get() = p.getStringSet(KEY_DONE, emptySet()).orEmpty().toSet()

    fun setMarked(id: String, done: Boolean) {
        val next = if (done) markedDone + id else markedDone - id
        p.edit().putStringSet(KEY_DONE, next).apply()
    }

    /**
     * Zapisuje bieżącą analizę i zwraca ostatnią analizę poprzedniego cyklu (albo null).
     * Nowy cykl zaczyna ręczne oznaczenia od zera: problem, który wrócił, ma być znów widoczny jako do zrobienia.
     * @param cycleId chwila resetu statystyk z batterystats; null = nie wiadomo, który to cykl, więc nic nie zapisujemy.
     * @param offPctPerHour null, gdy ekran był zgaszony za krótko, żeby wynik coś znaczył.
     */
    fun record(cycleId: String?, analyzedAt: Long, offPctPerHour: Double?): PreviousCycle? {
        if (cycleId == null) return null
        val lastCycle = p.getString(KEY_LAST_CYCLE, null)
        val e = p.edit()
        if (lastCycle != null && lastCycle != cycleId) {
            if (p.contains(KEY_LAST_RATE)) {
                e.putLong(KEY_PREV_AT, p.getLong(KEY_LAST_AT, 0)).putFloat(KEY_PREV_RATE, p.getFloat(KEY_LAST_RATE, 0f))
            } else {
                e.remove(KEY_PREV_AT).remove(KEY_PREV_RATE)
            }
            e.remove(KEY_DONE)
        }
        e.putString(KEY_LAST_CYCLE, cycleId).putLong(KEY_LAST_AT, analyzedAt)
        if (offPctPerHour != null) e.putFloat(KEY_LAST_RATE, offPctPerHour.toFloat()) else e.remove(KEY_LAST_RATE)
        e.commit()
        return if (p.contains(KEY_PREV_RATE)) PreviousCycle(p.getLong(KEY_PREV_AT, 0), p.getFloat(KEY_PREV_RATE, 0f).toDouble()) else null
    }

    private companion object {
        const val KEY_DONE = "marked_done"
        const val KEY_LAST_CYCLE = "last_cycle"
        const val KEY_LAST_AT = "last_at"
        const val KEY_LAST_RATE = "last_rate"
        const val KEY_PREV_AT = "prev_at"
        const val KEY_PREV_RATE = "prev_rate"
    }
}
