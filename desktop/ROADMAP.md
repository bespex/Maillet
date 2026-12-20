# ROADMAP: Maillet im Rahmen der be-spex-Tray-Apps

<!-- Status: [ ] offen, [~] in Arbeit, [x] erledigt. Etappen in Reihenfolge der Umsetzung. -->

Ziel: Maillet nutzt den gemeinsamen Rahmen der be-spex-Tray-Apps (`../../../kit/ROADMAP.md` K9, entschieden mit dem Nutzer am 2026-11-26) und hat eine eigene Suche. Es ändert sich, wo Werkzeuge stehen und wie sie bedient werden, nicht der Inhalt.
Stand: 2026-12-19

## P0: Layout des Rahmens
Status: erledigt
Ergebnis: Seit 2026-11-26 Reiter Eingang · Aufgaben · Postfächer mit `Strg+1/2/3` und `Strg+Tab`, Kopfleiste mit Anheften und Einstellungen, Statusleiste mit Zustand und „Jetzt prüfen“, `Strg+Z`, Pfeiltasten, Codes als betonte Karte im Raster, Nebenbei als Liste darunter, Wahl zwischen Popup und Seitenleiste.

## P1: Rahmen, Rest
Status: offen
Ziel: Hinweise, Kartenwerkzeuge und Bausteine folgen K9.
Voraussetzung: „An Tasqlet“ (Kit K7) für die Kartenwerkzeuge, `ui-v0.1.0` des Kits für die Bausteine

- [ ] **Hinweis-Banner** unter der Kopfleiste für Kontofehler (Anmeldung fehlgeschlagen, Schlüsselbund gesperrt) und fehlendes Tray, mit einer Aktion; heute nur im Status-Popup und rot in der Statusleiste.
- [x] **Kartenwerkzeuge** nach K9: ersetzt durch das gemeinsame Bedienkonzept, Umsetzung in P4 (Erledigt, Merken, Ablegen, Antworten; „Umwandeln (Aufgabe)“ entfällt).
- [ ] Bausteine aus `@bespex/ui` (Kopie unter `dist/kit`).

Prüfung: Banner, Kartenwerkzeuge und Bausteine entsprechen K9; Abnahme gemeinsam mit Tasqlet nach K9.

## P2: Fenster, Höhe und breites Lesen
Status: in Arbeit
Ziel: Das Fenster passt seine Höhe an und liest breit wie in K9.
Voraussetzung: keine

- [x] Wahl zwischen Popup und Seitenleiste (Einstellungen → General → Open as; die Seitenleiste liegt nur angeheftet im Vordergrund) und Einstellungen im gemeinsamen Rahmen (2026-11-26).
- [ ] **Popup-Höhe nach Inhalt** in den Grenzen aus `docs/popover.md` des Kits statt fest 700 px. Ob und wie, klärt der Praxistest.
- [ ] **Lesen breit:** im Popup in die Bildschirmmitte, in der Seitenleiste vom Rand zur Mitte hin, mit der Liste links (Muster aus K9).

Prüfung: Praxistest in Popup und Seitenleiste, Tray links und rechts.

## P3: Suche
Status: in Arbeit
Ziel: Das Logo oben links oder `Strg+F` öffnen eine eigene Suchseite: Feld oben, Treffer darunter, Esc zurück.
Voraussetzung: keine (2026-12-13 auf Wunsch des Nutzers vorgezogen)

- [x] Suche über die geladenen Mails (Absender, Betreff, Vorschau), mit `von:`, `konto:`, `hat:anhang`, `vor:`; Bereich der Ansicht oder „Überall“.

Prüfung: Suchen mit jedem Filter liefert die passenden Mails, Esc führt zurück (mit Demodaten geprüft, Praxistest offen).

---

Ab hier: Angleichung an Maillet Android (Entscheidung mit dem Nutzer am 2026-12-13, Konzept `../../../kit/docs/bedienkonzept/KONZEPT.md`, Android A30/A31). Gleiche Begriffe, Merken statt Aufgabe und Anpinnen, Postfächer als Kacheln, Schreiben und Senden. Die Kürzel P bleiben (im Projekt eingeführt). Reihenfolge: P4 bis P8, dann P10 bis P12 aus dem Review vom 2026-12-13 (`docs/Review.md`), zuletzt P9; nach der Vollständigkeitsprüfung vom 2026-12-19 kommen P18 und aus P20 die CSP (T63) und die Tests bei jedem Push (T64) vor P13, P19 danach, P21 zuletzt; P3 (Suche) läuft unabhängig, nur Gemerkt ist dort als Bereich dazu zu nehmen.

## P4: Begriffe und Merken
Status: in Arbeit

Ziel: Reiter Im Blick · Gemerkt · Postfächer; Merken (Stern) ersetzt Aufgabe und Anpinnen; Fokus-Karte, „Danach“, Aktionen an jeder Zeile.

Voraussetzung: keine

- [x] T1 Reiter „Im Blick“ und „Gemerkt“, gleiche Begriffe wie Android
- [x] T2 Im Blick: Fokus-Karte, „Danach“, Nebenbei am Fuß
- [x] T3 Merken ersetzt Aufgabe und Anpinnen
- [x] T4 Aktionen an jeder Zeile
- [x] T5 Gemerkt: „Zu erledigen“, „Wartet auf Antwort“, Altbestand
- [x] T6 Einstellungen → Actions migrieren

Prüfung: Ein Tag Alltag ohne `Tasks`-Ordner und ohne Pin; Altbestand aus `Tasks` bleibt sichtbar, bis er erledigt ist; Wörter wie in Android.

## P5: Ordnerrollen und Postfächer
Status: in Arbeit

Ziel: Gleiche Ordnernamen wie am Handy; Postfächer als Kacheln.

Voraussetzung: P4

- [x] T7 Lader für Datendateien aus `Data`
- [x] T8 Ordnerrollen aus `../../../Data/folder-roles/v1/`
- [x] T9 Reiter „Postfächer“ als Kacheln

Prüfung: Dieselben Konten zeigen am Desktop und in Android dieselben Namen (Gmail, IONOS, Fastmail, Proton Bridge geprüft).

## P6: Mail-Dienste aus der Anbieterliste
Status: in Arbeit

Ziel: Konten werden über die Liste der Mail-Dienste eingerichtet, mit IMAP und SMTP; Outlook bleibt lesen und entscheiden.

Voraussetzung: P5 (Lader T7)

- [x] T10 Anbieterliste aus `../../../Data/mail-providers/v1/`
- [x] T11 „Konto hinzufügen“ beginnt mit der Wahl des Mail-Dienstes
- [x] T12 SMTP-Einstellungen je Konto

Prüfung: Je ein Konto bei einem Dienst mit `password` und einem mit `app-password` ist ohne Handeingabe von Servern eingerichtet; IMAP und SMTP werden geprüft.

## P7: Senden im Kern
Status: in Arbeit

Ziel: Der Mail-Kern sendet über SMTP, mit Entwurf, Wartezeit, Rückgängig und Kopie in „Gesendet“.

Voraussetzung: P6

- [x] T13 SMTP-Versand im Mail-Kern
- [x] T14 Ablauf „Senden“ wie Android (A24)
- [x] T15 Tests des Sende-Kerns

Prüfung: Tests gegen den lokalen SMTP-Testserver laufen; eine Mail geht an ein echtes Postfach und liegt danach in „Gesendet“.

## P8: Schreiben in der Oberfläche
Status: in Arbeit

Ziel: Neue Mail, Antworten, Weiterleiten, Entwurf weiterschreiben, „Senden & erledigt“, „Antwort erwartet“.

Voraussetzung: P7

- [x] T16 Seite „Neue Mail“ im Fenster
- [x] T17 Antworten, Weiterleiten, Entwurf weiterschreiben
- [x] T18 Einstellung Wartezeit vor dem Senden
- [~] T19 „Antwort erwartet“, „Wartet auf Antwort“, „Antwort da“

Prüfung: Eine Mail beantworten und erledigen, eine mit „Antwort erwartet“ senden und die Antwort als „ANTWORT DA“ wiederfinden; Gemerkt und „Gesendet“ stimmen mit Android überein.

## P10: Ehrlicher Eingang
Status: in Arbeit

Ziel: „Im Blick“ zeigt jede unentschiedene Mail, die Zahl am Tray zählt dasselbe, und der Altbestand ist aus dem Weg.

Voraussetzung: P4

- [x] T24 „Im Blick“ zeigt jede unentschiedene Mail, die Tray-Zahl zählt dasselbe
- [x] T25 Altbestand beim Einrichten aufräumen

Prüfung: Eine Mail, die zehn Tage unentschieden liegt, steht noch da; ein großer Testeingang ist nach „Ins Archiv“ bis auf die letzten 14 Tage und Gemerktes leer; die Tray-Zahl ist null genau bei „Alles entschieden.“

## P11: Wörter
Status: in Arbeit

Ziel: „Nebenbei“ und die Meldungen lesen sich wie im gemeinsamen Bedienkonzept.

Voraussetzung: P10

- [x] T26 „Nebenbei“ statt „Rauschen“
- [x] T27 Wortlaut der Meldungen

Prüfung: Alle Meldungen einmal ausgelöst und mit der Tabelle in `docs/Review.md` (M8) verglichen, deutsch und englisch.

## P12: Warten und Belohnung
Status: in Arbeit

Ziel: Wartendes und Gemerktes altert sichtbar und lässt sich abschließen; der leere Eingang ist der große Moment.

Voraussetzung: P10, P11, T19 (P8)

- [x] T28 Alter bei Wartendem und Gemerktem
- [x] T29 Nachhaken und „Nicht mehr erwarten“
- [x] T30 Leerer Eingang als großer Moment
- [x] T31 „Heute entschieden“
- [x] T32 Gemeinsamer leerer Abschluss und Android-Leserangleichung

Prüfung: Eine wartende Mail nachhaken und abschließen; den Eingang mit zwanzig Mails bis „Alles entschieden.“ durcharbeiten.

## P9: Doku und Release
Status: offen

Ziel: Dokumentation, Screenshots und Version 0.8.0 passen zum neuen Stand.

Voraussetzung: P4 bis P8, P10, P11 (P12 kann auch nach 0.8.0 kommen)

- [ ] T20 Bedienkonzept und Doku nachziehen
- [ ] T21 Praxistest Popup und Seitenleiste (0.8.0 ist veröffentlicht)

Prüfung: Praxistest in Popup und Seitenleiste; Android und Desktop lesen sich in den Begriffen gleich.

## P13: Schreiben vollständig
Status: offen
Ziel: Antworten, Weiterleiten und Mail-Links wie gewohnt, gleich wie am Handy (Android E9; Zielbild `../android/docs/zielbild-roadmap.html`, Entscheidungen A53 und A54 in `../android/docs/ENTSCHEIDUNGEN.md`). Dazu die gemeinsamen Einstellungen auf dem Server, auf die die späteren Etappen bauen.
Voraussetzung: keine

- [ ] T33 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
- [ ] T51 Regeln für Einmal-Codes in den gemeinsamen Einstellungen
- [ ] T34 Allen antworten
- [ ] T35 Signatur je Konto
- [ ] T36 Bcc
- [ ] T37 Mehrere Absenderadressen je Konto (Aliase)
- [ ] T38 Maillet als Mail-Programm für `mailto:`-Links
- [x] T39 Wörter der Kästchen beim Schreiben angleichen

Prüfung: Desktop-Vorschau, dann Testserver: Eine Antwort an alle mit Bcc, Signatur und Alias kommt richtig an; eine am Desktop geänderte Signatur steht danach auch am Handy.

## P14: Lesen und Ordnen
Status: offen
Ziel: Mehrere Mails auf einmal entscheiden, auf dem Server suchen, Einladungen beantworten (Android E10).
Voraussetzung: keine

- [ ] T40 Mehrere Mails auswählen und gemeinsam entscheiden
- [ ] T41 Suche auf dem Server
- [ ] T42 Einladungen beantworten
- [ ] T43 Drucken oder als PDF sichern

Prüfung: Fünf Mails mit Strg-Klick gemeinsam erledigen und rückgängig machen; eine Einladung zusagen; die Suche findet eine Mail, die nicht geladen war.

## P15: Nebenbei und Einteilung
Status: offen
Ziel: Die Einteilung erklärt sich, lässt sich korrigieren und gilt auf beiden Geräten gleich; Werbung wird man mit einem Klick los (Android E11).
Voraussetzung: P13 (T33)

- [ ] T44 Einteilung erklären und korrigieren, auf dem Server
- [ ] T45 Abbestellen
- [ ] T46 Spam melden und Absender sperren

Prüfung: Eine Korrektur am Handy gilt nach dem nächsten Abruf am Desktop und umgekehrt; ein Newsletter ist nach „Abbestellen“ abgemeldet und erledigt.

## P16: Adressbuch und Postausgang
Status: offen
Ziel: Der Desktop kennt das Adressbuch des Mail-Dienstes; ohne Netz geht keine Mail verloren (Android E12).
Voraussetzung: P13 (Aliase und Signatur gehören in den Postausgang)

- [ ] T47 Adressbuch per CardDAV, nur lesend
- [ ] T48 Senden ohne Netz, mit Postausgang

Prüfung: Ohne Netz gesendet, geht die Mail nach der Rückkehr des Netzes hinaus; ein CardDAV-Kontakt holt seine Newsletter-Mail in den Blick.

## P17: Ruhe und Rhythmus
Status: offen
Ziel: Maillet stört seltener und zeigt ehrlich, wie es um den Eingang steht (Android E13).
Voraussetzung: P13 (T33), P16 (T47, für wichtige Kontakte)

- [ ] T49 Postzeiten und Ruhe
- [ ] T50 Wochenblick am leeren Eingang

Prüfung: Ein Tag mit drei Postzeiten: Zwischendurch erscheinen nur Mails wichtiger Kontakte, Codes und erwartete Antworten.

## P18: Lücken aus der Vollständigkeitsprüfung
Status: in Arbeit
Ziel: Was im Alltag fehlte und in keiner Planung stand, ist da (Prüfung vom 2026-12-19).
Voraussetzung: keine

- [x] T52 Mail aus Archiv, Spam, Papierkorb und eigenen Ordnern in den Eingang zurückholen
- [x] T53 Empfänger (An, Cc) im Lesebereich
- [x] T54 Links in reinen Text-Mails anklickbar
- [x] T55 Autostart beim Anmelden
- [x] T56 `Entf` löscht auch in Archiv, Spam und eigenen Ordnern

Prüfung: In der Vorschau mit Demodaten gesehen, Tests grün; offen ist der Alltag: eine Mail aus dem Papierkorb zurückholen und mit Rückgängig wieder hinlegen, nach dem Anmelden startet Maillet von selbst (deb und AppImage).

## P19: Feinschliff der Bedienung
Status: offen
Ziel: Tastatur, Sprache und Meldungen sind durchgehend; kein Weg endet halb.
Voraussetzung: keine

- [~] T57 Übersicht der Tastenkürzel (Menüs mit der Tastatur und sichtbarer Fokus gebaut)
- [x] T58 Löschen einheitlich mit Rückgängig
- [~] T59 Sprachreste und Wörter, Rest
- [ ] T60 Verständliche Fehlermeldungen
- [~] T61 Weiter zur nächsten Mail (übrige Führungslücken gebaut)
- [ ] T62 Screenreader
- [ ] T74 Signatur und frühere Nachrichten zuklappen

Prüfung: Ein Tag nur mit der Tastatur; jede Meldung einmal ausgelöst, deutsch und englisch.

## P20: Absicherung
Status: offen
Ziel: Ein Fehler in der Oberfläche oder auf der Leitung bleibt ohne Folgen, und jede Änderung wird geprüft, bevor sie ausgeliefert wird.
Voraussetzung: keine

- [ ] T63 Content-Security-Policy für die App-Fenster
- [x] T64 Tests bei jedem Push
- [ ] T65 Gemeinsame Testfälle für die Einteilung
- [ ] T66 Verbindung härten
- [ ] T67 Keine falsche Mail, keine doppelte Kopie
- [ ] T68 Logdatei und Diagnose
- [ ] T69 Updates öfter und von Hand prüfen
- [ ] T70 Wartende Sendung beim Beenden

Prüfung: Die Tests laufen bei jedem Push samt Mail-Server; nach dem Aufwachen des Rechners erscheint eine neue Mail binnen Sekunden; die Logdatei zeigt den Verlauf eines Verbindungsfehlers.

## P21: Unterbau
Status: offen
Ziel: Oberfläche und Kern lassen sich in Teilen ändern und prüfen.
Voraussetzung: P20 (T64, damit der Umbau geprüft wird)

- [ ] T71 Oberfläche in Module teilen
- [ ] T72 Schichten trennen
- [ ] T73 Versionsnummer in `config.json`

Prüfung: Der Rauchtest läuft mit den Demodaten grün; `DEVELOPMENT.md` beschreibt den Aufbau, wie er ist.

## Später

- Formatierter Text beim Schreiben, nur wenn die schlichte Mail nicht reicht; Senden über Outlook (Idee I1), Schnellantworten, Delegieren, Antwortschuld (I2).
