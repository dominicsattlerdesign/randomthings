# Morgen-News

Native Android-App mit deutschsprachiger Morgenausgabe. Kein Server, kein Konto, kein Tracking.

- `core`: Feed-Auswertung, Quellen und Regeln, ohne Android-Abhängigkeiten
- `app`: Datenbank, Abruf und Oberfläche
- `tools/feedcheck`: Prüfwerkzeuge für neue Quellen
- `tools/goodnews`: lernt das Wortmodell für „Only Good News“
- `QUELLEN.md`: geprüfte Quellen mit Messwerten
- `ANLEITUNG.md`: Installation auf dem Handy und der Schlüssel für Updates

## Bauen und testen

```bash
./gradlew :app:assembleDebug
```

Die fertige App baut `./gradlew :app:assembleRelease`. Mit `-Pprobe=release` laufen die Geräteproben gegen diese Fassung.

```bash
./gradlew test
```

Mit `LIVE=1` rufen die Tests zusätzlich alle echten Feeds ab und legen Bildschirmfotos unter `app/build/screenshots` ab.
Die Ausgabe bleibt in `app/build/ausgabe.db`. Mit `SHOTS=1` und `--tests '*Bildschirmfotos*'` entstehen daraus neue Bildschirmfotos ohne erneuten Abruf.

`StartProbe` startet auf einem Gerät oder Emulator die echte App und öffnet die Sparten (legt dabei Testmeldungen an). `./gradlew :app:lintDebug` und
`animalsnifferMain` (läuft vor jedem `:core:test`) finden Aufrufe, die es auf älteren Android-Versionen nicht gibt.

## Auswahl

- `core/.../Ranking.kt`: Punktesystem, Zeitfenster, Regeln gegen die Bubble und Auswahl der Startseite
- `core/.../Duplicates.kt`: fasst Meldungen über dasselbe Ereignis zusammen, fremdsprachige erst nach der Übersetzung
- `core/src/main/resources/auswahl`: Schwerpunktthemen und Gründe für Abzüge
- `SectionFilter.onlyAbroad`: Fußball ohne Bezug zu Deutschland, England, Spanien oder der Schweiz rückt nach hinten und erscheint nicht auf der Startseite

Alles läuft auf dem Gerät. Zum Nachlesen einer echten Ausgabe mit allen Punkten: zuerst die App-Tests mit `LIVE=1` und `ENGINE_CMD`
laufen lassen, danach `REPORT=1 ./gradlew :core:test`. Das Ergebnis steht in `core/build/ausgabe.txt`.

## Oberfläche

- `ui/Theme.kt`: Farben und Schrift; `ContrastTest` prüft jede Kombination aus Schrift und Grund auf mindestens 4,5:1
- `ui/Articles.kt`: Karten in vier Größen, Bilder, Menü je Meldung
- `ui/NewsScreen.kt`: Spartenmenü, Startseite und Spartenseiten; die Filter stehen in `core/.../SectionFilter.kt`
- `Pictures.kt`: Bildspeicher (höchstens 150 MB) und Vorabladen, nie über Mobilfunk
- `data/Settings.kt`: merkt sich je Sparte, was beim letzten Besuch dort stand (Punkte im Menü)

Ein Bild, das bei drei oder mehr Meldungen derselben Quelle hängt, gilt als Logo und wird nicht gezeigt.

## Artikel lesen

- `core/.../ArticleText.kt`: findet auf einer Artikelseite den Text und lässt Menüs, Werbung, Kommentare und Verweise weg. Geladen wird eine Seite nur, wenn man den Artikel antippt.
  Was eine Seite als bezahlpflichtig kennzeichnet, bleibt weg (`partial`), auch wenn es im Quelltext steht.
- `data/ArticleReader.kt`: Laden, Speichern und Übersetzen Absatz für Absatz. Solange ein Artikel offen ist, wartet das Übersetzen im Hintergrund.
- `ui/ReaderScreen.kt`: liegt über der Liste, damit sie ihre Stelle behält. Der Weg zur Originalseite steht erst am Ende, Videos öffnen weiter in YouTube.
- Prüfen an echten Seiten: Ordner mit gespeicherten Seiten und `liste.tsv` (Datei, Quelle, Adresse, Titel) anlegen, dann `SEITEN=<Ordner> ./gradlew :core:test --tests '*ArticleReportTest*'`.
  Das Ergebnis steht in `core/build/artikel.txt`.

## Wetter

`weather/WeatherStation.kt` fragt nur den ungefähren Standort ab (`ACCESS_COARSE_LOCATION`, kein Zugriff im Hintergrund) und nur, solange die App zu sehen ist. Er geht auf eine Nachkommastelle
gerundet an Open-Meteo und wird nicht gespeichert. Gezeigt wird nur der heutige Tag.

## Videos und Spiele

- `core/.../Nba.kt`: Ergebnisse und Tabelle aus der Schnittstelle, die ESPN für die eigene Website benutzt. Sie ist nicht offiziell dokumentiert und kann sich ändern. Dann bleibt der letzte Stand stehen.
- `core/.../Matches.kt`: erkennt Spiele in den Titeln der offiziellen YouTube-Kanäle und ordnet NBA-Berichten die Zusammenfassung zu. Nötig sind genau zwei Teams,
  das Datum im Videotitel, ein passender Zeitraum und ein Wort zum Ausgang. Passen zwei Spiele oder keines, bleibt der Bericht ohne Video.
- Der Endstand auf der Lakers-Karte erscheint nur, wenn ein Bericht Sieger, Verlierer und Punkte eindeutig nennt und kein anderer widerspricht. Sonst gilt das Ergebnis aus dem Spielplan.
- `core/.../Spoilers.kt`: „Ergebnisse verbergen“. Verdeckt im Zweifel zu viel. `Spoilers.cover` ist auch für Benachrichtigung und Widget gedacht.
- `SHOTS=1` und `LIVE=1` schreiben die Zuordnung echter Meldungen nach `app/build/spiele.txt`.

## Einstellungen und Vorlieben

- `ui/SettingsScreen.kt`: Übersicht mit je einer Seite pro Bereich
- `data/Settings.kt`: Sparten (`SectionPlan`), Auswahl (`Selection`: Hervorhebung, Themen, Schlüsselwörter, Ausrichtungen, ausgeschaltete Quellen), Schrift und Bilder (`Look`)
- `core/.../Taste.kt`: rechnet aus „Mehr davon“ und „Weniger davon“ kleine, begrenzte Gewichte für Sparte, Quelle und Stichwörter (ein Wort zählt erst ab zwei Tipps mehr in dieselbe Richtung).
  Die Tipps stehen in der Tabelle `vote` und wirken nach dem nächsten Abruf, damit die Seite beim Lesen nicht umspringt.
- Alle Vorlieben zusammen (Schwerpunkt, Mehr davon, Schlüsselwort) bringen höchstens `MAX_BONUS` Punkte, also weniger als eine zweite Quelle. In den Politiksparten zählt jede davon zur 50-%-Grenze.
- Schlüsselwörter „nie“ und ausgeblendete Sparten filtert `Ranking.edition` vor allem anderen, deshalb gelten sie überall, auch in der Benachrichtigung.
- Bilder „nur im WLAN“: Über Mobilfunk kommen Bilder nur aus dem Speicher (`LocalPictures`).

## Morgenausgabe

- `core/.../Morning.kt`: rechnet Uhrzeiten in deutscher Zeit (auch bei Zeitumstellung) und stellt den Text der Benachrichtigung zusammen. „Ergebnisse verbergen“ gilt auch dort.
- `app/.../morning/Morning.kt`: zwei exakte Wecker, die auch im Ruhemodus klingeln. 45 Minuten vorher startet der Abruf (`FetchWorker`), zur eingestellten Zeit kommt die Benachrichtigung.
  Misslingt der Abruf, folgt alle zehn Minuten ein neuer Versuch. Die Benachrichtigung kommt trotzdem und nennt dann den Stand.
- `MorningReceiver`: stellt die Wecker nach Neustart, App-Update und Uhrumstellung neu. War das Handy zur fälligen Zeit aus, wird bis zu drei Stunden später nachgeholt.
- Wird die App in den Android-Einstellungen mit „Beenden erzwingen“ gestoppt, löscht Android die Wecker. Sie stehen erst nach dem nächsten Öffnen wieder.
- `MorningProbe` stellt auf einem Testgerät eine Uhrzeit ein. Ruhemodus erzwingen: `adb shell dumpsys deviceidle force-idle`.

## Widget

- `core/.../WidgetContent.kt`: die drei Schlagzeilen je Ansicht („Das Wichtigste heute“ und „Only Good News“), aus derselben Ausgabe wie die Startseite. Ausgeblendete Sparten, Schlüsselwörter und „Ergebnisse verbergen“ gelten also auch hier.
- `app/.../widget/NewsWidget.kt`: Das Widget ruft selbst nichts ab. Morgenabruf und App legen den Inhalt in den Einstellungen bereit (`Settings.setWidget`), `MorgenNewsApp` zeichnet bei jeder Änderung neu.
- `Room` entscheidet nach Höhe und Schriftgröße, wie viele Schlagzeilen und Zeilen hineinpassen. `WidgetTest` misst das nach.
- `WidgetProbe` bindet das Widget auf einem Testgerät über Androids Widget-Dienst ein und bedient es.

## Only Good News

- `core/.../GoodNews.kt`: der Filter. Zuerst schließen Muster aus `goodnews/muster.tsv` aus, danach muss die Meldung laut dem kleinen Wortmodell `goodnews/modell.tsv` klar gut klingen.
  `GoodNewsFilter` ist die Schnittstelle für einen anderen Filter.
- `core/src/test/resources/goodnews`: 1105 echte Schlagzeilen, von Hand eingeordnet. `pruefung6.tsv` ist der letzte Blindtest und darf nicht zum Lernen benutzt werden.
- Neu lernen: `./gradlew :core:test --tests '*GoodNewsFilterTest*'`, danach `python3 tools/goodnews/lernen.py --schreiben 1.5 0.9`
  (strengere Schwellen zeigen weniger, aber sicherer).

Android benutzt eine andere Bibliothek für Suchmuster als der PC und lehnt zum Beispiel `(?U)` ab. Neue Muster mit `\w` oder `\b` deshalb nur
über `wordRegex` anlegen und mit `PatternProbe` auf einem Gerät oder Emulator prüfen.

## Tiefgang

- `core/.../Depth.kt`: Art, Thema, Lesezeit und Autor eines Beitrags. Die Lesezeit steht nur da, wenn der Feed den ganzen Text enthält.
- `core/.../FeedAddress.kt`: findet zu einer Website oder einem YouTube-Kanal den offiziellen Feed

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
