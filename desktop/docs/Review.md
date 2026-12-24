# Maillet: Review gegen die Ziele

Stand 2026-12-13. Geprüft wurden `docs/Bedienkonzept.md`, `docs/Aktionen.md`, das gemeinsame Bedienkonzept
(`../../../kit/docs/bedienkonzept/KONZEPT.md`), Konzept, Oberfläche und Entscheidungen von Maillet für Android sowie der
Quelltext beider Apps, wo das Verhalten nicht in der Doku steht. Das Gegenstück für Tasqlet liegt in
`../../Tasqlet/desktop/docs/Review.md`; die Kennungen sind in beiden Dateien eigene (hier `M…`, dort `R…`).
Bilder zu den Vorschlägen: `../.scratch/review-vorschau/index.html` (lokal, nicht im Repository).

Die Empfehlungen sind am 2026-12-13 **angenommen**: Wo unten Varianten stehen, gilt die empfohlene; die anderen
bleiben als Begründung stehen. Was beide Apps betrifft, steht im gemeinsamen Bedienkonzept (dort 0.1 und 9).

**Nichts davon ist gebaut**, außer wo „gibt es schon“ steht. Dieses Dokument ist die Vorlage für die Umsetzung.
Seit 2026-12-22 liegen `TODO.md` und `ROADMAP.md` im Hauptordner, und die Desktop-Kennungen
zählen dort 100 höher (T24 ist T124). Die Aufgaben stehen in `TODO.md` (T24 bis T31), die Etappen in `ROADMAP.md` (P10 bis P12), für Android dort in E8;
neue Entscheidungen für Android kommen in `../android/docs/ENTSCHEIDUNGEN.md`.

## Die Ziele

1. **Übersicht:** Mails bearbeiten und verfolgen, auf einen Blick.
2. **Abschließen:** Man kümmert sich um eine Sache und schließt sie ab.
3. **Belohnung:** Das Erledigen bestätigt die Arbeit und macht den Kopf frei.
4. **Der Posteingang wird geleert.** Erledigte Mails sind archiviert (Archiv oder thematischer Ordner) oder
   gelöscht. Eine gesendete Mail ist nicht immer erledigt: Wartet sie auf Antwort, bleibt sie offen.

Darüber steht: einfach und einheitlich zu bedienen, am Desktop und am Handy.

## Übersicht und Stand

| Nr. | Thema | Ziel | Stand |
|---|---|---|---|
| M1 | Was „Im Blick“ zeigt, und wozu die Tage dienen | 4 | **Umsetzen** |
| M2 | Altbestand beim Einrichten | 4 | **Umsetzen** |
| M3 | Der Begriff „Rauschen“, und Aufräumen in einem Zug | 4 | **Umsetzen**, Begriff „Nebenbei“ |
| M4 | Warten mit Alter, Nachhaken | 4 | **Umsetzen** |
| M5 | Gemerktes altert sichtbar | 1, 4 | **Umsetzen** |
| M6 | Belohnung: wenig für die Mail, viel für den leeren Eingang | 3 | **Umsetzen** |
| M7 | Die Spur: „Heute entschieden“ | 3 | **Umsetzen**, §10 des Bedienkonzepts ergänzen |
| M8 | Wortlaut der Meldungen | 3 | **Umsetzen** |
| M9 | Brücke von Maillet nach Tasqlet | 1 | Jetzt nur die Faustregel (A), Übergabe (B) später |
| M10 | Widerspruch: Zähler mit „Ziel 0“ | 1, 3 | in Maillet stimmig; Folge für das Tray in M1 |
| M11 | Veraltete Doku | – | Konzepte am 2026-12-13 nachgezogen, Rest in T20 |

### Entschieden am 2026-12-13

| Nr. | Frage | Entscheidung |
|---|---|---|
| M1 | Was zählt die Zahl am Tray-Symbol? | A: die Mails in „Im Blick“, gelesen oder nicht |
| M1 | Bleibt die Einstellung „Tage“ am Desktop? | ja, aber nur für die Ordner in Postfächer und ehrlich benannt |
| M2 | Was ist die Vorgabe für den Altbestand? | ins Archiv, Stichtag 14 Tage |
| M3 | Wie heißt „Rauschen“ künftig? | **Nebenbei** |
| M5 | Woraus ergibt sich das Alter von Gemerktem? | aus dem Eingang der Mail, nicht aus dem Zeitpunkt des Merkens |
| M7 | Darf Maillet „Heute entschieden: n“ zeigen? | ja; §10 „keine Punkte, Ranglisten, Streaks“ bleibt, bekommt aber einen klärenden Satz |
| M9 | Den Fall überhaupt betrachten? | ja, aber später und nur am Desktop; jetzt die Faustregel |
| M4 | Farbe beim Warten? | ein bernsteinfarbener Punkt als Zustand, wie in Tasqlet; nie nach Alter gefärbt |
| M8 | Wie lang dürfen Betreffs in Meldungen sein? | etwa 40 Zeichen, in beiden Apps |

---

## M1 Was „Im Blick“ zeigt, und wozu die Tage dienen

### Befund: dieselbe Einstellung, zwei Funktionen

| | Desktop | Android |
|---|---|---|
| Was „Im Blick“ lädt | Die neuesten 200 Mails des Eingangs je Konto, gelesen oder nicht, **ohne Blick aufs Alter** (`LIST_LIMIT`, `src-tauri/src/mail/imap.rs`). Liegen mehr im Eingang, steht darunter „Die neuesten n von N Mails im Eingang“ | Nur die Mails der **letzten N Tage** (`listSince("INBOX", days)`, `MailModel.kt`), höchstens 200 |
| Die Einstellung „Tage“ (Vorgabe 7) | `inbox_days`: wirkt **nur auf die Ordneransicht in Postfächer**. Dort werden zuerst die letzten N Tage geladen, „Ältere laden (+N Tage)“ holt mehr. Der Text der Einstellung sagt das auch | `inboxDays`, „Tage, die als neu zählen“: bestimmt, **was in „Im Blick“ steht** |
| Dazu | Die Übersicht in Postfächer zählt „Zugänge der letzten 7 Tage“ mit einem eigenen, festen Wert (`GLANCE_DAYS`) | Schalter „Nur neue Mails / Alle Mails“ (`showRest`): „Alle“ hängt die 100 neuesten älteren als Rest an |
| Zahl am Tray | ungelesene Mails, wahlweise nur von Menschen (`tray_people_only`) | – |

Dein Eindruck stimmt also für den Desktop: Dort ist „Tage“ nur ein **Ladefenster** für Ordner, damit ein Ordner mit
zehntausend Mails schnell aufgeht. Am Handy trägt dieselbe Zahl eine zweite, inhaltliche Aufgabe: Sie blendet alles
Ältere aus und macht „Alles entschieden.“ erreichbar, ohne dass der alte Eingang aufgeräumt wäre.

### Warum das dem Ziel widerspricht

- Am Handy **fällt eine Mail nach N Tagen still aus „Im Blick“**, ohne dass je über sie entschieden wurde. „Alles
  entschieden.“ kann dastehen, während im Eingang hundert Mails liegen. Das Fenster wandert mit: Was heute noch
  dasteht, ist morgen weg.
- Desktop und Handy zeigen für dasselbe Konto verschiedene Mails in „Im Blick“.
- Die Zahl am Tray zählt etwas Drittes (ungelesen). Eine gelesene, aber unentschiedene Mail verschwindet aus der
  Zahl, obwohl sie noch im Eingang liegt. T22 in `TODO.md` hält genau diese Frage offen.

### Vorschlag

**1. Eine Definition für beide Apps.**

> „Im Blick“ zeigt alle Mails im Eingang ohne Stern. Davon gehen ab: Nebenbei (M3) und, wenn gewählt, der
> ausgeblendete Altbestand (M2). Beide stehen eingeklappt am Fuß und zählen nicht.

- **Gelesen oder ungelesen spielt für die Zugehörigkeit keine Rolle.** Ungelesenes wird nur kräftiger gesetzt.
  „Entschieden“ ist eine Mail erst, wenn sie den Eingang verlassen hat oder den Stern trägt.
- **Das Alter spielt keine Rolle.** Keine Mail verlässt „Im Blick“ von selbst.
- Die Reihenfolge bleibt: die älteste zuerst, sie ist die Fokus-Karte; „Antwort da“ steht davor.

**2. Die zwei ehrlichen Zwecke der Tage bekommen je ihre eigene Lösung.**

| Zweck | Lösung |
|---|---|
| Schnell laden | Eine Obergrenze je Konto (heute 200) und der Hinweis „n weitere im Eingang“, wenn sie greift. Mit aufgeräumtem Eingang (M2) greift sie nie |
| Schutz vor dem alten Berg | Einmalig und ausdrücklich über den Altbestand (M2), mit einem **festen** Stichtag statt eines wandernden Fensters |

**3. Android.** „Tage, die als neu zählen“ und „Nur neue Mails / Alle Mails“ entfallen. Beim ersten Start nach dem
Update erscheint der Dialog aus M2, vorbelegt mit „Liegen lassen, ausblenden“ und dem Stichtag „heute minus die
bisher eingestellten Tage“. Wer nur bestätigt, sieht dasselbe wie vorher, aber ab dann fällt nichts mehr heraus.

**4. Desktop.** `inbox_days` bleibt, was es ist: das Ladefenster der Ordner in Postfächer. Die Einstellung zieht
unter die Überschrift „Postfächer“ und heißt „Ordner zeigen zuerst die Mails der letzten N Tage“. Variante: die
Einstellung streichen und fest 30 Tage mit „Ältere laden“ nehmen. Ich würde sie behalten, sie ist gebaut und
schadet nicht. **Entschieden:** sie bleibt.

**5. Die Zahl am Tray-Symbol.**

| Variante | Zählt | Bewertung |
|---|---|---|
| A (empfohlen) | die Mails in „Im Blick“ (ohne Nebenbei, ohne Altbestand), gelesen oder nicht | So steht es im gemeinsamen Konzept (§6). Das neutrale Symbol bei null ist die Belohnung außerhalb des Fensters (M6). `tray_people_only` entfällt, weil Nebenbei nie zählt |
| B | ungelesene, wie heute | meldet Neues gut, aber eine gelesene, unentschiedene Mail ist unsichtbar; „Ziel 0“ ist durch bloßes Öffnen erreichbar |
| C | A, dazu ein Punkt für „Neues seit dem letzten Öffnen“ | beides, aber zwei Marken am Symbol |

Mit A ist die Zahl dauerhaft an, solange der Eingang nicht leer ist. Das ist gewollt (Ziel 4) und nur fair, wenn
M2 den Altbestand vorher aus dem Weg räumt. Die Desktop-Benachrichtigung für neue Mails bleibt, wie sie ist.

**Umsetzung, Desktop:** Zählung im Store (`unread_people`, `unread_total` in `src-tauri/src/mail/store.rs` und der
Aufruf in `app/mod.rs`) durch die Zahl der Mails in „Im Blick“ ersetzen; `tray_people_only` mit Migration
entfernen; Einstellung „Tage“ umhängen und umbenennen; Text unter „Im Blick“ bei greifender Obergrenze prüfen.
**Android:** `inboxDays` und `showRest` aus `Prefs.kt`, `SettingsScreen.kt` und `MailModel.refresh()` entfernen,
stattdessen den ganzen Eingang bis zur Obergrenze laden und den Stichtag aus M2 anwenden.

**Fertig, wenn:** Dieselben Konten zeigen an Desktop und Handy dieselben Mails in „Im Blick“; eine Mail, die
zehn Tage unentschieden liegt, steht noch da; die Zahl am Tray ist null genau dann, wenn „Alles entschieden.“
dasteht. T22 ist damit beantwortet.

## M2 Altbestand beim Einrichten

**Befund.** Wer mit 3000 Mails im Eingang beginnt, erreicht die Null nie. Heute löst das Handy das still über die
Tage (M1), der Desktop gar nicht.

**Vorschlag: ein einmaliger, ausdrücklicher Schritt je Konto.**

Wann er erscheint:

- nach dem Einrichten eines Kontos, wenn mehr als 50 Mails im Eingang älter als der Stichtag sind;
- einmal nach dem Update, das M1 bringt (am Handy für alle, am Desktop für Konten über der Schwelle);
- jederzeit in den Einstellungen des Kontos: „Altbestand aufräumen“.

Der Dialog:

```
Im Eingang von „Arbeit“ liegen 2 913 Mails.
2 870 davon sind älter als 14 Tage.          Stichtag:  7 · [14] · 30 Tage

  ( Ins Archiv verschieben )      Der Eingang beginnt neu. Die Mails bleiben im Archiv auffindbar.
  ( Liegen lassen, ausblenden )   Sie bleiben im Eingang, stehen aber nur am Fuß unter „Altbestand“.
  ( Alles zeigen )                Nichts ändert sich.
```

| Wahl | Was geschieht | Folgen |
|---|---|---|
| **Ins Archiv** (Vorgabe) | Alle Mails ohne Stern, die älter als der Stichtag sind, gehen in den Archiv-Ordner des Kontos. Gemerktes bleibt | Der Eingang ist auch auf dem Server und in jedem anderen Programm leer. Das ist das Ziel |
| **Liegen lassen, ausblenden** | Ein **fester** Stichtag je Konto wird gespeichert. Ältere Mails bleiben im Eingang und stehen in „Im Blick“ am Fuß unter „Altbestand (2 870)“, eingeklappt, ungezählt | Nichts wird bewegt. Der Stichtag wandert nie, es fällt später nichts hinein |
| **Alles zeigen** | kein Stichtag | für kleine Eingänge |

Einzelheiten:

- **Verschieben in Stücken** mit Fortschritt („1 200 von 2 870“), abbrechbar; was schon verschoben ist, bleibt
  verschoben. Die Massenaktion für Nebenbei (`archive_mails`, `unarchive_mails`) ist die Vorlage.
- **Rückgängig** gibt es in der Meldung danach, solange die App läuft. Der Dialog sagt das vorher, weil ein
  Zurückholen von Tausenden Mails über die Message-ID lange dauert.
- Gelesen und ungelesen wird nicht angefasst.
- Bei Gmail heißt „Archiv“ wie überall: das Etikett Eingang entfernen. Bei Outlook über Graph in Stapeln.
- **Der Stichtag ist lokal** (Desktop in der Konfiguration des Kontos, Handy in den Einstellungen). Das ist nach
  dem Fokus die zweite Stelle, an der Maillet vom Grundsatz „Zustand auf dem Server“ abweicht. Geht er verloren,
  erscheint der Dialog wieder; es entsteht kein Schaden. Wer „Ins Archiv“ wählt, braucht keinen Stichtag.
- „Altbestand“ am Fuß: aufgeklappt eine kompakte Liste, die ältesten zuletzt, mit denselben Aktionen wie jede
  Mail, dazu „Alles erledigen“ wie bei Nebenbei.

**Fertig, wenn:** Ein Konto mit großem Eingang zeigt nach dem Einrichten den Dialog; „Ins Archiv“ leert den Eingang
bis auf die letzten 14 Tage und Gemerktes; „Liegen lassen“ zeigt die Zahl am Fuß und lässt den Zähler von „Im
Blick“ unberührt.

## M3 Der Begriff „Rauschen“, und Aufräumen in einem Zug

### Aufräumen

- **Desktop: gibt es schon.** Am aufgeklappten Kopf von „Rauschen“ steht „Alles erledigen“, mit der Meldung „n
  Mails aus dem Rauschen erledigt“ und „Rückgängig“. Dass der Knopf erst nach dem Aufklappen erscheint, ist
  richtig: erst sehen, dann wegräumen.
- **Android: fehlt.** Der Fuß „Rauschen (n)“ bekommt aufgeklappt dieselbe Aktion, als Zeile am Ende der Liste.
- Solche Mails liegen sonst weiter im Eingang des Servers. Der Eingang ist erst leer, wenn auch sie erledigt sind.
  Der Leerzustand sagt das ehrlich: „Alles entschieden.“ und darunter leise „Nebenbei: 12“.

### Der Begriff

„Rauschen“ (EN „Noise“) ist das Gegenstück zum Signal: Es sagt, die Mail sei eine Störung ohne Wert. Das ist nah
an Junk und Spam und trifft die Sache nicht. Unter „Rauschen“ liegen Newsletter, die man bestellt hat,
Versandmeldungen und Vereinspost. Dazu kommt das Gegenwort „Mensch“ („… gilt jetzt als Mensch“): Ein Verein ist
kein Rauschen, aber auch kein Mensch.

Gesucht ist ein Wort, das sagt, **wie man diese Post liest**, nicht, was sie wert ist.

| Wort | Für | Gegen |
|---|---|---|
| **Nebenbei** (empfohlen) | Wertet nicht. Beschreibt die Lesart: nicht jetzt entscheiden, bei Gelegenheit ansehen. Passt als Paar zu „Im Blick“ (im Blick / nebenbei). Die Taste `N` bleibt. Taugt als Ort („Nebenbei (12)“) und als Schaltung („künftig nebenbei“) | Kein Hauptwort; im Englischen braucht es einen Platzhalter („Aside“) |
| Rundpost | Beschreibt die Art: eine Mail an viele. Kurz, sachlich | Kunstwort; eine Versandmeldung ist keine Rundpost |
| Abos | Jeder versteht es, benennt den Grund | Trifft unbestellte Werbung und automatische Meldungen nicht |
| Infopost | Der Postbegriff für Massensendungen, amtlich neutral | „Info“ ist in Maillet schon eine Ablage-Kategorie; klingt nach Werbung |
| Automatisches | Sachlich richtig | Belegt die geplante Gruppe „Maschinen“ (Idee A1), lang |
| Leises | Passt zum Bild der Lautstärken | Die Stufe „leise“ gehört den Maschinen, Rauschen ist „stumm“ |
| Sonstiges | Neutral (so nennt es Outlook) | Klingt nach Rest, sagt nichts |
| Rauschen | Eingeführt, bildhaft, kurz | wertend, siehe oben |

**Empfehlung: Nebenbei.** Folgen für die Oberfläche:

| Stelle | heute | künftig |
|---|---|---|
| Fuß von „Im Blick“ | „Rauschen (12)“ | „Nebenbei (12)“ |
| Aktion am Kopf | „Alles erledigen“ | bleibt; Tooltip „Alle Mails unter Nebenbei archivieren“ |
| Aktion an der Mail, Taste `N` | „Ist Rauschen“ / „Ist ein Mensch“ | „Künftig nebenbei“ / „Künftig im Blick“ |
| Meldung | „‹Absender› gilt jetzt als Rauschen“ / „… als Mensch“ | „Mails von ‹Absender› kommen künftig nebenbei“ / „… kommen künftig in den Blick“ |
| Zusammenfassung | „…, davon 12 Rauschen“ | „…, dazu 12 nebenbei“ |
| Lautstärken (§6.1) | Stumm: Rauschen | Stumm: Nebenbei |

- Das Gegenwort ist nicht mehr „Mensch“, sondern der Ort: **Im Blick**. Die Gruppe „Menschen“ bleibt ein Wort für
  die Erkennung, nicht für die Schaltung.
- Im Code dürfen `bulk` und `noise` bleiben. Es ändern sich nur Texte (`dist/i18n/*.json`, `strings.xml`) und Doku.
- Nach der Entscheidung ziehen das gemeinsame Bedienkonzept (§2 „Wörter“), `docs/Bedienkonzept.md` und
  `IDEAS.md` nach. Dieses Review nennt die Sache ab hier schon „Nebenbei“.

**Fertig, wenn:** Das Wort „Rauschen“ steht in keiner Oberfläche und keiner aktuellen Doku mehr, und am Handy
lässt sich Nebenbei in einem Zug erledigen.

## M4 Warten mit Alter, Nachhaken

**Befund.** „Wartet auf Antwort“ ist ohne Frist und ohne Erinnerung (A8), und das soll so bleiben. Bleibt die
Antwort aber aus, geschieht nie etwas: Die Mail steht leise unter Gemerkt, ohne dass zu sehen ist, wie lange schon.
Eine offene Sache, die nie endet, widerspricht Ziel 2. Das UI-Konzept für Android nennt „Nachhaken“ und
„Beantwortet“ schon (§4); in den Texten beider Apps finde ich nur „Antwort erwarten“ und „Nicht mehr erwarten“.

**Vorschlag.**

- **Alter an der Zeile:** „An ‹Empfänger› · ● wartet seit 9 Tagen“; der Punkt ist bernsteinfarben wie in Tasqlet (R2). Stufen: „seit heute“, „seit gestern“, „seit n
  Tagen“, ab acht Wochen „seit n Wochen“. Gerechnet ab dem Sendedatum.
- **Reihenfolge:** was am längsten wartet, zuerst.
- **Ein Alter ist keine Frist.** Der Punkt nennt nur den Zustand und sieht immer gleich aus. Nach Alter wird nichts
  eingefärbt, nichts gemeldet und nichts hervorgehoben, auch nicht nach vier Wochen. Sonst käme die Frist durch die Hintertür.
- **Zwei Ausgänge an jeder wartenden Mail**, an der Zeile und in der geöffneten Mail:

| Aktion | Symbol | Wirkung |
|---|---|---|
| **Nachhaken** | ↩ | Antwort auf die eigene Mail: an dieselben Empfänger, Betreff mit „Re:“, der eigene Text zitiert, „Antwort erwartet“ ist eingeschaltet. Nach dem Senden wandert der Stern von der alten zur neuen gesendeten Mail. Die Zeile zeigt danach „wartet seit heute · nachgehakt“ |
| **Nicht mehr erwarten** | ✓ | Der Stern endet. Das ist das „Erledigt“ des Wartens, auch wenn die Antwort am Telefon kam. Meldung: „Erledigt: wartet nicht mehr auf ‹Empfänger›“, mit „Rückgängig“ |

- Der Hinweis „nachgehakt“ ergibt sich aus der Mail selbst (sie ist eine Antwort auf eine eigene Mail, über
  `In-Reply-To`) und braucht keinen lokalen Zustand.
- Grenze, die in die Doku gehört: „Antwort da“ erkennt nur echte Antworten (`In-Reply-To`, `References`). Schreibt
  jemand neu oder von einer anderen Adresse, bleibt die Mail wartend, bis man sie von Hand beendet.
- Die Übersicht in Postfächer (Desktop) zeigt bei „Gesendet“ schon „wartet auf Antwort“; dort kommt „älteste seit
  n Tagen“ dazu.

**Fertig, wenn:** Jede wartende Mail zeigt ihr Alter, die älteste steht oben, „Nachhaken“ sendet und überträgt den
Stern, und „Nicht mehr erwarten“ schließt die Sache ab.

## M5 Gemerktes altert sichtbar

**Befund.** Merken kostet nichts. Ohne Gegengewicht wird „Gemerkt“ zum zweiten Posteingang. Die Reihenfolge
(älteste zuerst) hilft schon, aber das Alter steht nur klein zwischen Absender und Konto.

**Vorschlag.**

- Im Abschnitt „Zu erledigen“ führt das **Alter** die Zeile unter dem Betreff an: „seit 12 Tagen · Jana Wolff ·
  Arbeit“.
- Der Kopf des Abschnitts nennt das älteste: „Zu erledigen · 5 · älteste seit 23 Tagen“.
- Keine Farbe, auch kein Punkt (der gehört dem Warten, M4), keine Meldung, keine Grenze.
- **Woraus sich das Alter ergibt:** aus dem Eingang der Mail. IMAP kennt keinen Zeitpunkt für das Setzen des
  Sterns. Ein lokal gemerkter Zeitpunkt wäre genauer, ginge aber zwischen den Geräten verloren und bräche den
  Grundsatz „Zustand auf dem Server“. Das Eingangsdatum ist auch die ehrlichere Zahl: So lange ist die Sache
  offen.
- „In den Fokus nehmen“ nimmt den Stern weiterhin weg. Wer die Mail dann nicht abschließt, muss sie neu merken; das
  ist als kleine Reibung gewollt.

**Fertig, wenn:** Unter Gemerkt ist ohne Öffnen zu sehen, wie alt die älteste offene Sache ist.

## M6 Belohnung: wenig für die Mail, viel für den leeren Eingang

**Befund.** Wie in Tasqlet sieht das Konzept nur einen kurzen Impuls, die Meldung und das Gleiten vor. Für Mails
gilt aber eine andere Gewichtung als für Aufgaben: Ein Eingang wird in einem Zug durchgearbeitet, zwanzig Mails
hintereinander. Eine Pause nach jeder Mail würde stören. Die Belohnung liegt im Fortschritt und am Ende.

| Ebene | Was geschieht |
|---|---|
| **Eine Mail** | Die Karte gleitet nach rechts (voran) oder links (gemerkt), 200 ms; die nächste steigt **sofort** nach. Keine Pause, kein gezeichneter Haken. Am Handy der gewöhnliche leichte Impuls |
| **Der Fortschritt** | Die Zahl im Kopf von „Im Blick“ zählt sichtbar herunter (die Ziffer rollt). Am Desktop folgt die Zahl am Tray (M1, Variante A) |
| **Der leere Eingang** | Der große Moment. Mit der letzten Entscheidung zeichnet sich ein ruhiger, großer Haken (400 ms), darunter in der Serife „Alles entschieden.“ und leise die Zahl aus M7. Das Tray-Symbol wird neutral. Am Handy der Impuls „bestätigt“ (`CONFIRM`), der nur hier verwendet wird |
| **„Antwort da“** | ist selbst eine Belohnung: Darauf hat man gewartet. Die Karte steht ganz oben und trägt das Kennzeichen; mehr braucht es nicht |

- **Zwei Leerzustände, zwei Sätze.** „Alles entschieden.“ steht da, wenn heute etwas entschieden wurde. „Der
  Eingang ist leer.“ steht da, wenn nichts zu tun war. Beide Texte gibt es schon (`home.empty`, `home.none`); neu
  ist die Unterscheidung nach M7 und der Haken.
- Liegt noch etwas unter Nebenbei oder Altbestand, steht es leise darunter (M3) und nimmt dem Moment nichts.
- **Kein Ton, kein Konfetti, keine Figur.** Bei reduzierter Bewegung Überblenden.
- „Senden & erledigt“ zählt wie „Erledigt“.
- Die Regel dahinter gilt für beide Apps und steht in Tasqlet unter R9: Belohnt wird das Abschließen, und nichts
  treibt an.

**Fertig, wenn:** Zwanzig Mails lassen sich ohne spürbare Wartezeit durcharbeiten, und die letzte Entscheidung
endet sichtbar anders als die neunzehn davor.

## M7 Die Spur: „Heute entschieden“

**Vorschlag.**

- Im Kopf von „Im Blick“ steht hinter der Zusammenfassung leise: „3 Mails im Eingang · heute 14 entschieden“. Im
  Leerzustand steht die Zahl unter dem Satz.
- Gezählt wird, was „Im Blick“ **endgültig** verlässt: Erledigt, Ablegen, Löschen, „Senden & erledigt“. **Merken
  zählt nicht**, denn die Sache ist nur vertagt. „Alles erledigen“ bei Nebenbei und der Altbestand zählen auch
  nicht, sie würden die Zahl aufblasen.
- Rückgängig zählt zurück. Bei null steht nichts da.
- Die Zahl lebt **lokal je Gerät** und beginnt um Mitternacht neu. Geht sie verloren, schadet es nicht. Desktop und
  Handy zählen getrennt; das ist in Ordnung, die Zahl sagt „hier, heute“.
- Kein Ziel, kein Vergleich mit gestern, keine Serie, kein Verlauf, nichts davon im Tray.

**Abgrenzung.** `docs/Bedienkonzept.md` §10 sagt: „Keine Punkte, Ranglisten oder Streaks. Maillet soll entlasten,
nicht antreiben.“ Das bleibt. Dazu kommt der Satz: „Die Zahl der heute entschiedenen Mails ist Bestätigung, kein
Ziel.“ So entschieden am 2026-12-13; der Satz kommt mit dem Bau ins Bedienkonzept.

## M8 Wortlaut der Meldungen

**Regel (wie Tasqlet R10).** Eine Meldung nennt die Sache und bestätigt die Handlung. Den Ablageort nennt sie nur,
wenn man ihn gerade selbst gewählt hat. Kein Wort aus der Technik. Betreffs werden auf etwa 40 Zeichen gekürzt.

| Anlass | heute (Desktop / Android) | künftig |
|---|---|---|
| Erledigt | „Erledigt – liegt in „Archive““ / „Erledigt · archiviert“ | „Erledigt: ‹Betreff›“ |
| Ablegen | „In „Receipts“ abgelegt“ | bleibt (der Ort war die Wahl) |
| Merken | „Gemerkt – Stern auch auf dem Server“ / „Gemerkt“ | „Gemerkt: ‹Betreff›“ |
| Löschen | „In den Papierkorb verschoben“ | „Gelöscht: ‹Betreff›“ |
| Nebenbei, alles | „n Mails aus dem Rauschen erledigt“ | „Nebenbei aufgeräumt: n Mails“ |
| Absender umschalten | „… gilt jetzt als Rauschen“ / „… als Mensch“ | siehe M3 |
| Nicht mehr erwarten | „Antwort nicht mehr erwartet“ | „Erledigt: wartet nicht mehr auf ‹Empfänger›“ |
| Rückgängig, Erledigt | „Wieder im Eingang“ | bleibt |

Wo eine Mail liegt, zeigt weiterhin der Tooltip von „Erledigt“ und die Einstellung des Kontos.

## M9 Brücke von Maillet nach Tasqlet

**Die Frage.** Eine gemerkte Mail ist eine offene Aufgabe, die nicht in Tasqlet steht. Wer beide Apps nutzt, hat
zwei Übersichten. Ist das ein Fall, den die Apps lösen sollen?

**Dafür spricht:** Ziel 1 will eine Übersicht. §10 des Bedienkonzepts sagt schon „Maillet übergibt an solche
Werkzeuge, statt sie nachzubauen“, Tasqlet nennt den Weg (`tasqlet add --link`), und das Kit plant ihn
(`../../../kit/ROADMAP.md` K7: `maillet://message/<id>`, „An Tasqlet“ erscheint nur, wenn Tasqlet installiert ist).

**Dagegen spricht:** Beide Apps sollen für sich stehen. Eine Brücke ist nur am Desktop einfach, und jede Mail in
zwei Apps zu führen wäre doppelte Buchführung.

| Variante | Was geschieht | Bewertung |
|---|---|---|
| A: nicht betrachten | Nur eine Faustregel in der Doku: Was sich durch Antworten erledigt, bleibt in Gemerkt; was Arbeit braucht, legt man in Tasqlet selbst an | kein Aufwand; die Lücke bleibt bewusst |
| B: „Zu Tasqlet“ | Aktion im Menü `⋯` der Mail: legt in Tasqlet eine Aufgabe am Ende von „Danach“ an (Betreff als Titel, die Mail als Arbeitsmittel) und erledigt die Mail (Archiv). Meldung: „Zu Tasqlet: ‹Betreff›“ mit „Rückgängig“ | schließt die Lücke am Desktop; braucht den Rückweg von Tasqlet zur Mail |
| C: wie B, die Mail bleibt gemerkt | Aufgabe und Stern zugleich | doppelte Buchführung, nicht empfohlen |

**Nachtrag 2026-12-24:** B ist gebaut (P23), mit einem Unterschied: Die Mail wird nicht von selbst erledigt, die Meldung
bietet es an. Der Rückweg geht über `mid:<Message-ID>`.

Damals offen bei B: Der Rückweg (Maillet müsste eine archivierte Mail über `maillet://message/<id>` öffnen können, heute
kennt es nur geladene Mails). Am Handy gibt es keinen Aufruf zwischen den Apps.

**Entschieden:** Jetzt Variante A, die Faustregel steht im gemeinsamen Bedienkonzept (9.4). Variante B später und nur
am Desktop, zusammen mit K7 des Kits.

## M10 Widerspruch: Zähler mit „Ziel 0“

Das gemeinsame Bedienkonzept sagt für „Im Blick“ in beiden Apps „Zähler: ja, Ziel ist 0“. **Für Maillet stimmt
das:** Mails sind ein Fluss, und die Null ist erreichbar, sobald M1 und M2 gelten. Der Widerspruch liegt bei
Tasqlet, wo „Danach“ ein Vorrat ist und nie leer wird (dort R11, mit Varianten). Für Maillet folgt daraus nur: Die
Zahl am Tray muss dasselbe zählen wie „Im Blick“ (M1, Variante A), sonst ist „Ziel 0“ durch bloßes Lesen
erreichbar.

## M11 Veraltete Doku

Am 2026-12-13 nachgezogen, weil sie dem gebauten Stand (P4 bis P8) widersprachen:

- `docs/Bedienkonzept.md`: Fluss einer Mail (§3.1), Begriffe (§3.2), Fluss und Bestand (§3.3), die Verben und
  Tasten (§5.1: `E K F I U N Entf R W Z`), Leitprinzip 10.
- `docs/Aktionen.md`: Hinweis zum Stand am Kopf, Ausgänge und Markierungen, Leiste, Mail-Ansicht, Tasten.
- `IDEAS.md`: die Stellen, die noch vom Anpinnen sprachen (A2, B9, I1).
- `../../../kit/docs/bedienkonzept/KONZEPT.md`: Stand am Kopf und die zwei Stellen, die Tasqlet noch „Delegiert“
  zuschrieben.

Bewusst **nicht** angefasst, weil es zum Release gehört (T20, T21): `README.md` und `docs/outlook.md` beschreiben
für Nutzer die veröffentlichte Version 0.7.2 mit Aufgaben-Board und Pin; die Bilder in `docs/images/` und
`docs/screenshots/` zeigen sie. Sie ziehen mit 0.8.0 nach. `../android/docs/UI-KONZEPT.md` ist in großen
Teilen überholt und trägt dafür schon einen Hinweis am Kopf; eine Neufassung lohnt erst nach den Entscheidungen
aus diesem Review.

---

## Reihenfolge der Umsetzung (Vorschlag)

| Paket | Inhalt | Art |
|---|---|---|
| 1 | M1 Definition und Tray-Zahl, zusammen mit M2 Altbestand | Kern beider Apps; am Handy hängt M1 an M2 |
| 2 | M3 Begriff und „Alles erledigen“ am Handy, M8 Wortlaut | Texte, klein |
| 3 | M4 Alter und Nachhaken, M5 Alter unter Gemerkt | Oberfläche und Senden |
| 4 | M6 Belohnung, M7 Spur | Oberfläche |
| später | M9, Variante B | mit K7 des Kits |

Paket 1 zuerst: Ohne es stimmt das Versprechen „Alles entschieden.“ am Handy nicht, und die Belohnung aus Paket 4
würde etwas feiern, das nicht wahr ist.

## Was davon in die Android-App gehört

Am Handy wird vor allem gesichtet und entschieden, oft mit einer Hand und wenigen Minuten Zeit. Einrichten,
Aufräumen im Großen und Überblick über Ordner gehören eher an den Desktop. Was ein Zustand auf dem Server ist
(Stern, Ordner), muss das Handy aber immer richtig zeigen.

| Nr. | Android | Begründung und Form |
|---|---|---|
| M1 Definition von „Im Blick“ | **ja, zwingend** | Hier liegt der Fehler heute. „Tage, die als neu zählen“ und „Nur neue / Alle“ entfallen. Die Tray-Zahl betrifft das Handy nicht; die Benachrichtigungen bleiben, wie sie sind |
| M2 Altbestand | **ja, in kleiner Form** | Der Dialog erscheint einmal mit zwei Knöpfen („Ins Archiv“, „Liegen lassen“) und einem festen Stichtag von 14 Tagen. Die Wahl des Stichtags und „Altbestand aufräumen“ in den Kontoeinstellungen nur am Desktop. Das Verschieben von Tausenden Mails am Handy nur mit Netz und laufender App; bricht es ab, macht der nächste Start weiter. Der Fuß „Altbestand (n)“ wie am Desktop |
| M3 Begriff, alles erledigen | **ja** | Dieselben Wörter. „Alles erledigen“ als Zeile am Ende der aufgeklappten Liste |
| M4 Warten mit Alter, Nachhaken | **ja** | Alter an der Zeile; „Nachhaken“ und „Nicht mehr erwarten“ in der geöffneten Mail, an der Zeile per Wischen nur „Nicht mehr erwarten“ (rechts = voran) |
| M5 Alter unter Gemerkt | **ja, ohne Kopfzeile** | Das Alter führt die Zeile an. „älteste seit n Tagen“ im Kopf des Abschnitts weglassen, wenn der Platz fehlt |
| M6 Belohnung | **ja** | Am Handy wirkt sie am stärksten: Gleiten, rollende Zahl, der große Haken und der eigene Impuls |
| M7 Heute entschieden | **ja** | Eine Zeile im Kopf und im Leerzustand, lokal gezählt |
| M8 Wortlaut | **ja** | Dieselben Texte |
| M9 Brücke zu Tasqlet | **nein** | Kein Aufruf zwischen den Apps; wenn überhaupt, später über „Teilen“ |
| M10 Zähler | – | Kein Tray; der Kopf von „Im Blick“ zählt nach M1 |

Nicht aufs Handy gehören: die Einstellung „Tage“ für Ordner (dort lädt die Ordneransicht ohnehin nach Anzahl), die
Wahl des Stichtags, die Zahlen der Übersicht in Postfächer (dort bleiben es Kacheln) und M9.
