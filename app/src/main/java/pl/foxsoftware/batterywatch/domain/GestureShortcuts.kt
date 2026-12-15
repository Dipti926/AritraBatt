package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.R

/**
 * Skrót do ekranu gestów, które mogą włączać latarkę (albo budzić telefon) przy zgaszonym ekranie.
 * Producenci nie mają wspólnej intencji, więc to lista kandydatów sprawdzanych na telefonie po kolei
 * (DeviceReader.gesturesShortcut): przycisk pojawia się tylko, gdy kandydat naprawdę się otworzy.
 * Gdy żaden nie pasuje, ustalenie podaje ścieżkę w menu dla danego producenta ([hint]).
 */
object GestureShortcuts {

    sealed interface Candidate {
        val label: Int

        /** Intencja z akcją, np. ekran producenta. */
        data class Action(val action: String, override val label: Int) : Candidate

        /** Konkretna aktywność „pakiet/klasa”; musi być eksportowana. */
        data class Component(val component: String, override val label: Int) : Candidate

        /** Aplikacja producenta z gestami: otwieramy jej ekran startowy. */
        data class LaunchPackage(val packageName: String, override val label: Int) : Candidate
    }

    val candidates: List<Candidate> = listOf(
        // OnePlus / OPPO / realme (ColorOS, OxygenOS): sprawdzone na OnePlus 12R
        Candidate.Action(FindingsEngine.ACTION_OPLUS_GESTURES, R.string.action_screen_off_gestures),
        // Motorola: gesty (m.in. latarka „siekaniem”) są w aplikacji Moto Actions
        Candidate.LaunchPackage("com.motorola.actions", R.string.action_moto_gestures),
        // AOSP / Pixel: Ustawienia → System → Gesty
        Candidate.Component("com.android.settings/com.android.settings.Settings\$GestureSettingsActivity", R.string.action_gestures),
    )

    /** Ścieżka w menu do gestów, gdy nie ma przycisku. [manufacturer]: Build.MANUFACTURER. */
    fun hint(manufacturer: String?): Int = when (manufacturer?.lowercase()?.trim()) {
        "samsung" -> R.string.gestures_hint_samsung
        "motorola" -> R.string.gestures_hint_motorola
        "google" -> R.string.gestures_hint_pixel
        "xiaomi", "redmi", "poco" -> R.string.gestures_hint_xiaomi
        else -> R.string.gestures_hint_generic
    }
}
