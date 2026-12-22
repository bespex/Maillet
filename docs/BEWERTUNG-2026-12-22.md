# Bewertung: Meldungen, Abruf, Abbestellen, Anbieter (2026-12-22)

Grundlage ist der Quelltext, vor allem der Android-App. Nichts davon ist auf einem Gerät nachgestellt oder gemessen.
Die Aufgaben dazu stehen in `../TODO.md`. Gmail ist der wichtigste Anbieter (Vorgabe
2026-12-22).

## Reihenfolge

| Prio | Punkt | Nutzen | Aufwand | Stand heute |
|---|---|---|---|---|
| 1 | Gmail rund machen | hoch (dein wichtigster Anbieter) | mittel | App-Passwort geht, mit Lücken |
| 2 | Antippen der Meldung | hoch (Fehler) | klein | gebaut (T62), mit Lücken |
| 3 | Meldungen wieder entfernen | hoch | klein bis mittel | nur bei offener App |
| 4 | Performance | hoch | klein bis mittel | nicht gemessen |
| 5 | Abbestellen | mittel | mittel | geplant (T49, Desktop T45) |
| 6 | Weitere Anbieter nach Gmail | mittel | groß (OAuth2) | Passwort-Anbieter gebaut, ungetestet |

## Gmail

Die Anmeldung mit App-Passwort ist gebaut, an einem echten Konto aber nicht belegt. Gmail kennt Labels statt Ordner:
Dieselbe Mail liegt unter „Alle Nachrichten“ und unter jedem Label, und endgültiges Löschen in einem Label-Ordner
entfernt nur das Label. Gmail legt Gesendetes selbst ab.

### Anmeldung: App-Passwort oder „Mit Google anmelden“

| Weg | Dafür | Dagegen |
|---|---|---|
| App-Passwort (heute) | gebaut, keine Prüfung durch Google | braucht 2-Stufen-Bestätigung; fehlt oft bei Firmen- und Schulkonten und bei „Erweitertem Sicherheitsprogramm“; Google rät davon ab |
| OAuth2 über IMAP und SMTP | ein Klick, auch wo App-Passwörter fehlen (sofern der Admin die App zulässt) | Berechtigung `https://mail.google.com/` ist „restricted“: ohne Prüfung höchstens 100 neue Nutzer mit Warnseite |

**Empfehlung:** Für den eigenen Gebrauch beim App-Passwort bleiben. „Mit Google anmelden“ angehen, wenn Maillet an
andere gehen soll oder dein Konto kein App-Passwort anbietet. Vorher klären: Eine jährliche Sicherheitsprüfung verlangt
Google, wenn Daten über einen Server laufen; dass eine App ohne Server davon frei ist, ist nur gefolgert. Die Gmail-API
statt IMAP bringt keinen Vorteil (ebenfalls geschützte Berechtigungen, neuer Mail-Kern).

## Weitere Anbieter

Die Liste hat heute 12 Dienste (mailbox.org, Posteo, GMX, WEB.DE, T-Online, IONOS, STRATO, Gmail, Yahoo, iCloud,
Fastmail, Outlook), alle mit `tested: false`. Andere IMAP-Dienste gehen über „Anderer Anbieter“.

| Prio | Anbindung | Anmeldung | Empfehlung |
|---|---|---|---|
| A | Gmail | App-Passwort | **Zuerst**, siehe Abschnitt 0. |
| B | GMX, WEB.DE, T-Online, IONOS | Passwort oder App-Passwort | An echten Konten prüfen. Gebaut, aber unbelegt. |
| C | Outlook.com, Hotmail | OAuth2 | Wichtigste neue Anbindung. Heute nur am Desktop (Graph, ohne Senden). |
| D | Eigene Domains (IONOS, STRATO u. a.) | Passwort | Server aus der Domain ermitteln (Autoconfig, MX). |
| E | freenet, AOL, Vodafone, mail.de, Zoho | vor Eintrag prüfen | Einträge in `Data/mail-providers`, ohne neuen Code. |
| F | Microsoft 365 (Firma, Schule) | OAuth2 | Nach C. Oft ist IMAP gesperrt (dann Graph) oder eine Admin-Freigabe nötig. |
| – | Proton am Handy, Tuta | eigene Verfahren | Nicht anbinden. |

Begründung:

- **B:** WEB.DE und GMX sind laut Convios 2025/26 die meistgenutzten Adressen in Deutschland (26 % und 26 %, Gmail 14 %;
  die Studie ist von WEB.DE und GMX beauftragt). Bei beiden muss IMAP erst im Webpostfach eingeschaltet werden.
- **C:** Microsoft lässt bei privaten Konten kein Passwort mehr zu. Am Handy reicht OAuth2 für IMAP und SMTP (XOAUTH2),
  der Mail-Kern bleibt. Nötig: App-Registrierung bei Microsoft, Anmeldung im Browser, Token im Keystore. Das ändert die
  Entscheidung A4 (kein OAuth2). Nutzerberichte nennen bei einzelnen neuen Konten gesperrtes SMTP (nicht bestätigt):
  vor dem Bau mit einem Testkonto prüfen.
- **F:** Bei Exchange Online wird SMTP mit Passwort Ende Dezember 2026 standardmäßig abgeschaltet; mit OAuth2 ohne Folgen.
- **Proton:** Die Bridge gibt es nur für den Rechner; am Desktop geht Proton darüber schon. **Tuta:** kein IMAP.

## Quellen

- [Exchange Online: SMTP AUTH](https://techcommunity.microsoft.com/blog/exchange/exchange-online-to-retire-basic-auth-for-client-submission-smtp-auth/4114750),
  [Stand der Verschiebung](https://office365itpros.com/2026/01/29/smtp-auth-basic-retirement/)
- [Nutzerbericht zu gesperrtem SMTP bei Outlook.com](https://learn.microsoft.com/en-us/answers/questions/6077723/personal-outlook-com-account-created-2026-imap-smt)
- [Google: Prüfung für geschützte Berechtigungen](https://developers.google.com/identity/protocols/oauth2/production-readiness/restricted-scope-verification),
  [Gmail-Berechtigungen](https://developers.google.com/workspace/gmail/api/auth/scopes)
- [Google: App-Passwörter](https://support.google.com/accounts/answer/185833?hl=en)
- [Google: IMAP-Einstellungen für Gmail](https://developers.google.com/workspace/gmail/api/reference/rest/v1/ImapSettings)
- [Verbreitung in Deutschland](https://www.convios.com/en/insights/studie-internetkommunikation)
- [Proton IMAP und Bridge](https://proton.me/uk/support/imap-smtp-and-pop3-setup)
- [RFC 8058](https://www.rfc-editor.org/rfc/rfc8058)
