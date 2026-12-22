# IDEAS

<!-- Entwürfe. Nicht ohne ausdrückliche Freigabe umsetzen. -->

Die Bedienregeln, denen jede Idee folgen muss, stehen in `docs/Bedienkonzept.md`. Verworfen (2026-12-02): Termin aus Mail, Wisch-Gesten, Themen, Wissen, Zustandskarten, eine eigene KI (die Brille fragt seit 2026-12-22 das Programm Spex), Anbindungen, lokale Ablage, Triage-Modus, Fokus-Modus und Briefings, Smart-Karten, Spickzettel, Konversationen, Newsletter-Zentrale, verfallende Anzeigen, Aufgabenausbau (Fristen, Teilaufgaben), „Später“, Windows- und macOS-Builds. Entfallen (2026-12-13, Merken ersetzt Aufgabe und Anpinnen): Pin mit Ablauf (B9).

## Suche (F1)
Eine Suchseite für alles (`Strg+F`, Esc zurück), erst über die geladenen Mails (P3 der Roadmap), danach als Suche auf dem Server (IMAP `SEARCH`, Microsoft Graph).
- Filter wie `von:`, `konto:`, `hat:anhang`, `vor:30d`.
- Gespeicherte Suchen für immer wiederkehrende Fragen.
- Unscharfe Erinnerung: „PDF von Nordwind im Oktober“ wird zu `von:nordwind hat:anhang zeit:2026-10`.

## A1 Gruppen vervollständigen
Jede Mail bekommt automatisch eine Gruppe: Menschen, Maschinen oder Nebenbei. Erkennung über Header (`List-Unsubscribe`, `Precedence: bulk`, `Auto-Submitted`, `noreply`-Absender), bekannte Kontakte und frühere Antworten. Heute gibt es Menschen und Nebenbei; neu wären Maschinen und das Lernen aus der Korrektur mit einer Taste („Künftig im Blick“, gilt für den Absender), dazu die Anzeige „Warum hier?“.
- Direkt vs. CC: Mails, in denen ich nur in CC stehe, gedämpft zeigen.
- VIP-Absender: immer laut.
- Erstkontakt-Hinweis: Absender, die zum ersten Mal schreiben, markieren (schützt auch vor Phishing).

## A2 Regeln für Gruppen
Regeln, die beim Sortieren entstehen: Nach „Mail → Nebenbei“ fragt Maillet „Immer: @bahn.example → Nebenbei?“, ein Klick legt die Regel an und wendet sie auf vorhandene Mails an. Bedingungen: Absender, Domain, Empfänger, Betreff, Mailingliste (`List-Id`), Anhang. Aktionen: Gruppe ändern, Lautstärke ändern, merken.
- Vorschau beim Anlegen: „Diese Regel betrifft 23 vorhandene Mails“.
- Weitere Aktionen: automatisch erledigt, automatisch gemerkt (z. B. Jira „Dir zugewiesen“).
- Regel-Pflege: Regeln, die nie greifen, zum Löschen vorschlagen; Widersprüche anzeigen.
- Regeln aus Mustern vorschlagen („Du hast 5 Mails von diesem Absender nach Nebenbei gezogen. Regel anlegen?“).

## A4 Bündel für Maschinen-Mails
Mails desselben Systems als eine Karte („Jira · 7 Updates“), aufgeklappt eine kompakte Liste, einzelne Mails lassen sich herausnehmen, *Erledigt* archiviert alle. Dazu eine Zusammenfassung aus dem Betreff („3 Tickets dir zugewiesen, 4 Kommentare“).

## B7–B8 Notiz an der Mail, Anhänge sichern
B7: private, lokale Notiz an der Mail („Habe Malte am Telefon gesagt, dass Punkt 2 geht“), auch in der Suche.
B8: *Anhang sichern in …* mit Ordnerwahl; dazu ein Belege-Ordner, in den Rechnungs-PDFs automatisch nach `~/Belege/{Jahr}` gehen.

## E1, E5 Benachrichtigungen
Drei Lautstärken (laut: Menschen, Codes, VIPs; leise: Maschinen; stumm: Nebenbei), einstellbar nach Absender, Ordner und Ruhezeiten. Aktionen an der Benachrichtigung (Öffnen, Erledigt, bei Codes Kopieren), damit sich viele Mails erledigen lassen, ohne Maillet zu öffnen.

## F2 Personen
Klick auf einen Absender zeigt alles mit dieser Person: Mails, Gemerktes, letzte Antwort. Dazu Kontakt aus der Signatur (B4): Maillet erkennt die Signatur und schlägt vor „Kontakt anlegen: Name, Rolle, Firma, Telefon“.

## I1 Board mit festen Plätzen
Rechte Zone der Übersicht mit Karten, die immer an derselben Stelle stehen (Gemerkt, Konten); Karten verschieben, entfernen, hinzufügen. Board-Karten zählen nicht in Badges und Fortschritt. Dazu: auswählen, welche Board-Karten im Tray-Popup erscheinen.

## Akzentfarbe aus dem Desktop-Theme
Die Akzentfarbe des Desktops übernehmen.
