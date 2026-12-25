# Konzept: Maillet auf Android

Stand: 2026-12-12. Entscheidungen in `ENTSCHEIDUNGEN.md`, Offenes in `../../TODO.md`. Vorlage ist der Desktop
(`../../desktop`), Werkzeugkette und Arbeitsweise kommen von `../../../Tasqlet/android`.

## 1. Ziel

Maillet am Desktop zwingt zur Entscheidung: Jede neue Mail ist offen, bis sie erledigt, zur Aufgabe, abgelegt,
angepinnt oder als Rauschen eingestuft ist. Das Handy bekommt dieselbe Arbeitsweise und zusätzlich das, was am
Desktop dem Mail-Programm überlassen bleibt: **schreiben, antworten, weiterleiten**.

Wichtiger als die Wiederverwendung von Desktop-Code sind hier eine gute, eigens für das Handy gebaute
Oberfläche und ein sparsamer Umgang mit dem Akku (A5).

| Auf dem Handy | Anmerkung |
|---|---|
| Eingang mit Entscheidungszwang | Kern. Aktionen wie am Desktop (`../../desktop/docs/Aktionen.md`): erledigt (archivieren), Aufgabe, ablegen, anpinnen, Rauschen, löschen |
| Benachrichtigung bei neuer Mail | mit Aktionsknöpfen (erledigt, Aufgabe), damit die Entscheidung schon dort fallen kann |
| Mail lesen | bereinigtes HTML, Anhänge ansehen und speichern. Bilder aus dem Netz lädt die App nur, wenn es in den Einstellungen erlaubt ist (Standard: aus; erlauben pauschal oder je Absender) |
| Neu schreiben, antworten, weiterleiten | Versand über SMTP, Kopie in „Gesendet“ |
| Gesendet | eigener, schneller Zugang zu den gesendeten Mails (Reiter neben dem Eingang) |
| Nachverfolgung gesendeter Mails | beantwortet die Frage „Kam darauf schon eine Antwort?“. Nur für Mails, die man dafür vormerkt (beim Senden oder später), nicht für jede. Erkennung über `In-Reply-To` und `References` im Eingang; ohne Frist und ohne Erinnerung, nur Anzeige „Antwort da“ oder „noch keine“ |
| Mehrere Konten | je Konto IMAP- und SMTP-Server, Anmeldung mit Passwort oder App-Passwort (A4) |
| Aufgaben, Postfächer (Ordner) | wie am Desktop; die Aufgabenablage ist ein Ordner auf dem Server, kein eigener Abgleich nötig |

Nicht vorgesehen, auch nicht später ohne neue Entscheidung: Regelkatalog und lokale API (A6). Einmal-Codes zeigt das Handy seit A67 in der Meldung, ohne Regeln.

## 2. Prüfung der Machbarkeit

| Frage | Befund |
|---|---|
| Lesen, Ordner, Verschieben, Flags über IMAP | Standard, trägt alles, was der Desktop tut. Der Zustand liegt auf dem Server, deshalb braucht es keinen Abgleich zwischen Desktop und Handy |
| Senden | SMTP (Port 587 mit STARTTLS oder 465 mit TLS); IMAP selbst kann nicht senden. Nach dem Senden legt die App die Mail per IMAP `APPEND` in „Gesendet“, wo der Dienst das nicht selbst tut (je Dienst zu prüfen) |
| Sofortige Meldung neuer Mails | IMAP IDLE hält eine offene Verbindung; auf Android lebt sie nur in einem Vordergrunddienst mit dauerhafter Benachrichtigung. Der Dienst ist die bevorzugte Lösung, der Benutzer wählt (A3): „Sofort“ (Dienst mit IDLE) oder Abfragen im Takt (WorkManager, ab 15 Minuten). Push über FCM bräuchte einen eigenen Server und ist ausgeschlossen (A2) |
| Akku | Eine Verbindung je Konto, nur bei Netz, IDLE-Zeitablauf knapp unter dem Limit des Servers, kein Dauerabfragen; Wiederaufbau über den Netzwechsel statt in kurzem Takt. Wie viel das kostet, zeigt der Machbarkeitstest über einen Tag |
| Anmeldung | Nur Passwort oder App-Passwort, kein OAuth2 (A4): mailbox.org, Posteo, GMX, Web.de, Fastmail, eigene Server, auch Gmail mit App-Passwort. Microsoft 365, Outlook.com, iCloud und Proton sind kein Ziel (A73) |
| Werkzeugkette | vorhanden: Android SDK mit NDK, Java 21, `cargo-ndk`, Rust-Ziele (geprüft für `Tasqlet-Android`); für den Weg aus 3 genügt Gradle |

Ergebnis: machbar. Die Sofort-Meldung ist der teuerste Teil (Akku, Dauerbenachrichtigung).

## 3. Aufbau: Wiederverwendung des Desktop-Codes

Frage: Ist der Mail-Code des Desktops so kritisch, dass er auf dem Handy wiederverwendet werden muss?

Was er tut: IMAP-Zugriff (`imap.rs`), MIME auswerten (`parse.rs`), HTML bereinigen (`sanitize.rs`), Einstufung als
Mensch oder Rauschen (`classify.rs` und die Kopf-Regeln). Er steckt im Tauri-Programm, nutzt `native-tls` und
`tokio`; für Android müsste er auf `rustls` umgestellt und vom Programm gelöst werden.

| | Rust-Kern gemeinsam (Weg A) | Alles in Kotlin (Weg B) |
|---|---|---|
| Eine Fassung der Logik | ja | nein, Einstufung und Aktionen werden nachgebaut |
| Aufwand am Anfang | hoch: Desktop umbauen (TLS, Trennung von Tauri), dann UniFFI, NDK, `cargo-ndk` im Bau | gering: Gradle, erprobte Bibliothek (Jakarta/Angus Mail) für IMAP, IDLE und SMTP |
| Sicherheit beim HTML | eigener Bereiniger im Kern | Android-`WebView` ohne JavaScript und mit gesperrtem Netz; Bilder nur auf Erlaubnis (A5) |
| Oberfläche | Compose, Kern nur dahinter | Compose, alles in einer Sprache und Werkzeugkette |
| Akku | kein Unterschied: Der Verbrauch kommt vom Funk und von der offenen Verbindung, nicht von der Sprache | gleich |
| Fehlersuche, App-Größe | zwei Sprachen, größere App | eine Sprache, kleiner |
| Risiko | Umbau des Desktops bremst das Handy | Abweichungen bei der Einstufung Mensch/Rauschen |

Das Auseinanderlaufen lässt sich bei B klein halten: Die Einstufung besteht aus wenigen Kopf-Regeln
(`List-Unsubscribe`, `Precedence`, `Auto-Submitted`, `noreply`, bekannte Absender). Sie wird nachgebaut und mit
denselben Beispielmails wie am Desktop geprüft, die als Testdateien in beiden Repositories liegen. Die Entscheidung
steht in A5: **Weg B**, mit Machbarkeitstest, bevor mehr gebaut wird.

## 4. Etappen (bestätigt, A9; Stand in `../../ROADMAP.md`)

1. **Oberfläche zuerst:** Click-Dummy (`docs/click-dummy/`, wie bei `Tasqlet-Android`) für Bearbeiten, Lesen,
   Schreiben, Postfächer und Suche; Beschreibung in `UI-KONZEPT.md`; Abnahme durch den Nutzer.
2. **Grundlage:** Projektgerüst, CI, Machbarkeitstest auf einem Handy: Anmelden, IDLE im Vordergrunddienst über einen
   Tag mit Akkumessung, Mail lesen, verschieben, per SMTP senden.
3. **Eingang lesen:** Konto einrichten (Keystore), Eingang laden, Mail lesen, Anhänge, Bilder nach Einstellung.
4. **Entscheiden:** Aktionen erledigt, Aufgabe, ablegen, anpinnen, Rauschen; Rückgängig; Benachrichtigung mit Aktionsknöpfen.
5. **Schreiben:** neu, antworten, allen antworten, weiterleiten; Entwürfe auf dem Server; Kopie in „Gesendet“; Signatur;
   Reiter „Gesendet“ mit Nachverfolgung nach Vormerken.
6. **Hintergrund:** Wahl zwischen Vordergrunddienst (IDLE) und Abfragen im Takt.
7. **Feinschliff:** mehrere Konten, Suche, Veröffentlichungsweg und Signatur der App.

Prüfung am Ende: Ein neuer Eingang wird auf dem Handy in Sekunden entschieden, eine Antwort kommt beim
Empfänger an und liegt in „Gesendet“, und der Desktop zeigt denselben Stand.
