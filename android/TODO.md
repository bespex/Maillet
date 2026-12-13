# TODO

<!-- Nächste Kennungen: T32, I1. -->

## Offene Punkte
<!-- Fragestellungen, offene Entscheidungen, notwendige Abklärungen -->
- [ ] T3 Meldung neuer Mails: Ruhezeiten, Neustart des Dienstes nach dem Einschalten des Handys
  - Warum: E6 meldet im Takt oder sofort; offen sind Ruhezeiten (nachts keine Meldung) und der Dienst, der nach einem Neustart erst mit dem nächsten Öffnen der App wieder läuft (Android erlaubt den Start dieser Dienstart beim Hochfahren nicht).

## Aufgaben

- [ ] T24 Postausgang-Streifen in „Postfächer“
  - Warum: Das Bedienkonzept (A30) zeigt den Postausgang als Streifen nur bei Inhalt; die App hat noch keinen Postausgang (siehe T14).
  - Fertig, wenn: der Streifen mit der Zahl wartender Mails über den Kacheln erscheint, sobald T14 den Postausgang liefert.
- [ ] T25 „Gemerkt“ und „Wartet auf Antwort“ gegen einen echten Server prüfen
  - Warum: Die Kopie bei Diensten, die Gesendetes selbst ablegen (Gmail), wird über die Message-ID gefunden und gesternt; getestet ist nur der Weg mit der eigenen Kopie der App (GreenMail), dort auch ohne Absendersuche (GreenMail kann sie nicht).
  - Fertig, wenn: mit einem Gmail- und einem Fastmail-/IONOS-Konto geprüft ist: Merken, Erledigt nimmt den Stern, „Antwort erwartet“ sternt die gesendete Kopie, die Suche nach Absender findet Mails.

- [ ] T28 „Im Blick“ zeigt jede unentschiedene Mail, Altbestand einmal aufräumen
  - Warum: Mails fallen heute nach der eingestellten Zahl von Tagen still aus „Im Blick“, ohne dass über sie entschieden wurde.
  - Fertig, wenn: `inboxDays` und `showRest` entfallen sind, Handy und Desktop für dasselbe Konto dieselben Mails zeigen und der Dialog einmal mit „Ins Archiv“ und „Liegen lassen“ erscheint (Stichtag fest 14 Tage, nach dem Update die bisher eingestellten Tage).
  - Siehe: ../Maillet/docs/Review.md, M1, M2 und „Was davon in die Android-App gehört“
- [ ] T29 „Nebenbei“ mit „Alles erledigen“, Wortlaut der Meldungen
  - Fertig, wenn: „Rauschen“ in keinem Text mehr steht, die aufgeklappte Liste am Ende „Alles erledigen“ anbietet und die Meldungen dieselben Texte haben wie am Desktop.
  - Siehe: ../Maillet/docs/Review.md, M3 und M8
- [ ] T30 Warten und Gemerktes mit Alter, Nachhaken
  - Fertig, wenn: das Alter an der Zeile steht, „Nachhaken“ und „Nicht mehr erwarten“ in der geöffneten Mail gehen und Wischen nach rechts an einer wartenden Zeile „Nicht mehr erwarten“ auslöst.
  - Siehe: ../Maillet/docs/Review.md, M4 und M5
- [ ] T31 Leerer Eingang als großer Moment, „Heute entschieden“
  - Fertig, wenn: Haken, rollende Zahl und Tageszahl zu sehen sind und der Impuls `CONFIRM` nur beim leeren Eingang kommt.
  - Siehe: ../Maillet/docs/Review.md, M6 und M7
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
- [ ] T13 Entscheidungen nachziehen: Rauschen, Kontakte, Ablegen-Kategorien
  - Warum: E4 hat die Kernentscheidungen; im UI-Konzept stehen noch „Rauschen“ (stummschalten), „Zu Kontakten hinzufügen“ und beim Ablegen die Kategorien des Desktops samt zuletzt benutzter Ordner.
  - Fertig, wenn: die drei Punkte im Menü „Mehr“ bzw. im Ablegen-Blatt erreichbar sind.
- [ ] T11 Minimale App für den Test auf dem Handy
  - Warum: A5 verlangt den Nachweis auf einem echten Gerät samt Akkumessung (A3).
  - Stand: Die Test-App steht (`app/`, Verbindung prüfen, Testmail, IDLE im Vordergrunddienst mit Protokoll); auf dem Emulator (Android 16) läuft der Kern über TLS und IDLE. Offen: ein Tag mit IDLE auf einem echten Handy samt Akkustand, danach Ergebnis in `docs/ENTSCHEIDUNGEN.md`.
  - Fertig, wenn: Auf dem Handy lässt sich ein Konto eintragen, die Verbindung prüfen und IDLE einen Tag lang messen.

## Ideen
<!-- Entwürfe. Nicht ohne ausdrückliche Freigabe umsetzen. -->
