# ROADMAP: Maillet im Rahmen der be-spex-Tray-Apps

<!-- Status: [ ] offen, [~] in Arbeit, [x] erledigt. Etappen in Reihenfolge der Umsetzung. -->

Ziel: Maillet nutzt den gemeinsamen Rahmen der be-spex-Tray-Apps (`../kit/ROADMAP.md` K9, entschieden mit dem Nutzer am 2026-11-26) und hat eine eigene Suche. Es ändert sich, wo Werkzeuge stehen und wie sie bedient werden, nicht der Inhalt.
Stand: 2026-11-27

## P0: Layout des Rahmens
Status: erledigt
Ergebnis: Seit 2026-11-26 Reiter Eingang · Aufgaben · Postfächer mit `Strg+1/2/3` und `Strg+Tab`, Kopfleiste mit Anheften und Einstellungen, Statusleiste mit Zustand und „Jetzt prüfen“, `Strg+Z`, Pfeiltasten, Codes als betonte Karte im Raster, Rauschen als Liste darunter, Wahl zwischen Popup und Seitenleiste.

## P1: Rahmen, Rest
Status: offen
Ziel: Hinweise, Kartenwerkzeuge und Bausteine folgen K9.
Voraussetzung: „An Tasqlet“ (Kit K7) für die Kartenwerkzeuge, `ui-v0.1.0` des Kits für die Bausteine

- [ ] **Hinweis-Banner** unter der Kopfleiste für Kontofehler (Anmeldung fehlgeschlagen, Schlüsselbund gesperrt) und fehlendes Tray, mit einer Aktion; heute nur im Status-Popup und rot in der Statusleiste.
- [ ] **Kartenwerkzeuge** nach K9: Erledigt bleibt der Knopf in der Ecke; die übrigen in der Reihenfolge Weitergeben, Umwandeln (Aufgabe), Ablegen, Rest unter `…`.
- [ ] Bausteine aus `@bespex/ui` (Kopie unter `dist/kit`).

Prüfung: Banner, Kartenwerkzeuge und Bausteine entsprechen K9; Abnahme gemeinsam mit Tasqlet nach K9.

## P2: Fenster, Höhe und breites Lesen
Status: in Arbeit
Ziel: Das Fenster passt seine Höhe an und liest breit wie in K9.
Voraussetzung: keine

- [x] Wahl zwischen Popup und Seitenleiste (Einstellungen → General → Open as; die Seitenleiste liegt nur angeheftet im Vordergrund) und Einstellungen im gemeinsamen Rahmen (2026-11-26).
- [ ] **Popup-Höhe nach Inhalt** in den Grenzen aus `docs/popover.md` des Kits statt fest 700 px. Ob und wie, klärt der Praxistest.
- [ ] **Lesen breit:** im Popup in die Bildschirmmitte, in der Seitenleiste vom Rand zur Mitte hin, mit der Liste links (Muster aus K9).

Prüfung: Praxistest in Popup und Seitenleiste, Tray links und rechts.

## P3: Suche
Status: offen
Ziel: ⌕ oder `Strg+F` öffnen eine eigene Suchseite wie in Tasqlet: Feld oben, Treffer als Karten darunter, Esc zurück.
Voraussetzung: P1, P2

- [ ] Suche über die geladenen Mails (Absender, Betreff, Vorschau), mit `von:`, `konto:`, `hat:anhang`, `vor:`.

Prüfung: Suchen mit jedem Filter liefert die passenden Mails, Esc führt zurück.
