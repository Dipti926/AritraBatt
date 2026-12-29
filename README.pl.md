<div align="center">
  <img src="docs/assets/banner.png" alt="AritraBatt — Dual-Cell 2S Telemetry & Deep Doze na iQOO 13 i vivo X300" width="100%" />
</div>

# AritraBatt (Strażnik Baterii)

🇬🇧 [English](README.md) · 🇵🇱 Polski

[![CI](https://github.com/Dipti926/AritraBatt/actions/workflows/ci.yml/badge.svg)](https://github.com/Dipti926/AritraBatt/actions/workflows/ci.yml)
[![Najnowsze wydanie](https://img.shields.io/github/v/release/Dipti926/AritraBatt?color=FF9F0A)](https://github.com/Dipti926/AritraBatt/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%E2%80%9317-30D158?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Material%203%20Expressive-4DA3FF?logo=kotlin&logoColor=white)
[![Licencja: MIT](https://img.shields.io/badge/licencja-MIT-blue)](LICENSE)

Aplikacja na Androida, która pokazuje, **co naprawdę zużywa baterię**, i pomaga ją oszczędzać.
Odczytuje te same dane, z których korzysta system (`dumpsys batterystats`, `dumpsys cpuinfo`),
obsługuje nowoczesne baterie dwuogniwowe **2S / 2P** (np. iQOO 13, vivo X300), wymusza **Deep Doze (EnforceDoze)**
i oferuje lekkie **widżety ekranu głównego (v2.00)** bez obciążania baterii.

> Aplikacja **nie ma uprawnienia do internetu**. Wszystkie pomiary i historia zostają na telefonie.

Interfejs jest dostępny po **polsku** i **angielsku** i dopasowuje się do języka systemu. Na Androidzie 13+
język można też wybrać osobno dla aplikacji: Ustawienia → Aplikacje → Strażnik Baterii → Język.

## Zrzuty ekranu

<table>
<tr>
  <th align="center">Zdrowie (2S)</th>
  <th align="center">Ładowanie</th>
  <th align="center">Forensics</th>
  <th align="center">Doze & Wybudzenia</th>
  <th align="center">EnforceDoze</th>
</tr>
<tr>
  <td align="center"><img src="docs/assets/mockup-health.png" width="165" alt="Zdrowie baterii"></td>
  <td align="center"><img src="docs/assets/mockup-charging.png" width="165" alt="Ładowanie"></td>
  <td align="center"><img src="docs/assets/mockup-forensics.png" width="165" alt="Forensics"></td>
  <td align="center"><img src="docs/assets/mockup-doze.png" width="165" alt="Doze i wybudzenia"></td>
  <td align="center"><img src="docs/assets/mockup-settings.png" width="165" alt="EnforceDoze"></td>
</tr>
</table>

## Widżety ekranu głównego (v2.21)

<p align="center"><img src="docs/assets/widgets-preview.png" alt="Wszystkie 5 widżetów AritraBatt Material 3 Expressive" width="100%" /></p>

Pięć lekkich widżetów `RemoteViews` bez odpytywania w tle i bez wakelocków, z podglądem, suwakiem przezroczystości (`0–100%`) i kolorami tapety (Material You): **Live (4×1)**, **Health (2×2, próg ≥65%)**, **Doze & Overnight (4×2)**, **Drain Graph (4×2)** oraz **Dynamic Summary (4×2)**.

## Funkcje

| Ekran | Co pokazuje |
|---|---|
| **Na żywo** | Poziom naładowania, pobór prądu (mA / W), temperatura, tempo rozładowania w %/h i procesy, które najbardziej obciążają CPU (bieżąca lista wymaga Shizuku; bez niego aplikacje wg zużycia baterii od ostatniego ładowania). Dane odświeżają się tylko wtedy, gdy ekran jest otwarty. Opcjonalna **pływająca nakładka** pokazuje bieżące mA, W i °C nad innymi aplikacjami (zielona przy ładowaniu, pomarańczowa na baterii); wyłączysz ją przez ✕ (przytrzymaj dymek), powiadomienie albo przełącznik. |
| **Ładowanie** | Monitor, który działa wyłącznie przy podłączonym zasilaniu i uruchamia się sam po podłączeniu ładowarki. Co 10 s zapisuje poziom, prąd, napięcie, moc, temperaturę i stan ekranu. Dla każdej sesji liczy tempo w %/h, czas do 80% i 100%, dodane mAh i szacowaną pojemność baterii, moc szczytową i średnią oraz czas powyżej 40 °C. Wykrywa dławienie temperaturowe i przerwy w ładowaniu. Rysuje wykresy, przechowuje historię z 30 dni i wysyła alerty o osiągnięciu progu (80/85/90/100%) oraz o przegrzaniu. |
| **Diagnoza** | Plan naprawy z `batterystats` od ostatniego ładowania: ponumerowane kroki z szacowanym zyskiem w %/h i gotowymi akcjami, największe przyczyny zużycia przy zgaszonym ekranie, sprzętowe źródła wybudzeń (modem, Wi-Fi, Bluetooth, czujniki, alarmy) i porównanie z poprzednim cyklem ładowania. Pod planem dane szczegółowe (aplikacje, wakelocki, wybudzenia, sieć). |
| **Historia** | Próbka co 15 minut (WorkManager, bez stałej usługi w tle), przechowywana przez 30 dni. Osobne tempo rozładowania dla ekranu zgaszonego i włączonego, wykresy poziomu i temperatury z osią czasu oraz podsumowanie dzienne: zużycie baterii, czas włączonego ekranu, ładowania i maksymalna temperatura. |
| **Akcje** | Automatyczna jasność, czas wygaszania ekranu, skanowanie Wi-Fi i Bluetooth w tle, skróty do gestów i AOD oraz ograniczanie aplikacji w tle. Każda zmiana wymaga potwierdzenia i trafia do dziennika, z którego można ją cofnąć. |

## Wymagania

- Android 15 (API 35) lub nowszy. Aplikacja była rozwijana i testowana na **iQOO 13 z Androidem 17**. Na innych telefonach część danych może być niedostępna albo mieć inny format.
- Komputer z [ADB](https://developer.android.com/tools/adb) i włączonym debugowaniem USB lub bezprzewodowym w telefonie.
- Do zbudowania aplikacji: JDK 17+ (np. JDK dołączony do Android Studio) i Android SDK.
- Opcjonalnie [Shizuku](https://shizuku.rikka.app/) do akcji wymagających uprawnień powłoki.

## FAQ

**Czym to się różni od Ustawienia → Bateria albo AccuBattery / Battery Guru?**
Wbudowany ekran i większość aplikacji pokazują procent zużycia na aplikację albo szacują kondycję baterii.
Strażnik Baterii czyta pełny `dumpsys batterystats` i pokazuje *przyczyny*: kto trzyma wakelocki i budzi telefon
przy zgaszonym ekranie, co działa w tle, ile zjada sieć komórkowa, latarka czy GPS. Do większości ustaleń jest gotowa,
odwracalna akcja. Bez reklam, bez paywalla, bez internetu.

**Ile baterii zużywa sama aplikacja?**
Bardzo mało: dane na żywo odświeżają się tylko przy otwartym ekranie, historia to jedna próbka co 15 min (WorkManager,
bez stałej usługi), monitor ładowania działa wyłącznie przy podłączonej ładowarce, a opcjonalna nakładka odświeża się tylko przy
włączonym ekranie. Na telefonie autora to ok. 0,5%
całego rozładowania. Możesz też zainstalować, przejrzeć diagnozę, zastosować poprawki i odinstalować.

**Czy to bezpieczne? Uprawnienia przez ADB są mocne.**
Tak, są mocne, dlatego kod jest otwarty, a aplikacja **nie ma uprawnienia `INTERNET`** – nie może niczego wysłać.
Dane systemowe czyta `dumpsys` (`batterystats`, `appops`, `companiondevice`) tylko przy otwartej aplikacji; próbka
historii co 15 min go nie wywołuje. Zmiany (`appops`, `am set-standby-bucket`, `am force-stop`, ustawienia) wykonują się
dopiero po Twoim kliknięciu i potwierdzeniu. Z Shizuku polecenia działają jako użytkownik shell, który ma dostęp do sieci,
więc tam gwarancją jest sam kod: stała lista poleceń, bez dowolnych danych wejściowych.
APK z Releases da się zweryfikować po sumie SHA-256 i poświadczeniu pochodzenia. Przegląd kodu przez AI to pomoc,
a nie dowód – model można zmanipulować tekstem w samym repozytorium.

**Na moim Samsungu / Pixelu / Xiaomi nic się nie wyświetla.**
Najczęściej brakuje uprawnień. Aplikacja była testowana głównie na OnePlus; jeśli po nadaniu uprawnień czegoś
dalej brakuje, [zgłoś to](../../issues) z modelem i wersją Androida.

**Jak aplikacja wykrywa np. latarkę włączoną w kieszeni?**
`batterystats` liczy czas działania latarki przy zgaszonym ekranie. Gdy przekracza próg, Diagnoza pokazuje ustalenie
„latarka przy zgaszonym ekranie” (wysoka waga powyżej 20 min) z nazwą aplikacji, która ją włączyła, a na OnePlus/OPPO wskazuje skrót do gestów
przy zgaszonym ekranie, które mogą ją włączać.

**Pojemność baterii w mAh to dokładny pomiar?**
Nie – to szacunek z licznika ładunku, a nie model chemii ogniwa. Diagnoza nie potrzebuje dokładnych mAh: wakelocki,
wybudzenia i czasy pracy to liczniki zdarzeń. Pomysły na lepsze szacowanie pojemności – mile widziane w issue lub PR.

**Czy będzie w Sklepie Play / F-Droid / na iOS?**
F-Droid jest w toku. Sklep Play: aplikacja opiera się na uprawnieniach nadawanych przez ADB, których sklep nie nada,
więc większość funkcji i tak by stamtąd nie działała. iOS nie udostępnia aplikacjom danych tego typu, więc wersji na iPhone'a nie będzie.

## Bezpieczeństwo

- Aplikacja nie łączy się z internetem i nie wysyła żadnych danych.
- Każda zmiana ustawień wymaga potwierdzenia i zapisuje poprzednią wartość, więc można ją cofnąć z poziomu aplikacji.
- Uprawnienia nadawane przez ADB są silne (`WRITE_SECURE_SETTINGS`, `DUMP`). Instaluj tylko APK zbudowane z tego kodu albo z Releases (1.4.1+) zweryfikowane `gh attestation verify`.

## Zgłaszanie błędów

Jeśli coś nie działa na Twoim telefonie, [otwórz zgłoszenie](../../issues) i podaj model, wersję
Androida oraz to, które dane się nie wyświetlają. Nie wklejaj pełnego zrzutu `batterystats`,
bo zawiera on dane osobowe.

## Licencja

[MIT](LICENSE)

## Współtwórcy

- [Dipti926](https://github.com/Dipti926)
