# TODO

<!-- Nächste Kennungen: T33, I3. Ältere Einträge ohne Kennung bleiben im alten Format. -->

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
  - Erledigt: Anhänge (Büroklammer, Ziehen und Ablegen, in Entwürfen und beim Weiterleiten) und Vorschläge aus „Gesendet“. Offen: Adressbuch per CardDAV, ein Postausgang, der ohne Netz wartet (samt Kachel „Postausgang“ in Postfächer); Senden über Outlook/Microsoft Graph (`Mail.Send`, neu anmelden).
- I2 Antworten ausbauen (aus den früheren Ideen B5, B6, B11; die Frage „eigener Editor“ ist mit P7/P8 entschieden)
  - Schnellantworten: Textbausteine mit Platzhaltern, per Kürzel wählbar; ein Baustein kann eine Folgeaktion haben („Bin dran“ merkt, „Erledigt“ archiviert).
  - Delegieren: Mail weiterleiten und im selben Schritt „Warte auf: Name“ merken.
  - Antwortschuld: Mails von Menschen mit Frage oder Bitte ohne meine Antwort als Liste „Ich schulde Antworten“ mit Alter.
