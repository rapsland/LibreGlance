# LibreGlance – Lightweight FreeStyle Libre 3 Widget & Redmi Watch 5 Companion

**LibreGlance** ist eine extrem schlanke Android-Zusatz-App für **FreeStyle Libre 3** (über LibreLinkUp), mit der du deinen aktuellen Blutzuckerwert, Trendpfeil, Delta und 3-Stunden-Verlauf direkt auf dem Android-Startbildschirm, dem Sperrbildschirm und in der Statusleiste ablesen kannst – **ohne die FreeStyle Libre 3 App öffnen zu müssen**.

Gleichzeitig ist die App gezielt für die **Redmi Watch 5 (HyperOS / Mi Fitness)** und Android-Handy-Alarme optimiert.

---

## Hauptfunktionen

- **Ohne Bloat & ohne Drittanbieter-HTTP/DB-Bibliotheken**: Nur direkter LibreLinkUp-Client (Protokoll v4.17.0+, automatische Regions-Weiterleitung `de`/`eu`/`eu2`/`us`, `Account-Id` SHA-256 Header, automatisches `minimumVersion`-Self-Healing bei HTTP 403 und automatische TOU/PP Status-4 Bestätigung).
- **2 Android Startbildschirm-Widgets**:
  - **LibreGlance Kompakt (2×1)**: Großer farbkodierter Blutzuckerwert, Trendpfeil (`↓↓ ↘ → ↗ ↑↑`), Delta, Einheit (`mg/dL` oder `mmol/L`), Alter und direkter Aktualisieren-Button.
  - **LibreGlance Verlauf (4×2)**: Blutzuckerwert + **3-Stunden-Sparkline-Grafik** mit grün markiertem Zielbereich.
- **Statusleisten- & Sperrbildschirm-Anzeige**: Zeigt den aktuellen Blutzuckerwert direkt als Zahl oben in der Android-Statusleiste an (lautlos & `localOnly`, damit die Redmi Watch 5 nicht im Minutentakt vibriert).
- **Redmi Watch 5 & Handy-Alarme**:
  - Getrennter High-Priority-Alarmkanal (`glucose_alarms`) mit klar lesbarem Klartext (`BigTextStyle`, keine Custom-RemoteViews, `setOngoing(false)`, `setLocalOnly(false)`, frische Notification-ID je Alarm).
  - Dadurch spiegelt **Mi Fitness** jeden Hypo-, Hyper- und Signalverlust-Alarm zuverlässig inklusive Wert, Trendpfeil und Delta auf die **Redmi Watch 5**, während der Alarm gleichzeitig auf dem Handy mit **15 Min / 30 Min Pause**-Buttons erscheint.
  - **1-Tap Test-Alarm** und **1-Tap „Wert an Watch senden“** direkt in der App.
- **Sicher & Privat**: Zugangsdaten & Token werden ausschließlich lokal auf dem Gerät mittels **Android Keystore AES-256-GCM** verschlüsselt (`allowBackup=false`, `usesCleartextTraffic=false`).

---

## Einrichtung (3 Minuten)

### 1. FreeStyle Libre 3 mit LibreLinkUp verbinden
1. Öffne einmalig die **FreeStyle Libre 3 App** → Menü → **Verbundene Apps** → **LibreLinkUp** → Einladung senden.
2. Einladung einmalig in der offiziellen **LibreLinkUp-App** annehmen (danach wird die LibreLinkUp-App nicht mehr benötigt).
3. In **LibreGlance** im Tab **Libre 3** E-Mail und Passwort eingeben und auf **Speichern & Live-Abruf starten** tippen.

### 2. Widgets auf dem Android-Startbildschirm platzieren
- Direkt im Tab **Übersicht** auf **Kompakt (2×1)** oder **Verlauf (4×2)** tippen, oder auf dem Startbildschirm lange drücken → **Widgets** → **LibreGlance**.

### 3. Redmi Watch 5 Alarme aktivieren
1. **Mi Fitness** App öffnen (auch direkt über den Button in LibreGlance → **Alarme & Uhr**).
2. **Gerät (Redmi Watch 5)** → **App-Benachrichtigungen** → **LibreGlance** aktivieren.
3. In LibreGlance auf **Test-Alarm senden** tippen – der Alarm erscheint sofort auf dem Handy und auf der Redmi Watch 5.
4. Optional **Akku-Optimierung ausnehmen**, damit HyperOS/Android den 1-Minuten-Abruf im Hintergrund nicht beendet.

---

## Build & Tests

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot"
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

> **Medizinischer Hinweis**: LibreGlance ist ein inoffizielles Komfort-Werkzeug zur Visualisierung von LibreLinkUp-Daten und kein zugelassenes Medizinprodukt. Therapie- und Insulinentscheidungen dürfen nicht allein auf Basis dieser App getroffen werden.
