# TODO

<!-- Nächste Kennungen: T35, I4. -->

## Offene Punkte
<!-- Fragestellungen, offene Entscheidungen, notwendige Abklärungen -->
- [ ] T3 Meldung neuer Mails: Ruhezeiten, Neustart des Dienstes nach dem Einschalten des Handys
  - Warum: E6 meldet im Takt oder sofort; offen sind Ruhezeiten (nachts keine Meldung) und der Dienst, der nach einem Neustart erst mit dem nächsten Öffnen der App wieder läuft (Android erlaubt den Start dieser Dienstart beim Hochfahren nicht).

## Aufgaben

- [ ] T33 Sprüche des leeren Eingangs im Repository `Data` veröffentlichen
  - Warum: Beide Apps fragen dort schon nach neueren Sprüchen, finden aber noch nichts und zeigen die mitgelieferten (A42). Erst danach lassen sie sich ohne Release ändern.
  - Fertig, wenn: `empty-moments/v1/` mit Schema, Prüfregeln und README auf `main` liegt und eine Änderung dort in der App ankommt.
- [ ] T34 Weitere Sprüche für den leeren Eingang
  - Warum: Acht Entwürfe sind ohne belegte Quelle zurückgehalten (unter anderem Osterkrimis in Oslo, Riesenomelett in Bessières, Rollschuhmesse in Caracas); es fehlen Thanksgiving, Nikolaus, Maibaum, Oktoberfest. Bewegliche Feste sind bis 2030 gepflegt.
  - Siehe: docs/LEERER-EINGANG.md

- [ ] T24 Postausgang-Streifen in „Postfächer“
  - Warum: Das Bedienkonzept (A30) zeigt den Postausgang als Streifen nur bei Inhalt; die App hat noch keinen Postausgang (siehe T14).
  - Fertig, wenn: der Streifen mit der Zahl wartender Mails über den Kacheln erscheint, sobald T14 den Postausgang liefert.
- [ ] T25 „Gemerkt“ und „Wartet auf Antwort“ gegen einen echten Server prüfen
  - Warum: Die Kopie bei Diensten, die Gesendetes selbst ablegen (Gmail), wird über die Message-ID gefunden und gesternt; getestet ist nur der Weg mit der eigenen Kopie der App (GreenMail), dort auch ohne Absendersuche (GreenMail kann sie nicht).
  - Fertig, wenn: mit einem Gmail- und einem Fastmail-/IONOS-Konto geprüft ist: Merken, Erledigt nimmt den Stern, „Antwort erwartet“ sternt die gesendete Kopie, die Suche nach Absender findet Mails.

- [ ] T27 Gesendete Mails bei Gmail nicht doppelt ablegen
  - Warum: Die App legt nach dem Senden immer selbst eine Kopie in „Gesendet“ ab (`MailModel.send` ruft `MailClient.send` ohne `saveCopy = false` auf). Dienste wie Gmail legen sie auch selbst ab, dort kann die Mail doppelt liegen. Am Quelltext gefunden, noch nicht mit einem echten Konto bestätigt.
  - Fertig, wenn: nach dem Senden über Gmail genau eine Kopie in „Gesendet“ liegt, mit Stern bei „Antwort erwartet“, und andere Dienste ihre Kopie weiter bekommen. Zusammen mit T25 prüfen.
- [ ] T16 Release-Schlüssel sichern
  - Warum: Mit einem anderen Schlüssel lässt sich eine installierte App nicht aktualisieren (A29).
  - Fertig, wenn: die Schlüsseldatei und ihre Kennwörter (Ort siehe `CLAUDE.md`) an einem zweiten Ort außerhalb des Rechners liegen, etwa im Passwortmanager.
- [ ] T15 Desktop-Maillet liest die Anbieterliste aus `Data` (mail-providers) und richtet bekannte Dienste damit ein
  - Warum: Die Liste gilt für beide Apps; Android liest sie schon (A26), der Desktop noch nicht.
  - Fertig, wenn: das Einrichten eines Kontos am Desktop Server, Ports und Hinweise aus der Liste füllt, mit mitgelieferter Kopie und Zwischenspeicher wie in `Tasqlet`.
  - Siehe: ../Data/mail-providers/README.md
- [ ] T14 Schreiben ausbauen: Kontakt-Vorschläge, Anhänge, Senden ohne Netz
  - Warum: E5 schreibt Text-Mails; es fehlen Vorschläge aus dem Adressbuch (nur lesen, A13), Anhänge und ein Postausgang, der ohne Netz wartet und später sendet (bisher bleibt die Mail als Entwurf liegen und es erscheint ein Fehler).
  - Fertig, wenn: die drei Punkte im Schreiben nutzbar sind; ein Senden im Flugmodus geht nach der Rückkehr des Netzes hinaus.
- [ ] T13 Entscheidungen nachziehen: Nebenbei, Kontakte, Ablegen-Kategorien
  - Warum: E4 hat die Kernentscheidungen; im UI-Konzept stehen noch „Rauschen“ (stummschalten), „Zu Kontakten hinzufügen“ und beim Ablegen die Kategorien des Desktops samt zuletzt benutzter Ordner.
  - Fertig, wenn: die drei Punkte im Menü „Mehr“ bzw. im Ablegen-Blatt erreichbar sind.
- [ ] T11 Minimale App für den Test auf dem Handy
  - Warum: A5 verlangt den Nachweis auf einem echten Gerät samt Akkumessung (A3).
  - Stand: Die Test-App steht (`app/`, Verbindung prüfen, Testmail, IDLE im Vordergrunddienst mit Protokoll); auf dem Emulator (Android 16) läuft der Kern über TLS und IDLE. Offen: ein Tag mit IDLE auf einem echten Handy samt Akkustand, danach Ergebnis in `docs/ENTSCHEIDUNGEN.md`.
  - Fertig, wenn: Auf dem Handy lässt sich ein Konto eintragen, die Verbindung prüfen und IDLE einen Tag lang messen.

## Ideen
<!-- Entwürfe. Nicht ohne ausdrückliche Freigabe umsetzen. -->
