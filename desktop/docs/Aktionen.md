# Maillet – Aktionen an Mails

Konzept für eine flexible Werkzeugleiste pro Mail. Ergänzt das [Bedienkonzept](Bedienkonzept.md), Abschnitt 5.

> **Stand 2026-12-13:** nachgezogen auf das gemeinsame Bedienkonzept. **Merken** (Stern, Taste `K`) ersetzt die Aktionen Aufgabe und Anpinnen; dazu kamen **In den Fokus nehmen** (`I`), **Antworten** (`R`) und **Weiterleiten** (`W`). Die Aktionen gibt es an der Fokus-Karte, an jeder Zeile und in der Mail-Ansicht. Kategorien, Ablage-Wähler und die Einstellungsseite gelten unverändert.

> **Stand 2026-12-16:** Die Aktionen stehen jetzt **fest**, wie in der Android-App; die Abschnitte 4, 6 und 8 gelten nur noch, soweit hier nichts anderes steht. Fokus-Karte: Antworten · Merken · Ablegen · Löschen · Erledigt (beschriftet nur die äußeren), Zeit und ⋯ oben rechts. Beim Überfahren einer Zeile: ⋯ abgesetzt, dann dieselbe Folge; unter Nebenbei steht statt Antworten „Künftig im Blick“. ⋯ ist überall dasselbe Menü. Einstellbar sind nur noch „Löschen im Eingang erlauben“ und die Kategorien.

---

## 1. Ausgangslage

Die Zahl der Aktionen wächst: Erledigt, Merken, Ablegen, Gelesen, Nebenbei, Löschen, Antworten, Weiterleiten. Die Werkzeugleiste der Karte hat aber nur wenige Plätze, und Nutzer arbeiten verschieden:

- **Durchgangsstation:** Jede Mail verlässt den Eingang (archivieren, ablegen, löschen). „Gelesen“ braucht hier niemand.
- **Lager:** Mails bleiben im Eingang, gelesen oder ungelesen. Ablegen ist selten.

Eine feste Leiste passt zu keinem der beiden richtig. Jede neue Aktion als eigener Knopf macht die Karte voll und unruhig.

---

## 2. Grundidee: drei Arten von Aktionen

Aktionen unterscheiden sich darin, **was mit der Mail passiert**. Das ordnet die Leiste.

| Art | Wirkung | Aktionen |
|---|---|---|
| **Ausgänge** | Die Mail verlässt den Eingang. | Erledigt, Ablegen (in eine Kategorie), Löschen |
| **Markierungen** | Die Mail bleibt, ihr Zustand ändert sich. | Merken (Stern), In den Fokus nehmen, Gelesen/Ungelesen, Nebenbei/Im Blick |
| **Werkzeuge** | Etwas Neues entsteht, die Mail bleibt. | Antworten, Weiterleiten |

Die L-Form der Karte bekommt damit eine Bedeutung:

- **Waagerecht oben: Ausgänge.** Wohin geht die Mail?
- **Senkrecht rechts: Markierungen.** Wie steht es um die Mail?

---

## 3. Kategorien statt fester Ordner

**Empfehlung: ja, frei konfigurierbare Kategorien.** „Info“ wird die erste, vorbelegte Kategorie, keine eigene Aktion mehr.

Eine Kategorie ist ein Ablageziel:

| Feld | Beispiel | Hinweis |
|---|---|---|
| Name | Info | Anzeige in Maillet |
| Ordner | `Info` | Standard ist der Name; wählbar ist auch ein vorhandener Ordner des Kontos |
| Farbe | Blau | Punkt auf dem Knopf und in der Liste |
| Symbol | Buch | aus einer kleinen Auswahl |
| Taste | `1` | Ziffern 1–9 in der Reihenfolge der Liste |

Regeln:

- **Ordnernamen sind englisch,** unabhängig von der Sprache der Oberfläche: `Info`, `Receipts`, `Travel`. So lesen sie sich in jedem Mailprogramm gleich. Ein vorhandener Ordner kann trotzdem gewählt werden, z. B. `Rechnungen`.
- **Der Ordner wird beim ersten Ablegen angelegt,** bei Proton automatisch unter `Folders/`.
- **Merken ist kein Ablegen.** Eine gemerkte Mail bleibt mit Stern im Eingang und steht unter Gemerkt, bis über sie entschieden ist. Eine Kategorie ist dagegen ein Ort, an dem die Mail bleibt.
- **Erledigt bleibt eine eigene Aktion.** Das Archiv ist der Standard-Ausgang für alles, was keinen besonderen Platz braucht.
- Vorschläge beim ersten Einrichten: Info, Receipts, Travel. Nichts davon ist Pflicht.

---

## 4. Die Werkzeugleiste der Karte

```
                 ┌──────────────────────────────┬────┐
  Jana Wolff     │ ↩ │ Ablegen ▾ │ ✓        │ ☆  │   ← Ausgänge, Antworten
  Work · 14:40   └──────────────────────────────┤    │
  Atlas: Review der Spezifikation               │ 👁 │   ← Markierungen (☆ Merken)
  Könntest du bis Freitag …                     │ 🔇 │
                                                └────┘
```

- **Erledigt** sitzt immer ganz rechts in der Ecke: der häufigste Ausgang an der festen Stelle.
- Daneben **Ablegen ▾** und **Antworten**. **Merken** steht als Stern bei den Markierungen, weil die Mail im Eingang bleibt.
- **Höchstens vier Ausgänge und drei Markierungen** sind direkt sichtbar. Was der Nutzer zusätzlich eingeschaltet hat, liegt hinter `⋯` am Ende der waagerechten Leiste.
- Was ausgeschaltet ist, erscheint nirgends (Einstellung „Mail actions“).
- Die Leiste erscheint beim Überfahren oder bei Tastaturfokus, wie bisher.

---

## 5. Der Ablage-Wähler

Ein Klick auf **Ablegen ▾** (oder die Taste `F`) öffnet ein kleines Popover direkt am Knopf:

```
  ┌────────────────────────────┐
  │ 🔍 Kategorie …             │
  ├────────────────────────────┤
  │ 1  ● Info                  │
  │ 2  ● Receipts              │
  │ 3  ● Travel                │
  │ 4  ● Projekt Atlas         │
  ├────────────────────────────┤
  │ +  Neue Kategorie …        │
  └────────────────────────────┘
```

- **Feste Reihenfolge** (wie in den Einstellungen), damit die Ziffern immer gleich bleiben.
- **Tippen filtert,** Enter nimmt den ersten Treffer, Ziffer wählt direkt, Esc schließt.
- **„Neue Kategorie …“** legt sie mit dem getippten Namen an, sofort benutzbar. Farbe und Symbol lassen sich später ändern.
- Nach dem Ablegen: Meldung „In Receipts abgelegt“ mit **Rückgängig**.

---

## 6. Die Mail-Ansicht

In der Mail-Ansicht ist Platz für Beschriftungen. Die Reihenfolge entspricht der Karte:

```
  [ ✓ Done ]  [ ↩ Reply ]  [ ☆ Keep ]  [ File ▾ ]   👁  🗑  ⋯
```

- **Erledigt** als Hauptknopf (Akzentfarbe).
- **Ablegen** öffnet den Wähler; ein Direktknopf für die zuletzt benutzte Kategorie wurde auf Wunsch weggelassen.
- Markierungen und seltene Aktionen nur als Symbole, mit Tooltip.

---

## 7. Tastatur

Englische Buchstaben, weil die Oberfläche englisch ist. Sie wirken auf die geöffnete oder fokussierte Mail.

| Taste | Aktion |
|---|---|
| `E` | Done (archivieren) |
| `K` | Keep: merken (Stern) oder Merken aufheben |
| `F` | File: Ablage-Wähler öffnen, dann `1`–`9` |
| `1`–`9` | direkt in Kategorie 1–9 ablegen |
| `I` | In den Fokus nehmen |
| `U` | Read / Unread |
| `N` | Nebenbei / Im Blick |
| `Del` | Delete |
| `R` / `W` | Reply / Forward |
| `Z` | Undo |

---

## 8. Einstellungen

„Mail actions“ wird eine eigene Seite **Actions** mit zwei Teilen:

1. **Quick actions:** Schalter je Aktion, Reihenfolge per Ziehen. Darüber eine **Live-Vorschau einer Karte** mit der Leiste, wie sie gleich aussieht.
2. **Categories:** Liste zum Anlegen, Umbenennen, Umsortieren (bestimmt die Ziffern), Farbe, Symbol, Ordner (neuer Name oder vorhandener Ordner aus einer Liste des Kontos).

---

## 9. Möglicher Ausbau

- **Vorschläge:** Maillet merkt sich, wohin Mails eines Absenders gehen, und zeigt die Kategorie als Vorschlag. Nach mehrfachem Übernehmen: „Immer so ablegen?“ als Regel.
- **Kategorie-Ansicht:** Ein Eintrag in der Navigation zeigt die abgelegten Mails einer Kategorie.

---

## 10. Umsetzung in Schritten

| Schritt | Inhalt |
|---|---|
| 1 | Kategorien als Datenmodell (Info vorbelegt), Ablage-Wähler, Aktion „File“ ersetzt „Info“ |
| 2 | Leiste nach Ausgängen und Markierungen geordnet, zuletzt benutzte Kategorie als Direktknopf, `⋯` für den Überlauf |
| 3 | Tastenkürzel |
| 4 | Einstellungsseite „Actions“ mit Live-Vorschau und Kategorie-Editor |
| 5 | Ziehen, Vorschläge, Kategorie-Ansicht |

**Durchgangsstation als Modell (2026-11-25):** Maillet folgt der ersten Arbeitsweise aus Abschnitt 1. Die Startseite zeigt den ganzen Eingang, gelesen oder nicht; „Gelesen“ ist nicht mehr voreingestellt, bleibt aber wählbar. Eine Wahl „Lager“ gibt es bewusst nicht.

**Stand:** Schritte 1–4 sind umgesetzt; seit 2026-12-13 mit Merken statt Aufgabe und Anpinnen (ROADMAP P4). Abweichungen: kein Direktknopf für die zuletzt benutzte Kategorie (auf Wunsch weggelassen); Done fest in der Ecke, die Liste in den Einstellungen liest sich oben nach unten = links nach rechts; Umsortieren mit ↑/↓ statt Ziehen; Kategorien haben eine Farbe, aber noch kein Symbol.
