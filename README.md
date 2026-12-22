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

## Übersetzung

- `core/.../Translation.kt`: schützt Eigennamen und Zahlen, unabhängig vom Übersetzungsprogramm
- `core/src/main/resources/sprache`: Namenliste, Fachbegriffe, Wörterbuch (englische Wörter aus der [Letterpress-Wortliste](https://github.com/lorenbrichter/Words) über `an-array-of-english-words`, MIT)
- `app/.../translation/LanguagePack.kt`: Schnittstelle zum Übersetzungsprogramm; `MorgenNewsApp` legt fest, welches benutzt wird

Übersetzt wird mit Bergamot, dem Übersetzer aus Firefox. `app/src/main/assets/bergamot` enthält das Programm, die App führt es in
einem unsichtbaren WebView ohne Netzzugriff aus. Voraussetzung ist ein aktuelles „Android System WebView“ auf dem Gerät.
Die Sprachpakete lädt die App beim ersten Start von Mozillas Server; Adressen und Prüfsummen stehen in `modelle.tsv`
(neu erzeugen mit `python3 tools/translation/modelle.py en-de es-en`).

`DownloadProbe` prüft auf einem Gerät das Laden der Sprachpakete samt Abbruch, `TranslationProbe` prüft die Übersetzung auf einem Gerät oder Emulator.
Der JVM-Test `echte Schlagzeilen behalten alle Namen` nimmt über `ENGINE_CMD` jedes Programm, das Zeilen „Sprache, Tab, Text“ übersetzt.
