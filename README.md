# LibreGlance – Lightweight FreeStyle Libre 3 Widget & Smartwatch Companion (`v1.13.0`)

**LibreGlance** ist eine extrem schlanke Android-Zusatz-App für **FreeStyle Libre 3** (über LibreLinkUp), mit der du deinen aktuellen Blutzuckerwert, Trendpfeil, Delta und 24-Stunden-Verlauf direkt auf dem Android-Startbildschirm, dem Sperrbildschirm, in der Statusleiste sowie auf deiner **Smartwatch** ablesen kannst – **ohne die FreeStyle Libre 3 App öffnen zu müssen**.

---

## Screenshots

<p align="center">
  <img src="screenshots/Screenshot_2026-12-06-14-34-06-536_com.libreglance.app-edit.jpg" alt="LibreGlance Screenshot 1" width="300" />
  <img src="screenshots/Screenshot_2026-12-06-14-34-30-084_com.libreglance.app-edit.jpg" alt="LibreGlance Screenshot 2" width="300" />
</p>

---

## Hauptfunktionen

- **Minimalistisch & Schnell**: Keine Drittanbieter-HTTP- oder Datenbank-Bibliotheken – direkter LibreLinkUp-HTTPS-Client (Protokoll v4.17.0+, automatische Regions-Weiterleitung `de`/`eu`/`eu2`/`us`, `Account-Id` SHA-256 Header, automatisches `minimumVersion`-Self-Healing bei HTTP 403, Status-4-TOU/PP-Bestätigung) und schlanke native **Android-SQLite (WAL)**-Langzeitdatenbank.
- **Multi-Account & Multi-Personen 24/7-Überwachung**: Unterstützt sowohl **mehrere Personen in einem LibreLinkUp-Konto** als auch **mehrere getrennte LibreLinkUp-Konten gleichzeitig** – alle Personen werden parallel in Widgets, Alarmen und Smartwatch-Benachrichtigungen (mit Personenname) überwacht.
- **3 Multi-Personen Android-Startbildschirm-Widgets** (je Widget eine eigene Person / ein eigener Sensor wählbar, Name oben in kleiner Schrift):
  - **LibreGlance Riesen-Zahl (Senioren)**: Randlose, frei skalierbare Großschrift nur mit Personenname oben + reinem Zahlenwert ohne Einheit – ideal für optimale Lesbarkeit.
  - **LibreGlance Kompakt (2×1)**: Personenname, farbkodierter Blutzuckerwert, Trendpfeil (`↓↓ ↘ → ↗ ↑↑`), Delta, Messalter und direkter Aktualisieren-Button.
  - **LibreGlance Verlauf (4×2)**: Personenname, Blutzuckerwert + **Verlaufskurve (einstellbar: 24 / 12 / 6 / 3 / 2 / 1 Std)** mit passender Uhrzeitachse, Y-Achse (`50–200` inkl. gestrichelter **100**-Referenzlinie) und grünem Zielbereichsband.
- **Analyse-Tab, Tages-Rückspuler, Profile & Tagebuch (CSV / PDF)**:
  - **Individuelle Profile & Analyse-Kriterien pro Person**: Eigene Zielbereiche & Vorlagen (*Standard*, *Senioren*, *Streng/Sport*, *Schwangerschaft*, *Individuell*) + Erstellen eigener Profile.
  - **Tagebuch (inkl. Insulin) & Huawei Smartwatch Sync**: Vorlagen für *Frühstück, Mittagessen, Abendessen, Snack*, *Getränke (Wasser/Kaffee/Tee)*, *Bolus-/Basal-Insulin (IE)* & *Aktivitäten* + Import von **Bewegungsprofil & Schlafzyklen (Tief/Leicht/REM)** aus **Huawei Health** via Android Health Connect – direkt auf der Kurve sichtbar inkl. Blutzucker-Reaktion.
  - **Medizinische Analyse, AGP-Tagesprofil & PDF-Arztbericht**: Klinische Live-Zusammenfassung im Tab *Analyse* und mehrseitiger PDF-Arztbericht mit **5-Zonen-TIR** (ATTD/AGP-Standard), **Median & IQR**, **GMI**, **%CV (≤ 36%)**, **Sensor-Abdeckung (%)**, **Hypo-/Hyperglykämie-Episodenerkennung** (inkl. nächtlicher Hypos `00–06 Uhr`), **AGP (00–24 Uhr)** mit Perzentilbändern, **4-Phasen-Tagesmuster** (inkl. Dawn-Erkennung), **14-Tage-/30-Tage-/Tag-für-Tag-Rückspulen**, CSV-Export sowie portablem JSON-Backup & Restore.
  - **xDrip+ / GlucoDataHandler Broadcast (optional)**: Leitet neue Messwerte lokal via Android-Intent (`BgEstimate`) an Drittanbieter-Watchfaces & Apps weiter.
- **Statusleisten- & Sperrbildschirm-Livewert**: Zeigt den aktuellen Blutzuckerwert direkt als Zahl oben in der Android-Statusleiste (`IMPORTANCE_LOW`, `setOngoing(true)`, `setLocalOnly(true)` → weckt die Smartwatch nicht im Minutentakt).
- **Smartwatch-Alarme & Push-Benachrichtigungen**:
  - **Seniorenfreundliche Anzeige**: Zeigt **Wert + Trend (`Stabil →`, `Steigend ↗`, `Fallend ↘`) + `NIEDRIG` / `HOCH`** ohne Einheit (`mg/dL`/`mmol/L`) in 3 wählbaren Zahlen-Stilen (`1️⃣2️⃣8️⃣`, `１２８`, `128`).
  - **~10 Sekunden Watch-Vibration**: Sendet alle **2,5 Sek.** einen frischen Alarm-Impuls über die Smartwatch-Begleitapp an die Uhr (Standard: `10 Sek.` = 4 Impulse für Niedrig & Hoch, frei einstellbar `2–25 Sek.`), wobei jeweils nur 1 saubere Karte auf der Uhr bleibt.
  - **Handy-Alarm optional**: Standardmäßig vibriert/klingelt nur die Smartwatch; bei Bedarf lässt sich **„Zusätzlich am Handy vibrieren & klingeln“** (Standard: Niedrig 5s Alarmton, Hoch 0s / kein Ton) im Tab *Alarme & Uhr* zuschalten.
  - **Automatischer Watch-Versand, Nachtmodus & Hoch-/Niedrig-Alarme**: Frei kombinierbar – Glukose automatisch alle **5 / 10 / 15 / 30 Min.** an die Smartwatch senden **und/oder** getrennt **Zu-niedrig-** und **Zu-hoch-Alarme** aktivieren. Im optionalen **Nachtmodus (22:00–06:00)** werden nachts nur noch kritische **Sehr-niedrig- / Sehr-hoch-Alarme** an die Smartwatch gesendet.
  - **Getrennte Test-Buttons**: **„Test Niedrig“**, **„Test Hoch“** und **„Aktuellen Wert an Watch senden“** direkt in der App.
- **24/7 Doze-/Tiefschlaf-Schutz**: Hybrid-Scheduler (`ForegroundService` mit `specialUse` + `AlarmManager` `ELAPSED_REALTIME_WAKEUP` + kurzes `PARTIAL_WAKE_LOCK` + automatischer Netzwerk-Recovery-Sync + Boot-Autostart).
- **Sicher & Privat**: Zugangsdaten & Token werden ausschließlich lokal auf dem Gerät mit **Android Keystore AES-256-GCM** verschlüsselt (`allowBackup=false`, `usesCleartextTraffic=false`).

---

## Einrichtung (3 Minuten)

### 1. FreeStyle Libre 3 mit LibreLinkUp verbinden
1. Einmalig die **FreeStyle Libre 3 App** öffnen → Menü → **Verbundene Apps** → **LibreLinkUp** → Einladung an deine E-Mail senden.
2. Einladung einmalig in der offiziellen **LibreLinkUp-App** annehmen (danach wird LibreLinkUp nicht mehr benötigt; die Libre 3 App bleibt im Hintergrund für die Sensor-Bluetooth-Verbindung aktiv).
3. In **LibreGlance → Tab „Libre 3“** E-Mail & Passwort eingeben und auf **„Speichern & Live-Abruf starten“** tippen.

### 2. Widgets auf dem Android-Startbildschirm platzieren
- Im Tab **Übersicht** (optional Quelle/Person wählen) direkt auf **„Riesen-Zahl Widget“**, **„Kompakt (2×1)“** oder **„Verlauf (4×2)“** tippen (oder Startbildschirm lange drücken → *Widgets → LibreGlance* → Person auswählen).

### 3. Smartwatch-Benachrichtigungen einrichten
1. **Smartwatch-App** öffnen (z. B. Mi Fitness, Galaxy Wearable, Zepp, Garmin Connect, Wear OS – direkt über den Button in LibreGlance → **Alarme & Uhr**):
   - **Deutsch:** *Gerät → Benachrichtigungen → App-Benachrichtigungen → **LibreGlance** einschalten*
   - **Türkisch:** *Cihaz → Bildirimler → Uygulama bildirimleri → **LibreGlance** aç*
2. Im Tab **Alarme & Uhr** die beiden 24/7-Schutz-Buttons aktivieren, bis beide `✓` zeigen:
   - **Akku-Optimierung ausnehmen**
   - **Exakte Alarme erlauben (Samsung Tiefschlaf-Schutz)**
3. Mit **„Test Niedrig“** und **„Test Hoch“** direkt auf der Smartwatch prüfen.

> **Hinweis zum Watch-Ton**: Über Standard-App-Benachrichtigungen übertragen viele Smartwatch-Apps nur Text an die Uhr; ob die Uhr dabei piept oder nur vibriert, bestimmt die Firmware der Smartwatch. Für einen hörbaren Unterzuckerungs-Alarm kann optional **„Zusätzlich am Handy vibrieren & klingeln“** aktiviert werden.

---

## Build, Tests & Versionierung

Die App-Version wird zentral über [version.properties](version.properties) verwaltet (aktuell `1.10.0`, siehe [CHANGELOG.md](CHANGELOG.md)).

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot"
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

> **Medizinischer Hinweis**: LibreGlance ist ein inoffizielles Komfort-Werkzeug zur Visualisierung von LibreLinkUp-Daten und kein zugelassenes Medizinprodukt. Therapie- und Insulinentscheidungen dürfen nicht allein auf Basis dieser App getroffen werden.
