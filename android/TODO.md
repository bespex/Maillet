# TODO

<!-- Nächste Kennungen: T53, I4. -->

## Offene Punkte
<!-- Fragestellungen, offene Entscheidungen, notwendige Abklärungen -->
- [ ] T3 Meldung neuer Mails: Ruhezeiten, Neustart des Dienstes nach dem Einschalten des Handys
  - Warum: E6 meldet im Takt oder sofort; offen sind Ruhezeiten (nachts keine Meldung) und der Dienst, der nach einem Neustart erst mit dem nächsten Öffnen der App wieder läuft (Android erlaubt den Start dieser Dienstart beim Hochfahren nicht).

## Aufgaben

- [ ] T37 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
  - Warum: Was beide Geräte wissen sollen, liegt heute nur auf einem (Kategorien und Einteilungs-Korrekturen in der Einstellungsdatei des Desktops). Grundlage für T39, T42, T13, T48, T50 und T51 (A53).
  - Fertig, wenn: Handy und Desktop eine Einstellungs-Mail im Ordner „Maillet“ lesen und schreiben, Änderungen des anderen Geräts beim nächsten Abruf übernehmen, gleichzeitige Änderungen nicht verloren gehen und nie Zugangsdaten darin stehen; ohne Ordner legt das erste Gerät ihn an.
- [ ] T38 Allen antworten
  - Warum: Antworten geht heute nur an den Absender. Zielbild: ein gestrichelter Chip „+2“ hinter dem Empfänger im Schreiben nimmt die übrigen Empfänger ins Cc; langes Drücken zeigt sie; zusätzlich „Allen antworten“ im Menü „…“ des Lesers (A54).
  - Fertig, wenn: eine Antwort an alle die eigenen Adressen auslässt und beim Testserver bei allen ankommt.
- [ ] T39 Signatur je Konto
  - Warum: Fehlt. Sichtbar im Text unter „––“, bei Antworten über dem Zitat, Schalter „Signatur auch bei Antworten“; gespeichert in T37 (A54).
  - Fertig, wenn: die Signatur in der Kontoseite gepflegt wird, im Schreiben steht und am Desktop dieselbe ist.
- [ ] T40 Bcc
  - Warum: Fehlt. „Cc · Bcc“ rechts in der An-Zeile öffnet beide Zeilen.
  - Fertig, wenn: Bcc-Empfänger die Mail bekommen und in keinem Kopf stehen, auch nicht in der Kopie unter „Gesendet“.
- [ ] T41 Anhänge beim Weiterleiten mitnehmen
  - Warum: Weiterleiten nimmt heute nur den Text mit (Desktop kann es seit 0.8.0, A52).
  - Fertig, wenn: eine weitergeleitete Mail ihre Anhänge trägt und sie sich im Anhänge-Blatt abwählen lassen.
- [ ] T42 Mehrere Absenderadressen je Konto (Aliase)
  - Warum: Fehlt. Adressen je Konto in der Kontoseite, Auswahl unter „Von“; Antworten nehmen die Adresse, an die die Mail ging; gespeichert in T37.
  - Fertig, wenn: eine Mail mit Alias als Absender beim Testserver ankommt und eine Antwort den Alias von selbst wählt.
- [ ] T43 `mailto:`-Links und „Teilen an Maillet“
  - Warum: Andere Apps können Maillet nicht zum Schreiben nutzen.
  - Fertig, wenn: ein `mailto:`-Link eine neue Mail mit An, Betreff und Text öffnet und aus dem Teilen-Menü geteilte Dateien als Anhang, Text im Text landen.
- [ ] T44 Kästchen beim Schreiben umbenennen
  - Warum: „Antwort erwartet“ und „Danach erledigt“ klingen, als schlössen sie sich aus; sie betreffen aber verschiedene Mails (A54).
  - Fertig, wenn: die Kästchen „Auf Antwort warten“ und „<Name>s Mail ist erledigt“ heißen (englisch entsprechend), untereinander links von „Senden“ stehen, und der Desktop dieselben Wörter nutzt.
- [ ] T45 Als ungelesen markieren
  - Warum: Geöffnete Mails gelten als gelesen (A40), zurück geht es nicht.
  - Fertig, wenn: „Als ungelesen markieren“ im Menü „…“ den Leser schließt und die Mail wieder fett zeigt, auch am Desktop.
- [ ] T46 Mehrere Mails auswählen und gemeinsam entscheiden
  - Warum: Jede Mail muss einzeln entschieden werden. Langes Drücken startet die Auswahl, „Alle“ nimmt die Gruppe; die Leiste unten wird zur Aktionsleiste (Erledigt, Merken, Ablegen, Gelesen/Ungelesen, Löschen nach A48) (A54).
  - Fertig, wenn: fünf Mails gemeinsam erledigt und mit einem „Rückgängig“ zurückgeholt werden; Wischen ist während der Auswahl aus.
- [ ] T47 Einladungen beantworten, mit Kalender
  - Warum: Einladungen (`text/calendar`) erscheinen nur als Anhang. Terminkarte über dem Text mit Zusagen, Vielleicht, Absagen; mit erlaubtem Kalender (Schalter wie beim Adressbuch) „Frei in deinem Kalender“ und Eintrag nach der Zusage; danach ist die Mail erledigt (A54).
  - Fertig, wenn: eine Zusage beim Einladenden als Antwort ankommt, der Termin im Kalender des Handys steht und die Mail mit Rückgängig erledigt ist.
- [ ] T48 Einteilung erklären und korrigieren
  - Warum: Die Einteilung stützt sich nur auf Kopfzeilen; Bankwarnungen landen nebenbei, Werbung ohne Abmeldelink im Blick, und Korrekturen liegen nur am Desktop. Im Leser leise „Nebenbei · Newsletter · Ist wichtig“, im Menü „Künftig nebenbei“; gilt für den Absender; neue Einstellungsseite „Einteilung“ zum Aufheben (A54).
  - Fertig, wenn: eine Korrektur am Handy in T37 landet, die Liste sich sofort umordnet, sie am Desktop nach dem nächsten Abruf gilt und die bisherigen Desktop-Korrekturen beim ersten Start übernommen sind.
- [ ] T49 Abbestellen
  - Warum: Werbung bleibt, solange man sich nicht im Browser abmeldet. Knopf „Abbestellen“ nur bei `List-Unsubscribe`; still nach RFC 8058, sonst per Mail, nur mit Webseite im Browser; Blatt mit „Auch die N anderen Mails von X erledigen“ (vorausgewählt) (A54).
  - Fertig, wenn: ein Newsletter des Testservers nach einem Tipp abgemeldet ist und die übrigen Mails des Absenders mit Rückgängig erledigt sind.
- [ ] T50 Spam melden und Absender sperren
  - Warum: Spam lässt sich nur per Ablegen in den Spam-Ordner schieben. „Spam melden“ verschiebt und setzt `$Junk`; „Absender sperren“ (vorausgewählt) schreibt die Sperrliste in T37, Maillet verschiebt Mails gesperrter Absender beim Abholen; ohne Spam-Ordner fehlt der Eintrag (A53, A54).
  - Fertig, wenn: die nächste Mail eines gesperrten Absenders auf beiden Geräten im Spam liegt und sich die Sperre unter Einstellungen › Einteilung aufheben lässt.

- [ ] T51 Postzeiten
  - Warum: Neue Mails unterbrechen jederzeit. Einstellungsseite „Melden und Ruhe“: Ruhezeit (T3), Postzeiten als Uhrzeiten (zuerst aus), „Dazwischen durchlassen“: Favoriten aus dem Adressbuch, Anmeldecodes, erwartete Antworten. „Im Blick“ zeigt „Post um 12:00“ und eine Zeile „N neue Mails warten · Jetzt holen“ (A54).
  - Fertig, wenn: zwischen zwei Postzeiten nur durchgelassene Mails erscheinen und sich melden, zur Postzeit eine gesammelte Meldung kommt und die Zeiten in T37 auch für den Desktop gelten.
- [ ] T52 Wochenblick am leeren Eingang
  - Warum: Der leere Eingang zeigt nur „heute entschieden“. Darunter leise: diese Woche entschieden, älteste Antwort, auf die man wartet (Tipp öffnet „Wartet auf Antwort“); gezählt nur auf diesem Gerät wie A33.
  - Fertig, wenn: beide Zahlen am leeren Eingang stehen und die zweite fehlt, wenn nichts wartet.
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

- [ ] T14 Senden ohne Netz, mit Postausgang
  - Warum: Ohne Netz bleibt die Mail als Entwurf liegen und es erscheint ein Fehler. Kontakt-Vorschläge (A49) und Anhänge (A51) sind erledigt; Anhänge beim Weiterleiten sind T41.
  - Fertig, wenn: ein Senden im Flugmodus nach der Rückkehr des Netzes hinausgeht und der Postausgang bis dahin sichtbar ist (T24).
- [ ] T13 Ablegen mit den Kategorien des Desktops und den zuletzt benutzten Ordnern
  - Warum: Das Ablegen-Blatt zeigt alle Ordner mit Suche; das UI-Konzept sieht dazu die Kategorien des Desktops und die zuletzt benutzten Ordner vor. „Zu Kontakten“ ist erledigt (A49), die Korrektur „Künftig nebenbei“ ist T48.
  - Fertig, wenn: das Ablegen-Blatt oben die Kategorien aus T37 als Chips und die drei zuletzt benutzten Ordner zeigt; gepflegt werden die Kategorien am Desktop (A54).
- [ ] T11 Minimale App für den Test auf dem Handy
  - Warum: A5 verlangt den Nachweis auf einem echten Gerät samt Akkumessung (A3).
  - Stand: Die Test-App steht (`app/`, Verbindung prüfen, Testmail, IDLE im Vordergrunddienst mit Protokoll); auf dem Emulator (Android 16) läuft der Kern über TLS und IDLE. Offen: ein Tag mit IDLE auf einem echten Handy samt Akkustand, danach Ergebnis in `docs/ENTSCHEIDUNGEN.md`.
  - Fertig, wenn: Auf dem Handy lässt sich ein Konto eintragen, die Verbindung prüfen und IDLE einen Tag lang messen.

## Ideen
<!-- Entwürfe. Nicht ohne ausdrückliche Freigabe umsetzen. -->

