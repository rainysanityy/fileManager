# Secure Files

Ein Dateimanager für GrapheneOS/Android (ab Android 12) in Kotlin und Jetpack Compose
mit Material 3 Expressive. Entwurfsziel: so wenig Rechte und Angriffsfläche wie möglich.

> Stand: Unit-Tests, Lint und Oberflächentests auf einem Emulator (Android 14) laufen in der
> CI durch. Auf einem echten Gerät wurde die App noch **nicht** getestet; Tresor und
> Biometrie deckt der Emulator nicht ab.
> Es ist ein unabhängiges Projekt und steht in keiner Verbindung zum GrapheneOS-Projekt.

## Funktionen

- Ordner über die Systemauswahl freigeben, Zugriff je Ordner wieder entziehen
- Optional: Zugriff auf alle Dateien, um den System-Dateimanager zu ersetzen
- Verschlüsselter Tresor (AES-256-GCM, Schlüssel im Android Keystore)
- Papierkorb für lokale Speicher (30 Tage), ZIP entpacken
- Prüfung vor dem Öffnen: Dateityp gegen Endung, Installationspakete mit Signatur und Berechtigungen
- Teilen von Fotos wahlweise ohne Metadaten (JPEG, PNG; verlustfrei)
- Sperre bei Inaktivität (einstellbar), Inkognito-Tastatur
- Mehrere Dateien auf einmal teilen; lange Vorgänge laufen mit Benachrichtigung im Hintergrund weiter
- Ziehen zum Aktualisieren, Schnellscroll-Balken in langen Listen
- Deutsch und Englisch, in der App umschaltbar (ab Android 13)
- Schnellzugriff auf Downloads, Dokumente, Bilder, Kamera, Musik und Videos (mit Zugriff auf alle Dateien)
- Zuletzt geöffnete Dateien auf der Startseite (abschaltbar, leerbar, nie für Tresordateien)
- Tresor von der Startseite ausblendbar; Wartezeit nach wiederholt abgebrochenen Entsperrversuchen
- Durchsuchen mit Breadcrumbs, Mehrfachauswahl
- Ordner/Datei anlegen, umbenennen, kopieren, verschieben, löschen (mit Abbruch)
- Suche im Ordner, Sortierung nach Name, Datum oder Größe, „Alle auswählen“
- SHA-256-Prüfsumme einer Datei, mit Abgleich gegen eine erwartete Prüfsumme
- Öffnen und Teilen über die Systemauswahl
- Optionale App-Sperre, Screenshot-Schutz, Ausblenden aus „Letzte Apps“, dynamische Farben
- Sicherheitsübersicht und Signatur-Fingerabdruck in den Einstellungen

## Sicherheitsmodell

| Maßnahme | Umsetzung |
| --- | --- |
| Kein Netzwerk | Keine `INTERNET`-Berechtigung im Manifest |
| Installieren nur über das System | `REQUEST_INSTALL_PACKAGES` erlaubt lediglich, ein Paket an den System-Installer zu übergeben; du musst das in den Systemeinstellungen freigeben und jede Installation einzeln bestätigen |
| Vollzugriff nur auf Wunsch | Standard ist das Storage Access Framework (nur freigegebene Ordner). `MANAGE_EXTERNAL_STORAGE` ist deklariert, wirkt aber erst, wenn du es in den Systemeinstellungen einschaltest |
| Minimale IPC-Angriffsfläche | Einzige exportierte Komponente ist die Launcher-Activity. Nicht exportiert: ein Dienst (Hintergrundvorgänge) und zwei Provider (AndroidX-Init, FileProvider). Keine Receiver |
| Pfade eingesperrt | Im SAF-Modus gibt es keine Pfade. Im Vollzugriff wird jeder Pfad kanonisiert und muss in einem eingehängten Speicher-Volume liegen; Symlinks werden weder angezeigt noch verfolgt |
| Kein Überschreiben | Anlegen, Umbenennen, Kopieren und Verschieben ersetzen nie einen vorhandenen Eintrag |
| Misstrauen gegenüber Providern | Ergebnisse begrenzt (50 000 Einträge, Tiefe 64), alle Laufzeitfehler auf `IOException` reduziert |
| Namensprüfung | Traversal, Trennzeichen, NUL, Steuerzeichen, Bidi-/Zero-Width-Zeichen (Endungs-Spoofing) werden abgelehnt bzw. sichtbar gemacht |
| Sichere Weitergabe | Nur `content://` (nie `file://`), einmaliges Leserecht für genau eine Datei, immer Systemauswahl |
| Datenverlust vermeiden | Verschieben löscht die Quelle erst nach geschriebener und synchronisierter Kopie; abgebrochene Kopien werden entfernt |
| Tresor | Inhalt und Namen verschlüsselt (AES-256-GCM in 64-KiB-Blöcken, eigener Schlüssel je Datei per HKDF); Hauptschlüssel vom Android Keystore umschlossen (StrongBox, sonst TEE), nur nach Authentifizierung nutzbar; liegt im Speicher nur, solange der Tresor offen ist |
| Riskantes Öffnen | Inhalt wird vor dem Öffnen gegen die Endung geprüft; gefälschte Namen, getarnte Programme und Installationspakete brauchen eine ausdrückliche Bestätigung |
| Archive | ZIP-Entpacken mit Schutz gegen Pfad-Ausbruch (Zip Slip) und Archiv-Bomben (Anzahl, Größe, Kompressionsrate) |
| Metadaten | EXIF, XMP, IPTC, Kommentare und angehängte Daten lassen sich vor dem Teilen entfernen; nie automatisch |
| Entsperrbremse | Nach drei abgebrochenen oder vom System gesperrten Versuchen in Folge wächst eine Wartezeit von 30 Sekunden bis 15 Minuten; sie übersteht einen Neustart der App |
| Benachrichtigung | Die Fortschrittsmeldung des Hintergrunddienstes nennt keine Dateinamen |
| Tastatur | Eingabefelder fordern von der Tastatur, nichts zu lernen (abschaltbar) |
| Task-Hijacking | Leere Task-Affinität, `allowCrossUidActivitySwitchFromBelow="false"` |
| Tapjacking | `setHideOverlayWindows(true)` und `filterTouchesWhenObscured` |
| Bildschirminhalt | `FLAG_SECURE` und leere Vorschau in „Letzte Apps“ (Standard: an) |
| App-Sperre | Plattform-`BiometricPrompt`, nur starke Biometrie (Klasse 3) oder Gerätesperre; erzwingt den Screenshot-Schutz, damit die Vorschau in „Letzte Apps“ nichts verrät |
| Kein Abfluss | Backups und Geräteübertragung ausgeschlossen, keine Logs im Release, App schreibt nie in die Zwischenablage |
| Speichersicherheit | `memtagMode="sync"` (MTE). Kein eigener nativer Code; die einzige native Bibliothek ist der kleine AndroidX-Pfadhelfer (`libandroidx.graphics.path.so`), den Compose mitbringt. Die CI lässt keine weitere zu |
| Lieferkette | Nur AndroidX-Abhängigkeiten, feste Repositories, jede Build-Abhängigkeit per SHA-256 geprüft (`gradle/verification-metadata.xml`), GitHub Actions auf Commit-SHA fixiert, Gradle-Distribution per SHA-256 fixiert, kein Abhängigkeits-Blob im APK, R8 aktiv |
| Release-Sperre | Die CI bricht ab, wenn die fertige APK Berechtigungen oder Komponenten außerhalb der Liste in `ci/verify_apk.py` enthält |

### Grenzen

- Tresorinhalt ist endgültig verloren bei Deinstallation, Löschen der App-Daten oder Entfernen
  der Displaysperre; er ist in keinem Backup. Beim Öffnen einer Tresordatei entsteht eine
  entschlüsselte Kopie im privaten Cache, die bei der Rückkehr in die App gelöscht wird.
- Nach dem Verschieben in den Tresor kann das Original auf Flash-Speicher forensisch noch
  auffindbar sein.
- Metadaten-Entfernung gibt es nur für JPEG und PNG; die APK-Prüfung vergleicht nicht mit
  installierten Apps (das bräuchte die breite Berechtigung `QUERY_ALL_PACKAGES`).
- Der Papierkorb existiert nur mit Zugriff auf alle Dateien; in freigegebenen Ordnern und im
  Tresor wird endgültig gelöscht. ZIP: nur Entpacken, keine verschlüsselten Archive.
- Die App-Sperre ist eine Zugangshürde für diese App, keine Verschlüsselung. Die Dateien
  liegen weiter im gemeinsamen Speicher und sind für andere berechtigte Apps lesbar.
- Mit Vollzugriff kann die App den gesamten gemeinsamen Speicher lesen und ändern; das ist
  mehr Recht, als das Standardmodell braucht. Auf GrapheneOS sind Storage Scopes eine
  engere Alternative.
- `Android/data` und `Android/obb` bleiben auch mit Vollzugriff gesperrt (Android-Vorgabe).
- Die Systemauswahl für „Datei öffnen/speichern“ in anderen Apps bleibt die des Systems;
  die lässt sich von keiner App ersetzen.
- Gelöschte Dateien werden nicht sicher überschrieben (auf Flash-Speicher nicht zuverlässig möglich).
- Die Prüfsummen der Abhängigkeiten wurden beim ersten CI-Build übernommen (Vertrauen beim
  ersten Abruf) und auf Linux erzeugt. Nach einem Versions-Update oder für Builds auf einem
  anderen Betriebssystem: `./gradlew --write-verification-metadata sha256 assembleRelease`.
- Noch offen: `targetSdk` 37, stabiler Signaturschlüssel.

## Bauen

Voraussetzungen: JDK 17 oder neuer, Android SDK Platform 37.

```sh
./gradlew testDebugUnitTest   # Tests: Namen, Pfade, Tresor-Krypto, Metadaten, ZIP-Schutz, Typ-Erkennung
./gradlew assembleDebug       # app/build/outputs/apk/debug/
./gradlew assembleRelease     # unsigniert, sofern kein Keystore gesetzt ist
```

Signierter Release-Build über Umgebungsvariablen (kein Schlüsselmaterial im Repository):
`SECUREFILES_KEYSTORE`, `SECUREFILES_KEYSTORE_PASSWORD`, `SECUREFILES_KEY_ALIAS`,
`SECUREFILES_KEY_PASSWORD`.

## CI

`.github/workflows/build.yml` testet, lintet und baut bei jedem Push auf `main`, startet die
Debug-Version auf einem Emulator und fährt die Oberflächentests (`app/src/androidTest`), und legt
`SecureFiles.apk`, die SHA-256-Summe und das Build-Log im Branch `ci-output` ab.

Ohne hinterlegten Schlüssel signiert die CI mit einem Wegwerf-Schlüssel: Die APK ist
installierbar, aber jede Version hat eine andere Signatur (kein Update über eine
bestehende Installation). Für eine stabile Signatur diese Repository-Secrets setzen:
`SECUREFILES_KEYSTORE_B64` (Keystore, Base64), `SECUREFILES_KEYSTORE_PASSWORD`,
`SECUREFILES_KEY_ALIAS`.

## Lizenz

Copyright (C) 2026 rainysanityy

Dieses Programm ist freie Software: Du kannst es unter den Bedingungen der GNU General Public
License, Version 3, wie von der Free Software Foundation veröffentlicht, weitergeben und/oder
verändern. Es wird in der Hoffnung verbreitet, dass es nützlich ist, aber OHNE JEDE
GEWÄHRLEISTUNG, auch ohne die implizite Gewährleistung der MARKTFÄHIGKEIT oder EIGNUNG FÜR
EINEN BESTIMMTEN ZWECK. Den vollständigen Text enthält die Datei [LICENSE](LICENSE).

Die verwendeten AndroidX-Bibliotheken stehen unter der Apache License 2.0.
