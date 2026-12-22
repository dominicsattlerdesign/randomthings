# Morgen-News

Native Android-App mit deutschsprachiger Morgenausgabe. Kein Server, kein Konto, kein Tracking.

- `core`: Feed-Auswertung, Quellen und Regeln, ohne Android-Abhängigkeiten
- `app`: Datenbank, Abruf und Oberfläche
- `tools/feedcheck`: Prüfwerkzeuge für neue Quellen
- `QUELLEN.md`: geprüfte Quellen mit Messwerten

## Bauen und testen

```bash
./gradlew :app:assembleDebug
```

```bash
./gradlew test
```

Mit `LIVE=1` rufen die Tests zusätzlich alle echten Feeds ab und legen Bildschirmfotos unter `app/build/screenshots` ab.
