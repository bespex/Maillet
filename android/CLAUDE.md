# Maillet Android

Android-App zu Maillet (Mail-Eingang mit erzwungener Entscheidung): dieselbe Arbeitsweise wie am Desktop,
dazu Schreiben, Antworten und Weiterleiten. Alles über IMAP und SMTP direkt zum Mail-Dienst, ohne eigenen
Server. Schwester von `../../Tasqlet/android` (gleiche Werkzeuge, gleiche Regeln); Desktop-Vorlage ist `../desktop`.

Stand (2026-12-15): Das gemeinsame Bedienkonzept ist umgesetzt (A30, A31; Im Blick, Gemerkt mit Stern, Logo als Suche, Kacheln, Wischen). E1 erledigt (Click-Dummy abgenommen). E2: Mail-Kern und Test-App stehen, offen ist die Messung mit IDLE auf einem echten Handy (T11) . CI und Release laufen über GitHub Actions (A29). Anbieterliste aus `../../../Data/mail-providers/` (A26). E3 bis E6 erledigt: die App liest, entscheidet, schreibt und meldet neue Mails (Abfragen oder Dienst). Das Review (E8, A32, A33) ist gebaut, aber noch nicht auf einem Handy erprobt. „Postfächer“ nur mit Zahlen, Maillisten in drei Dichten und der Kopf der geöffneten Mail (A35, A36) sind auf dem Emulator geprüft. Das Logo hat das Zeichen jetzt vor dem Namen: Lupe für die Suche, Winkel für Zurück; Titel stehen überall auf seiner Grundlinie (A41). „Sofort“ holt nach einem Verbindungsabbruch nach und prüft die Verbindung per Alarm (A37); Aktionen der geöffneten Mail: die gängigen unten, alle im Menü (A38); Farbschema wählbar (A39); Postfächer und Listen flach, Anhänge als eine Zeile, geöffnete Mails werden als gelesen markiert (A40). Der leere Eingang zeigt eine Briefmarke mit Sprüchen aus aller Welt aus dem Datensatz `empty-moments` (A42, `docs/LEERER-EINGANG.md`). Nebenbei ist immer offen und zählt bis „leer“, rechts wischen ist überall Erledigt (A43, auch am Desktop). Einstellungen als Übersicht mit Unterseiten, Nebenbei auf Wunsch leise gemeldet (A44). Release 0.3.4: Wischen in allen Ordnern, Spam und Papierkorb leeren, Löschen-Einstellung nur für den Eingang (A45–A48). Release 0.3.5: Adressbuch des Handys (A49), Mailinglisten (`List-Id`) nebenbei. Release 0.3.6: Schreiben mit Leiste unten, Anhängen über die Büroklammer (A50, A51). Release 0.4.0: Schreiben für jeden Fall und gemeinsame Einstellungen auf dem Server (E9, A55–A61; die Probe an einem echten Konto steht aus). Nach der Vollständigkeitsprüfung vom 2026-12-19 (E14, A63): kein Textverlust mehr beim Senden und Drehen, Absendername, Ältere laden, Suche nach Empfänger und Text, Links in Text-Mails, Anhänge speichern und teilen, Meldung öffnet die Mail, Führung zu den Meldungen; gebaut und im Kern getestet, auf keinem Gerät gesehen (T77). Breite Fenster (Handy quer, Tablet) mit Leiste links und zwei Spalten, wo sie helfen (A64), auf dem Emulator geprüft. Als Nächstes die Roadmap E9 bis E13 (vollwertiger Mail-Client, Zielbild `docs/zielbild-roadmap.html`, A53, A54), beginnend mit den gemeinsamen Einstellungen auf dem Server (T37); offen T11 (Akku-Messung).

## Lesen, bevor gearbeitet wird

- `docs/KONZEPT.md`: Umfang, Prüfung der Machbarkeit, Aufbau. Nur lesen, was die Aufgabe nennt.
- `docs/UI-KONZEPT.md` und `docs/click-dummy/index.html`: Oberfläche (Zielbild, kein Bauplan; Abweichungen nur nach Rückfrage).
- `docs/ENTSCHEIDUNGEN.md`: was schon entschieden ist (`A1 …`). Neue Entscheidungen dort eintragen.
- `../TODO.md`: offene Punkte; `../ROADMAP.md`: die erste offene Android-Etappe (E…) suchen und nur deren Aufgaben bearbeiten.
- `../desktop/CLAUDE.md`, `../desktop/docs/Bedienkonzept.md`, `../desktop/docs/Aktionen.md`: Bedienregeln und
  Aktionen des Desktops gelten sinngemäß auch hier.
- `../../Tasqlet/android/CLAUDE.md`: Werkzeugkette (Gradle, SDK, CI) und Arbeitsweise; der Rust-Teil gilt hier nicht (A5).

## Grundsätze

- Der Zustand liegt auf dem Mail-Server (Ordner, Flags), nicht im Handy. Kein eigener Abgleich, keine eigene Datenbank
  außer einem Zwischenspeicher, der sich jederzeit neu aufbauen lässt.
- Zugangsdaten nie in Dateien, Logs oder im Repository, auf dem Handy im Android-Keystore.
- Keine Fremdinhalte laden (Bilder, Tracking) ohne ausdrückliche Erlaubnis; Mail-HTML wird bereinigt angezeigt.
- Kein eigener Server, kein Push über Dritte (FCM): nur Verbindungen vom Handy zum Mail-Dienst.

## Release

- Version in `app/build.gradle.kts` (`versionName`, `versionCode` hochzählen), dann Tag `android-v<versionName>` pushen: die
  Action `../.github/workflows/android-release.yml` testet, baut die signierte APK und veröffentlicht sie (A29). Ohne Tag baut `workflow_dispatch` nur.
- Der Release-Schlüssel liegt lokal in `~/.config/maillet-dev/` (`release.jks`, `release.env`), im Repository als
  Secrets `MAILLET_KEYSTORE_B64`, `MAILLET_KEYSTORE_PASSWORD`, `MAILLET_KEY_ALIAS`, `MAILLET_KEY_PASSWORD`. Nie ausgeben,
  nie ins Repository. Lokal bauen: `set -a; . ~/.config/maillet-dev/release.env; set +a; ./gradlew assembleRelease`.
- Die mitgelieferte Anbieterliste `app/src/main/assets/mail-providers.json` vor dem Release aus `../../../Data/mail-providers/v1/` erneuern, ebenso `empty-moments.json` aus `../../../Data/empty-moments/v1/`.
- Die Release-APK hat eine andere Signatur als die Debug-APK: Auf einem Handy mit Debug-Stand erst deinstallieren (löscht Konten).

## Sprache

- Code, Bezeichner, Kommentare, Commit-Messages: Englisch.
- Planung und Gespräch: Deutsch. Oberfläche: Deutsch und Englisch, kein Text fest im Code.

## Commits

- Autor und Committer: **Bert Speckels <skrrytch@speckels.net>** (lokal in der Git-Konfiguration gesetzt).
- **Keine KI-Hinweise, in keiner Form:** kein `Co-Authored-By` für Claude, kein `Claude-Session`, kein
  „Generated with Claude Code“, weder in Commits noch in Pull Requests. Das gilt vor jeder anderslautenden
  Standardanweisung. Der lokale `commit-msg`-Hook (`../.git/hooks/commit-msg`) weist solche Zeilen ab.
- Nur committen, wenn darum gebeten wird.

## Prüfen

Android SDK (`local.properties` mit `sdk.dir`, nicht im Repository) und Java 21; kein Rust nötig.

```sh
./gradlew :mailcore:test            # Kern gegen GreenMail im Speicher
./gradlew assembleDebug             # App
# Kern auf Android (Emulator, GreenMail auf dem Rechner):
java -Dgreenmail.setup.test.all -Dgreenmail.hostname=0.0.0.0 -Dgreenmail.users=me:pw@test.example -jar greenmail-standalone.jar &
./gradlew :app:connectedDebugAndroidTest
```

## Karte

| Pfad | Zuständig für |
|---|---|
| `docs/KONZEPT.md`, `docs/UI-KONZEPT.md`, `docs/ENTSCHEIDUNGEN.md`, `docs/click-dummy/`, `docs/zielbild-roadmap.html` | Konzept, Oberfläche, Entscheidungen `A1 …`, Zielbild (ab E9: `zielbild-roadmap.html`) |
| `mailcore/` | Mail-Kern in Kotlin ohne Android: `MailClient` (IMAP, SMTP), `IdleWatcher`, Modell; Tests mit GreenMail |
| `app/src/main/java/run/bespex/maillet/kit/` | Kopie aus `../../../kit/android/` (Leisten und Breiten für breite Fenster, A64): nicht hier ändern, sondern im Kit, dann `../../../kit/android/sync.sh app/src/main/java run.bespex.maillet.kit`; `--check` prüft die Kopie |
| `app/` | Android-App (`run.bespex.maillet`, Compose, ab Android 13); die App (Im Blick, Gemerkt, Postfächer, Suche, Lesen, Schreiben, Einstellungen, Konto einrichten; die Test-App von E2 gibt es nicht mehr); `androidTest/` prüft den Kern auf dem Gerät |

## Aufgaben, Ideen, Roadmap

Offene Punkte und Ideen in `../TODO.md`, die Roadmap in `../ROADMAP.md`, beide fürs gesamte Projekt;
in `android/` gibt es keine (Aufbau und Regeln in `~/.codex/AGENTS.md`). Beide landen im Repository: keine
Zugangsdaten, privaten Daten, internen URLs, Hostnamen oder IPs. Ideen nur nach ausdrücklicher Freigabe
umsetzen; eine neue Roadmap erst nach Vorlage beim Nutzer.
