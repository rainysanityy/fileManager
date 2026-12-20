# Secure Files

Ein Dateimanager für GrapheneOS/Android (ab Android 12) in Kotlin und Jetpack Compose
mit Material 3 Expressive. Entwurfsziel: so wenig Rechte und Angriffsfläche wie möglich.

> Stand: Der Code wurde noch **nicht kompiliert oder auf einem Gerät getestet**.
> Es ist ein unabhängiges Projekt und steht in keiner Verbindung zum GrapheneOS-Projekt.

## Funktionen

- Ordner über die Systemauswahl freigeben, Zugriff je Ordner wieder entziehen
- Durchsuchen mit Breadcrumbs, Mehrfachauswahl
- Ordner/Datei anlegen, umbenennen, kopieren, verschieben, löschen (mit Abbruch)
- SHA-256-Prüfsumme einer Datei
- Öffnen und Teilen über die Systemauswahl
- Optionale App-Sperre, Screenshot-Schutz, dynamische Farben

## Sicherheitsmodell

| Maßnahme | Umsetzung |
| --- | --- |
| Kein Netzwerk | Keine `INTERNET`-Berechtigung im Manifest |
| Kein Vollzugriff | Weder `MANAGE_EXTERNAL_STORAGE` noch `READ/WRITE_EXTERNAL_STORAGE`; ausschließlich Storage Access Framework |
| Keine IPC-Angriffsfläche | Eine einzige Activity, keine Services, Receiver oder Provider |
| Keine Pfade | Es werden nie Dateisystempfade gebaut; Dokument-IDs bleiben undurchsichtige Tokens |
| Misstrauen gegenüber Providern | Ergebnisse begrenzt (50 000 Einträge, Tiefe 64), alle Laufzeitfehler auf `IOException` reduziert |
| Namensprüfung | Traversal, Trennzeichen, NUL, Steuerzeichen, Bidi-/Zero-Width-Zeichen (Endungs-Spoofing) werden abgelehnt bzw. sichtbar gemacht |
| Sichere Weitergabe | Nur `content://`, einmaliges Leserecht für genau ein Dokument, immer Systemauswahl |
| Datenverlust vermeiden | Verschieben löscht die Quelle erst nach geschriebener und synchronisierter Kopie; abgebrochene Kopien werden entfernt |
| Tapjacking | `setHideOverlayWindows(true)` und `filterTouchesWhenObscured` |
| Bildschirminhalt | `FLAG_SECURE` und leere Vorschau in „Letzte Apps“ (Standard: an) |
| App-Sperre | Plattform-`BiometricPrompt`, nur starke Biometrie (Klasse 3) oder Gerätesperre |
| Kein Abfluss | Backups und Geräteübertragung ausgeschlossen, keine Logs im Release, App schreibt nie in die Zwischenablage |
| Speichersicherheit | `memtagMode="sync"` (MTE), kein nativer Code |
| Lieferkette | Nur AndroidX-Compose-Abhängigkeiten, feste Repositories, kein Abhängigkeits-Blob im APK, R8 aktiv |

### Grenzen

- Die App-Sperre ist eine Zugangshürde für diese App, keine Verschlüsselung. Die Dateien
  liegen weiter im gemeinsamen Speicher und sind für andere berechtigte Apps lesbar.
- Android gibt über die Systemauswahl weder das Wurzelverzeichnis des internen Speichers
  noch `Download` oder `Android/data` frei.
- Gelöschte Dateien werden nicht sicher überschrieben (auf Flash-Speicher nicht zuverlässig möglich).
- Noch offen: Gradle-Abhängigkeitsprüfung (`gradle/verification-metadata.xml`), SHA-256 der
  Gradle-Distribution im Wrapper, auf Commit-SHA fixierte GitHub Actions, Suche.

## Bauen

Voraussetzungen: JDK 17 oder neuer, Android SDK Platform 37.

```sh
./gradlew testDebugUnitTest   # Tests der Namensprüfung
./gradlew assembleDebug       # app/build/outputs/apk/debug/
./gradlew assembleRelease     # unsigniert, sofern kein Keystore gesetzt ist
```

Signierter Release-Build über Umgebungsvariablen (kein Schlüsselmaterial im Repository):
`SECUREFILES_KEYSTORE`, `SECUREFILES_KEYSTORE_PASSWORD`, `SECUREFILES_KEY_ALIAS`,
`SECUREFILES_KEY_PASSWORD`.

Alternativ baut `.github/workflows/build.yml` die APKs bei jedem Push als Artefakt.
