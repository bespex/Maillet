# Leerer Eingang: Briefmarke und Sprüche aus aller Welt

Gilt für Android und Desktop. Ist nichts mehr zu entscheiden, zeigt „Im Blick“ eine Briefmarke mit dem Poststempel von heute und darunter einen lockeren Spruch. An Festen und in der Kernzeit von Sommer und Winter kommt er von irgendwo auf der Welt und vermittelt nebenbei Wissen.

## Aufbau

| Teil | Beispiel | Regel |
|---|---|---|
| Marke | Drachen im Wind | Motiv aus [Lucide](https://lucide.dev) (ISC-Lizenz, `docs/licenses/lucide.txt`), nicht selbst gezeichnet; mehrere Sprüche dürfen sich eins teilen |
| Spruch | Eingang leer. Der Drachen steht schon am Himmel. | Ein bis zwei kurze Sätze: der erste groß und leicht, der zweite darunter |
| Ort und Zeit | Bermuda, Karfreitag | Klein in Versalien |
| Wissen | Am Karfreitag lässt man hier selbst gebaute Drachen steigen. | Ein Satz, höchstens 100 Zeichen |

Allgemeine Sprüche haben weder Ort noch Wissen. Die App spricht hier selbst, also die serifenlose Schrift der Oberfläche (A12). Wird der letzte Eingang entschieden, erscheint die Marke und der Stempel schlägt auf; bei reduzierter Bewegung und beim Öffnen eines schon leeren Eingangs steht alles still. Die Zahl entschiedener Mails steht nur oben unter dem Seitentitel.

## Ton

- Der Spruch spricht **von dort aus**: Das Eigene ist das Normale. Kein „In Japan macht man …“. Europa ist ein Ort unter vielen und darf selbst das Kuriose sein.
- Das Erklären übernimmt nur die Wissenszeile, sachlich und ohne Staunen.
- Ein Ort steht nicht für ein ganzes Land; „viele“ statt „alle“.
- Religiöse Feste: freundlich, kein Witz über den Glauben. Keine Trauertage.
- Jeder Wissenssatz hat in den Daten eine Quelle und ist dagegen geprüft.

## Wann was erscheint

1. **Fest** (`only`): nur dessen Sprüche; treffen zwei zusammen, die von beiden.
2. **Kernzeit** (`mix`): 10. Januar bis 10. Februar und 10. Juli bis 10. August, gemischt mit den allgemeinen. In beiden Fenstern ist irgendwo Hochsommer und irgendwo tiefster Winter.
3. **Sonst:** die allgemeinen Sprüche.

Es zählt nur das Datum des Geräts; eine Region wird nicht ermittelt. Ein Spruch kommt erst wieder, wenn die anderen des Tages dran waren (das merkt sich das Gerät), und bleibt für den ganzen Tag derselbe, auch beim Wechsel zwischen den Seiten und nach einem Neustart; ein neuer Tag zieht neu.

## Daten

Datensatz `empty-moments/v1/moments.json` im Repository `Data` (Pflege: dortiges `empty-moments/README.md`), gelesen wie Mail-Dienste und Ordnerrollen (A26). Die neueste gültige von drei Fassungen gilt: frisch geladen, zuletzt geladen, mitgeliefert. Schlägt das Laden fehl oder ist die Datei kaputt, ändert sich nichts; ist gar keine lesbar, steht nur „Alles entschieden.“ da.

- `icons`: Motive als SVG-Pfade im 24er-Raster, ein neues Motiv braucht also kein Release.
- `always`: allgemeine Sprüche.
- `periods`: Zeiträume mit `yearly` (jedes Jahr, auch über den Jahreswechsel), `easter` (Tage um Ostersonntag) oder `dates` (feste Tage je Jahr für bewegliche Feste, gepflegt bis 2030).

Im Code: `EmptyMoments.kt` und `EmptyInbox.kt`, am Desktop `src-tauri/src/mail/moments.rs` und `dist/app.html`.
