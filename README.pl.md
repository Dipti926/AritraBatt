# Strażnik Baterii (BatteryWatch)

🇬🇧 [English](README.md) · 🇵🇱 Polski

[![CI](../../actions/workflows/ci.yml/badge.svg)](../../actions/workflows/ci.yml)
![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![Licencja: MIT](https://img.shields.io/badge/licencja-MIT-blue)](LICENSE)

Aplikacja na Androida, która pokazuje, **co naprawdę zużywa baterię**, i pomaga ją oszczędzać.
Odczytuje te same dane, z których korzysta system (`dumpsys batterystats`, `dumpsys cpuinfo`),
zamienia je w czytelną diagnozę i proponuje konkretne poprawki. Każdą z nich można cofnąć.

> Aplikacja **nie ma uprawnienia do internetu**. Wszystkie pomiary i historia zostają na telefonie.

Interfejs jest dostępny po **polsku** i **angielsku** i dopasowuje się do języka systemu. Na Androidzie 13+
język można też wybrać osobno dla aplikacji: Ustawienia → Aplikacje → Strażnik Baterii → Język.

## Zrzuty ekranu

<table>
<tr><th align="center">Na żywo</th><th align="center">Ładowanie</th><th align="center">Diagnoza</th><th align="center">Historia</th><th align="center">Akcje</th></tr>
<tr><td><img src="docs/screenshots/live.png" width="160" alt="Na żywo"></td><td><img src="docs/screenshots/charging.png" width="160" alt="Ładowanie"></td><td><img src="docs/screenshots/diagnosis.png" width="160" alt="Diagnoza"></td><td><img src="docs/screenshots/history.png" width="160" alt="Historia"></td><td><img src="docs/screenshots/actions.png" width="160" alt="Akcje"></td></tr>
</table>

## Funkcje

| Ekran | Co pokazuje |
|---|---|
| **Na żywo** | Poziom naładowania, pobór prądu (mA / W), temperatura, tempo rozładowania w %/h i procesy, które najbardziej obciążają CPU (bieżąca lista wymaga Shizuku; bez niego aplikacje wg zużycia baterii od ostatniego ładowania). Dane odświeżają się tylko wtedy, gdy ekran jest otwarty. Opcjonalna **pływająca nakładka** pokazuje bieżące mA, W i °C nad innymi aplikacjami (zielona przy ładowaniu, pomarańczowa na baterii); wyłączysz ją przez ✕ (przytrzymaj dymek), powiadomienie albo przełącznik. |
| **Ładowanie** | Monitor, który działa wyłącznie przy podłączonym zasilaniu i uruchamia się sam po podłączeniu ładowarki. Co 10 s zapisuje poziom, prąd, napięcie, moc, temperaturę i stan ekranu. Dla każdej sesji liczy tempo w %/h, czas do 80% i 100%, dodane mAh i szacowaną pojemność baterii, moc szczytową i średnią oraz czas powyżej 40 °C. Wykrywa dławienie temperaturowe i przerwy w ładowaniu. Rysuje wykresy, przechowuje historię z 30 dni i wysyła alerty o osiągnięciu progu (80/85/90/100%) oraz o przegrzaniu. |
| **Diagnoza** | Plan naprawy z `batterystats` od ostatniego ładowania: ponumerowane kroki z szacowanym zyskiem w %/h i gotowymi akcjami, największe przyczyny zużycia przy zgaszonym ekranie, sprzętowe źródła wybudzeń (modem, Wi-Fi, Bluetooth, czujniki, alarmy) i porównanie z poprzednim cyklem ładowania. Pod planem dane szczegółowe (aplikacje, wakelocki, wybudzenia, sieć). |
| **Historia** | Próbka co 15 minut (WorkManager, bez stałej usługi w tle), przechowywana przez 30 dni. Osobne tempo rozładowania dla ekranu zgaszonego i włączonego, wykresy poziomu i temperatury z osią czasu oraz podsumowanie dzienne: zużycie baterii, czas włączonego ekranu, ładowania i maksymalna temperatura. |
| **Akcje** | Automatyczna jasność, czas wygaszania ekranu, skanowanie Wi-Fi i Bluetooth w tle, skróty do gestów i AOD oraz ograniczanie aplikacji w tle. Każda zmiana wymaga potwierdzenia i trafia do dziennika, z którego można ją cofnąć. |

## Wymagania

- Android 12 (API 31) lub nowszy. Aplikacja była rozwijana i testowana na **OnePlus CPH2609 z Androidem 16**. Na innych telefonach część danych może być niedostępna albo mieć inny format.
- Komputer z [ADB](https://developer.android.com/tools/adb) i włączonym debugowaniem USB lub bezprzewodowym w telefonie.
- Do zbudowania aplikacji: JDK 17+ (np. JDK dołączony do Android Studio) i Android SDK.
- Opcjonalnie [Shizuku](https://shizuku.rikka.app/) do akcji wymagających uprawnień powłoki.

## Instalacja

### Ze źródeł

```bash
# JDK z Android Studio (macOS); na innych systemach ustaw własną ścieżkę
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
./setup_permissions.sh
```

Zamiast budować samemu, możesz pobrać podpisany plik APK z zakładki [**Releases**](../../releases/latest). Po instalacji i tak trzeba uruchomić `setup_permissions.sh`.

> Pobierz plik **`.apk`** z sekcji *Assets*, a nie „Source code (zip)” – archiwum z kodem nie da się zainstalować.
> Komunikat **„Błąd podczas analizowania pakietu”** zwykle oznacza Androida starszego niż 12 albo niepełne pobranie pliku.
> Ostrzeżenie **Play Protect** pojawia się przy każdej aplikacji spoza Sklepu Play; to nie jest wykryte zagrożenie.

Od wersji 1.4.1 pliki APK w Releases budowane są automatycznie przez GitHub Actions z oznaczonego tagu, a do każdego dołączona jest suma SHA-256
i [poświadczenie pochodzenia](../../attestations). Możesz sprawdzić, że plik powstał z kodu w tym repozytorium:

```bash
gh attestation verify BatteryWatch-*.apk --repo FoxSoftware-code/BatteryWatch
```

### Uprawnienia

Dane o baterii są w Androidzie chronione uprawnieniami systemowymi, których zwykła aplikacja nie może dostać.
Skrypt [`setup_permissions.sh`](setup_permissions.sh) nadaje je jednorazowo przez ADB:

| Uprawnienie | Po co |
|---|---|
| `DUMP`, `BATTERY_STATS`, `PACKAGE_USAGE_STATS` | odczyt `dumpsys batterystats` i `cpuinfo` |
| `WRITE_SECURE_SETTINGS`, `WRITE_SETTINGS` | akcje: jasność, wygaszanie, skanowanie Wi-Fi/BT |
| `POST_NOTIFICATIONS` | powiadomienia monitora ładowania |
| `INTERACT_ACROSS_USERS` | nazwy aplikacji z Private Space lub profilu służbowego (opcjonalnie; bez niego widać numery UID) |
| `SYSTEM_ALERT_WINDOW` | pływająca nakładka (opcjonalnie; aplikacja może też o nie poprosić) |
| wyjątek z optymalizacji baterii | uruchamianie monitora ładowania z tła po podłączeniu ładowarki |

Uprawnienia przetrwają restart telefonu. Trzeba je nadać ponownie tylko po odinstalowaniu aplikacji.

> **OnePlus / OPPO / realme:** przed uruchomieniem skryptu włącz w Opcjach programisty
> **„Wyłącz monitorowanie uprawnień”**. Bez tego system odrzuci polecenia ADB.
> Po nadaniu uprawnień przełącznik można z powrotem wyłączyć.

#### Bez komputera: Shizuku

[Shizuku](https://shizuku.rikka.app/) da się uruchomić na samym telefonie przez **Debugowanie bezprzewodowe**
(Opcje programisty), bez komputera. Udziel w Shizuku zgody Strażnikowi Baterii i dotknij **„Nadaj przez Shizuku”**
na banerze „Brakuje uprawnień”: aplikacja wykona przez Shizuku te same polecenia co `setup_permissions.sh`.
Uprawnienia zostają po wyłączeniu Shizuku i po restarcie. Nawet bez tego, dopóki Shizuku działa, Diagnoza czyta przez
nie `dumpsys batterystats`, więc działa bez uprawnienia `DUMP`. Uwaga o OnePlus / OPPO / realme powyżej dotyczy też tej drogi.

### Shizuku (opcjonalnie)

Gdy [Shizuku](https://shizuku.rikka.app/) działa, akcje **„Ogranicz w tle”** i **„Zatrzymaj”** wykonują się od razu
(`appops RUN_ANY_IN_BACKGROUND`, `standby-bucket restricted`, `am force-stop`). Bez Shizuku aplikacja
otwiera ekran ustawień danej aplikacji, a zmianę trzeba wprowadzić ręcznie.

Shizuku włącza też bieżącą listę **Top procesy** na ekranie Na żywo. Android nie pozwala zwykłym aplikacjom
odczytać `dumpsys cpuinfo`, nawet z uprawnieniem `DUMP`, więc bez Shizuku ta sekcja pokazuje aplikacje
według zużycia baterii od ostatniego ładowania.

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
APK z Releases da się zweryfikować (patrz [Instalacja](#ze-źródeł)). Przegląd kodu przez AI to pomoc, a nie dowód –
model można zmanipulować tekstem w samym repozytorium.

**Na moim Samsungu / Pixelu / Xiaomi nic się nie wyświetla.**
Najczęściej brakuje uprawnień – uruchom `setup_permissions.sh` (sekcja [Uprawnienia](#uprawnienia)) albo, bez komputera,
uruchom Shizuku i dotknij „Nadaj przez Shizuku” (sekcja [Bez komputera](#bez-komputera-shizuku)). Aplikacja była
testowana głównie na OnePlus; jeśli po nadaniu uprawnień czegoś dalej brakuje, [zgłoś to](../../issues) z modelem i wersją Androida.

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

## Struktura projektu

```
app/src/main/java/pl/foxsoftware/batterywatch/
├── data/       odczyt urządzenia, parsery dumpsys, bazy historii i sesji ładowania
├── domain/     reguły diagnozy (FindingsEngine), analiza ładowania, wykonywanie i cofanie akcji
├── charging/   usługa monitora ładowania i jej automatyczne uruchamianie
└── ui/         ekrany Jetpack Compose i ViewModel
```

## Testy

```bash
./gradlew testDebugUnitTest
```

Parser i reguły diagnozy są sprawdzane na prawdziwym, **zanonimizowanym** zrzucie `batterystats`
z OnePlus CPH2609 ([`app/src/test/resources`](app/src/test/resources)). Adresy e-mail i nazwy
aplikacji firm trzecich zostały w nim zastąpione wartościami `example.com` i `com.example.appNN`.

Jeśli chcesz dodać zrzut z własnego telefonu (`adb shell dumpsys batterystats > dump.txt`),
przed publikacją usuń z niego adresy e-mail i listę zainstalowanych aplikacji.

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
