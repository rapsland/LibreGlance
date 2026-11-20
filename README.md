# LibreGlance – Lightweight FreeStyle Libre 3 Widget & Redmi Watch 5 Companion (`v1.1.0`)

**LibreGlance** ist eine extrem schlanke Android-Zusatz-App für **FreeStyle Libre 3** (über LibreLinkUp), mit der du deinen aktuellen Blutzuckerwert, Trendpfeil, Delta und 3-Stunden-Verlauf direkt auf dem Android-Startbildschirm, dem Sperrbildschirm, in der Statusleiste sowie auf der **Redmi Watch 5 / Watch 4** ablesen kannst – **ohne die FreeStyle Libre 3 App öffnen zu müssen**.

---

## Hauptfunktionen

- **Minimalistisch & Schnell**: Keine Drittanbieter-HTTP- oder Datenbank-Bibliotheken – nur direkter LibreLinkUp-HTTPS-Client (Protokoll v4.17.0+, automatische Regions-Weiterleitung `de`/`eu`/`eu2`/`us`, `Account-Id` SHA-256 Header, automatisches `minimumVersion`-Self-Healing bei HTTP 403, Status-4-TOU/PP-Bestätigung).
- **3 Android-Startbildschirm-Widgets**:
  - **LibreGlance Riesen-Zahl (Senioren)**: Randlose, frei skalierbare Großschrift nur mit dem reinen Zahlenwert ohne Einheit – ideal für optimale Lesbarkeit.
  - **LibreGlance Kompakt (2×1)**: Farbkodierter Blutzuckerwert, Trendpfeil (`↓↓ ↘ → ↗ ↑↑`), Delta, Messalter und direkter Aktualisieren-Button.
  - **LibreGlance Verlauf (4×2)**: Blutzuckerwert + **3-Stunden-Sparkline-Grafik** mit grünem Zielbereichsband.
- **Statusleisten- & Sperrbildschirm-Livewert**: Zeigt den aktuellen Blutzuckerwert direkt als Zahl oben in der Android-Statusleiste (`IMPORTANCE_LOW`, `setOngoing(true)`, `setLocalOnly(true)` → weckt die Watch nicht im Minutentakt).
- **Redmi Watch 5 / Watch 4 Alarme**:
  - **Seniorenfreundliche Anzeige**: Zeigt **Wert + `NIEDRIG` / `HOCH`** ohne Einheit (`mg/dL`/`mmol/L`) in 3 wählbaren Zahlen-Stilen (`1️⃣2️⃣8️⃣`, `１２８`, `128`).
  - **~10 Sekunden Watch-Vibration**: Sendet alle **2,5 Sek.** einen frischen Alarm-Impuls über Mi Fitness an die Uhr (Standard: `10 Sek.` = 4 Impulse für Niedrig & Hoch, frei einstellbar `2–25 Sek.`), wobei jeweils nur 1 saubere Karte auf der Uhr bleibt.
  - **Handy-Alarm optional**: Standardmäßig vibriert/klingelt nur die Watch; bei Bedarf lässt sich **„Zusätzlich am Handy vibrieren & klingeln“** (Standard: Niedrig 5s Alarmton, Hoch 0s / kein Ton) im Tab *Alarme & Uhr* zuschalten.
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
- Im Tab **Übersicht** direkt auf **„Riesen-Zahl Widget“**, **„Kompakt (2×1)“** oder **„Verlauf (4×2)“** tippen (oder Startbildschirm lange drücken → *Widgets → LibreGlance*).

### 3. Redmi Watch 5 / Mi Fitness einrichten
1. **Mi Fitness** öffnen (direkt über den Button in LibreGlance → **Alarme & Uhr**):
   - **Deutsch:** *Gerät (Redmi Watch 5) → Benachrichtigungen und Anrufe → App-Benachrichtigungen → **LibreGlance** einschalten*
   - **Türkisch:** *Cihaz → Bildirimler ve aramalar → Uygulama bildirimleri → **LibreGlance** aç*
2. Im Tab **Alarme & Uhr** die beiden 24/7-Schutz-Buttons aktivieren, bis beide `✓` zeigen:
   - **Akku-Optimierung ausnehmen**
   - **Exakte Alarme erlauben (Samsung Tiefschlaf-Schutz)**
3. Mit **„Test Niedrig“** und **„Test Hoch“** direkt auf der Redmi Watch 5 prüfen.

> **Hinweis zum Watch-Ton**: Über Mi Fitness App-Benachrichtigungen überträgt Xiaomi nur Text an die Redmi Watch 5; ob die Uhr dabei piept oder nur vibriert, bestimmt die HyperOS-Firmware der Uhr. Für einen hörbaren Unterzuckerungs-Alarm kann optional **„Zusätzlich am Handy vibrieren & klingeln“** aktiviert werden.

---

## Build, Tests & Versionierung

Die App-Version wird zentral über [version.properties](version.properties) verwaltet (aktuell `1.1.0`, siehe [CHANGELOG.md](CHANGELOG.md)).

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot"
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

> **Medizinischer Hinweis**: LibreGlance ist ein inoffizielles Komfort-Werkzeug zur Visualisierung von LibreLinkUp-Daten und kein zugelassenes Medizinprodukt. Therapie- und Insulinentscheidungen dürfen nicht allein auf Basis dieser App getroffen werden.
