# TODO

<!-- Nächste Kennungen: T23, I3. Ältere Einträge ohne Kennung bleiben im alten Format. -->

## Offene Punkte & Prüfungen
<!-- Fragestellungen, offene Entscheidungen und notwendige Abklärungen -->
- [ ] T22 Gelesen oder ungelesen, neu oder schon länger da: Was zeigt „Im Blick“? Konzept erst nach P4 bis P9 besprechen.
  - Heute zeigt der Desktop den ganzen Eingang (gelesene gedämpft), Android nur „neue“ Mails der letzten Tage (einstellbar „Nur neue / Alle“). Die Zahl am Tray-Symbol zählt ungelesene Menschen-Mails, das Konzept sagt „Mails in Im Blick“. Das Thema bewusst hinten.
- [ ] OTP-Teile (Regeln, Katalog, lokale API): als Modul in Maillet weiterführen oder als eigenes Produkt pflegen?
  - Modul: Vorteil: eine App, ein Postfach-Zugang, gemeinsame Regeln und Tray; Codes erscheinen direkt im Eingang. Nachteil: Maillet trägt Katalog, lokale API und Pflege der Regeln mit, auch für Nutzer, die nur Mail wollen.
  - Eigenes Produkt: Vorteil: Maillet bleibt schlank, die Code-Funktion hat eigenen Takt und eigene Nutzer. Nachteil: doppelte Konten- und IMAP-Logik, zwei Apps im Tray, Regeln und Katalog an zwei Stellen.

## Geplante Aufgaben & Anpassungen
<!-- Konkrete Features, Refactorings und umsetzbare Arbeitspakete -->
- [~] T1 Reiter „Im Blick“ und „Gemerkt“, gleiche Begriffe wie Android
  - Stand: Reiter Im Blick und Gemerkt, Begriffe in Texten, Tooltips und Tasten sind umgestellt (P4). 
  - Fertig, wenn: statt der Konto-Reiter steht der Reiter „Postfächer“ (kommt mit T9, `Strg+1/2/3`); Doku und Screenshots nennen die neuen Begriffe (T20).
- [ ] T7 Lader für Datendateien aus `Data` (Kopie, Zwischenspeicher, frische Fassung von `main`)
  - Warum: Ordnerrollen (T8) und Anbieterliste (T10) brauchen dasselbe Verfahren wie `Tasqlet` und Maillet Android.
  - Fertig, wenn: eine Funktion lädt eine JSON-Datei mit mitgelieferter Kopie, Zwischenspeicher der letzten gültigen Fassung und Abruf von `main`, prüft das Schema; die neuere gültige Fassung gilt; ohne Netz geht alles weiter. Mitgelieferte Kopien lassen sich per `tools/` aus `../Data` erneuern.
- [ ] T8 Ordnerrollen aus `../Data/folder-roles/v1/`
  - Fertig, wenn: Rolle eines Ordners (Server-Kennzeichen zuerst, dann bekannte Namen, letztes Stück des Pfads, Vorspann wie `INBOX.` oder `[Gmail]/` entfällt, sonst eigener Ordner) und Anzeigename je Sprache kommen aus der Liste; Gmail-Sammelordner („Markiert“, „Wichtig“) erscheinen nicht; Pfade lesen sich „Projekte › Atlas“; die festen Namenslisten im Code (`imap.rs`) entfallen.
- [ ] T9 Reiter „Postfächer“ als Kacheln
  - Warum: Heute gibt es einen Reiter je Konto mit Ordner-Dropdown.
  - Fertig, wenn: ein Reiter „Postfächer“ zeigt Konto-Pillen („Alle · …“, bei mehreren Konten), den Eingang als große Kachel mit Zahl, kleine Kacheln Entwürfe, Gesendet, Archiv, Spam, Papierkorb (Zahl nur bei Eingang und Entwürfen), „Meine Ordner“ als Karten mit Farbpunkt (Kategorien), Unterordner eine Ebene je Schritt, „Neuer Ordner“, ab acht Ordnern ein Suchfeld; Ordner lassen sich lesen und entscheiden wie bisher; die Kachel „Postausgang“ gibt es erst mit eigenem Postausgang (siehe Idee unten, nicht Teil von P5).
- [ ] T10 Anbieterliste aus `../Data/mail-providers/v1/` (Android-T15)
  - Warum: Die Liste gilt für beide Apps; sie füllt IMAP und SMTP, Anmeldeart, Hinweis und Archiv-Ordner.
  - Fertig, wenn: Lader aus T7 liest sie; Suche nach der Domain läuft lokal, die Adresse wird nicht gesendet; ein kaputtes bekanntes Feld verwirft die Datei, unbekannte Felder werden übersprungen; Tests mit und ohne Netz, kaputter Datei, bekannter und unbekannter Domain.
  - Siehe: ../Data/mail-providers/README.md
- [ ] T11 „Konto hinzufügen“ beginnt mit der Wahl des Mail-Dienstes
  - Fertig, wenn: Auswahl der Dienste der Liste (mit „Anderer Anbieter“ für Eingabe von Hand), die Wahl füllt Server, Ports, Verschlüsselung, Benutzername-Regel und Archiv-Ordner; bei `app-password` Hinweis und Link zum App-Passwort; bei `password` nur das Passwort; Eintippen der Adresse erkennt den Dienst an der Domain; Outlook (`oauth2`) wird erkannt und erklärt: Lesen und Entscheiden über die vorhandene Graph-Anmeldung, **Senden gibt es dort nicht**; `docs/accounts.md` verweist auf die Liste statt eigener Anbietertabelle.
- [ ] T12 SMTP-Einstellungen je Konto
  - Fertig, wenn: Server, Port, Verschlüsselung (ssl/starttls, nie unverschlüsselt) und Benutzer stehen in der Konfiguration, vorbelegt aus der Liste; das Passwort bleibt im Schlüsselbund und gilt auch für SMTP; „Verbindung prüfen“ prüft IMAP und SMTP; bestehende Konten bekommen den Vorschlag aus der Liste, sonst fragt die App beim ersten Schreiben; Outlook-Konten haben keine SMTP-Felder.
- [ ] T13 SMTP-Versand im Mail-Kern
  - Warum: Der Desktop kann bisher nur lesen.
  - Fertig, wenn: eine SMTP-Bibliothek (z. B. `lettre`, mit rustls) sendet eine Text-Mail mit Kopfzeilen `In-Reply-To`/`References` bei Antworten; selbst signierte Zertifikate nur nach der vorhandenen Kontoeinstellung; Fehler kommen verständlich zurück.
- [ ] T14 Ablauf „Senden“ wie Android (A24)
  - Fertig, wenn: die Mail liegt zuerst als Entwurf auf dem Server, nach einer einstellbaren Wartezeit (0 bis 60 s, Standard 10) wird gesendet, „Rückgängig“ bricht ab und der Entwurf bleibt; danach Kopie in „Gesendet“ (Dienste, die selbst ablegen, wie Gmail: keine zweite Kopie, Suche über die Message-ID) und der Entwurf ist aufgeräumt; „Senden & erledigt“ archiviert die Ursprungsmail erst nach erfolgreichem Senden; Zitat „Am … schrieb …:“.
- [ ] T15 Tests des Sende-Kerns
  - Fertig, wenn: Nachrichtenbau (Header, Zitat, Umlaute, Betreff mit „Re:“/„Fwd:“) und der Ablauf T14 gegen einen lokalen SMTP-Testserver neben dem Dovecot in `tests/` laufen (mit `--ignored` wie die vorhandenen Dovecot-Tests).
- [ ] T16 Seite „Neue Mail“ im Fenster
  - Fertig, wenn: eine Seite mit An, Cc, Betreff, Text (bekommt den Rest), Absenderkonto (bei mehreren Konten), dem Schalter „Antwort erwartet“ (Standard aus), den Knöpfen „Senden & erledigt“ (Hauptaktion) und „Senden“ und ⋯ mit „Verwerfen“; `Esc` speichert den Entwurf und führt zurück; ✎ „Neue Mail“ in der Kopfleiste, im Tray-Menü und per `Strg+N`; Konten ohne SMTP-Daten bieten das Einrichten an.
- [ ] T17 Antworten, Weiterleiten, Entwurf weiterschreiben
  - Fertig, wenn: `R` Antworten und „Weiterleiten“ stehen an Fokus-Karte, Zeilen und geöffneter Mail (Taste für Weiterleiten wählen und in Einstellungen → Actions und im Bedienkonzept festhalten), Entwürfe auf dem Server zeigen „Weiterschreiben“ und in Im Blick „ENTWURF LIEGT BEREIT“; Anhänge, Kontaktvorschläge und Senden ohne Netz bleiben Idee (siehe unten).
- [ ] T18 Einstellung Wartezeit vor dem Senden
  - Fertig, wenn: Einstellungen → Allgemein (oder Actions) bieten 0 bis 60 s mit Standard 10 und Hinweis auf „Rückgängig“.
- [ ] T19 „Antwort erwartet“, „Wartet auf Antwort“, „Antwort da“
  - Fertig, wenn: „Antwort erwartet“ sternt die gesendete Kopie (bei Diensten, die selbst ablegen, über die Message-ID mit wenigen Versuchen); Gemerkt zeigt sie leiser unter „Wartet auf Antwort“, mit „Antwort erwarten“ und „Nicht mehr erwarten“; trifft eine Antwort ein (`In-Reply-To`, `References`), steht sie als „ANTWORT DA“ an der Spitze von Im Blick und der Stern an der gesendeten Mail endet; das Lesen zeigt „Antwort auf deine Mail …“ mit Sprung. Wie bei Android gegen einen echten Server prüfen (Gmail und ein IONOS-/Fastmail-Konto, Android-T25).
- [ ] T20 Bedienkonzept und Doku nachziehen
  - Fertig, wenn: `docs/Bedienkonzept.md` (Fluss und Bestand ohne „Angepinntes“, Begriffe, Reiter, Verben `E K F U N Entf Z R`, Abschnitt 3.3 neu), `docs/Aktionen.md`, `docs/accounts.md`, README, Screenshots (`docs/screenshots/make.py`) und `IDEAS.md` (Anpinnen-Stellen B9, A2, I1) entsprechen dem Stand; die Abweichung von Abschnitt 3.3 des gemeinsamen Konzepts (T4) ist im Kit eingetragen.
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
