# Maillet – Projektziel

Maillet ist ein Fork von [OTP Scout](https://github.com/Skrrytch/OTP-Scout) und wird zu einem leichtgewichtigen E-Mail-Programm umgebaut, das im System-Tray sitzt. Es vereint drei Rollen in einer App:

1. **Tray-Anwendung:** läuft dauerhaft im Hintergrund, ohne eigenes Hauptfenster beim Start.
2. **Benachrichtigungszentrale:** meldet neue Mails über IMAP IDLE sofort per Popup bzw. Desktop-Benachrichtigung.
3. **Mailbetrachter:** Postfächer, Ordner und Mails lesen, öffnen per Klick aus dem Tray-Menü.

## Herkunft aus OTP Scout

Übernommen wird die Grundlage, die schon funktioniert:

- IMAP-Verbindung mit IDLE und Wiederverbindung (`src-tauri/src/imap.rs`)
- Konten und Passwörter im System-Keyring (`src-tauri/src/config.rs`)
- Tray-Icon, Popup-Fenster, Benachrichtigungen (`src-tauri/src/main.rs`)
- Protokoll-Log (`src-tauri/src/log.rs`)

Die OTP-spezifischen Teile (Regeln, Katalog, lokale API) bleiben vorerst erhalten, werden aber nicht mehr zentral. Ob sie ganz entfallen oder als optionales Modul weiterleben, ist offen.

Was noch kommen soll, steht in [ROADMAP.md](../ROADMAP.md), [TODO.md](../TODO.md) und [IDEAS.md](IDEAS.md).

## Hinweis zum Regelkatalog

Der Katalog (`catalog/`) liegt in diesem Repository (`bespex/Maillet`). Maillet lädt ihn zur Laufzeit von dort und hält eine Kopie im Cache für den Fall, dass GitHub nicht erreichbar ist.
