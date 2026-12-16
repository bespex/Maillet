# Einstellungen auf dem Server (T37, A53, A61)

Was Handy und Desktop gleich wissen sollen, liegt als Mail im Ordner „Maillet“ der IMAP-Konten. Gilt für
Android (`mailcore/…/SharedSettings.kt`) und Desktop (`src-tauri/src/base/shared.rs`). Beide prüfen sich gegen
dieselben Testfälle: `mailcore/src/test/resources/settings-merge-cases.json` und die Kopie
`../Maillet-Desktop/src-tauri/src/base/settings-merge-cases.json` müssen gleich sein.

## Zwei Mails

| Mail | Kopfzeile | Wo | Inhalt |
|---|---|---|---|
| Konto-Einstellungsmail | `X-Maillet-Settings: account` | in jedem IMAP-Konto | was nur dieses Konto betrifft |
| Globale Einstellungsmail | `X-Maillet-Settings: global` | nur im Einstellungs-Konto | was für alle Konten und Geräte gilt |

Erkannt wird eine Mail nur an der Kopfzeile und nur im Ordner „Maillet“ (bei Proton `Folders/Maillet`), nie am
Betreff und nie im Eingang. Der Betreff ist in der Sprache der Oberfläche („Maillet: Gemeinsame Einstellungen“,
„Maillet: Einstellungen dieses Kontos“). Die Mail ist `multipart/mixed`: ein kurzer Text, wozu sie da ist, und
der Anhang `maillet-settings.json` (`application/json`, Base64). Absender und Empfänger: die Adresse des Kontos.
Sie wird gelesen angelegt (`\Seen`).

## Inhalt

```json
{"format": "maillet-settings", "version": 1, "scope": "global",
 "entries": {
   "home": {"v": "5f0c2a9e-…", "t": "2026-12-16T08:00:00.000Z"},
   "home.label": {"v": "anna@example.org", "t": "2026-12-16T08:00:00.000Z"},
   "sender/addr:news@shop.example": {"v": {"box": "aside"}, "t": "2026-12-16T08:01:12.345Z"},
   "category/cat-k3j9": {"v": null, "t": "2026-12-16T09:00:00.000Z"}
 }}
```

- Jeder Eintrag hat einen Wert `v` (beliebiges JSON) und einen Zeitstempel `t`, immer UTC im Muster
  `YYYY-MM-DDTHH:MM:SS.mmmZ`, damit Textvergleich gleich Zeitvergleich ist.
- Gelöscht heißt `"v": null`; der Eintrag bleibt stehen, damit der alte Wert nicht von einem anderen Stand
  zurückkommt.
- Unbekannte Schlüssel werden unverändert weitergegeben. Ein Gerät ändert nur die Schlüssel, die es kennt.
- `version` steigt nur bei unverträglichen Änderungen. Ein Gerät, das eine höhere Version findet, liest diese Mail
  nicht und schreibt in diesem Konto nichts.

## Zusammenführen

Für jeden Schlüssel aller Stände gewinnt der Eintrag mit dem größeren `t`. Bei gleichem `t` gewinnt der größere
Wert in kanonischer Form (verglichen nach UTF-16-Einheiten): JSON ohne Leerraum, Schlüssel von Objekten nach UTF-16-Einheiten sortiert, Zahlen nur
ganzzahlig, in Texten nur `\"`, `\\` und `\u00XX` für Steuerzeichen maskiert, alles andere wie es ist. Das Ergebnis hängt nicht von der
Reihenfolge der Stände ab.

## Abgleich

Jedes Gerät hält die zuletzt bekannten Einträge in einer eigenen Datei (Arbeitskopie, geht ohne Netz).

1. **Lokale Änderungen erkennen:** Der Wert eines bekannten Schlüssels in den Einstellungen des Geräts weicht von
   der Arbeitskopie ab → Eintrag mit diesem Wert und der Zeit jetzt; ein bekannter Schlüssel fehlt in den
   Einstellungen, steht aber in der Arbeitskopie → `null` mit der Zeit jetzt. Gibt es noch keine Arbeitskopie
   (erster Abgleich, neues Konto), bekommen die vorhandenen Werte den Zeitstempel `1970-01-01T00:00:00.000Z`,
   und für jeden Schlüssel, der schon auf dem Server steht, gilt beim ersten Mal der Wert des Servers.
2. **Lesen:** alle Einstellungs-Mails dieser Art im Ordner lesen und mit der Arbeitskopie zusammenführen.
3. **Schreiben:** Weicht das Ergebnis von der einzigen gelesenen Mail ab, oder lagen keine oder mehrere da, eine
   neue Mail anhängen und erst danach die gelesenen löschen. Zwei Geräte gleichzeitig: Jedes löscht nur, was es
   gelesen hat; beim nächsten Abgleich werden die Reste zusammengeführt.
4. **Anwenden:** die Werte des Ergebnisses in die Einstellungen des Geräts übernehmen, die Arbeitskopie sichern.

Abgeglichen wird beim Start und kurz nach jeder Änderung einer betroffenen Einstellung. Dazu prüft das Handy bei
jedem Neuladen der Listen, der Desktop alle 2 Minuten, ob sich etwas geändert hat, ohne Mails zu lesen: ein Befehl
`STATUS (MESSAGES UIDNEXT UIDVALIDITY)` je Konto für den Ordner „Maillet“. Jede geschriebene oder gelöschte
Einstellungsmail ändert diese Werte. Gelesen wird nur, wenn sie sich seit dem letzten Abgleich geändert haben oder das
Gerät selbst etwas geändert hat.

## Welches Postfach welches ist

Ein Postfach trägt seine Kennung selbst: Der Eintrag `id` seiner Kontoeinstellungen ist eine zufällige Kennung, die
das erste Gerät anlegt (mit dem Zeitstempel 1970, damit sich zwei Geräte, die gleichzeitig eine anlegen, beim
nächsten Abgleich auf eine einigen). Jedes Gerät liest sie aus dem Postfach. So ist ein Postfach auf allen Geräten
dasselbe, gleich mit welcher Adresse, welchem Server oder welchem Benutzernamen es eingerichtet ist; zwei Konten
mit derselben Adresse (ein alter und ein neuer Anbieter) bleiben zwei Postfächer. Was ein Gerät über ein Konto weiß,
legt es unter seiner eigenen Kennung des Kontos ab, nicht unter der Kennung des Postfachs. Darum hat jedes Konto
eine Konto-Einstellungsmail, auch wenn sonst nichts darin steht.

## Das Einstellungs-Konto

- Der Eintrag `home` der Globalen Einstellungsmail nennt die Kennung des Postfachs, `home.label` dessen Adresse für die
  Anzeige. Lokal merkt sich jedes Gerät seine Wahl dazu. Ein älteres `home` mit einer Adresse wird beim nächsten
  Abgleich auf die Kennung umgestellt.
- Gesucht wird die Globale Einstellungsmail in allen IMAP-Konten des Geräts. In genau einem: Das ist das Einstellungs-Konto.
  In keinem: die eigene Wahl, sonst das erste Konto; dort wird geschrieben. In mehreren (ein Wechsel ist nicht
  fertig geworden): Es gilt `home` des zusammengeführten Stands; dort wird geschrieben, in den anderen gelöscht.
- Wählt ein Gerät das Einstellungs-Konto von selbst (es gab noch keins), bekommt `home` den Zeitstempel 1970: Jede
  bewusste Wahl eines anderen Geräts gewinnt.
- Nennt `home` ein Postfach, das auf diesem Gerät nicht eingerichtet ist, schreibt das Gerät keine Globale Einstellungsmail:
  Es arbeitet mit der Arbeitskopie und zeigt einen Hinweis mit `home.label`.
- Ist die Globale Einstellungsmail aus dem Postfach verschwunden, in dem das Gerät sie zuletzt gesehen hat, hat ein anderes
  Gerät sie in ein Konto verschoben, das dieses Gerät nicht hat. Es legt sie dann nicht neu an (sonst ginge das hin
  und her), sondern zeigt den Hinweis. Wählt man auf diesem Gerät bewusst ein Einstellungs-Konto, gilt diese Wahl.
- **Wechsel** = Verschieben: `home` auf das neue Postfach setzen, die Mail ins neue Konto schreiben, erst dann im
  alten löschen. Scheitert das Schreiben, bleibt alles beim alten. Die Kontoeinstellungen bleiben, wo sie sind.
- **Konto entfernen**, das Einstellungs-Konto ist: vorher in das nächste Konto mit einem anderen Postfach
  verschieben. Ein entferntes Konto behält seine Kontoeinstellungen auf dem Server; richtet man es wieder ein,
  gelten sie wieder.
- Microsoft-Graph-Konten (nur Desktop) gleichen nicht ab und können nicht Einstellungs-Konto sein.

## Schlüssel, Version 1

Gemeinsam (`global`):

| Schlüssel | Wert | Desktop | Android |
|---|---|---|---|
| `home` | Kennung des Postfachs des Einstellungs-Kontos | ja | ja |
| `home.label` | Adresse des Einstellungs-Kontos, zur Anzeige | ja | ja |
| `sender/addr:<adresse klein>` | `{"box": "aside"}` oder `{"box": "view"}` | ja | ja (nur anwenden) |
| `category/<id>` | `{"name", "folder", "color", "pos"}` | ja | weitergeben |
| `delete.inbox` | `true` / `false` | ja | ja |
| `send.wait` | Sekunden 0–60 | ja | ja |
| `focus` | die von Hand in den Fokus genommene Mail: `{"id": Message-ID ohne <>, "from": Absender}`; gilt nicht mehr, wenn ihr Absender danach unter „Nebenbei“ gestellt wurde (Zeit des Eintrags `sender/addr:` ist später) | ja | ja |

Je Konto (`account`):

| Schlüssel | Wert |
|---|---|
| `id` | Kennung des Postfachs, einmal angelegt, nie geändert |
| `archive.folder` | Ordner für „Erledigt“; fehlt = der Archiv-Ordner des Servers |
| `old` | `{"before": <Tag seit 1970>}` oder `{"before": null}` (Frage zum Altbestand beantwortet, alles zeigen) |

Später, Platz vorgesehen: je Konto `signature` (`{"text", "onReplies"}`) und `alias/<adresse>`; gemeinsam
`sender/domain:<domain>`, `sender/list:<List-Id>`, `block/addr:<adresse>`, `post.times`, `post.quiet`,
`post.through`, `search/<id>`.

Auf dem Gerät bleiben: Sprache, Farbschema, Listendichte, Fenster, Tastenkürzel, Meldungsart, Adressbuch,
Bilder laden, „heute entschieden“. Nie in einer Einstellungs-Mail: Zugangsdaten, Server, Mailinhalte.

## Bekannte Grenzen

- Gmail entfernt beim Löschen nur das Etikett; alte Stände bleiben unter „Alle Nachrichten“ liegen.
- Die Zeit der Geräte zählt. Geht eine Uhr stark falsch, kann eine ältere Änderung gewinnen.
