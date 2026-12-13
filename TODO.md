# TODO

<!-- Nächste Kennungen: T32, I3. Ältere Einträge ohne Kennung bleiben im alten Format. -->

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
- [ ] T24 „Im Blick“ zeigt jede unentschiedene Mail, die Tray-Zahl zählt dasselbe
  - Warum: Die Zahl am Tray zählt heute Ungelesenes; eine gelesene, aber unentschiedene Mail ist dort unsichtbar.
  - Fertig, wenn: die Zahl genau dann null ist, wenn „Alles entschieden.“ dasteht; `tray_people_only` ist mit Migration entfernt; die Einstellung „Tage“ steht unter „Postfächer“ und sagt, dass sie nur für Ordner gilt.
  - Siehe: docs/Review.md, M1
- [ ] T25 Altbestand beim Einrichten aufräumen
  - Warum: Wer mit tausenden Mails im Eingang beginnt, erreicht die Null nie.
  - Fertig, wenn: der Dialog je Konto erscheint (nach dem Einrichten, einmal nach dem Update, jederzeit in den Kontoeinstellungen); „Ins Archiv“ den Eingang bis auf die letzten 14 Tage und Gemerktes leert, in Stücken und abbrechbar; „Liegen lassen“ nur die Zahl am Fuß zeigt.
  - Siehe: docs/Review.md, M2
- [ ] T26 „Nebenbei“ statt „Rauschen“
  - Warum: „Rauschen“ wertet; das Gegenwort ist künftig der Ort „Im Blick“, nicht „Mensch“.
  - Fertig, wenn: das Wort in keiner Oberfläche und keiner aktuellen Doku mehr steht (`dist/i18n/*.json`, `docs/Bedienkonzept.md`, `IDEAS.md`); `bulk` und `noise` dürfen im Code bleiben.
  - Siehe: docs/Review.md, M3
- [ ] T27 Wortlaut der Meldungen
  - Fertig, wenn: die Meldungen der Tabelle entsprechen (Sache nennen, Ort nur nach eigener Wahl, etwa 40 Zeichen), deutsch und englisch.
  - Siehe: docs/Review.md, M8
- [ ] T28 Alter bei Wartendem und Gemerktem
  - Fertig, wenn: jede wartende und gemerkte Mail ihr Alter zeigt, die älteste oben steht und nichts nach Alter eingefärbt ist; vor „wartet“ steht der bernsteinfarbene Punkt.
  - Siehe: docs/Review.md, M4 und M5
- [ ] T29 Nachhaken und „Nicht mehr erwarten“
  - Warum: Bleibt die Antwort aus, hat die Sache heute kein Ende.
  - Fertig, wenn: „Nachhaken“ sendet und den Stern auf die neue Mail überträgt, „Nicht mehr erwarten“ die Sache abschließt, beides an der Zeile und in der geöffneten Mail.
  - Siehe: docs/Review.md, M4
- [ ] T30 Leerer Eingang als großer Moment
  - Fertig, wenn: sich zwanzig Mails ohne spürbare Wartezeit durcharbeiten lassen und die letzte Entscheidung sichtbar anders endet; reduzierte Bewegung wird beachtet.
  - Siehe: docs/Review.md, M6
- [ ] T31 „Heute entschieden“
  - Fertig, wenn: die Zahl im Kopf und im Leerzustand steht, Merken und Massenaktionen nicht zählt, Rückgängig zurückzählt und um Mitternacht neu beginnt; `docs/Bedienkonzept.md` §10 hat den klärenden Satz.
  - Siehe: docs/Review.md, M7
- [ ] T20 Bedienkonzept und Doku nachziehen
  - Stand: `docs/Bedienkonzept.md`, `docs/Aktionen.md` und `IDEAS.md` sind am 2026-12-13 nachgezogen.
  - Fertig, wenn: auch `docs/accounts.md`, `docs/outlook.md`, README und Screenshots (`docs/screenshots/make.py`, Bild des Aufgaben-Boards) dem Stand entsprechen; die Abweichung von Abschnitt 3.3 des gemeinsamen Konzepts (T4) ist im Kit eingetragen.
- [ ] T21 Version 0.8.0 vorbereiten
  - Fertig, wenn: Versionsnummer, Changelog/Release-Texte und `../Maillet-Android/CLAUDE.md`-Verweis „Desktop-Vorlage“ stimmen und ein Praxistest (Popup und Seitenleiste) bestanden ist.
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
  - Anhänge, Kontaktvorschläge und ein Postausgang, der ohne Netz wartet (samt Kachel „Postausgang“ in Postfächer); Senden über Outlook/Microsoft Graph (`Mail.Send`, neu anmelden).
- I2 Antworten ausbauen (aus den früheren Ideen B5, B6, B11; die Frage „eigener Editor“ ist mit P7/P8 entschieden)
  - Schnellantworten: Textbausteine mit Platzhaltern, per Kürzel wählbar; ein Baustein kann eine Folgeaktion haben („Bin dran“ merkt, „Erledigt“ archiviert).
  - Delegieren: Mail weiterleiten und im selben Schritt „Warte auf: Name“ merken.
  - Antwortschuld: Mails von Menschen mit Frage oder Bitte ohne meine Antwort als Liste „Ich schulde Antworten“ mit Alter.
