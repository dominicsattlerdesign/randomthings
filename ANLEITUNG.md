# Morgen-News auf dem Handy einrichten

Die App läuft ab Android 8. Du brauchst nur das Handy, keinen PC und kein Konto.

## 1. App installieren

1. Lade die Datei `Morgen-News-1.1.apk` direkt am Handy herunter.
2. Öffne sie in der App „Dateien“ (oft „Eigene Dateien“) im Ordner „Downloads“.
3. Beim ersten Mal fragt Android, ob diese App Apps installieren darf. Tippe auf „Einstellungen“, erlaube es und gehe zurück.
4. Tippe auf „Installieren“, oder auf „Aktualisieren“, wenn schon eine ältere Fassung da ist. Lösche sie nicht vorher, sonst sind Merkliste und Einstellungen weg.
5. Schalte die Erlaubnis aus Punkt 3 danach wieder aus.

**Wenn es nicht klappt**

- **Play Protect warnt vor einer unbekannten App:** Google kennt die App nicht, weil sie nur für dich gebaut ist. Klappe die Einzelheiten auf und wähle, dass du trotzdem installieren willst.
- **Samsung blockiert die Installation:** Schalte unter Einstellungen → Sicherheit und Datenschutz den „Auto Blocker“ (Automatische Sperre) kurz aus und danach wieder ein.
- **„App nicht installiert“:** Meist ist eine Fassung mit anderem Schlüssel oder eine neuere Version auf dem Handy, oder der Speicher ist voll.

Die Bezeichnungen können je nach Hersteller etwas anders lauten.

**Ab 2027:** Google führt schrittweise weltweit ein, dass Apps von Entwicklern ohne Google-Prüfung nur noch nach einer einmaligen Freigabe für erfahrene Nutzer oder per PC (adb)
installiert werden können. Das kann spätere Updates betreffen. Stand und Einzelheiten: https://developer.android.com/developer-verification

## 2. Beim ersten Start

1. Verbinde das Handy mit dem WLAN und öffne die App. Sie lädt einmalig die Sprachpakete für die Übersetzung.
2. Erlaube Benachrichtigungen, wenn die App danach fragt.
3. Erlaube auch die Ausnahme beim Akku, damit die Morgenausgabe nach einer Nacht im Ruhemodus pünktlich kommt.
4. Tippe für das Wetter auf der Startseite auf „Standort erlauben“ und wähle „Bei Nutzung der App“. Der ungefähre Standort genügt.
5. Stelle unter Einstellungen → Am Morgen deine Uhrzeiten ein und tippe dort auf „Benachrichtigung jetzt ausprobieren“.

**Kommt morgens nichts?** Einige Hersteller (vor allem Samsung, Xiaomi, Huawei, Oppo und OnePlus) legen Apps zusätzlich schlafen. Nimm Morgen-News in den Akku-Einstellungen
des Handys davon aus (bei Samsung: „Nie in Standby versetzte Apps“). Beende die App nicht über „Beenden erzwingen“, denn damit löscht Android den Wecker bis zum nächsten Öffnen.

## 3. Widget

Einstellungen → „Widget hinzufügen“. Oder lange auf eine freie Stelle des Startbildschirms drücken, „Widgets“ wählen und Morgen-News suchen.

## 4. Für spätere Versionen: der Schlüssel

Android nimmt ein Update nur an, wenn es denselben Schlüssel trägt. Er steckt in der Datei `morgen-news-schluessel.keystore`.

- Bewahre sie an einem sicheren Ort auf und gib sie nicht weiter. Wer sie hat, kann Updates für deine App bauen.
- Sie liegt absichtlich nicht im Repository.
- Zum Bauen kommt sie nach `~/.android/debug.keystore` (Alias `androiddebugkey`, Passwort `android`), danach:

```bash
./gradlew :app:assembleRelease
```

Ohne diese Datei müsstest du die App vor einem Update löschen und neu installieren. Merkliste und Einstellungen gingen dabei verloren.
