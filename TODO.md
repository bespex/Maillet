# TODO

## Offene Punkte & Prüfungen
<!-- Fragestellungen, offene Entscheidungen und notwendige Abklärungen -->
- [ ] Antworten: nur Verweis auf den Mail-Client, oder ein einfacher eigener Editor mit Entwurf auf dem Server? Davon hängen die folgenden Teile ab (aus den Ideen B5, B6, B11; die Aufgabenplanung bleibt einfach, ohne Fristen und ohne Antwort-Erkennung):
  - Antwort-Weg: nur Verweis auf den Mail-Client, oder eigener Editor mit Entwurf auf dem Server.
  - Schnellantworten: Textbausteine mit Platzhaltern, auswählbar per Kürzel; ein Baustein kann eine Folgeaktion haben („Bin dran“ legt eine Aufgabe an, „Erledigt“ archiviert).
  - Delegieren: Mail weiterleiten und im selben Schritt eine Aufgabe „Warte auf: Name“ anlegen.
  - Antwortschuld: Mails von Menschen mit Frage oder Bitte, auf die ich nicht geantwortet habe, als Liste „Ich schulde Antworten“ mit Alter.
- [ ] OTP-Teile (Regeln, Katalog, lokale API): als Modul in Maillet weiterführen oder als eigenes Produkt pflegen?
  - Modul: Vorteil: eine App, ein Postfach-Zugang, gemeinsame Regeln und Tray; Codes erscheinen direkt im Eingang. Nachteil: Maillet trägt Katalog, lokale API und Pflege der Regeln mit, auch für Nutzer, die nur Mail wollen.
  - Eigenes Produkt: Vorteil: Maillet bleibt schlank, die Code-Funktion hat eigenen Takt und eigene Nutzer. Nachteil: doppelte Konten- und IMAP-Logik, zwei Apps im Tray, Regeln und Katalog an zwei Stellen.

## Geplante Aufgaben & Anpassungen
<!-- Konkrete Features, Refactorings und umsetzbare Arbeitspakete -->
- [ ] Code-Regel aus geöffneter Mail (Entwurf in `.scratch/entwurf-code-regel-aus-mail.md`), offene Teile nach Ansehen und Speichern:
  - Hinweis „Sieht nach einem Anmeldecode aus“ im Lesebereich
  - Umschalter „alle Konten“, Übergabe an den vollen Regeleditor
- [ ] Tray-Menü ausgestalten (heute: Öffnen, Jetzt prüfen, Einstellungen, Info, Beenden):
  - Je Konto ein Untermenü mit Zahl der ungelesenen Mails und den neuesten ungelesenen Mails (Absender – Betreff, höchstens fünf); ein Klick öffnet die Mail im Lesebereich.
  - Ein frischer Code als Eintrag „Code kopieren“ (verschwindet nach Ablauf).
  - Kontofehler als eigene Zeile (z. B. „Anmeldung fehlgeschlagen: Konto“), Klick öffnet die Kontoeinstellungen.
  - Menü wird bei jeder Änderung neu aufgebaut (`state.store.touch()` tut das schon).
