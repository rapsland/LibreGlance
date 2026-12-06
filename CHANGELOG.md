# Changelog

Alle wichtigen Änderungen an **LibreGlance** werden in dieser Datei dokumentiert.

## [1.13.0] - 2026-12-06

### Neu
- **Detaillierte medizinische Analyse & Zusammenfassung (`MedicalAnalysisEngine`)**: Neue klinische Auswertung direkt im Tab *Analyse* und auf Seite 1 des PDF-Arztberichts mit Gesamteinschätzung, **5-Zonen-CGM-Verteilung** (ATTD/AGP-Standard inkl. Zielvorgaben), **Median & IQR**, **Sensor-Abdeckung (%)**, automatischer **Hypo- & Hyperglykämie-Episodenerkennung** (inkl. nächtlicher Hypos `00–06 Uhr` und schwerer Episoden), **Tagesphasen- & Tagesübersichts-Tabellen**, **Morgenanstieg-/Dawn-Erkennung** sowie farblich markierten klinischen Hinweisen (`OK` / `HINWEIS` / `ACHTUNG`).
- **Prominenter PDF-Arztbericht & 14-Tage-AGP-Zeitraum**: Der PDF-/CSV-Export steht jetzt direkt oben im Tab *Analyse* (inkl. neuem **14 Tage**-Standardzeitraum) und erstellt den mehrseitigen Arztbericht asynchron im Hintergrund (`Dispatchers.IO`) ohne UI-Ruckler.

## [1.12.0] - 2026-11-29

### Neu
- **BeyondGlance Watch Companion Integration (`WatchHubBroadcaster` / `WatchHubSyncReceiver`)**: Überträgt aktuelle Blutzuckerwerte, Trendpfeil, Delta, Zielbereiche sowie die 3-Stunden-Verlaufsbalken direkt an die *BeyondGlance Watch*-App (`de.rapsland.huaweiwatch`) für die Huawei Watch GT 2 Pro – inklusive Sofort-Antwort auf manuelle Sync-Anfragen der Uhr.

## [1.11.0] - 2026-11-29

### Neu
- **SQLite-Datenbank statt Voll-CSV-Neuschreiben**: Alle Glukose-Messwerte und Tagebuch-Einträge werden ab sofort transaktional und indiziert in einer schlanken lokalen SQLite-Datenbank (`libreglance_log.db` im WAL-Modus, ohne zusätzliche Bibliotheken) gespeichert. Bestehende `glucose_log.csv` & `events_log.csv` werden beim Start automatisch einmalig migriert.
- **AGP-Tagesprofil (00–24 Uhr) & %CV (Variationskoeffizient)**: Im Tab *Analyse* sowie im PDF-Arztbericht werden jetzt zusätzlich **%CV** (mit klinischem Ziel `≤ 36%`) und bei Mehrtagesdaten ein vollständiges **Ambulantes Glukoseprofil (Median, 25–75% & 5–95% Perzentilband)** dargestellt.
- **Optionale Insulin-Einträge (Bolus / Basal)**: Im Tagebuch lassen sich jetzt **Bolus-Insulin** (`💉 IE`) und **Basal-Insulin** (`🩺 IE`) als Vorlage direkt mit Notiz erfassen, auf dem Verlauf markieren und inkl. **3-Stunden-Wirkungsanalyse** auswerten.
- **xDrip+ / GlucoDataHandler Broadcast-Brücke**: Optionaler Schalter unter *Alarme & Uhr → Weitere Alarm-Optionen* sendet neue Messwerte lokal via Android-Intent (`com.eveningoutpost.dexdrip.BgEstimate`) an kompatible Watchfaces und Drittanbieter-Apps.
- **Portables App-Backup & Restore (JSON / CSV)**: Unter *Libre 3 → Datensicherung & Umzug* lassen sich Profile, Alarm-Schwellenwerte, Tagebuch und gesamte Messwert-Historie als JSON-Backup sichern oder aus Backup/CSV wiederherstellen (ohne LibreLinkUp-Passwörter im Klartext zu exportieren).

## [1.10.0] - 2026-11-28

### Neu
- **Nachtmodus (22:00–06:00)**: Optional aktivierbar unter *Alarme & Uhr* und *Libre 3* – unterdrückt nachts normale Smartwatch-Pushes und Vorwarnungen (*Niedrig*, *Hoch*, *Trend*, *Signalverlust*) und sendet ausschließlich dringende Alarme (**Sehr niedrig** & **Sehr hoch**).
- **Einklappbare Sektionen unter „Alarme & Uhr“**: Alle Bereiche (*Smartwatch & Schnelltests*, *Watch-Automatik & Nachtmodus*, *Weitere Alarm-Optionen*, *Alarm-Grenzwerte*, *Watch-Vibration & Handy-Ton*) lassen sich einzeln ein- und ausklappen und zeigen im zugeklappten Zustand eine kompakte Status-Zusammenfassung.

### Geändert
- **Übersicht-Diagramm mit automatischer Y-Skalierung (± 20)**: Passt die Y-Achse dynamisch auf `Min − 20` bis `Max + 20` des sichtbaren Verlaufs an.
- **Einzeilige Zeitraum-Leiste**: Die Zeitraum-Auswahl (`24 Std`, `12 Std`, `6 Std`, `3 Std`, `1 Std` bzw. Widget `24h–1h`) sitzt jetzt kompakt in einer einzigen Zeile.
- **Zentrierter aktueller Blutzuckerwert & klare Gruppierung**: Wert, Trend, Delta und Sensor-Laufzeit sind zentriert und durch dünne Trennlinien sauber von Grafik und Aktions-Buttons getrennt.

## [1.9.0] - 2026-11-26

### Neu
- **Individuelle Personen-Profile & Analyse-Kriterien**: Jede Person erhält eigene Zielbereiche, Grenzwerte und Ziel-TIR-Quoten mit 1-Tap-Vorlagen (*Standard 70–180*, *Senioren 80–200*, *Streng/Sport 70–140*, *Schwangerschaft 63–140*, *Individuell*). Zusätzlich können eigene Profile unabhängig angelegt und bearbeitet werden.
- **Mahlzeiten-, Getränke- & Aktivitäten-Tagebuch**: Schnelleinträge mit Vorlagen für **Frühstück, Mittagessen, Abendessen, Snack**, **Getränke (Wasser, Kaffee, Tee)** sowie **Aktivitäten & Schlaf** – inklusive Darstellung direkt auf der Blutzuckerkurve und automatischer **2-Stunden-Blutzucker-Wirkungsanalyse**.
- **Huawei Smartwatch / Health Connect Import (Bewegungsprofil & Schlafzyklen)**: Direkte Android-Health-Connect-Anbindung (ohne Drittanbieter-Cloud) zum Einlesen von **Schlafphasen (Tiefschlaf, Leichtschlaf, REM, Wach)**, **Trainings/Spaziergängen** und **Tagesschritten** aus Huawei Health (oder anderen Smartwatch-Apps).
- **Tages-Rückspuler („Tag für Tag“) & Tageszeit-Muster**: Interaktiver Tages-Navigator (Vor/Zurück-Buttons, Tages-Slider & Datums-Pills) zum Zurückspulen einzelner vergangener Tage (`00:00–24:00`) sowie 4-Phasen-Tageszeit-Muster (*Nacht*, *Morgen*, *Nachmittag*, *Abend*).

## [1.8.0] - 2026-11-25

### Neu
- **Analyse-Tab (Gesamthistorie)**: Neuer Reiter **„Analyse“** in der unteren Navigationsleiste mit vollständiger Langzeit-Historie, Personen-/Zeitraum-Filter (`Alles`, `30 Tage`, `7 Tage`, `24 Std`), Auswertung (Durchschnitt, geschätzter HbA1c/GMI, Standardabweichung, Time-in-Range-Balken), interaktivem Gesamt-Verlaufsdiagramm und durchsuchbarer/scrollbarer Messwert-Liste.
- **Dauerhafte Log-Datei & CSV-/PDF-Export**: Alle empfangenen Glukosewerte werden dauerhaft lokal in `glucose_log.csv` protokolliert (ohne 24h-Ablauf) und können im Tab *Analyse* auf Knopfdruck als **CSV** oder mehrseitiger **PDF-Bericht** (inkl. Statistik, Kurve und Tabelle) gespeichert oder geteilt werden.
- **Interaktives Finger-Scrollen auf dem Verlauf**: Auf dem Verlaufsdiagramm in *Übersicht* (und *Analyse*) lässt sich per Fingerzeig/-ziehen jedes Zeitfenster inklusive exakter Uhrzeit und Blutzuckerwert abfahren sowie bei gezoomten Ansichten zeitlich zurück-/vorblättern.
- **1-Std-Ansicht in der Übersicht**: Im Tab *Übersicht* ist jetzt neben `24 Std`, `12 Std`, `6 Std` und `3 Std` auch `1 Std` wählbar.

### Geändert
- **Widget-Skala 50–200 mit gestrichelter 100er-Linie**: Das Verlaufs-Widget (4×2) nutzt jetzt die feste Y-Achsen-Skala **50 bis 200** (`50`, `100`, `150`, `200`), wobei die **100-Linie** gut sichtbar gestrichelt hervorgehoben wird.

## [1.7.0] - 2026-11-23

### Neu
- **Verlauf-Widget Zeitraum einstellbar (1–24 Std)**: Das Verlaufs-Widget unterstützt jetzt **24 Std, 12 Std, 6 Std, 3 Std, 2 Std und 1 Std** – einstellbar sowohl global im Tab *Übersicht* (Widget-Karte) als auch individuell pro Widget in der Widget-Konfiguration (`WidgetConfigActivity`), inkl. passender Uhrzeitachse (bis hin zu 15-Minuten-Markierungen bei 1 Std) und Y-Achse **50 · 80 · 180 · 250**.

## [1.6.0] - 2026-11-23

### Neu
- **Umschaltbarer Verlaufszeitraum in der Übersicht**: Direkt über dem Diagramm lässt sich der Zeitraum zwischen **24 Std**, **12 Std**, **6 Std** und **3 Std** umschalten (wird dauerhaft gespeichert, inkl. passender Uhrzeitachse alle 3 Std / 2 Std / 1 Std / 30 Min).
- **Y-Achse (50–250)**: Das Übersichts-Diagramm zeigt jetzt eine feste Glukose-Y-Achse von **50 bis 250** mit Beschriftungen und Rasterlinien bei **50, 80, 180 und 250** (automatisch umgerechnet bei `mmol/L`).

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
