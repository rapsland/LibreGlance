# Changelog

Alle wichtigen Änderungen an **LibreGlance** werden in dieser Datei dokumentiert.

## [1.5.0] - 2026-11-22

### Geändert
- **24-Stunden-Verlauf mit 3-Stunden-Uhrzeitachse**: Das Verlaufs-Widget (4×2) sowie das Verlaufsdiagramm in der Übersicht zeigen jetzt die letzten **24 Stunden** inkl. dezenter vertikaler Rasterlinien und Uhrzeit-Beschriftung alle **3 Stunden** (`00:00`, `03:00`, `06:00`, …, `21:00`).
- **24h-Verlaufsspeicher**: Die lokale Verlaufsspeicherung pro Person wurde von 6 Stunden auf volle **24 Stunden** (bis zu 1.500 Messpunkte) erweitert; Demo-Daten erzeugen ebenfalls einen 24h-Verlauf.

## [1.4.0] - 2026-11-22

### Neu
- **Mehrere LibreLinkUp-Konten gleichzeitig (Multi-Account)**: Im Tab *Libre 3* können beliebig viele getrennte LibreLinkUp-Konten (z. B. eigene E-Mails für Mama & Papa) hinzugefügt, bearbeitet und parallel im Hintergrund abgerufen werden – alle Personen stehen sofort in Übersicht, Widgets und Alarmen zur Verfügung.
- **Gleichzeitige Alarme & Smartwatch-Pushes für alle Personen**: Neuer Schalter *„Alle Personen gleichzeitig überwachen“* (standardmäßig EIN) prüft alle verbundenen Personen unabhängig voneinander (eigener Cooldown & Push-Takt pro Person) und zeigt bei mehreren Personen automatisch den **Personennamen auf der Smartwatch** an (z. B. `Mama · 6️⃣4️⃣ NIEDRIG · Fallend ↘`).

## [1.3.0] - 2026-11-22

### Neu
- **Multi-Personen- / Multi-Sensor-Widgets**: Jedes Startbildschirm-Widget (*Riesen-Zahl*, *Kompakt 2×1*, *Verlauf 4×2*) kann über die neue Widget-Konfiguration (`WidgetConfigActivity`) oder direkt beim Anpinnen einer eigenen Person / einem eigenen LibreLinkUp-Sensor zugeordnet werden – alle Personen werden parallel im Hintergrund synchronisiert.
- **Personenname im Widget**: Alle 3 Widgets zeigen oben in kleiner Schrift den Namen der zugeordneten Person an.
- **App-Version im „Libre 3“-Tab**: Zeigt jetzt `LibreGlance Version: v1.3.0 (Build 10300)` übersichtlich im Tab *Libre 3* an.

### Geändert
- **Smartwatch-Bezeichnung vereinheitlicht**: „Redmi Watch 5“ überall durch das allgemeine **„Smartwatch“** ersetzt (funktioniert über Android-Benachrichtigungsspiegelung mit allen gängigen Smartwatches wie Mi Fitness, Galaxy Wearable, Zepp, Garmin, Huawei Health, Wear OS & Fitbit).

## [1.2.1] - 2026-11-22

### Geändert
- **Redmi Watch 5 Push- & Alarm-Texte**: Zeigen jetzt neben dem Blutzuckerwert auch den Trend (**Stabil →**, **Steigend ↗/↑↑**, **Fallend ↘/↓↓**) sowie den Bereichsstatus (**NIEDRIG** / **SEHR NIEDRIG** / **HOCH** / **SEHR HOCH**) direkt auf der Uhr an.

## [1.2.0] - 2026-11-22

### Neu
- **Watch-Automatik & Alarme (Optionen)**: Neue kombinierbare Einstellung in *Alarme & Uhr* sowie *Libre 3*, um Blutzuckerwerte automatisch alle **5, 10, 15 oder 30 Minuten** an die Watch zu senden **und/oder** getrennt **Zu-niedrig-Alarme** und **Zu-hoch-Alarme** ein- bzw. auszuschalten.
- **Unit-Tests**: Zusätzliche Tests für getrennte Hoch-/Niedrig-Alarmschalter und die 5/10/15/30-Minuten Watch-Automatik.

## [1.1.0] - 2026-11-20

### Geändert
- **Redmi Watch 5 Vibrations-Impulse (~10 Sek.)**: Statt am Handy zu vibrieren, sendet LibreGlance jetzt wiederholte Alarm-Impulse im 2,5-Sekunden-Takt an Mi Fitness (Standard: `10 Sek.` = 4 Impulse für Niedrig & Hoch, frei einstellbar `2–25 Sek.`), sodass die **Redmi Watch 5** spürbar lange vibriert.
- **Handy-Vibration & -Ton standardmäßig AUS**: Über den neuen Schalter *„Zusätzlich am Handy vibrieren & klingeln“* optional zuschaltbar.

## [1.0.0] - 2026-11-20

### Neu
- **Direkter FreeStyle Libre 3 / LibreLinkUp-Client** (Protokoll v4.17.0+, automatische Regions-Weiterleitung, SHA-256 `Account-Id`, HTTP-403-`minimumVersion`-Self-Healing, Status-4-TOU/PP-Bestätigung, Android Keystore AES-256-GCM Verschlüsselung).
- **3 Android-Startbildschirm-Widgets**:
  - **Riesen-Zahl Widget (Senioren)**: Randlose, frei skalierbare Großschrift nur mit dem reinen Zahlenwert ohne Einheit.
  - **Kompakt-Widget (2×1)**: Blutzuckerwert, Trendpfeil, Delta, Alter und Aktualisieren-Button.
  - **Verlauf-Widget (4×2)**: Blutzuckerwert + 3-Stunden-Sparkline mit Zielbereichsband.
- **Statusleisten- & Sperrbildschirm-Livewert**: Stille, lokale Live-Zahl in der Android-Statusleiste (`localOnly`, kein Dauer-Vibrieren auf der Watch).
- **Redmi Watch 5 / Watch 4 & Handy-Alarme**:
  - Automatische Alarme für **Sehr niedrig**, **Niedrig**, **Hoch**, **Sehr hoch**, **Signalverlust** sowie optional **Schnell fallend/steigend** mit Eskalation und Snooze (`15 Min` / `30 Min` / `OK`).
  - Seniorenfreundliche Watch-Anzeige (Wert + `NIEDRIG`/`HOCH` ohne Einheit) mit 3 wählbaren Zahlen-Stilen (`1️⃣2️⃣8️⃣`, `１２８`, `128`).
  - Einstellbare Handy-Vibration & Alarmton-Dauer getrennt für Niedrig (Standard: 10s Vibration + 5s Ton) und Hoch (Standard: 10s Vibration + kein Ton) inkl. getrennter Test-Buttons.
- **24/7 Doze-/Tiefschlaf-Schutz**: Hybrid-Scheduler (`ForegroundService` + `AlarmManager` `ELAPSED_REALTIME_WAKEUP` + kurzes `PARTIAL_WAKE_LOCK` + Netzwerk-Auto-Recovery + Boot-Autostart).
- **Unit-Tests**: 10 JVM-Tests für LibreLinkUp-Protokoll, Alarmauswertung, Watch-Zahlenstile und Alarm-Dauern.
