# Oberfläche: Maillet Android

Stand: 2026-12-14. **Das Bedienkonzept A30 hat Vorrang vor allem, was unten noch von „Im Fokus“, „Aufgabe“, Anpinnen oder drei Orten spricht; umgesetzt ist es in A31 (Leiste Im Blick, Gemerkt, Tropfen, Postfächer, Einstellungen; Logo als Suche; Stern statt Ordner `Tasks`).** Der Click-Dummy ist darin noch nicht nachgezogen (siehe `../../../kit/docs/bedienkonzept/index.html` als Zielbild). Zielbild ist der Click-Dummy `click-dummy/index.html` (Zielbild, kein Bauplan; Abweichungen nur
nach Rückfrage). Look und Bedienung folgen `Tasqlet-Android`: große Titel, die mit dem Inhalt scrollen, Karten
mit großen Rundungen, Zeilen von mindestens 56 bis 76 px, Mitte der unteren Leiste ein großer Knopf, Wischen
auf Zeilen, „Rückgängig“ in jeder Rückmeldung, Eingaben als Vollbild. Farbe der App: Petrol (`kit/docs/GESTALTUNG.md`),
der Dummy nutzt jetzt das Petrol von Maillet als Akzent.

## 1. Drei Orte

Untere Leiste: **Im Fokus · ✎ Neue Mail · Postfächer**; oben rechts Suche und Einstellungen. Jede Ansicht beginnt
mit dem Kopf von Tasqlet-Android: links „MAILLET“ in gesperrten Großbuchstaben mit kurzem Akzentstrich,
rechts ein leichter Titel und darunter eine Zeile mit den Zahlen. Was Menschen geschrieben haben (Betreff, Text),
steht in der Serifenschrift, was die App sagt, in der Systemschrift (wie bei Tasqlet).

| Ort | Wofür |
|---|---|
| **Im Fokus** (vorher „Bearbeiten“, missverständlich) | Alles, was jetzt Aufmerksamkeit braucht, in einem Strom |
| **✎ Neue Mail** (großer Knopf) | Neue Mail schreiben |
| **Postfächer** | Sprung in Konten, Ordner und Unterordner, Suche |

## 2. Im Fokus

Eine Liste, drei Bereiche, jede Zeile mit Kennzeichen (Farbe am linken Rand **und** Wort):

| Bereich | Inhalt | Kennzeichen |
|---|---|---|
| **Neu** (oben, braucht Entscheidung) | neue Mails; **Antworten auf vorgemerkte Mails** stehen vorn | ANTWORT DA |
| **Aufgaben** | Mails im Aufgaben-Ordner; „Entwurf liegt bereit“, wenn eine Antwort begonnen ist | AUFGABE |
| **Wartet auf Antwort** (unten, leise, eingeklappt) | gesendete, vorgemerkte Mails ohne Antwort | WARTET |

- „Antwort da“ gehört zu **Neu**, weil es eine echte neue Mail ist, die entschieden werden will (die Vormerkung
  der gesendeten Mail endet damit). „Wartet“ ist **kein** Teil der Aufgaben und kein Zwang: Es ist nichts zu tun,
  nur zu wissen; darum ein eigener, eingeklappter Bereich unten.
- Ein Filter „Alles/Neu/…“ gibt es nicht mehr: Der Strom ist kurz genug, die Bereiche tragen eigene Köpfe mit Zahl.
- Die erste neue Mail ist die große Karte, die übrigen stehen unter „Danach“. **Ein Tippen auf die Karte oder die
  Zeile öffnet die Mail** (kein „Lesen“-Knopf).
- **Aktionen als Symbole ohne Beschriftung**, dieselben wie am Desktop: ↩ Antworten, ✓ Erledigt, ☑ Aufgabe,
  Ordner = Ablegen, ⋯ Mehr (Weiterleiten, Anpinnen, Nebenbei, Zu Kontakten hinzufügen). Der Name steht in der
  Bedienungshilfe und erscheint als Hinweis beim Gedrückthalten; die Symbole sind dieselben wie am Desktop.
- **Löschen** ist eine zuschaltbare Entscheidung (Einstellungen → Entscheidungen). Eingeschaltet erscheint ein
  Papierkorb-Symbol; das erste Tippen färbt es um und fragt „Sicher?“ (drei Sekunden), erst das zweite löscht.
  Ausgeschaltet steht Löschen nur im Menü „Mehr“ der geöffneten Mail (A36). Auch hier „Rückgängig“.
- Wischen in Listen: rechts = erledigt, links = merken (A43); unter Nebenbei ist links Löschen, wenn Löschen angeboten wird (A13). Im Eingang unter Postfächer gilt dasselbe (A46). Archiv, eigene Ordner, Spam: rechts in den Eingang, links Löschen; Papierkorb: rechts Wiederherstellen; Entwürfe: links Löschen; Spam und Papierkorb lassen sich leeren (A47). Die Einstellung zum Löschen gilt nur für den Eingang; in Ordnern darf jeder löschen (A48).
- Einstellung „Im Fokus zeigt“: nur Neues, Aufgaben, Wartendes (Standard) oder zusätzlich der Rest des Eingangs.
- Der Zustand ist ein **Ordner oder Flag auf dem Server** (Grundsatz in `CLAUDE.md`): Aufgabe = Aufgaben-Ordner,
  Vormerkung = Ordner „Wartet“ (A15).

## 3. Postfächer

Nur Zahlen, keine Mails (A35); was in einem Ordner liegt, zeigt erst das Tippen:

- **Eingang** als große Karte: ungelesen, insgesamt, älteste Mail, „Antwort da“.
- **Entwürfe, Gesendet, Archiv** als Zeilen einer Karte: Anzahl, bei Gesendet dazu „n warten auf Antwort“, beim Archiv
  keine Zahl. **Spam und Papierkorb** als kleine Kacheln mit Anzahl. Der Postausgang folgt mit T24.
- **Mehrere Konten:** Auswahl „Alle“ und je Konto mit der Zahl der ungelesenen Mails. „Alle“ zählt zusammen und öffnet
  auch die Ordner aller Konten zusammen. Mit einem Konto entfällt die Auswahl.
- **Meine Ordner** stehen beim Konto, als Liste mit Anzahl, eine Ebene je Schritt; am Ende „Neuer Ordner“.
- **Ordner offen:** die neuesten 100 Mails, nach Tagen gegliedert.
- **Zeilen in allen Listen** in drei Dichten (Kompakt, Normal, Ausführlich), zu wählen in den Einstellungen unter „Anzeige“.
- Der **Verbindungszustand** der Konten steht nicht hier, sondern in den **Einstellungen** (oben „Konten“: Punkt,
  Text, „Neu anmelden“; dazu „Meldung neuer Mails“ mit „Jetzt prüfen“). Hat ein Konto einen Fehler, trägt das
  **Einstellungs-Symbol einen roten Punkt**, auf jeder Ansicht.
- **Ablegen** (Ordner-Symbol): oben die Kategorien des Desktops, darunter die zuletzt benutzten Ordner, zuletzt „Alle
  Ordner“ mit Suche. Neue Ordner legt die erste Fassung nicht an.
- Ordneransicht mit Suchfeld oben: „Dieser Ordner“ oder „Überall“.
- **Suche** (Lupe oben): über alle Konten und Ordner, Filter `von:`, `hat:anhang`, `vor:30d`, `konto:` wie am
  Desktop (Idee F1). Zeilen tragen dasselbe Kennzeichen.

## 4. Senden

Antworten ist ein Teil der Bearbeitung, kein eigener Weg:

- **Von jedem Ort:** aus der großen Karte, der Mailansicht, dem Benachrichtigungsknopf oder der Aufgabe.
- **Senden & erledigt ✓** ist die Hauptaktion (grün), denn oft ist eine Mail erledigt, sobald man geantwortet
  hat. Daneben **Senden** („Mail bleibt“). Einstellbar, welche von beiden vorn steht.
- **Antwort erwartet** ist ein Schalter direkt im Schreiben (Knopf unter dem Text, Standard aus), denn nicht
  jede Mail braucht eine Nachverfolgung. Eingeschaltet bekommt die gesendete Mail das Kennzeichen WARTET.
- **⋯ im Schreiben:** „Als Entwurf zur Aufgabe machen“ (die Mail wandert in die Aufgaben, der Entwurf liegt auf dem Server),
  Anhang, Verwerfen.
- **Aus den Aufgaben heraus:** Die Mail in den Aufgaben zeigt „Entwurf liegt bereit“, „Weiterschreiben“
  öffnet ihn; Senden mit „& erledigt“ schließt die Aufgabe.
- **Nachverfolgung:** WARTET lässt sich beim Senden oder später in „Gesendet“ vormerken; bei eingehender Antwort
  (`In-Reply-To`, `References`) wird daraus ANTWORT DA. Dort „Nachhaken“ (Antwort auf die eigene Mail) und
  „Beantwortet“ (Vormerkung beenden). Keine Fristen, keine Erinnerungen (A8).
- **Rückgängig:** Senden wartet, in dieser Zeit holt „Rückgängig“ die Mail zurück. Die Frist ist einstellbar von 0 bis 60 Sekunden, Standard **10 Sekunden**; bei 0 geht die Mail sofort raus.
- **Neue Mail:** Knopf ✎: An (mit Vorschlägen aus den Kontakten), Betreff, Text; Absenderkonto wählbar.
- Fremdbilder: im Lesen „Bilder blockiert“ mit „Laden“; Einstellung pauschal (A7).

## 5. Kontakte

Android erlaubt den Zugriff auf das Adressbuch über die Berechtigung „Kontakte lesen“ (freiwillig, die App läuft
auch ohne). Nutzen: bekannte Absender kennzeichnen („In Kontakten“; unbekannte bieten „Zu Kontakten“), Vorschläge im
Feld „An“, Hilfe bei der Einstufung Mensch oder Nebenbei (A13). Hinzufügen geht ohne Schreibrecht: Die App öffnet den
„Kontakt anlegen“-Bildschirm der Kontakte-App mit Name und Adresse, gespeichert wird dort. Die Daten bleiben auf
dem Handy. Kontakte eines Mail-Dienstes (z. B. mailbox.org per CardDAV) erscheinen, sobald sie das Handy
synchronisiert, etwa mit DAVx5. Umgesetzt mit A49: Schalter in den Einstellungen, Kontakte kommen in den Blick, Warnung bei
fremder Adresse unter bekanntem Namen.

## 6. Konversationen

Keine: Jede Mail ist ein Eintrag, Erledigt und Aufgabe betreffen genau eine Mail (A17). Im Lesen steht bei einer Antwort
der Hinweis „Antwort auf deine Mail …“ mit Sprung zur früheren Mail (über `In-Reply-To`).

## 7. Offen

Nichts zur Oberfläche; die Abnahme des Click-Dummys steht aus (ROADMAP E1).
