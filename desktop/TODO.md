# TODO

<!-- Nächste Kennungen: T52, I3. Ältere Einträge ohne Kennung bleiben im alten Format. -->

## Offene Punkte & Prüfungen
<!-- Fragestellungen, offene Entscheidungen und notwendige Abklärungen -->
- [ ] OTP-Teile (Regeln, Katalog, lokale API): als Modul in Maillet weiterführen oder als eigenes Produkt pflegen?
  - Modul: Vorteil: eine App, ein Postfach-Zugang, gemeinsame Regeln und Tray; Codes erscheinen direkt im Eingang. Nachteil: Maillet trägt Katalog, lokale API und Pflege der Regeln mit, auch für Nutzer, die nur Mail wollen.
  - Eigenes Produkt: Vorteil: Maillet bleibt schlank, die Code-Funktion hat eigenen Takt und eigene Nutzer. Nachteil: doppelte Konten- und IMAP-Logik, zwei Apps im Tray, Regeln und Katalog an zwei Stellen.

## Geplante Aufgaben & Anpassungen
<!-- Konkrete Features, Refactorings und umsetzbare Arbeitspakete -->
- [~] T19 „Antwort erwartet“, „Wartet auf Antwort“, „Antwort da“
  - Warum: gebaut und gegen den lokalen Testserver geprüft; der Alltag mit echten Diensten fehlt.
  - Fertig, wenn: wie bei Android gegen echte Server geprüft (Gmail und ein IONOS-/Fastmail-Konto, Android-T25): Stern an der gesendeten Kopie auch dort, wo der Dienst selbst ablegt, „ANTWORT DA“ in Im Blick, Ende des Sterns mit der Entscheidung über die Antwort.
- [ ] T20 Bedienkonzept und Doku nachziehen
  - Stand: `docs/Bedienkonzept.md`, `docs/Aktionen.md` und `IDEAS.md` sind am 2026-12-13 nachgezogen.
  - Fertig, wenn: auch `docs/accounts.md`, `docs/outlook.md`, README und Screenshots (`docs/screenshots/make.py`, Bild des Aufgaben-Boards) dem Stand entsprechen; die Abweichung von Abschnitt 3.3 des gemeinsamen Konzepts (T4) ist im Kit eingetragen.
- [ ] T21 Praxistest Popup und Seitenleiste
  - Warum: Version 0.8.0 ist veröffentlicht; der Praxistest in Popup und Seitenleiste (Tray links und rechts) steht noch aus, dazu der Verweis „Desktop-Vorlage“ in `../Maillet-Android/CLAUDE.md`.
  - Fertig, wenn: beide Fensterarten im Alltag geprüft sind.
- [ ] T33 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
  - Warum: Kategorien und Einteilungs-Korrekturen liegen nur in der Einstellungsdatei dieses Rechners; das Handy braucht sie (A53, Android-T37).
  - Fertig, wenn: der Desktop die Einstellungs-Mail im Ordner „Maillet“ liest und schreibt wie Android, die bisherigen Kategorien und Korrekturen beim ersten Start dorthin übernimmt und nie Zugangsdaten darin stehen. Bei Outlook-Konten (Graph) klären, ob der Weg gleich geht.
  - Stand 2026-12-16: gebaut wie Android-A61 (`src/base/shared.rs`, `src/app/shared_sync.rs`), Tests grün; Graph-Konten bleiben vorerst außen vor; offen ist die Probe an einem echten Konto.
- [ ] T34 Allen antworten
  - Warum: Antworten geht nur an den Absender. Wie Android-T38 ein Chip „+N“ hinter dem Empfänger, dazu Strg+Umschalt+R. Zielbild und Entscheidungen: `../Maillet-Android/docs/zielbild-roadmap.html`, A53, A54.
  - Fertig, wenn: eine Antwort an alle die eigenen Adressen auslässt und beim Testserver bei allen ankommt.
- [ ] T35 Signatur je Konto
  - Warum: Fehlt; sichtbar im Text, über dem Zitat, gespeichert in T33.
  - Fertig, wenn: dieselbe Signatur am Desktop und am Handy steht.
- [ ] T36 Bcc
  - Warum: Der Mail-Kern kennt Bcc, das Schreiben zeigt kein Feld.
  - Fertig, wenn: „Cc · Bcc“ die Felder öffnet und Bcc-Empfänger in keinem Kopf stehen.
- [ ] T37 Mehrere Absenderadressen je Konto (Aliase)
  - Warum: Fehlt; Auswahl unter „Von“, Antworten nehmen die Adresse, an die die Mail ging; gespeichert in T33.
  - Fertig, wenn: eine Mail mit Alias als Absender ankommt und eine Antwort ihn von selbst wählt.
- [ ] T38 Maillet als Mail-Programm für `mailto:`-Links
  - Warum: Links auf Adressen öffnen ein anderes Programm.
  - Fertig, wenn: Maillet sich als Programm für `mailto:` anmelden lässt und ein Link eine neue Mail mit An, Betreff und Text öffnet.
- [ ] T40 Mehrere Mails auswählen und gemeinsam entscheiden
  - Warum: Jede Mail einzeln. Strg-/Umschalt-Klick und Kästchen beim Überfahren, Aktionen in der Kopfzeile der Liste, ein „Rückgängig“ für alle.
  - Fertig, wenn: fünf Mails gemeinsam erledigt und zurückgeholt werden.
- [ ] T41 Suche auf dem Server
  - Warum: Die Suche findet nur geladene Mails.
  - Fertig, wenn: eine ältere Mail über IMAP-SEARCH (bei Outlook über Graph) gefunden und geöffnet wird.
- [ ] T42 Einladungen beantworten
  - Warum: Einladungen erscheinen nur als Anhang. Terminkarte im Lesebereich mit Zusagen, Vielleicht, Absagen; danach erledigt (A54).
  - Fertig, wenn: eine Zusage beim Einladenden ankommt und die Mail mit Rückgängig erledigt ist.
- [ ] T43 Drucken oder als PDF sichern
  - Warum: Fehlt; am Desktop gebraucht für Rechnungen und Belege.
  - Fertig, wenn: die geöffnete Mail mit Kopf und ohne Bedienelemente gedruckt oder als PDF gesichert wird.
- [ ] T44 Einteilung erklären und korrigieren, auf dem Server
  - Warum: Korrekturen gelten nur auf diesem Rechner. Im Lesebereich leise „Nebenbei · Newsletter · Ist wichtig“, im Menü „Künftig nebenbei“, je Absender, gespeichert in T33 (Android-T48).
  - Fertig, wenn: eine Korrektur am Desktop am Handy gilt und umgekehrt.
- [ ] T45 Abbestellen
  - Warum: Wie Android-T49: still nach RFC 8058, sonst per Mail, nur mit Webseite im Browser; Frage nach den übrigen Mails des Absenders.
  - Fertig, wenn: ein Newsletter des Testservers nach einem Klick abgemeldet ist und die übrigen Mails erledigt sind.
- [ ] T46 Spam melden und Absender sperren
  - Warum: Wie Android-T50: verschieben und `$Junk`, Sperrliste in T33, Maillet verschiebt beim Abholen.
  - Fertig, wenn: die nächste Mail eines gesperrten Absenders auf beiden Geräten im Spam liegt.
- [ ] T47 Adressbuch per CardDAV, nur lesend
  - Warum: Das Handy nutzt sein Adressbuch (A49), der Desktop kennt nur Adressen aus „Gesendet“ (A52).
  - Fertig, wenn: Kontakte aus CardDAV Vorschläge liefern, Nebenbei-Mails von Kontakten in den Blick holen und die Doppelgänger-Warnung zeigen; Zugangsdaten im Schlüsselbund.
- [ ] T48 Senden ohne Netz, mit Postausgang
  - Warum: Ohne Netz scheitert das Senden (bisher Teil von I1). Wie Android-T14 und T24: Mail wartet, Kachel „Postausgang“ in Postfächer nur bei Inhalt; scheitert der Server, bleibt sie mit Hinweis im Postausgang (A54).
  - Fertig, wenn: eine ohne Netz gesendete Mail nach der Rückkehr des Netzes hinausgeht.
- [ ] T49 Postzeiten und Ruhe
  - Warum: Wie Android-T51, Zeiten aus T33; am Desktop „Ruhe bis 12:00“ als Zustand in Statusleiste und Tray.
  - Fertig, wenn: zwischen zwei Postzeiten nur durchgelassene Mails erscheinen.
- [ ] T50 Wochenblick am leeren Eingang
  - Warum: Wie Android-T52: diese Woche entschieden, älteste wartende Antwort.
  - Fertig, wenn: beide Zahlen am leeren Eingang stehen.
- [ ] T51 Regeln für Einmal-Codes in den gemeinsamen Einstellungen
  - Warum: Die Regeln liegen nur in `rules.json` dieses Rechners; beim Wechsel des Computers gehen sie verloren. Die Einmal-Codes bleiben nur am Desktop, das Handy reicht die Einträge unverändert weiter (wie die Kategorien).
  - Wie: je Regel ein Eintrag in der Globalen Einstellungsmail (T33, Android-A61), erkannt am Namen wie beim Import (umbenennen = alte entfernt, neue angelegt); Reihenfolge und „eingeschaltet“ teilen. Statt der Tags stehen dort die Kennungen der Postfächer oder „alle Konten“; jeder Rechner übersetzt sie in seine Tags, die lokal bleiben. Postfächer, die ein Rechner nicht hat, bleiben unsichtbar in der Regel erhalten; Regeln für Outlook-Konten (Graph) bleiben lokal.
  - Fertig, wenn: auf einem neuen Rechner nach dem Einrichten der Konten die Regeln da und den richtigen Konten zugeordnet sind, dieselbe Regel auf zwei Rechnern nicht doppelt entsteht und eine Änderung am einen Rechner nach dem nächsten Abgleich am anderen gilt.
- [ ] Code-Regel aus geöffneter Mail (Entwurf in `.scratch/entwurf-code-regel-aus-mail.md`), offene Teile nach Ansehen und Speichern:
  - Hinweis „Sieht nach einem Anmeldecode aus“ im Lesebereich
  - Umschalter „alle Konten“, Übergabe an den vollen Regeleditor
- [ ] Tray-Menü ausgestalten (heute: Öffnen, Jetzt prüfen, Einstellungen, Info, Beenden):
  - Je Konto ein Untermenü mit Zahl der ungelesenen Mails und den neuesten ungelesenen Mails (Absender – Betreff, höchstens fünf); ein Klick öffnet die Mail im Lesebereich.
  - Ein frischer Code als Eintrag „Code kopieren“ (verschwindet nach Ablauf).
  - Kontofehler als eigene Zeile (z. B. „Anmeldung fehlgeschlagen: Konto“), Klick öffnet die Kontoeinstellungen.
  - Menü wird bei jeder Änderung neu aufgebaut (`state.store.touch()` tut das schon).

## Ideen
<!-- Entwürfe. Nicht ohne ausdrückliche Freigabe umsetzen. -->
- I1 Schreiben ausbauen (Android-T14)
  - Erledigt: Anhänge und Vorschläge aus „Gesendet“; CardDAV und Postausgang sind T47 und T48. Offen als Idee: Senden über Outlook/Microsoft Graph (`Mail.Send`, neu anmelden).
- I2 Antworten ausbauen (aus den früheren Ideen B5, B6, B11; die Frage „eigener Editor“ ist mit P7/P8 entschieden)
  - Schnellantworten: Textbausteine mit Platzhaltern, per Kürzel wählbar; ein Baustein kann eine Folgeaktion haben („Bin dran“ merkt, „Erledigt“ archiviert).
  - Delegieren: Mail weiterleiten und im selben Schritt „Warte auf: Name“ merken.
  - Antwortschuld: Mails von Menschen mit Frage oder Bitte ohne meine Antwort als Liste „Ich schulde Antworten“ mit Alter.
