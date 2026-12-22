# Maillet – Bedienkonzept

> **Stand 2026-12-13:** entspricht dem gemeinsamen Bedienkonzept mit Tasqlet und den Apps für Android (`../../../kit/docs/bedienkonzept/KONZEPT.md`): Merken ersetzt Aufgabe und Anpinnen, die Reiter heißen Im Blick, Gemerkt und Postfächer. Tasten und Reiter entsprechen der App. Offene Vorschläge stehen in [Review.md](Review.md).

Dieses Dokument beschreibt, **wie** Maillet bedient wird: die Grundhaltung, das mentale Modell und die Regeln, nach denen jede Funktion gestaltet wird. Welche Funktionen es gibt oder geben könnte, steht in [ROADMAP.md](../../ROADMAP.md) und [IDEAS.md](../IDEAS.md).

---

## 1. Zielbild

> **Maillet macht aus dem Posteingang eine Durchgangsstation.** Jede Mail wird einmal angesehen, bekommt mit einer Geste ihren Platz und verlässt den Eingang wieder.

Klassische Mailprogramme sind Lager: Mails bleiben liegen, werden gelesen, wieder gelesen, irgendwann vergessen. Maillet ist eine **Sortierstation**: Es sieht, was hereinkommt, und lässt den Menschen mit einem Klick entscheiden.

Maillet ist bewusst **kein vollständiger Mail-Client mit allem**. Es ist schlank, sitzt im Tray und kümmert sich um das, was im Alltag Zeit kostet: Sichten und Entscheiden.

---

## 2. Leitprinzipien

| # | Prinzip | Bedeutet in der Praxis |
|---|---|---|
| 1 | **Durchgangsstation statt Lager** | Ziel ist ein leerer Eingang. Jede Mail hat einen Ausgang. |
| 2 | **Wenige Verben, überall gleich** | Dieselbe Taste tut in jeder Ansicht dasselbe. |
| 3 | **Vorschlagen, nicht bevormunden** | Maillet schlägt vor. Ausgeführt wird erst nach einem Klick, außer der Nutzer hat selbst eine Regel angelegt. |
| 4 | **Rückgängig statt Nachfragen** | Keine „Sind Sie sicher?“-Dialoge. Jede Aktion lässt sich zurücknehmen (`Strg+Z`). |
| 5 | **Ruhe als Standard** | Nur Menschen und Codes dürfen stören. Alles andere wartet still. |
| 6 | **Klick und Taste** | Anfänger klicken, Geübte tippen. |
| 7 | **Schrittweise Tiefe** | Der erste Tag braucht kein Handbuch. Regeln und Kürzel entdeckt man, wenn man sie braucht. |
| 8 | **Lokal und privat** | Keine Cloud-Dienste außer den eigenen Mailservern, keine Bilder aus dem Netz, keine Telemetrie. |
| 9 | **Fluss und Bestand trennen** | Was erscheint, um abgearbeitet zu werden, lebt woanders als das, was dauerhaft da ist. |
| 10 | **Einfach bleiben** | Was noch zu tun ist, ist eine Mail mit Stern auf dem Server, ohne Fristen und Planung. Maillet baut kein Projektmanagement nach. |

---

## 3. Mentales Modell

### 3.1 Der Fluss einer Mail

```
            ┌───────────────────────────────────────────────┐
            │                  IM BLICK                      │
            │  die älteste Mail ist IM FOKUS, die anderen    │
            │  stehen unter DANACH; darunter NEBENBEI, offen, │
            │  Codes als betonte Karte                       │
            └───────────────────────┬───────────────────────┘
                                    │  sichten
                                    ▼
      ┌──────────────────── eine Entscheidung ────────────────────┐
      │                │                  │                       │
 ┌────┴──────┐   ┌─────┴──────┐    ┌──────┴──────┐        ┌───────┴──────┐
 │ ERLEDIGT  │   │ ABLEGEN    │    │ LÖSCHEN     │        │ MERKEN       │
 │ → Archiv  │   │ → Ordner   │    │ → Papierkorb│        │ → Stern,     │
 └───────────┘   └────────────┘    └─────────────┘        │   GEMERKT    │
                                                          └───────┬──────┘
   Antworten gehört zur Entscheidung: „Senden & erledigt“         │ öffnen und
   schließt die Mail ab. Mit „Antwort erwartet“ bekommt die       ▼ wieder entscheiden
   gesendete Mail den Stern und steht unter „Wartet auf Antwort“.
```

Der Zustand liegt auf dem Server: Der Stern ist das IMAP-Kennzeichen `\Flagged`, Erledigtes und Abgelegtes liegt in Ordnern. Lokal merkt sich Maillet nur, welche Mail im Fokus ist.

### 3.2 Begriffe

| Begriff | Bedeutung |
|---|---|
| **Konto** | Ein Postfach (IMAP oder Outlook/Graph). |
| **Im Blick** | Die Startseite: die Mails im Eingang ohne Stern. |
| **Im Fokus** | Die oberste Karte auf „Im Blick“, genau eine. Ohne Zutun die älteste Mail; „In den Fokus nehmen“ wählt eine andere. |
| **Danach** | Die übrigen Mails der Startseite, als Zeilen. |
| **Gemerkt** | Mails mit Stern, in zwei Abschnitten: „Zu erledigen“ (Eingang) und „Wartet auf Antwort“ (Gesendet). Jede Zeile führt mit ihrem Alter („seit 12 Tagen“, gerechnet ab Eingang der Mail), die älteste steht oben und im Kopf des Abschnitts; nichts wird nach Alter eingefärbt oder gemeldet. |
| **Merken** | Setzt den Stern. Die Mail bleibt im Eingang und steht unter Gemerkt statt in „Im Blick“. |
| **Erledigt** | Archiviert die Mail auf dem Server. |
| **Ablegen** | Verschiebt die Mail in einen Ordner auf dem Server (eine Kategorie). |
| **Wartet auf Antwort** | Eine gesendete Mail mit Stern. Kommt die Antwort, steht sie als „Antwort da“ ganz oben in „Im Blick“. Die Zeile zeigt, wie lange sie schon wartet („● wartet seit 9 Tagen“; der Punkt nennt nur den Zustand und wird nie nach Alter gefärbt), die älteste steht oben. Zwei Ausgänge: *Nachhaken* (Antwort auf die eigene Mail an dieselben Empfänger mit „Antwort erwartet“; der Stern wandert auf die neue Mail, die Zeile zeigt dann „nachgehakt“) und *Nicht mehr erwarten* (beendet den Stern). „Antwort da“ erkennt nur echte Antworten (`In-Reply-To`, `References`); schreibt jemand neu oder von einer anderen Adresse, bleibt die Mail wartend, bis man sie beendet. |
| **Gruppe** | Automatische Grobeinteilung jeder Mail: *Menschen* oder *Nebenbei*. Steuert Aufmerksamkeit. |
| **Nebenbei** | Newsletter und Massenmails; sie werden bei Gelegenheit angesehen, nicht jetzt entschieden. Sie stehen offen unter „Danach“, ruhiger dargestellt und nach Tagen gegliedert, und müssen erledigt sein, bevor „Im Blick“ leer ist; die Zahl am Tray zählen sie nicht, sind nur sie übrig, steht dort ein grauer Punkt und am Reiter ihre Zahl in Grau. |
| **Regel** | Erkennt Codes und Login-Links. Entsteht aus dem Katalog oder aus einer geöffneten Mail. |
| **Fluss** | Alles, was erscheint, um abgearbeitet zu werden und wieder zu verschwinden. |
| **Bestand** | Alles, was dauerhaft da ist. |

Altbestand: Mails im Ordner `Tasks` aus der Zeit der Aufgaben bleiben unter Gemerkt sichtbar (Kennzeichen „AUS TASKS“), bis sie erledigt sind.

### 3.3 Fluss und Bestand

| | **Fluss** | **Bestand** |
|---|---|---|
| Zweck | erscheint, um abgearbeitet zu werden | bleibt, um nachzuschlagen |
| Beispiele | Im Blick, Gemerkt, Nebenbei, Codes | Postfächer mit ihren Ordnern, Konten |
| Zielzustand | **leer** | **stabil** |
| Zähler | Im Blick: ja, Ziel ist 0. Gemerkt: eine leise Zahl. Nebenbei: eine leise Zahl an der Liste, nicht am Tray | nein: erzeugt keinen Druck |

Was dauerhaft gebraucht wird, steht nicht zwischen dem, was abgearbeitet werden soll. Gemerktes gehört zum Fluss: Es ist aufgehoben, nicht abgelegt, und soll wieder verschwinden.

---

## 4. Oberfläche

### 4.1 Ebenen

Jede tiefere Ebene ist einen Klick entfernt, und `Esc` führt immer eine Ebene zurück.

| Ebene | Wann | Inhalt |
|---|---|---|
| **1. Tray-Icon** | immer | Zustand auf einen Blick: neutral (alles entschieden), Zahl der Mails in „Im Blick“, Verbindungsproblem. |
| **2. Desktop-Benachrichtigung** | bei Ereignis | Absender, Betreff und Aktionen. |
| **3. Maillet-Fenster** | Klick aufs Icon | Ein Fenster mit den Ansichten *Im Blick · Gemerkt · Postfächer*. |
| **4. Mail-Ansicht** | Klick auf eine Mail | Lesen und Entscheiden. `Esc` führt zurück. |

### 4.2 Reiter

| Reiter | Frage, die er beantwortet | Darstellung |
|---|---|---|
| **Im Blick** | Was braucht mich jetzt? | Fokus-Karte, „Danach“ als Zeilen, Nebenbei offen darunter. Ist nur noch Nebenbei übrig: „Das Wichtige ist erledigt.“ und „Alle n erledigen“. |
| **Gemerkt** | Was ist noch zu erledigen, worauf warte ich? | Zeilen, „Wartet auf Antwort“ leiser darunter. |
| **Postfächer** | Was ist in meinen Konten los? | Überblick aus Abschnitten, siehe unten. |

**Kopf und Fuß** sind gebaut wie in Tasqlet (dort D52, D54): links das Logo der Handy-App, es öffnet und schließt die Suche (`Strg+F`); in der Mitte die Ansichten als ein Umschalter, die offene als abgesetzte Kachel; rechts Neue Mail, Einstellungen und ganz außen Anheften. Beide Leisten schweben mit Schatten über dem Inhalt, ohne Trennlinie.

**Mails in Listen** gibt es in drei Stufen, umzuschalten rechts in der Kopfzeile der Liste: *Kompakt* (eine Zeile), *Normal* (zwei, Vorgabe) und *Ausführlich* (Betreff für sich, bis zu zwei Zeilen Vorschau). Die Wahl gilt für „Danach“, Gemerkt, die Suche und die Ordner der Postfächer zugleich; Ordner zeigen ihre Mails wie am Handy als Zeilen, nach Tagen gegliedert (Heute, Gestern, Letzte 7 Tage, Älter), nicht als Karten. Jede Zeile ist gebaut wie am Handy: vorn die Zeit in eigener Spalte (älter als heute: Tag, darunter die Uhrzeit; bei Gemerkt das Alter), dann der Absender in kleinen Großbuchstaben, der Betreff in der Schrift der Mail und die Vorschau; ungelesen trägt einen Strich am linken Rand, gelesen tritt ins Grau; Linien erst ab dem Text, keine Bilder. Nebenbei ist neben Wichtigem kompakt und folgt der Wahl, wenn es allein steht; es hat immer seine eigene, ruhige Form (Tagesköpfe, Betreff in der gewöhnlichen Schrift und kleiner, grauer Strich), damit man es nie mit „Danach“ verwechselt. „Wartet auf Antwort“ geht höchstens bis Normal.

**Schreiben – Anhänge:** Die Büroklammer oben im Schreibfenster (Strg+Umschalt+A) öffnet den Dateidialog; Dateien lassen sich auch aus dem Dateimanager auf das Fenster ziehen. Anhänge stehen als Kärtchen unter dem Betreff (Name, Größe, × zum Entfernen), höchstens 20 MB je Mail. Entwürfe behalten ihre Anhänge, Weiterleiten nimmt die Anhänge der Mail mit.

**Schreiben – Vorschläge:** Unter „An“ und „Cc“ schlägt Maillet Adressen vor, an die man schon geschrieben hat: aus „Gesendet“ aller Konten, die häufigsten zuerst, mit dem Namen aus Mails dieser Adresse. Pfeiltasten wählen, Enter oder Tab übernimmt. Nichts davon wird auf dem Rechner gespeichert.

**Löschen:** Ob „Löschen“ unter den Aktionen steht, gilt für „Im Blick“ und den Eingang – manche Menschen löschen dort grundsätzlich nicht. In Archiv, Spam, Entwürfen und eigenen Ordnern hat jede Zeile und der Lesebereich immer einen Papierkorb; Rückgängig legt die Mail in ihren Ordner zurück. Gesendet und Papierkorb bleiben zum Lesen (wie A48 der Android-App).

**Zurück in den Eingang:** Aus Archiv, Spam, Papierkorb und eigenen Ordnern holt jede Zeile und der Lesebereich eine Mail in den Eingang zurück (Taste `I`; im Spam heißt es „Kein Spam“, im Papierkorb „Wiederherstellen“), mit Rückgängig in den Ordner zurück. So lässt sich ein „Erledigt“ oder „Löschen“ auch nach Ablauf der Rückgängig-Meldung zurücknehmen (wie A47 am Handy).

**Empfänger und Links:** Die geöffnete Mail zeigt unter dem Absender „An“ und „Cc“ mit Namen in einer Zeile; ein Klick zeigt alle mit Adresse. Adressen (`http`, `https`, `mailto`) in reinen Text-Mails sind anklickbar.

**Suche:** Feld oben, Treffer darunter, `Esc` zurück. Sie beginnt in der offenen Ansicht, „Überall“ nimmt alle geladenen Mails dazu. Eingrenzen mit `von:`, `konto:`, `hat:anhang`, `vor:`. Auf dem Server sucht sie noch nicht.

**Postfächer als Überblick:** Schlichte Abschnitte mit Haarlinien; erst beim Überfahren ein Hauch der Akzentfarbe, für alle Bereiche derselbe (eigene Farben je Bereich sähen nach Bedeutung aus). Der Name des Bereichs ist die Überschrift. Der Eingang steht groß oben (ungelesen, insgesamt, älteste Mail, eingetroffene Antworten, die drei neuesten). Entwürfe, Gesendet, Spam, Papierkorb und Archiv zeigen Anzahl, die neuesten Mails und die Zugänge der letzten 7 Tage, Gesendet dazu „wartet auf Antwort“. Der Kopf eines Abschnitts öffnet den Ordner, eine Zeile die Mail (ein Entwurf öffnet sich zum Weiterschreiben). Bei mehreren Konten fasst „Alle“ sie zusammen; die Zeile mit den Konten führt in den Ordner eines einzelnen. Am Handy bleiben es Kacheln ohne diese Zahlen.

Listen gibt es nur, wo gesucht wird. Überall sonst zeigt Maillet Karten, weil Karten zum Entscheiden einladen und Listen zum Scrollen.

### 4.3 Fensterform

Maillet öffnet als **Popup am Tray-Icon** oder als **Seitenleiste** (Einstellungen → General → Open as). Das Fenster passt seine Höhe an und liest breit; die Etappen stehen in [ROADMAP.md](../../ROADMAP.md) (P2).

Jedes Bedienelement richtet sich nach der **Fensterbreite**, nicht nach der Bildschirmbreite. Auch als kleines Popup bleibt Maillet voll nutzbar: Es scrollt mehr, verliert aber keine Funktion.

---

## 5. Interaktion

### 5.1 Die Verben

Alle Bearbeitung läuft über dieselben Aktionen. Sie sind überall gleich benannt und haben dieselbe Taste.

| Taste | Aktion | Wirkung |
|---|---|---|
| `E` | **Erledigt** | Archiviert auf dem Server. |
| `K` | **Merken** | Setzt den Stern oder nimmt ihn weg; die Mail steht unter Gemerkt. |
| `F` | **Ablegen** | Ordnerwahl; `1`–`9` wählen ein Ziel direkt (Einstellungen → Actions). |
| `I` | **In den Fokus nehmen** | Macht die Mail zur obersten Karte von „Im Blick“; ein Stern fällt dabei weg. |
| `U` | **Gelesen / ungelesen** | Umschalten. |
| `N` | **Nebenbei / Im Blick** | Schaltet den Absender zwischen „künftig nebenbei“ und „künftig im Blick“ um. |
| `Entf` | **Löschen** | Löscht die Mail. |
| `R` | **Antworten** | Öffnet die Antwort; liegt schon ein Entwurf bereit, geht es dort weiter. |
| `W` | **Weiterleiten** | Öffnet eine neue Mail mit dem zitierten Text (ohne Anhänge). |
| `Strg+F` | **Suchen** | Öffnet und schließt die Suche. |
| `Strg+N` | **Neue Mail** | Beim Schreiben: `Esc` oder „In Entwürfe merken“ sichert den Entwurf und führt zurück, `Strg+Enter` löst die Hauptaktion aus. |
| `Z` / `Strg+Z` | **Rückgängig** | Nimmt die letzte Aktion zurück, auch eine gesendete Mail, solange die Wartezeit läuft (Einstellungen → Actions). |

Dazu: `Strg+1` bis `Strg+3` und `Strg+Tab` wechseln die Reiter, die Pfeiltasten bewegen den Fokus zwischen Karten, `Enter` öffnet, `Esc` schließt die oberste Ebene. Die Rücktaste drückt das sichtbare Zurück-Symbol (Mail-Ansicht, Ordner, Schreiben); ohne Symbol tut sie nichts, in Textfeldern löscht sie wie gewohnt.

### 5.2 Zwei Wege zu jeder Aktion

1. **Klick:** Schnellaktionen erscheinen beim Überfahren einer Karte. In der Mail-Ansicht stehen sie als beschriftete Knöpfe.
2. **Taste:** Die Buchstaben wirken auf die gerade geöffnete oder fokussierte Mail.

### 5.3 Vorschläge

- Vorschläge sind sichtbar von Zuständen unterschieden.
- Ein Klick übernimmt den Vorschlag, Ignorieren kostet nichts.
- Jeder Vorschlag kann sagen, **warum**.

### 5.4 Rückmeldung und Rückgängig

- Jede Aktion bestätigt sich mit einer kurzen Meldung, z. B. „Erledigt – liegt im Archiv des Servers“.
- Die Meldung trägt **Rückgängig**.
- Bestätigungsdialoge gibt es nur bei Aktionen, die sich nicht zurücknehmen lassen.

### 5.5 Bewegung und Leerzustände

Animationen sind kurz und zeigen, **wohin** etwas gegangen ist. Wer reduzierte Bewegung eingestellt hat, bekommt Überblendungen. Ein leerer Bereich ist ein Erfolg, kein Fehler: Leerzustände sind freundlich und ruhig.

---

## 6. Aufmerksamkeit

### 6.1 Drei Lautstärken

| Stufe | Wer | Was passiert |
|---|---|---|
| **Laut** | Menschen, Codes (OTP) | Desktop-Benachrichtigung, Zahl am Tray-Icon |
| **Leise** | Maschinen (Systeme, Bestellungen, Tickets) | Keine Benachrichtigung, zählt im Popup |
| **Stumm** | Nebenbei (Newsletter, Werbung) | Gedämpft dargestellt, keine Benachrichtigung (auf Wunsch eine leise), zählt nicht am Tray (grauer Punkt, wenn nur noch Nebenbei da ist), muss aber erledigt werden, bevor „Im Blick“ leer ist |

### 6.2 Tray-Icon

| Zustand | Darstellung |
|---|---|
| Alles ruhig | schlichtes Symbol |
| Neue Mail | Symbol mit Zahl |
| Frischer Code | Symbol mit Akzent, solange der Code gilt |
| Verbindung gestört | Symbol mit Warnpunkt, Ursache im Popup |

---

## 7. Gestaltung

| Thema | Richtlinie |
|---|---|
| **Formen** | Karten mit großzügigen Rundungen, weiche Schatten, klare Flächen. |
| **Farbe** | Neutraler Grund, eine Akzentfarbe für Aktionen. Warnfarben nur für Fehler. Farbthema und Stil kommen aus dem gemeinsamen be spex kit. |
| **Typografie** | Systemschrift. Lesetext in der Mail-Ansicht größer mit großzügiger Zeilenhöhe, Breite begrenzt auf ≈ 65 Zeichen. |
| **Absender** | Initialen in Kreisen, Farbe aus dem Namen errechnet. Keine Bilder aus dem Netz. |
| **Hell/Dunkel** | Folgt dem System. |
| **Zugänglichkeit** | Alle Aktionen per Tastatur, sichtbarer Fokus, Kontraste nach WCAG AA, Bewegung abschaltbar. |

---

## 8. Plattform-Leitplanken

Maillet läuft auf GNOME, KDE Plasma, Cinnamon, XFCE und weiteren Desktops und nutzt dafür nur Standards:

| Bereich | Standard | Hinweis |
|---|---|---|
| Tray | StatusNotifierItem / AppIndicator | GNOME braucht die Erweiterung *AppIndicator*. Fehlt sie, startet Maillet mit Fenster und Hinweis. |
| Benachrichtigungen | freedesktop Notifications mit Aktionen | überall verfügbar |
| Passwörter | Secret Service | GNOME Keyring, KWallet |
| Autostart | XDG Autostart | überall |

---

## 9. Datenschutz und Sicherheit

Das ist ein Kernversprechen, nicht Beiwerk. Die Punkte sind Vorgaben für jede Funktion.

- **Keine Remote-Inhalte** in Mails. Bilder und Tracker werden blockiert, einzeln freigebbar pro Absender.
- **Keine Avatare aus dem Netz.** Gravatar oder Favicons würden Absender und Nutzer verraten. Sendermarken sind lokal erzeugt.
- **HTML-Mails** laufen in einer isolierten Ansicht ohne Skript, ohne Netzzugriff, ohne Zugriff auf die App.
- **Links** werden vor dem Öffnen angezeigt (Ziel-Domain sichtbar). Tracking-Parameter werden entfernt.
- **Passwörter** nur im Keyring, nie in Klartext-Dateien.
- **Telemetrie:** keine.

---

## 10. Bewusst nicht

- **Kein Ordnerbaum im Eingang.** Ordner gibt es nur als Ziele beim Ablegen.
- **Keine Label-Flut.**
- **Keine KI als Voraussetzung.** Die Grundfunktionen laufen über Regeln und Muster.
- **Kein Mischen von Fluss und Bestand.**
- **Kein Ersatz für Kalender oder Projektmanagement.** Maillet übergibt an solche Werkzeuge, statt sie nachzubauen.
- **Keine Punkte, Ranglisten oder Streaks.** Maillet soll entlasten, nicht antreiben. Die Zahl der heute entschiedenen Mails ist Bestätigung, kein Ziel: Sie steht leise im Kopf von „Im Blick“ und im leeren Eingang, zählt nur, was „Im Blick“ endgültig verlässt (Erledigt, Ablegen, Löschen, „Senden & erledigt“; nicht Merken, nicht „Alles erledigen“), lebt lokal je Gerät und beginnt um Mitternacht neu. Kein Vergleich, keine Serie, nichts davon im Tray.
