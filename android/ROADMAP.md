# ROADMAP: Maillet auf Android

Ziel: Auf dem Handy neue Mails entscheiden, Aufgaben und Nachverfolgung im Blick haben, durch Postfächer springen und antworten oder schreiben, alles über IMAP und SMTP direkt zum Mail-Dienst (Vorgabe `docs/KONZEPT.md`, Zielbild `docs/click-dummy/`).

Stand: 2026-12-19

Reihenfolge nach der Vollständigkeitsprüfung vom 2026-12-19: E14 abschließen (T77), aus E16 der Diensttyp (T70) und der Postausgang (E12) vor den übrigen Aufgaben von E9 bis E13, E15 dazwischen nach Gelegenheit.

Details der Aufgaben in `TODO.md`, Entscheidungen (A…) in `docs/ENTSCHEIDUNGEN.md`. Die Etappen sind vom Nutzer bestätigt (A9); die Aufgaben je Etappe werden angelegt, wenn die Etappe beginnt.

## E1: Oberfläche zuerst

Status: erledigt

Ergebnis: Click-Dummy und Oberflächenkonzept (`docs/click-dummy/`, `docs/UI-KONZEPT.md`) vom Nutzer abgenommen am 2026-12-12 (A10 bis A20).

## E2: Grundlage und Machbarkeitstest

Status: offen

Ziel: Gerüst und Nachweis, dass Anmelden, IDLE im Vordergrunddienst (mit Akkumessung über einen Tag), Lesen, Verschieben und Senden auf einem echten Handy laufen.

Voraussetzung: E1

- [x] T6 Gradle-Projekt mit App und Mail-Kern (`mailcore`), Bau und Tests
- [x] T7 Mail-Kern: Anmelden, Ordner, Mails listen und lesen
- [x] T8 Mail-Kern: Aktionen (verschieben, lesen/ungelesen, Ordner anlegen, Archiv finden)
- [x] T9 Mail-Kern: Senden über SMTP und Kopie nach „Gesendet“
- [x] T10 Mail-Kern: IDLE (neue Mails melden)
- [ ] T11 Minimale App für den Test auf dem Handy (Konto eintragen, Verbindung prüfen, IDLE-Messung)

Prüfung: Messwerte und Ergebnis stehen in `docs/ENTSCHEIDUNGEN.md`; scheitert der Test, wird A5 überprüft.

## E3: Eingang lesen

Status: erledigt

Ergebnis: Die App zeigt das Gesicht des Click-Dummys (Theme, Kopf, Symbole, „Im Fokus“, „Postfächer“, Einstellungen) und liest echte Postfächer: Konto einrichten (Passwort verschlüsselt im Android-Keystore), Eingang der letzten Tage, Aufgaben (Ordner „Tasks“ wie am Desktop) und „Wartet“ laden, Mail lesen (Text, HTML in einer WebView ohne Skript, Bilder aus dem Netz nur nach Einstellung oder Tipp, Anhänge öffnen), Ordnerliste und Ordneransicht. Auf dem Emulator gegen einen Mail-Server geprüft (A22).

## E4: Entscheiden

Status: erledigt

Ergebnis: Symbolleiste (erledigt, Aufgabe, anpinnen, ablegen, optional löschen mit zweitem Tippen) auf der großen Karte und im Leser, Wischen (rechts erledigt, links Aufgabe), „Rückgängig“ für sechs Sekunden, Ablegen in jeden Ordner mit Suche. Auf dem Emulator gegen einen Mail-Server geprüft (A23). Benachrichtigungs-Aktionen gehören zu E6, Rauschen und Kontakte zu T13.

## E5: Schreiben

Status: erledigt

Ergebnis: Neue Mail (✎), Antworten, Weiterleiten, Weiterschreiben am Entwurf; „Senden & erledigt“ und „Senden“; „Antwort erwartet“ legt eine Kopie in den Ordner `Wartet`; Entwürfe liegen auf dem Server (Zurück-Taste speichert, Senden räumt auf); Wartezeit vor dem Senden einstellbar (0 bis 60 s, Standard 10) mit „Rückgängig“; die Mail liegt in der Wartezeit als Entwurf auf dem Server. Auf dem Emulator gegen einen Mail-Server geprüft (A24). Kontakt-Vorschläge, Anhänge und ein Postausgang für Offline-Senden stehen in T14.

## E6: Hintergrund

Status: erledigt

Ergebnis: Einstellung „Neue Mails melden“: Aus, Abfragen im Takt (WorkManager, 15 Minuten und mehr, nur mit Netz) oder Sofort (Vordergrunddienst mit IDLE je Konto, leise Dauermeldung). Jede neue Mail meldet sich mit Absender, Betreff und den Knöpfen „Erledigt“ und „Aufgabe“; „Jetzt prüfen“ in den Einstellungen. Auf dem Emulator geprüft (A25). Der Akkuverbrauch des Dienstes ist noch nicht gemessen (T11).

## E7: Feinschliff

Status: offen

Ziel: Mehrere Konten, Suche mit Filtern, Veröffentlichungsweg und Signatur der App (erstes Release 0.1.0 vorbereitet, A29).

Voraussetzung: E5, E6

Prüfung: Abnahme durch den Nutzer im Alltag.

## E8: Review gegen die Ziele

Status: erledigt

Ergebnis: „Im Blick“ zeigt jede unentschiedene Mail, Nebenbei lässt sich gesammelt erledigen, Warten und Gemerktes altern sichtbar, der leere Eingang belohnt; Wörter und Meldungen gleich wie am Desktop.

## E9: Schreiben vollständig

Status: offen

Ziel: Antworten, Weiterleiten und Teilen gehen wie gewohnt, auf Handy und Desktop gleich (Zielbild `docs/zielbild-roadmap.html`, A54). Dazu die gemeinsamen Einstellungen auf dem Server, auf die die späteren Etappen bauen (A53).

Voraussetzung: keine

- [ ] T37 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
- [x] T38 Allen antworten
- [ ] T39 Signatur je Konto
- [x] T40 Bcc
- [x] T41 Anhänge beim Weiterleiten mitnehmen
- [ ] T42 Mehrere Absenderadressen je Konto (Aliase)
- [x] T43 `mailto:`-Links und „Teilen an Maillet“
- [x] T44 Kästchen beim Schreiben umbenennen

Prüfung: Auf dem Emulator, dann gegen den Testserver: Eine Antwort an alle mit Bcc, Signatur und Alias kommt richtig an; eine geteilte PDF und ein `mailto:`-Link öffnen eine neue Mail; eine am Handy geänderte Signatur steht danach auch am Desktop.

## E10: Lesen und Ordnen

Status: offen

Ziel: Mehrere Mails auf einmal entscheiden, schneller ablegen und Einladungen direkt beantworten.

Voraussetzung: E9 (T37, für die Kategorien)

- [ ] T45 Als ungelesen markieren
- [ ] T46 Mehrere Mails auswählen und gemeinsam entscheiden
- [ ] T13 Ablegen mit den Kategorien des Desktops und den zuletzt benutzten Ordnern
- [ ] T47 Einladungen beantworten, mit Kalender

Prüfung: Fünf Mails gemeinsam erledigen und rückgängig machen; eine Einladung zusagen, die Antwort kommt beim Absender an und der Termin steht im Kalender; eine Kategorie vom Desktop erscheint im Ablegen-Blatt.

## E11: Nebenbei und Einteilung

Status: offen

Ziel: Die Einteilung erklärt sich, lässt sich korrigieren und gilt auf beiden Geräten gleich; Werbung wird man mit einem Tipp los.

Voraussetzung: E9 (T37)

- [ ] T48 Einteilung erklären und korrigieren
- [ ] T49 Abbestellen
- [ ] T50 Spam melden und Absender sperren

Prüfung: Eine Korrektur am Handy gilt nach dem nächsten Abruf am Desktop; ein Newsletter ist nach „Abbestellen“ abgemeldet und erledigt; die nächste Mail eines gesperrten Absenders liegt im Spam.

## E12: Postausgang

Status: offen

Ziel: Ohne Netz geht keine Mail verloren.

Voraussetzung: E9 (Aliase und Signatur gehören in den Postausgang)

- [ ] T14 Senden ohne Netz, mit Postausgang
- [ ] T24 Postausgang-Streifen in „Postfächer“

Prüfung: Im Flugmodus gesendet, geht die Mail nach der Rückkehr des Netzes hinaus und steht bis dahin im Postausgang.

## E13: Ruhe und Rhythmus

Status: offen

Ziel: Maillet stört seltener, ohne dass Wichtiges untergeht, und zeigt ehrlich, wie es um den Eingang steht.

Voraussetzung: E9 (T37, Postzeiten gelten auf beiden Geräten)

- [ ] T3 Meldung neuer Mails: Ruhezeiten, Neustart des Dienstes nach dem Einschalten des Handys
- [ ] T51 Postzeiten
- [ ] T52 Wochenblick am leeren Eingang
- [ ] T34 Weitere Sprüche für den leeren Eingang

Prüfung: Ein Tag mit drei Postzeiten: Zwischendurch erscheinen nur Mails von Favoriten, Codes und erwartete Antworten; der leere Eingang zeigt die Zahlen der Woche.

## E14: Lücken aus der Vollständigkeitsprüfung

Status: in Arbeit

Ziel: Was im Alltag fehlte und in keiner Planung stand, ist da; vor allem geht kein geschriebener Text mehr verloren (Prüfung vom 2026-12-19, A63).

Voraussetzung: keine

- [x] T55 Geschriebener Text geht beim Senden nicht verloren
- [x] T56 Schreiben und Navigation überstehen Drehen und das Verlassen der App
- [x] T57 Absendername je Konto
- [x] T58 Ältere Mails nachladen
- [x] T59 Suche nach Empfänger und im Text, weitere Treffer, Fehler sichtbar
- [x] T60 Text-Mails: Links antippbar, Text markierbar
- [x] T61 Anhänge speichern und teilen
- [x] T62 Tipp auf die Meldung öffnet die Mail
- [x] T63 Führung zu den Meldungen
- [ ] T77 Auf einem Gerät ansehen, was nur gebaut ist

Prüfung: Auf Emulator oder Handy: im Flugmodus senden (das Schreiben kommt mit dem Text zurück), beim Schreiben drehen und die App verlassen, eine Meldung antippen, einen Anhang speichern und teilen, im Archiv ältere Mails laden, eine gesendete Mail über den Empfänger finden.

## E15: Feinschliff der Bedienung

Status: offen

Ziel: Meldungen sagen, was los ist; nichts scheitert still; die App ist mit TalkBack bedienbar.

Voraussetzung: keine

- [ ] T64 Verständliche Fehlermeldungen
- [ ] T65 Meldungen und „Rückgängig“ trennen
- [ ] T66 Rückfragen und Fristen angleichen
- [ ] T67 Barrierefreiheit
- [ ] T68 Texte aufräumen
- [ ] T69 Stille Fehlschläge sichtbar machen

Prüfung: Jede Meldung einmal ausgelöst, deutsch und englisch; ein Durchgang mit TalkBack.

## E16: Absicherung und Unterbau

Status: offen

Ziel: „Sofort“ läuft dauerhaft, die App zeigt auch ohne Netz etwas, und der Kern der App ist getestet.

Voraussetzung: keine (T70 zusammen mit T11)

- [ ] T70 Diensttyp für „Sofort“ klären
- [ ] T71 Letzter Stand ohne Netz
- [ ] T72 Hinweis auf eine neue Version
- [ ] T73 Gemeinsame Prüfung mit dem Desktop
- [ ] T74 Fremde Dateien und große Anhänge
- [ ] T75 `MailModel` teilen und testen
- [ ] T76 Rennen schließen

Prüfung: „Sofort“ meldet auf einem Handy mit Android 15 oder neuer auch nach einem Tag; im Flugmodus zeigt die App den letzten Stand; die CI fährt Tests der App, Lint und den Vergleich der gemeinsamen Dateien.

## Später

- Formatierter Text beim Schreiben, nur wenn die schlichte Mail im Alltag nicht reicht.

