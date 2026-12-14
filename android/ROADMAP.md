# ROADMAP: Maillet auf Android

Ziel: Auf dem Handy neue Mails entscheiden, Aufgaben und Nachverfolgung im Blick haben, durch Postfächer springen und antworten oder schreiben, alles über IMAP und SMTP direkt zum Mail-Dienst (Vorgabe `docs/KONZEPT.md`, Zielbild `docs/click-dummy/`).

Stand: 2026-12-13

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

Status: in Arbeit

Ziel: „Im Blick“ ist ehrlich, Wartendes altert sichtbar, der leere Eingang belohnt; gleich wie am Desktop (`../Maillet/docs/Review.md`).

Voraussetzung: Maillet Desktop P10 bis P12, je Aufgabe die entsprechende Etappe

- [x] T28 „Im Blick“ zeigt jede unentschiedene Mail, Altbestand einmal aufräumen
- [x] T29 „Nebenbei“ mit „Alles erledigen“, Wortlaut der Meldungen
- [x] T30 Warten und Gemerktes mit Alter, Nachhaken
- [x] T31 Leerer Eingang als großer Moment, „Heute entschieden“
- [x] T32 Gemeinsamer leerer Abschluss und Desktop-Leser angleichen

Prüfung: Dieselben Konten zeigen an Handy und Desktop dieselben Mails in „Im Blick“; Wörter und Meldungen sind gleich.
