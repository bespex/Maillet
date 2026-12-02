# TODO

## Offene Punkte & Prüfungen
<!-- Fragestellungen, offene Entscheidungen und notwendige Abklärungen -->
- [ ] Antworten: nur Verweis auf den Mail-Client, oder ein einfacher eigener Editor mit Entwurf auf dem Server?
- [ ] OTP-Teile (Regeln, Katalog, lokale API): als Modul in Maillet weiterführen oder als eigenes Produkt pflegen? Eigene Katalog-Quelle statt des Repositorys von OTP Scout?
- [ ] Ablegen: Kopie statt Verschieben als Standard für Firmenkonten?
- [ ] Aufgaben lokal speichern oder CalDAV-kompatibel?
- [ ] Wissen als Datenbank oder als Markdown-Dateien?
- [ ] Reicht ein Thema pro Mail?
- [ ] Welches lokale KI-Modell, mit Rückfall für schwache Rechner?
- [ ] Zustandsmails auf dem Server archivieren oder nur in Maillet ausblenden?
- [ ] Offline-Lesen: Mailtexte auf Wunsch dauerhaft speichern? Vorschlag: aus, mit Einstellung.

## Geplante Aufgaben & Anpassungen
<!-- Konkrete Features, Refactorings und umsetzbare Arbeitspakete -->
- [ ] Code-Regel aus geöffneter Mail (Entwurf in `.scratch/entwurf-code-regel-aus-mail.md`), offene Teile nach Ansehen und Speichern:
  - Prüfung am echten Mailinhalt samt HTML statt nur am Textteil
  - Hinweis „Sieht nach einem Anmeldecode aus“ im Lesebereich
  - Reihenfolge-Warnung, wenn eine Regel weiter oben vorher greift
  - Umschalter „alle Konten“, Übergabe an den vollen Regeleditor
