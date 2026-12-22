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

Google ML Kit gibt es nur für Android. `TranslationProbe` prüft deshalb auf einem Gerät oder Emulator (dafür mit `-Pemulator` bauen).
Der JVM-Test `echte Schlagzeilen behalten alle Namen` nimmt über `ENGINE_CMD` jedes Programm, das Zeilen „Sprache, Tab, Text“ übersetzt.
