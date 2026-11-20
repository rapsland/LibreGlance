# Changelog

Alle wichtigen Änderungen an **LibreGlance** werden in dieser Datei dokumentiert.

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
