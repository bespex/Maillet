# ROADMAP: Maillet

Ziel: Maillet lässt auf Handy und Desktop jede Mail entscheiden und antworten, mit denselben Begriffen und demselben Stand auf dem Mail-Server.

Stand: 2026-12-24

Etappen E… gehören zur Android-App, Etappen P… zum Desktop.

Android: Auf dem Handy neue Mails entscheiden, Aufgaben und Nachverfolgung im Blick haben, durch Postfächer springen und antworten oder schreiben, alles über IMAP und SMTP direkt zum Mail-Dienst (Vorgabe `android/docs/KONZEPT.md`, Zielbild `android/docs/click-dummy/`).

Desktop: Maillet nutzt den gemeinsamen Rahmen der be-spex-Tray-Apps (`../../kit/ROADMAP.md` K9, entschieden mit dem Nutzer am 2026-11-26) und hat eine eigene Suche. Es ändert sich, wo Werkzeuge stehen und wie sie bedient werden, nicht der Inhalt.

Reihenfolge (2026-12-22): E14 abschließen (T77), dann E17 (Gmail und Meldungen), danach aus E16 der Diensttyp (T70) und der Postausgang (E12) vor den übrigen Aufgaben von E9 bis E13, E15 dazwischen nach Gelegenheit.

Desktop: P23 (Mail wird Aufgabe) zuerst, dann die CSP (T163) vor P13, P24 vor P16, P19 nach P13, P21 zuletzt. P25 und P26 folgen
dem gemeinsamen Plan der vier Apps (`../../kit/docs/ZUSAMMENSPIEL.md` §8). Die Kürzel P bleiben.

Details der Aufgaben in `TODO.md`, Entscheidungen (A…) in `android/docs/ENTSCHEIDUNGEN.md`. Die Etappen sind vom Nutzer bestätigt (A9); die Aufgaben je Etappe werden angelegt, wenn die Etappe beginnt.

## E2: Grundlage und Machbarkeitstest

Status: offen

Ziel: Gerüst und Nachweis, dass Anmelden, IDLE im Vordergrunddienst (mit Akkumessung über einen Tag), Lesen, Verschieben und Senden auf einem echten Handy laufen.

- [ ] T11 Minimale App für den Test auf dem Handy (Konto eintragen, Verbindung prüfen, IDLE-Messung)

Prüfung: Messwerte und Ergebnis stehen in `android/docs/ENTSCHEIDUNGEN.md`; scheitert der Test, wird A5 überprüft.

## E7: Feinschliff

Status: offen

Ziel: Mehrere Konten, Suche mit Filtern, Veröffentlichungsweg und Signatur der App (erstes Release 0.1.0 vorbereitet, A29).

Prüfung: Abnahme durch den Nutzer im Alltag.

## E17: Gmail und Meldungen

Status: in Arbeit

Ziel: Gmail läuft im Alltag sauber, und eine Meldung öffnet die richtige Mail und verschwindet, wenn die Mail erledigt ist.

- [~] T27 Gesendete Mails bei Gmail nicht doppelt ablegen
- [ ] T82 Gmail: Suchtreffer nur einmal
- [ ] T83 Gmail: endgültig Gelöschtes bleibt nicht in „Alle Nachrichten“
- [ ] T84 Gmail: durch die Einrichtung führen
- [x] T78 Antippen der Meldung zeigt immer die Mail
- [x] T80 Abruf beschleunigen (Kaltstart Pixel 6, ein Konto: Lesen im Mittel 2,8 s → 0,9 s)
- [x] T79 Meldungen auch im Hintergrund wieder entfernen
- [ ] T81 Gmail: Alltag mit einem echten Konto
- [x] T189 mailbox.org: Alltag mit einem echten Konto (vom Nutzer seit Langem im Einsatz)
- [x] T191 Outlook, iCloud und Proton aus Maillet nehmen

Prüfung: Ein Tag mit einem echten Gmail-Konto auf Handy und Desktop ohne doppelte, liegengebliebene oder falsch einsortierte Mails; Antippen zeigt die Mail, und eine am Desktop erledigte verliert ihre Meldung am Handy.

## E9: Schreiben vollständig

Status: in Arbeit

Ziel: Antworten, Weiterleiten und Teilen gehen wie gewohnt, auf Handy und Desktop gleich (Zielbild `android/docs/zielbild-roadmap.html`, A54). Dazu die gemeinsamen Einstellungen auf dem Server, auf die die späteren Etappen bauen (A53).

Voraussetzung: keine

- [ ] T37 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
- [ ] T39 Signatur je Konto
- [ ] T42 Mehrere Absenderadressen je Konto (Aliase)

Prüfung: Auf dem Emulator, dann gegen den Testserver: Eine Antwort an alle mit Bcc, Signatur und Alias kommt richtig an; eine geteilte PDF und ein `mailto:`-Link öffnen eine neue Mail; eine am Handy geänderte Signatur steht danach auch am Desktop.

## E10: Lesen und Ordnen

Status: offen

Ziel: Mehrere Mails auf einmal entscheiden, schneller ablegen und Einladungen direkt beantworten.

Voraussetzung: E9 (T37, für die Kategorien)

- [x] T45 Als ungelesen markieren
- [ ] T46 Mehrere Mails auswählen und gemeinsam entscheiden
- [ ] T13 Ablegen mit den Kategorien des Desktops und den zuletzt benutzten Ordnern
- [ ] T47 Einladungen beantworten, mit Kalender

Prüfung: Fünf Mails gemeinsam erledigen und rückgängig machen; eine Einladung zusagen, die Antwort kommt beim Absender an und der Termin steht im Kalender; eine Kategorie vom Desktop erscheint im Ablegen-Blatt.

## E11: Nebenbei und Einteilung

Status: offen

Ziel: Die Einteilung erklärt sich, lässt sich korrigieren und gilt auf beiden Geräten gleich; Werbung wird man mit einem Tipp los.

Voraussetzung: E9 (T37)

- [x] T48 Einteilung erklären und korrigieren
- [x] T49 Abbestellen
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
- [x] T71 Letzter Stand ohne Netz
- [ ] T72 Hinweis auf eine neue Version
- [ ] T73 Gemeinsame Prüfung mit dem Desktop
- [ ] T74 Fremde Dateien und große Anhänge
- [ ] T75 `MailModel` teilen und testen
- [ ] T76 Rennen schließen

Prüfung: „Sofort“ meldet auf einem Handy mit Android 15 oder neuer auch nach einem Tag; im Flugmodus zeigt die App den letzten Stand; die CI fährt Tests der App, Lint und den Vergleich der gemeinsamen Dateien.

## P1: Rahmen, Rest

Status: offen

Ziel: Hinweise, Kartenwerkzeuge und Bausteine folgen K9.

Voraussetzung: „An Tasqlet“ (Kit K7) für die Kartenwerkzeuge, `ui-v0.1.0` des Kits für die Bausteine

- [ ] **Hinweis-Banner** unter der Kopfleiste für Kontofehler (Anmeldung fehlgeschlagen, Schlüsselbund gesperrt) und fehlendes Tray, mit einer Aktion; heute nur im Status-Popup und rot in der Statusleiste.
- [ ] Bausteine aus `@bespex/ui` (Kopie unter `desktop/dist/kit`).

Prüfung: Banner, Kartenwerkzeuge und Bausteine entsprechen K9; Abnahme gemeinsam mit Tasqlet nach K9.

## P2: Fenster, Höhe und breites Lesen

Status: in Arbeit

Ziel: Das Fenster passt seine Höhe an und liest breit wie in K9.

Voraussetzung: keine

- [ ] **Popup-Höhe nach Inhalt** in den Grenzen aus `desktop/docs/popover.md` des Kits statt fest 700 px. Ob und wie, klärt der Praxistest.
- [ ] **Lesen breit:** im Popup in die Bildschirmmitte, in der Seitenleiste vom Rand zur Mitte hin, mit der Liste links (Muster aus K9).

Prüfung: Praxistest in Popup und Seitenleiste, Tray links und rechts.

## P8: Schreiben in der Oberfläche

Status: in Arbeit

Ziel: Neue Mail, Antworten, Weiterleiten, Entwurf weiterschreiben, „Senden & erledigt“, „Antwort erwartet“.

- [~] T119 „Antwort erwartet“, „Wartet auf Antwort“, „Antwort da“

Prüfung: Eine Mail beantworten und erledigen, eine mit „Antwort erwartet“ senden und die Antwort als „ANTWORT DA“ wiederfinden; Gemerkt und „Gesendet“ stimmen mit Android überein.

## P9: Doku und Release

Status: offen

Ziel: Dokumentation, Screenshots und die Bedienung im Alltag passen zum gebauten Stand.

Voraussetzung: P8

- [ ] T120 Bedienkonzept und Doku nachziehen
- [ ] T121 Praxistest Popup und Seitenleiste (0.8.0 ist veröffentlicht)
- [ ] T175 Desktop: Alltagsprobe des Gebauten

Prüfung: Praxistest in Popup und Seitenleiste; Android und Desktop lesen sich in den Begriffen gleich.

## P13: Schreiben vollständig

Status: offen

Ziel: Antworten, Weiterleiten und Mail-Links wie gewohnt, gleich wie am Handy (Android E9; Zielbild `android/docs/zielbild-roadmap.html`, Entscheidungen A53 und A54 in `android/docs/ENTSCHEIDUNGEN.md`). Dazu die gemeinsamen Einstellungen auf dem Server, auf die die späteren Etappen bauen.

Voraussetzung: keine

- [ ] T133 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
- [ ] T151 Regeln für Einmal-Codes in den gemeinsamen Einstellungen
- [x] T134 Allen antworten
- [ ] T135 Signatur je Konto
- [x] T136 Bcc
- [ ] T137 Mehrere Absenderadressen je Konto (Aliase)
- [ ] T138 Maillet als Mail-Programm für `mailto:`-Links

Prüfung: Desktop-Vorschau, dann Testserver: Eine Antwort an alle mit Bcc, Signatur und Alias kommt richtig an; eine am Desktop geänderte Signatur steht danach auch am Handy.

## P14: Lesen und Ordnen

Status: offen

Ziel: Mehrere Mails auf einmal entscheiden, auf dem Server suchen, Einladungen beantworten (Android E10).

Voraussetzung: keine

- [ ] T140 Mehrere Mails auswählen und gemeinsam entscheiden
- [x] T141 Suche auf dem Server
- [ ] T142 Einladungen beantworten
- [ ] T143 Drucken oder als PDF sichern

Prüfung: Fünf Mails mit Strg-Klick gemeinsam erledigen und rückgängig machen; eine Einladung zusagen; die Suche findet eine Mail, die nicht geladen war.

## P15: Nebenbei und Einteilung

Status: offen

Ziel: Die Einteilung erklärt sich, lässt sich korrigieren und gilt auf beiden Geräten gleich; Werbung wird man mit einem Klick los (Android E11).

Voraussetzung: P13 (T133)

- [x] T144 Einteilung erklären und korrigieren, auf dem Server
- [x] T145 Abbestellen
- [ ] T146 Spam melden und Absender sperren

Prüfung: Eine Korrektur am Handy gilt nach dem nächsten Abruf am Desktop und umgekehrt; ein Newsletter ist nach „Abbestellen“ abgemeldet und erledigt.

## P16: Postausgang

Status: offen

Ziel: Ohne Netz geht keine Mail verloren (Android E12).

Voraussetzung: P13 (Aliase und Signatur gehören in den Postausgang)

- [ ] T148 Senden ohne Netz, mit Postausgang

Prüfung: Ohne Netz gesendet, geht die Mail nach der Rückkehr des Netzes hinaus.

## P17: Ruhe und Rhythmus

Status: offen

Ziel: Maillet stört seltener und zeigt ehrlich, wie es um den Eingang steht (Android E13).

Voraussetzung: P13 (T133), P24 (T147, für wichtige Kontakte)

- [ ] T149 Postzeiten und Ruhe
- [ ] T150 Wochenblick am leeren Eingang

Prüfung: Ein Tag mit drei Postzeiten: Zwischendurch erscheinen nur Mails wichtiger Kontakte, Codes und erwartete Antworten.

## P19: Feinschliff der Bedienung

Status: offen

Ziel: Tastatur, Sprache und Meldungen sind durchgehend; kein Weg endet halb.

Voraussetzung: keine

- [~] T157 Übersicht der Tastenkürzel (Menüs mit der Tastatur und sichtbarer Fokus gebaut)
- [~] T159 Sprachreste und Wörter, Rest
- [ ] T160 Verständliche Fehlermeldungen
- [~] T161 Weiter zur nächsten Mail (nach „Erledigt“ gebaut, offen: Pfeiltasten)
- [ ] T162 Screenreader
- [ ] T174 Signatur und frühere Nachrichten zuklappen

Prüfung: Ein Tag nur mit der Tastatur; jede Meldung einmal ausgelöst, deutsch und englisch.

## P20: Absicherung

Status: offen

Ziel: Ein Fehler in der Oberfläche oder auf der Leitung bleibt ohne Folgen, und jede Änderung wird geprüft, bevor sie ausgeliefert wird.

Voraussetzung: keine

- [ ] T163 Content-Security-Policy für die App-Fenster
- [ ] T165 Gemeinsame Testfälle für die Einteilung
- [ ] T166 Verbindung härten
- [~] T167 Keine falsche Mail, keine doppelte Kopie
- [ ] T168 Logdatei und Diagnose
- [ ] T169 Updates öfter und von Hand prüfen
- [x] T170 Wartende Sendung beim Beenden
- [x] T187 Einmal-Codes ohne Einrichtung, Desktop und Handy

Prüfung: Die Tests laufen bei jedem Push samt Mail-Server; nach dem Aufwachen des Rechners erscheint eine neue Mail binnen Sekunden; die Logdatei zeigt den Verlauf eines Verbindungsfehlers.

## P21: Unterbau

Status: offen

Ziel: Oberfläche und Kern lassen sich in Teilen ändern und prüfen.

- [ ] T171 Oberfläche in Module teilen
- [ ] T172 Schichten trennen
- [ ] T173 Versionsnummer in `config.json`

Prüfung: Der Rauchtest läuft mit den Demodaten grün; `desktop/DEVELOPMENT.md` beschreibt den Aufbau, wie er ist.

## P22: Lesezugang für Assistenten

Status: erledigt

Ergebnis: `maillet mcp` listet und liest einem KI-Assistenten Mails aller Konten; senden, verschieben und löschen kann er nicht. Anmeldecodes und Links gehen nicht hinaus.

Ergänzt 2026-12-23: Über den Socket kann Spex eine einzelne Mail in den Papierkorb legen (`trash_mail`), nach Rückfrage beim Nutzer. `maillet mcp` bietet das nicht an.

## P23: Mail wird Aufgabe

Status: gebaut, Abnahme offen

Ziel: Eine Mail, die Arbeit braucht, wird mit einem Klick zur Aufgabe in Tasqlet, und von dort geht es zurück zur Mail.

- [x] T177 *Weitergeben* › *Als Aufgabe* nach Tasqlet
- [x] T178 Mails über ihre Adresse öffnen (`mid:`)

Prüfung: Mail weitergeben und erledigen; der Chip in Tasqlet öffnet sie aus dem Archiv, auch wenn Maillet nicht lief.

## P24: Kontakte

Status: offen

Ziel: Der Desktop kennt das Adressbuch, und ein in Daylet eingerichtetes Konto muss man nicht noch einmal eintippen.

Voraussetzung: Kit K10, K11

- [x] T186 Auf den gemeinsamen Baustein `bespex-spexlet` umstellen
- [x] T147 Adressbuch per CardDAV, nur lesend
- [x] T179 Konten anbieten und angebotene übernehmen
- [x] T180 Werkzeug `find_contact` für Spex und andere Assistenten

Prüfung: Ein CardDAV-Kontakt holt seine Newsletter-Mail in den Blick; das Konto aus Daylet ist mit einem Klick übernommen und bleibt, wenn man es dort entfernt.

## P25: Verbinden

Status: offen

Ziel: An der Mail steht, was aus ihr geworden ist.

Voraussetzung: P23, P24 (T186)

- [ ] T181 *Weitergeben* › *Als Termin* nach Daylet
- [ ] T182 Zeile *Gehört dazu* an der Mail

Prüfung: Aus einer Mail entstehen Termin und Aufgabe, beide stehen an der Mail; ohne Daylet und Tasqlet sieht Maillet aus wie vorher.

## P26: Termine und Menschen

Status: offen

Ziel: Einladungen, freie Zeiten und Personen sind in der Mail zur Hand.

Voraussetzung: P14 (T142), P24, P25, Daylet E21 (T52)

- [ ] T183 Zugesagte Einladung in Daylet eintragen
- [ ] T184 *Freie Zeiten einfügen* beim Schreiben, aus Daylet
- [ ] T185 Blatt zur Person

Prüfung: Eine Einladung zusagen, die Antwort kommt an und der Termin steht einmal in Daylet; eine Antwort nennt freie Zeiten ohne Titel und Orte.

## Später

- Formatierter Text beim Schreiben, nur wenn die schlichte Mail nicht reicht; Schnellantworten, Delegieren, Antwortschuld (I2).
