# Rollläden & Hausdisplay – Android-App für Shelly

Native Android-App (Kotlin, Jetpack Compose) für ein Wanddisplay im Eingangsbereich: 12 Rollläden über Shelly 2PM Gen3, Taster über Shelly Plus i4 DC, Schalter über Shelly 1PM Mini Gen3 bzw. 2PM Gen3, dazu ein Ruhebildschirm mit Diashow, Wetterkarte, Temperaturen, Notizen und Kameras. Läuft auf Tablets und Smartphones ab Android 5.

## Funktionen
- **Ruhebildschirm** im Kreis wischbar: Diashow → Wetter → Notizen → Kameras. Nur der graue Knopf „Steuerung“ öffnet die Bedienung.
  - **Diashow** aus einem Ordner; Wischen wechselt das Bild, Antippen zeigt das Wetter. Uhr, Datum und Temperaturen eingeblendet.
  - **Wetter:** OpenStreetMap mit Regenradar (DWD oder RainViewer) und optional Wolken (EUMETSAT), zoombar mit +/− oder zwei Fingern. Daneben Innen-/Außentemperatur mit Luftfeuchte und Batteriewarnung von zwei **Shelly BLU H&T** über einen Shelly als BLU-Gateway.
  - **Notizen:** Handschrift (Finger/Stift), Text über die Bildschirmtastatur und **Sprachnachrichten** mit Texterkennung; Hinweis auf Diashow und Wetterkarte; automatisches Löschen nach einstellbaren Tagen.
  - **Kameras:** Reolink CX820 live per RTSP.
- **Rollläden:** ALLE ÖFFNEN / Alle stoppen / Alle schließen, Einzelsteuerung mit Position, im Querformat 12 Rollläden auf einer Seite.
- **Wochenplan:** Öffnen, Schließen oder Position zu Uhrzeit oder Sonnenauf-/-untergang ± Versatz, je Wochentag und Rollladen.
- **Taster (Plus i4 DC):** je Eingang ein Rollladen mit Richtung **oder** ein Schalter mit Zeitbegrenzung (z. B. Badlüfter 30 s).
- **Taster-Vorrang:** Ein Rollladen-Taster, der **länger als 1 Sekunde** gedrückt wird, sperrt die Automatik aller Rollläden, bis am Display freigegeben wird. Kurze Drücke fahren nur.
- **Schalter:** 1PM Mini Gen3 oder 2PM Gen3 im Schaltermodus (Kanal 1/2), mit Schaltregeln (Start/Ende, Uhrzeit oder Sonnenstand, Wochentage).
- **Lüftung:** 4 Paare Wohnraumlüfter mit eigenen Boards (ESP32-C6, Firmware „Lüftersteuerung“ ab 0.2.0): Ein/Aus, Stufe 1–5, Programme Winter (WRG), Sommer, Stoßlüften und Automatik, gemeinsam oder je Paar, mit Ausnahme je Paar. Zeitplan nach Uhrzeit oder Sonnenstand, der auf den Boards läuft. Vorbereitete Unterdruck-Abschaltung über den Kontakt eines Druckwächters an einem Shelly-Eingang (Zusatzfunktion, ersetzt nicht die Abschaltung der 230 V).
- **Display:** Zeitplan für Nachtabschaltung, Wecken per Shelly BLU Motion (Vordergrunddienst), Dunkelmodus, Start als Home-App.
- **Sicherheits-Check:** zeigt bei allen Shellys Access Point, Bluetooth-Fernsteuerung, Cloud, Passwort und Updates und schaltet sie einzeln oder gesammelt um.

## So funktioniert die Taster-Steuerung (alles auf den Shellys, ohne Display)
Beim Übertragen spielt die App Skripte auf die Geräte:
- **2PM – Skript `rl_auto`:** Die Zeitpläne rufen `auto(...)` auf. Ist der Schlüssel `rl_lock` im KVS gesetzt, wird nicht gefahren. Endpunkt `http://<2pm>/script/<id>/api?up|down|lock|unlock`.
- **i4 DC – Skript `rl_taster`:** Bei `btn_down` geht sofort der Befehl an den Rollladen bzw. `Switch.Set … toggle_after` an den Schalter. Bleibt eine Rollladen-Taste über 1 s gedrückt, folgt `lock` an alle 2PM.
- **Freigabe:** Der Knopf am Display setzt `rl_lock` auf allen 2PM zurück.

Rollläden, Taster und Wochenplan laufen also auch bei ausgeschaltetem Display. Nur WLAN und Router müssen laufen.

## APK herunterladen und installieren
1. Auf dem Tablet direkt laden: https://github.com/Refadim600/Rolladen/releases/latest/download/Rollladen.apk (alternativ unter **Actions → Android-Build → Artifacts** als ZIP).
   Jede Version liegt zusätzlich dauerhaft im Release **archiv**: `https://github.com/Refadim600/Rolladen/releases/download/archiv/Rollladen-<Version>.apk`.
2. Die APK öffnen. Android fragt dabei nach der Erlaubnis „Unbekannte Apps installieren“, die erteilst du einmalig.

## Voraussetzungen an den Shellys
- Jeder 2PM Gen3 ist im **Cover-Modus** und **kalibriert**.
- Jeder Shelly hat eine **feste IP** (DHCP-Reservierung im Router).
- **Ohne Passwort:** 2PM der Rollläden, von Tastern geschaltete Schalter und (für die Live-Anzeige) die i4 DC – die Taster-Skripte können sich nicht anmelden. Alle anderen Shellys können ein Passwort haben (Benutzer `admin`, HTTP Digest SHA-256).
- Die BLU H&T und der BLU Motion werden im Webinterface des Gateway-Shellys angelernt; in der App unter „Fühler suchen“ zuordnen.
- **Als Wanddisplay:** In Android unter Standard-Apps → Startbildschirm „Rollläden“ wählen. Dann startet die App nach dem Einschalten automatisch.

## Projektstruktur
- `android/`: Android-App. Der Build läuft automatisch bei jedem Push auf `main`.
- `ios/`: frühere SwiftUI-Version für iPhone/iPad. Ihr Build läuft nur noch manuell.
