# TODO

<!-- Nächste Kennungen: T78, I5. -->

## Offene Punkte
<!-- Fragestellungen, offene Entscheidungen, notwendige Abklärungen -->
- [ ] T3 Meldung neuer Mails: Ruhezeiten, Neustart des Dienstes nach dem Einschalten des Handys
  - Warum: E6 meldet im Takt oder sofort; offen sind Ruhezeiten (nachts keine Meldung) und der Dienst, der nach einem Neustart erst mit dem nächsten Öffnen der App wieder läuft (Android erlaubt den Start dieser Dienstart beim Hochfahren nicht).

## Aufgaben

- [ ] T37 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
  - Warum: Was beide Geräte wissen sollen, liegt heute nur auf einem (Kategorien und Einteilungs-Korrekturen in der Einstellungsdatei des Desktops). Grundlage für T39, T42, T13, T48, T50 und T51 (A53).
  - Fertig, wenn: Handy und Desktop eine Einstellungs-Mail im Ordner „Maillet“ lesen und schreiben, Änderungen des anderen Geräts beim nächsten Abruf übernehmen, gleichzeitige Änderungen nicht verloren gehen und nie Zugangsdaten darin stehen; ohne Ordner legt das erste Gerät ihn an.
  - Stand 2026-12-16: gebaut (A61), Tests grün; offen ist die Probe mit Handy und Desktop an einem echten Konto.
- [ ] T39 Signatur je Konto
  - Warum: Fehlt. Sichtbar im Text unter „––“, bei Antworten über dem Zitat, Schalter „Signatur auch bei Antworten“; gespeichert in T37 (A54).
  - Fertig, wenn: die Signatur in der Kontoseite gepflegt wird, im Schreiben steht und am Desktop dieselbe ist.
- [ ] T42 Mehrere Absenderadressen je Konto (Aliase)
  - Warum: Fehlt. Adressen je Konto in der Kontoseite, Auswahl unter „Von“; Antworten nehmen die Adresse, an die die Mail ging; gespeichert in T37.
  - Fertig, wenn: eine Mail mit Alias als Absender beim Testserver ankommt und eine Antwort den Alias von selbst wählt.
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
  - Warum: Ohne Netz bleibt die Mail als Entwurf liegen und es erscheint ein Fehler. Kontakt-Vorschläge (A49) und Anhänge (A51) sind erledigt; Anhänge beim Weiterleiten sind erledigt (A55).
  - Fertig, wenn: ein Senden im Flugmodus nach der Rückkehr des Netzes hinausgeht und der Postausgang bis dahin sichtbar ist (T24).
  - Stand 2026-12-19: Der Text geht nicht mehr verloren (scheitert das Senden, öffnet sich das Schreiben wieder; liegt lokal, bis der Server ihn hat). Offen: Der Versand hängt weiter an der offenen App; er soll als Hintergrundauftrag (WorkManager) laufen, mit der Wartezeit als Verzögerung und „Rückgängig“ als Abbruch.
- [ ] T13 Ablegen mit den Kategorien des Desktops und den zuletzt benutzten Ordnern
  - Warum: Das Ablegen-Blatt zeigt alle Ordner mit Suche; das UI-Konzept sieht dazu die Kategorien des Desktops und die zuletzt benutzten Ordner vor. „Zu Kontakten“ ist erledigt (A49), die Korrektur „Künftig nebenbei“ ist T48.
  - Fertig, wenn: das Ablegen-Blatt oben die Kategorien aus T37 als Chips und die drei zuletzt benutzten Ordner zeigt; gepflegt werden die Kategorien am Desktop (A54).
- [ ] T11 Minimale App für den Test auf dem Handy
  - Warum: A5 verlangt den Nachweis auf einem echten Gerät samt Akkumessung (A3).
  - Stand: Die Test-App steht (`app/`, Verbindung prüfen, Testmail, IDLE im Vordergrunddienst mit Protokoll); auf dem Emulator (Android 16) läuft der Kern über TLS und IDLE. Offen: ein Tag mit IDLE auf einem echten Handy samt Akkustand, danach Ergebnis in `docs/ENTSCHEIDUNGEN.md`.
  - Fertig, wenn: Auf dem Handy lässt sich ein Konto eintragen, die Verbindung prüfen und IDLE einen Tag lang messen.

- [ ] T64 Fehlermeldungen: Rest
  - Warum: Die häufigen Fälle (kein Netz, Passwort falsch, Zeitüberschreitung, Zertifikat, Ordner fehlt, kein Papierkorb) sagen seit 2026-12-19 in beiden Sprachen, was los ist (`Errors.kt`). Offen: Die Fehlerkarte in „Im Blick“ führt nirgends hin; der Fehler des Dienstes (`IdleService`) und die Meldung „Gesendet, aber die Kopie scheiterte“ im Kern stehen noch im Rohtext.
  - Fertig, wenn: ein Tipp auf die Karte zur Kontoseite führt und die zwei Texte übersetzt sind.
- [ ] T65 Meldungen und „Rückgängig“ trennen
  - Warum: Fehler, Hinweise und Fortschritt teilen sich eine Meldung, die sechs Sekunden „Rückgängig“ verdeckt und über Leser und Schreiben unsichtbar abläuft.
  - Fertig, wenn: „Rückgängig“ nie verdeckt ist und ein Fehler auch über Leser und Schreiben zu sehen ist.
- [ ] T66 Rückfragen und Fristen angleichen
  - Warum: Konto entfernen fragt nur beim Einstellungs-Konto nach; „Speichern“ eines Kontos prüft die Verbindung nicht; „Alle erledigen“ hat sechs Sekunden Rückgängig, der Altbestand 120; „Löschen“ im Schreiben geht ohne Rückgängig; ein leerer Betreff und Empfänger ohne „@“ gehen ohne Hinweis durch.
  - Fertig, wenn: jeder dieser Fälle nachfragt, warnt oder sich zurücknehmen lässt.
- [ ] T67 Barrierefreiheit
  - Warum: Beschreibungen fehlen an mehreren „×“, am Passwort-Auge und an „−/+“; Listenzeilen haben keine TalkBack-Aktionen; die Rückgängig-Karte wird nicht angesagt.
  - Fertig, wenn: mit TalkBack eine Mail aus der Liste erledigt und zurückgeholt wird.
- [ ] T68 Texte aufräumen: Rest
  - Warum: „✓ IMAP · SMTP“, die Sekunden und der Plural bei „Konten nicht lesbar“ sind seit 2026-12-19 Ressourcen. Offen: `kB`/`MB` in `sizeText`, elf unbenutzte Texte (`act_archive`, `send_done`, `tag_wait`, `discard`, `folder_empty` und weitere laut Lint).
  - Fertig, wenn: kein Text mehr im Code steht und Lint keine unbenutzten Texte meldet.
- [ ] T69 Stille Fehlschläge sichtbar machen
  - Warum: Scheitert „Erledigt“ aus der Meldung, ist die Meldung weg und die Mail liegt noch im Eingang; Geteiltes ohne eingerichtetes Konto geht verloren; meldet der Dienst einen Kontofehler bei geschlossener App, erfährt man es erst in der App.
  - Fertig, wenn: die Meldung nach einem Fehlschlag wiederkommt, Geteiltes die Kontoeinrichtung übersteht und ein dauerhafter Kontofehler sich meldet.
- [ ] T70 Diensttyp für „Sofort“ klären
  - Warum: Der Dienst läuft als `dataSync`; ab Android 15 dürfen solche Dienste zusammen höchstens sechs Stunden je Tag laufen, danach beendet sie das System (Wissen über die Plattform, nicht gemessen).
  - Fertig, wenn: ein passender Typ gewählt ist (`specialUse` oder `remoteMessaging`), `onTimeout` sauber auf Abfragen zurückfällt und T11 auf einem Handy mit Android 15 oder neuer über mehr als sechs Stunden läuft; Ergebnis in `docs/ENTSCHEIDUNGEN.md`.
- [ ] T71 Letzter Stand ohne Netz
  - Warum: Jeder Start liest alles neu; ohne Netz ist die Liste leer, bei einem Kontofehler verschwinden die Mails des Kontos.
  - Fertig, wenn: die App beim Start sofort den letzten Stand zeigt (als „Stand von …“ gekennzeichnet) und ein Kontofehler die Mails des Kontos stehen lässt. Kein eigener Abgleich: Der Stand ist ein Zwischenspeicher, der sich jederzeit neu aufbaut.
- [ ] T72 Hinweis auf eine neue Version
  - Warum: Die App wird als APK verteilt und erfährt von Updates nichts, auch nicht von Sicherheitskorrekturen.
  - Fertig, wenn: die Einstellungen eine neuere Version (`android-v*`) nennen und zum Download führen; ohne Nutzerdaten in der Anfrage.
- [ ] T73 Gemeinsame Prüfung mit dem Desktop: Rest
  - Warum: Die CI vergleicht seit 2026-12-19 die kopierten Dateien (`tools/check-shared.sh`) und fährt Lint. Offen: Mensch oder Nebenbei entscheiden Kotlin und Rust je für sich, mit kleinen Abweichungen; die in A5 zugesagten gemeinsamen Beispiele gibt es nicht.
  - Fertig, wenn: eine Datei mit Fällen von beiden Testsuiten gelesen wird (Desktop-T65).
- [ ] T74 Große Anhänge und Cache
  - Warum: Geteilte Adressen werden seit 2026-12-19 nur als `content://` angenommen und höchstens bis zur 20-MB-Grenze gelesen. Offen: Anhänge liegen beim Öffnen komplett im Speicher, und der Anhang-Cache wird nie geleert.
  - Fertig, wenn: Anhänge in eine Datei strömen und der Cache beim Start geleert wird.
- [ ] T75 `MailModel` teilen und testen
  - Warum: Eine Klasse trägt Zustand, Netz, Rückgängig, Altbestand, Senden und Abgleich und hat keinen Test; im App-Modul gibt es keinen JVM-Test.
  - Fertig, wenn: Entscheiden mit Rückgängig, Senden und die Meldelogik als eigene Klassen gegen GreenMail getestet sind und die Einteilung samt Kontakt-Regel im Kern liegt.
- [ ] T76 Rennen schließen: Rest
  - Warum: Neuladen lässt entschiedene Mails seit 2026-12-19 aus. Offen: „Rückgängig“ hat nur einen Platz; die Meldelogik merkt die höchste UID ohne Gültigkeit des Postfachs (UIDVALIDITY).
  - Fertig, wenn: zwei Entscheidungen nacheinander beide zurückzuholen sind und ein neu nummeriertes Postfach keine alten Mails meldet.
- [ ] T77 Auf einem Gerät ansehen, was nur gebaut ist
  - Warum: A57 bis A59 und alles aus A63 (E14) ist gebaut und im Kern getestet, aber auf keinem Emulator oder Handy gesehen.
  - Fertig, wenn: die Wege aus der Prüfung von E14 auf einem Gerät durchgegangen und Auffälligkeiten behoben sind.

## Ideen
<!-- Entwürfe. Nicht ohne ausdrückliche Freigabe umsetzen. -->
- I4 Kleinere Wünsche aus der Vollständigkeitsprüfung (2026-12-19)
  - Eingebettete Bilder (`cid:`) im Text statt als Anhang; Zoom in HTML-Mails.
  - Ordner umbenennen und löschen; Konto deaktivieren (Feld vorhanden, Schalter fehlt); Entscheidung zum Altbestand später ändern; Archivordner als Auswahl statt Freitext.
  - Aktualisieren durch Ziehen auch in der Ordneransicht; Kopfzeilen einer Mail ansehen.
