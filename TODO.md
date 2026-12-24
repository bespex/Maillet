# TODO

<!-- Nächste Kennungen: T187, I7. -->

## Offene Punkte
<!-- Fragestellungen, offene Entscheidungen, notwendige Abklärungen -->

### Android

- [ ] T3 Meldung neuer Mails: Ruhezeiten, Neustart des Dienstes nach dem Einschalten des Handys
  - Warum: E6 meldet im Takt oder sofort; offen sind Ruhezeiten (nachts keine Meldung) und der Dienst, der nach einem Neustart erst mit dem nächsten Öffnen der App wieder läuft (Android erlaubt den Start dieser Dienstart beim Hochfahren nicht).
- [ ] T85 „Mit Google anmelden“ (OAuth2) zusätzlich zum App-Passwort?
  - Warum: App-Passwörter fehlen bei manchen Konten; Google verlangt für den OAuth2-Zugriff eine Prüfung der App. Vorschlag: erst angehen, wenn Maillet an andere geht.
  - Siehe: docs/BEWERTUNG-2026-12-22.md#anmeldung-app-passwort-oder-mit-google-anmelden
- [ ] T86 OAuth2 für Outlook.com und Hotmail (ändert A4)?
  - Warum: Ohne OAuth2 lässt sich am Handy kein Microsoft-Konto nutzen. Vor dem Bau mit einem Testkonto prüfen, ob IMAP und SMTP gehen.
  - Siehe: docs/BEWERTUNG-2026-12-22.md#weitere-anbieter
- [ ] T176 „Sofort“ meldete eine neue Mail zweimal nicht von selbst
  - Warum: Auf dem Emulator gegen GreenMail blieb die Meldung aus, nachdem zuvor eine Mail von außen gelöscht wurde (einmal 9 s, einmal über 40 s); mit der nächsten Mail kam sie nach. Klären, ob das am Testserver liegt oder am `IdleWatcher` (mit T79).

### Desktop

- [ ] OTP-Teile (Regeln, Katalog, lokale API): als Modul in Maillet weiterführen oder als eigenes Produkt pflegen?
  - Modul: Vorteil: eine App, ein Postfach-Zugang, gemeinsame Regeln und Tray; Codes erscheinen direkt im Eingang. Nachteil: Maillet trägt Katalog, lokale API und Pflege der Regeln mit, auch für Nutzer, die nur Mail wollen.
  - Eigenes Produkt: Vorteil: Maillet bleibt schlank, die Code-Funktion hat eigenen Takt und eigene Nutzer. Nachteil: doppelte Konten- und IMAP-Logik, zwei Apps im Tray, Regeln und Katalog an zwei Stellen.

## Aufgaben

### Android

- [ ] T81 Gmail: Alltag mit einem echten Konto
  - Warum: Gmail ist der wichtigste Anbieter und an keinem echten Konto belegt.
  - Fertig, wenn: ein Tag auf Handy und Desktop ohne doppelte, liegengebliebene oder falsch einsortierte Mails läuft (Einrichten, „Sofort“, Erledigt mit Rückgängig, Merken, „Antwort erwartet“, Entwurf, Spam und Papierkorb leeren; zusammen mit T25 und T27).
  - Siehe: docs/BEWERTUNG-2026-12-22.md
- [ ] T82 Gmail: Suchtreffer nur einmal
  - Warum: Die Suche über alle Ordner findet dieselbe Mail unter „Alle Nachrichten“ und unter jedem Label.
  - Fertig, wenn: jede Mail in den Treffern einmal steht (nach Message-ID zusammengefasst).
  - Siehe: docs/BEWERTUNG-2026-12-22.md
- [ ] T83 Gmail: endgültig Gelöschtes bleibt nicht in „Alle Nachrichten“
  - Warum: Löschen in einem Label-Ordner entfernt nur das Label; alte Einstellungs-Mails sammeln sich an.
  - Fertig, wenn: Einstellungs-Mails und Entwürfe auf Handy und Desktop bei Gmail im Papierkorb landen statt in „Alle Nachrichten“.
  - Siehe: docs/BEWERTUNG-2026-12-22.md
- [ ] T84 Gmail: durch die Einrichtung führen
  - Warum: Ohne 2-Stufen-Bestätigung gibt es kein App-Passwort, und nach einer Passwortänderung bei Google ist es ungültig.
  - Fertig, wenn: die Kontoseite beides nennt, zum App-Passwort verlinkt und eine abgelehnte Anmeldung verständlich erklärt.
  - Siehe: docs/BEWERTUNG-2026-12-22.md
- [ ] T79 Meldungen auch im Hintergrund wieder entfernen
  - Warum: `Notifier.sync` läuft nur, wenn die offene App alle Konten fehlerfrei liest.
  - Fertig, wenn: eine am Desktop erledigte Mail ihre Meldung am Handy verliert, ohne dass die App geöffnet wird.
  - [ ] „Abfragen“: `PollWorker` räumt je Konto auf.
  - [ ] „Sofort“: `IdleWatcher` reagiert auch auf entfernte Mails und geänderte Flags.
  - Siehe: docs/BEWERTUNG-2026-12-22.md
- [ ] T87 Passwort-Anbieter an echten Konten prüfen
  - Warum: GMX, WEB.DE, T-Online und IONOS stehen in der Anbieterliste, keiner ist erprobt.
  - Fertig, wenn: die geprüften Einträge in der Liste `tested` tragen.
  - Siehe: docs/BEWERTUNG-2026-12-22.md
- [ ] T88 Server aus der eigenen Domain ermitteln
  - Warum: Wer eine eigene Domain bei IONOS, STRATO oder anderen hat, trägt die Server heute von Hand ein.
  - Fertig, wenn: die Adresse genügt, um IMAP und SMTP vorzuschlagen (Autoconfig, MX).
  - Siehe: docs/BEWERTUNG-2026-12-22.md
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
  - Stand 2026-12-22: braucht T37 nicht und kann vorgezogen werden. Nicht im Spam anbieten; still nur bei gültigem DKIM.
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
  - Siehe: android/docs/LEERER-EINGANG.md

- [ ] T24 Postausgang-Streifen in „Postfächer“
  - Warum: Das Bedienkonzept (A30) zeigt den Postausgang als Streifen nur bei Inhalt; die App hat noch keinen Postausgang (siehe T14).
  - Fertig, wenn: der Streifen mit der Zahl wartender Mails über den Kacheln erscheint, sobald T14 den Postausgang liefert.
- [ ] T25 „Gemerkt“ und „Wartet auf Antwort“ gegen einen echten Server prüfen
  - Warum: Die Kopie bei Diensten, die Gesendetes selbst ablegen (Gmail), wird über die Message-ID gefunden und gesternt; getestet ist nur der Weg mit der eigenen Kopie der App (GreenMail), dort auch ohne Absendersuche (GreenMail kann sie nicht).
  - Fertig, wenn: mit einem Gmail- und einem Fastmail-/IONOS-Konto geprüft ist: Merken, Erledigt nimmt den Stern, „Antwort erwartet“ sternt die gesendete Kopie, die Suche nach Absender findet Mails.

- [~] T27 Gesendete Mails bei Gmail nicht doppelt ablegen
  - Warum: Die App legt nach dem Senden immer selbst eine Kopie in „Gesendet“ ab (`MailModel.send` ruft `MailClient.send` ohne `saveCopy = false` auf). Dienste wie Gmail legen sie auch selbst ab, dort kann die Mail doppelt liegen. Am Quelltext gefunden, noch nicht mit einem echten Konto bestätigt.
  - Fertig, wenn: nach dem Senden über Gmail genau eine Kopie in „Gesendet“ liegt, mit Stern bei „Antwort erwartet“, und andere Dienste ihre Kopie weiter bekommen. Zusammen mit T25 prüfen.
  - Stand 2026-12-22: Teil des Gmail-Vorrangs (T81); der Desktop sucht schon erst nach der Kopie des Dienstes (`desktop/src-tauri/src/mail/send.rs`).
  - Stand 2026-12-22, gebaut: Die App sucht nach dem Senden kurz nach der Kopie des Dienstes und legt nur ohne Treffer selbst eine ab. Getestet gegen GreenMail; offen ist die Probe mit einem echten Gmail-Konto (T81).
- [ ] T16 Release-Schlüssel sichern
  - Warum: Mit einem anderen Schlüssel lässt sich eine installierte App nicht aktualisieren (A29).
  - Fertig, wenn: die Schlüsseldatei und ihre Kennwörter (Ort siehe `android/CLAUDE.md`) an einem zweiten Ort außerhalb des Rechners liegen, etwa im Passwortmanager.

- [ ] T14 Senden ohne Netz, mit Postausgang
  - Warum: Ohne Netz bleibt die Mail als Entwurf liegen und es erscheint ein Fehler. Kontakt-Vorschläge (A49) und Anhänge (A51) sind erledigt; Anhänge beim Weiterleiten sind erledigt (A55).
  - Fertig, wenn: ein Senden im Flugmodus nach der Rückkehr des Netzes hinausgeht und der Postausgang bis dahin sichtbar ist (T24).
  - Stand 2026-12-19: Der Text geht nicht mehr verloren (scheitert das Senden, öffnet sich das Schreiben wieder; liegt lokal, bis der Server ihn hat). Offen: Der Versand hängt weiter an der offenen App; er soll als Hintergrundauftrag (WorkManager) laufen, mit der Wartezeit als Verzögerung und „Rückgängig“ als Abbruch.
- [ ] T13 Ablegen mit den Kategorien des Desktops und den zuletzt benutzten Ordnern
  - Warum: Das Ablegen-Blatt zeigt alle Ordner mit Suche; das UI-Konzept sieht dazu die Kategorien des Desktops und die zuletzt benutzten Ordner vor. „Zu Kontakten“ ist erledigt (A49), die Korrektur „Künftig nebenbei“ ist T48.
  - Fertig, wenn: das Ablegen-Blatt oben die Kategorien aus T37 als Chips und die drei zuletzt benutzten Ordner zeigt; gepflegt werden die Kategorien am Desktop (A54).
- [ ] T11 Minimale App für den Test auf dem Handy
  - Warum: A5 verlangt den Nachweis auf einem echten Gerät samt Akkumessung (A3).
  - Stand: Die Test-App steht (`android/app/`, Verbindung prüfen, Testmail, IDLE im Vordergrunddienst mit Protokoll); auf dem Emulator (Android 16) läuft der Kern über TLS und IDLE. Offen: ein Tag mit IDLE auf einem echten Handy samt Akkustand, danach Ergebnis in `android/docs/ENTSCHEIDUNGEN.md`.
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
  - Fertig, wenn: ein passender Typ gewählt ist (`specialUse` oder `remoteMessaging`), `onTimeout` sauber auf Abfragen zurückfällt und T11 auf einem Handy mit Android 15 oder neuer über mehr als sechs Stunden läuft; Ergebnis in `android/docs/ENTSCHEIDUNGEN.md`.
- [ ] T72 Hinweis auf eine neue Version
  - Warum: Die App wird als APK verteilt und erfährt von Updates nichts, auch nicht von Sicherheitskorrekturen.
  - Fertig, wenn: die Einstellungen eine neuere Version (`android-v*`) nennen und zum Download führen; ohne Nutzerdaten in der Anfrage.
- [ ] T73 Gemeinsame Prüfung mit dem Desktop: Rest
  - Warum: Die CI vergleicht seit 2026-12-19 die kopierten Dateien (`tools/check-shared.sh`) und fährt Lint. Offen: Mensch oder Nebenbei entscheiden Kotlin und Rust je für sich, mit kleinen Abweichungen; die in A5 zugesagten gemeinsamen Beispiele gibt es nicht.
  - Fertig, wenn: eine Datei mit Fällen von beiden Testsuiten gelesen wird (T165).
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

### Desktop

- [~] T119 „Antwort erwartet“, „Wartet auf Antwort“, „Antwort da“
  - Warum: gebaut und gegen den lokalen Testserver geprüft; der Alltag mit echten Diensten fehlt.
  - Fertig, wenn: wie bei Android gegen echte Server geprüft (Gmail und ein IONOS-/Fastmail-Konto, Android-T25): Stern an der gesendeten Kopie auch dort, wo der Dienst selbst ablegt, „ANTWORT DA“ in Im Blick, Ende des Sterns mit der Entscheidung über die Antwort.
- [ ] T120 Bedienkonzept und Doku nachziehen
  - Stand: `desktop/docs/Bedienkonzept.md`, `desktop/docs/Aktionen.md` und `desktop/IDEAS.md` sind am 2026-12-13 nachgezogen; README, Paketbeschreibung und die Bilder Im Blick, Gemerkt und Code-Popup am 2026-12-19. Offen sind `desktop/docs/Aktionen.md` §8 (beschreibt Schalter je Aktion, gebaut ist nur „Löschen erlauben“) und der Kommentar zu den Aktionen in `desktop/dist/app.html`.
  - Fertig, wenn: auch `desktop/docs/accounts.md`, `desktop/docs/outlook.md`, die übrigen Bilder (`desktop/docs/screenshots/make.py`) (`desktop/docs/screenshots/make.py`, Bild des Aufgaben-Boards) dem Stand entsprechen; die Abweichung von Abschnitt 3.3 des gemeinsamen Konzepts (T104) ist im Kit eingetragen.
- [ ] T121 Praxistest Popup und Seitenleiste
  - Warum: Version 0.8.0 ist veröffentlicht; der Praxistest in Popup und Seitenleiste (Tray links und rechts) steht noch aus, dazu der Verweis „Desktop-Vorlage“ in `android/CLAUDE.md`.
  - Fertig, wenn: beide Fensterarten im Alltag geprüft sind.
- [ ] T133 Gemeinsame Einstellungen im Ordner „Maillet“ auf dem Server
  - Warum: Kategorien und Einteilungs-Korrekturen liegen nur in der Einstellungsdatei dieses Rechners; das Handy braucht sie (A53, Android-T37).
  - Fertig, wenn: der Desktop die Einstellungs-Mail im Ordner „Maillet“ liest und schreibt wie Android, die bisherigen Kategorien und Korrekturen beim ersten Start dorthin übernimmt und nie Zugangsdaten darin stehen. Bei Outlook-Konten (Graph) klären, ob der Weg gleich geht.
  - Stand 2026-12-16: gebaut wie Android-A61 (`desktop/src-tauri/src/base/shared.rs`, `desktop/src-tauri/src/app/shared_sync.rs`), Tests grün; Graph-Konten bleiben vorerst außen vor; offen ist die Probe an einem echten Konto.
- [ ] T134 Allen antworten
  - Warum: Antworten geht nur an den Absender. Wie Android-T38 ein Chip „+N“ hinter dem Empfänger, dazu Strg+Umschalt+R. Zielbild und Entscheidungen: `android/docs/zielbild-roadmap.html`, A53, A54.
  - Fertig, wenn: eine Antwort an alle die eigenen Adressen auslässt und beim Testserver bei allen ankommt.
- [ ] T135 Signatur je Konto
  - Warum: Fehlt; sichtbar im Text, über dem Zitat, gespeichert in T133.
  - Fertig, wenn: dieselbe Signatur am Desktop und am Handy steht.
- [ ] T136 Bcc
  - Warum: Der Mail-Kern kennt Bcc, das Schreiben zeigt kein Feld.
  - Fertig, wenn: „Cc · Bcc“ die Felder öffnet und Bcc-Empfänger in keinem Kopf stehen.
- [ ] T137 Mehrere Absenderadressen je Konto (Aliase)
  - Warum: Fehlt; Auswahl unter „Von“, Antworten nehmen die Adresse, an die die Mail ging; gespeichert in T133.
  - Fertig, wenn: eine Mail mit Alias als Absender ankommt und eine Antwort ihn von selbst wählt.
- [ ] T138 Maillet als Mail-Programm für `mailto:`-Links
  - Warum: Links auf Adressen öffnen ein anderes Programm.
  - Fertig, wenn: Maillet sich als Programm für `mailto:` anmelden lässt und ein Link eine neue Mail mit An, Betreff und Text öffnet.
- [ ] T140 Mehrere Mails auswählen und gemeinsam entscheiden
  - Warum: Jede Mail einzeln. Strg-/Umschalt-Klick und Kästchen beim Überfahren, Aktionen in der Kopfzeile der Liste, ein „Rückgängig“ für alle.
  - Fertig, wenn: fünf Mails gemeinsam erledigt und zurückgeholt werden.
- [ ] T141 Suche auf dem Server
  - Warum: Die Suche findet nur geladene Mails.
  - Fertig, wenn: eine ältere Mail über IMAP-SEARCH (bei Outlook über Graph) gefunden und geöffnet wird.
- [ ] T142 Einladungen beantworten
  - Warum: Einladungen erscheinen nur als Anhang. Terminkarte im Lesebereich mit Zusagen, Vielleicht, Absagen; danach erledigt (A54).
  - Fertig, wenn: eine Zusage beim Einladenden ankommt und die Mail mit Rückgängig erledigt ist.
- [ ] T143 Drucken oder als PDF sichern
  - Warum: Fehlt; am Desktop gebraucht für Rechnungen und Belege.
  - Fertig, wenn: die geöffnete Mail mit Kopf und ohne Bedienelemente gedruckt oder als PDF gesichert wird.
- [ ] T144 Einteilung erklären und korrigieren, auf dem Server
  - Warum: Korrekturen gelten nur auf diesem Rechner. Im Lesebereich leise „Nebenbei · Newsletter · Ist wichtig“, im Menü „Künftig nebenbei“, je Absender, gespeichert in T133 (Android-T48).
  - Fertig, wenn: eine Korrektur am Desktop am Handy gilt und umgekehrt.
- [ ] T145 Abbestellen
  - Warum: Wie Android-T49: still nach RFC 8058, sonst per Mail, nur mit Webseite im Browser; Frage nach den übrigen Mails des Absenders.
  - Fertig, wenn: ein Newsletter des Testservers nach einem Klick abgemeldet ist und die übrigen Mails erledigt sind.
- [ ] T146 Spam melden und Absender sperren
  - Warum: Wie Android-T50: verschieben und `$Junk`, Sperrliste in T133, Maillet verschiebt beim Abholen.
  - Fertig, wenn: die nächste Mail eines gesperrten Absenders auf beiden Geräten im Spam liegt.
- [ ] T148 Senden ohne Netz, mit Postausgang
  - Warum: Ohne Netz scheitert das Senden (bisher Teil von I1). Wie Android-T14 und Android-T24: Mail wartet, Kachel „Postausgang“ in Postfächer nur bei Inhalt; scheitert der Server, bleibt sie mit Hinweis im Postausgang (A54).
  - Fertig, wenn: eine ohne Netz gesendete Mail nach der Rückkehr des Netzes hinausgeht.
- [ ] T149 Postzeiten und Ruhe
  - Warum: Wie Android-T51, Zeiten aus T133; am Desktop „Ruhe bis 12:00“ als Zustand in Statusleiste und Tray.
  - Fertig, wenn: zwischen zwei Postzeiten nur durchgelassene Mails erscheinen.
- [ ] T150 Wochenblick am leeren Eingang
  - Warum: Wie Android-T52: diese Woche entschieden, älteste wartende Antwort.
  - Fertig, wenn: beide Zahlen am leeren Eingang stehen.
- [ ] T151 Regeln für Einmal-Codes in den gemeinsamen Einstellungen
  - Warum: Die Regeln liegen nur in `rules.json` dieses Rechners; beim Wechsel des Computers gehen sie verloren. Die Einmal-Codes bleiben nur am Desktop, das Handy reicht die Einträge unverändert weiter (wie die Kategorien).
  - Wie: je Regel ein Eintrag in der Globalen Einstellungsmail (T133, Android-A61), erkannt am Namen wie beim Import (umbenennen = alte entfernt, neue angelegt); Reihenfolge und „eingeschaltet“ teilen. Statt der Tags stehen dort die Kennungen der Postfächer oder „alle Konten“; jeder Rechner übersetzt sie in seine Tags, die lokal bleiben. Postfächer, die ein Rechner nicht hat, bleiben unsichtbar in der Regel erhalten; Regeln für Outlook-Konten (Graph) bleiben lokal.
  - Fertig, wenn: auf einem neuen Rechner nach dem Einrichten der Konten die Regeln da und den richtigen Konten zugeordnet sind, dieselbe Regel auf zwei Rechnern nicht doppelt entsteht und eine Änderung am einen Rechner nach dem nächsten Abgleich am anderen gilt.
- [ ] T157 Übersicht der Tastenkürzel
  - Warum: Die Kürzel stehen nur in Tooltips und im Menü „…“; eine Taste oder Seite, die alle zeigt, fehlt. (Menüs mit Pfeiltasten und sichtbarer Tastaturfokus sind gebaut, 2026-12-19.)
  - Fertig, wenn: eine Taste (zum Beispiel `?`) alle Kürzel zeigt, auch die Einstellungen sie nennen.
- [ ] T159 Sprachreste und Wörter, Rest
  - Warum: Code-Popup, Info-Seite und Update-Dialog folgen der Sprache seit 2026-12-19. Offen: „Löschen (Del)“ neben „Entf“, „Übersicht“ statt „Im Blick“ bei den Aktionen (`set.actions.off_a_mail_stays`), ein englischer Satz bei den Regeln („rule(s) not assigned to any account“), die Navigation heißt auch deutsch „Theme“; ungenutzte Schlüssel (`app.close`, `app.overview`, `mail.newsletter`, `reader.unread`, `toast.task_archived`).
  - Fertig, wenn: diese Stellen angepasst und die ungenutzten Schlüssel entfernt sind.
- [ ] T160 Verständliche Fehlermeldungen
  - Warum: Fehler erscheinen als roher Text aus dem Backend, teils englisch und technisch.
  - Fertig, wenn: die häufigen Fälle (kein Netz, Anmeldung falsch, Zeitüberschreitung, Ordner fehlt) in beiden Sprachen sagen, was los ist und was hilft.
- [ ] T161 Weiter zur nächsten Mail
  - Warum: Nach einer Entscheidung im Lesebereich schließt er; Pfeiltasten wirken dort nicht. (Die übrigen Führungslücken sind gebaut: Einstellungen öffnen am Konto, Hinweis auf ältere Mails mit Link, Rückfrage bei leerem Betreff, Hinweis bei „zu alt für Im Blick“.)
  - Fertig, wenn: nach „Erledigt“ im Lesebereich die nächste Mail der Liste geöffnet wird (einstellbar oder mit Esc zurück) und die Pfeiltasten dort die Mail wechseln.
- [ ] T162 Screenreader
  - Warum: Meldungen haben kein `aria-live`, viele Symbolknöpfe nur `title`, die Reiter keine zugehörige Fläche.
  - Fertig, wenn: Orca Meldungen, Knöpfe und Reiter ansagt.
- [ ] T163 Content-Security-Policy für die App-Fenster
  - Warum: Die Fenster haben keine CSP; ein vergessenes Escaping gäbe Mail-Inhalt Zugriff auf alle Befehle. Die Mail selbst ist abgeschottet, es fehlt die zweite Linie.
  - Fertig, wenn: eine CSP gesetzt ist, alle Fenster damit laufen und das Code-Popup nur die Befehle erreicht, die es braucht.
- [ ] T165 Gemeinsame Testfälle für die Einteilung
  - Warum: Mensch oder Nebenbei entscheiden Rust und Kotlin je für sich, mit kleinen Abweichungen; die zugesagten gemeinsamen Beispiele (Android A5) gibt es nicht.
  - Fertig, wenn: eine Datei mit Fällen von beiden Testsuiten gelesen wird (Android-T73).
- [ ] T166 Verbindung härten
  - Warum: Eine tote Leitung fällt erst nach bis zu fünf Minuten auf (Aufwachen, Netzwechsel), einige Befehle haben kein Zeitlimit, eine große Mail kann den Abgleich eines Kontos immer wieder abbrechen.
  - Fertig, wenn: nach dem Aufwachen sofort geprüft wird, jeder Befehl ein Zeitlimit hat und eine nicht ladbare Mail den Abgleich nicht aufhält.
- [ ] T167 Keine falsche Mail, keine doppelte Kopie
  - Warum: Nach einer Neunummerierung des Postfachs (UIDVALIDITY) könnte eine Aktion die falsche Mail treffen; ein wiederholtes APPEND kann Entwurf oder Kopie doppeln.
  - Fertig, wenn: ein Wechsel der Gültigkeit den Bestand des Kontos neu lädt und Ablegen auf dem Server nicht blind wiederholt wird.
- [ ] T168 Logdatei und Diagnose
  - Warum: Das Protokoll liegt nur im Speicher; nach einem Problem ist nichts mehr da.
  - Fertig, wenn: eine rotierende Logdatei ohne Zugangsdaten und Mailinhalt entsteht und die Einstellungen „Diagnose kopieren“ bieten; `desktop/docs/configuration.md` nennt den Ort.
- [ ] T169 Updates öfter und von Hand prüfen
  - Warum: Geprüft wird nur beim Start; ein Tray-Programm läuft wochenlang.
  - Fertig, wenn: täglich geprüft wird und „Info“ einen Knopf „Nach Updates suchen“ hat.
- [ ] T170 Wartende Sendung beim Beenden
  - Warum: Wer in der Wartezeit beendet, findet die Mail später stumm unter den Entwürfen.
  - Fertig, wenn: Beenden die Sendung abwartet oder beim nächsten Start darauf hinweist.
- [ ] T171 Oberfläche in Module teilen
  - Warum: `app.html` und `index.html` tragen zusammen rund 5300 Zeilen Skript ohne Module, Typprüfung und Tests; Helfer stehen doppelt.
  - Fertig, wenn: das Skript in Modulen unter `desktop/dist/` liegt (weiter ohne Build-Schritt), gemeinsame Helfer einmal vorhanden sind, `// @ts-check` läuft und ein Rauchtest die Hauptwege mit den Demodaten prüft.
- [ ] T172 Schichten trennen
  - Warum: `base` kennt `features`, `features` kennt `app`, der Mail-Kern hält das App-Handle; `desktop/app/mod.rs` trägt 79 Befehle. Das widerspricht `desktop/DEVELOPMENT.md`.
  - Fertig, wenn: Abhängigkeiten nur abwärts zeigen und die Befehle nach Thema in eigenen Dateien liegen.
- [ ] T173 Versionsnummer in `config.json`
  - Warum: Ohne Version verliert ein älteres Maillet neuere Felder stillschweigend.
  - Fertig, wenn: die Datei eine Version trägt und eine neuere nicht überschrieben wird (wie `rules.json`).
- [ ] T174 Signatur und frühere Nachrichten zuklappen
  - Warum: Das Handy klappt Signatur, Zitate und Newsletter-Fuß zu (Android-A58), der Desktop zeigt alles.
  - Fertig, wenn: dieselben Fälle wie am Handy zugeklappt sind und ein Klick sie öffnet.
- [ ] T181 *Weitergeben* › *Als Termin* nach Daylet
  - Fertig, wenn: sich Daylets Blatt *Neuer Termin* mit dem Betreff und dem Verweis auf die Mail öffnet; gespeichert wird dort. Ohne Daylet fehlt der Eintrag.
- [ ] T182 Zeile *Gehört dazu* an der Mail
  - Fertig, wenn: Aufgaben und Termine, die auf die Mail verweisen, darunter stehen und ein Klick hinspringt. Maillet speichert nichts, es fragt Tasqlet und Daylet, und wartet nicht auf sie.
- [ ] T183 Zugesagte Einladung in Daylet eintragen
  - Warum: T142 antwortet dem Einladenden; der Termin gehört danach in den Kalender.
  - Fertig, wenn: die Terminkarte vorher „frei“ oder „überschneidet sich“ zeigt und eine Zusage den Termin in Daylet einträgt, einmal, auch wenn der Kalender-Server ihn schon angelegt hat. Ohne Daylet bleibt es bei der Antwort.
- [ ] T184 *Freie Zeiten einfügen* beim Schreiben, aus Daylet
  - Fertig, wenn: man Tage wählt und die freien Zeiten als Text in der Mail stehen, ohne KI; aus Daylet kommen keine Titel und Orte.
- [ ] T185 Blatt zur Person
  - Fertig, wenn: ein Klick auf einen Absender Adressen, letzte Mails und, mit Daylet, Geburtstag und nächsten gemeinsamen Termin zeigt.
  - Siehe: ../../kit/docs/ZUSAMMENSPIEL.md §5 (W7)
- [ ] Code-Regel aus geöffneter Mail (Entwurf in `.scratch/entwurf-code-regel-aus-mail.md`), offene Teile nach Ansehen und Speichern:
  - Hinweis „Sieht nach einem Anmeldecode aus“ im Lesebereich
  - Umschalter „alle Konten“, Übergabe an den vollen Regeleditor
- [ ] Tray-Menü ausgestalten (heute: Öffnen, Jetzt prüfen, Einstellungen, Info, Beenden):
  - Je Konto ein Untermenü mit Zahl der ungelesenen Mails und den neuesten ungelesenen Mails (Absender – Betreff, höchstens fünf); ein Klick öffnet die Mail im Lesebereich.
  - Ein frischer Code als Eintrag „Code kopieren“ (verschwindet nach Ablauf).
  - Kontofehler als eigene Zeile (z. B. „Anmeldung fehlgeschlagen: Konto“), Klick öffnet die Kontoeinstellungen.
  - Menü wird bei jeder Änderung neu aufgebaut (`state.store.touch()` tut das schon).
- [ ] T175 Desktop: Alltagsprobe des Gebauten
  - Warum: Suche, Merken, Postfächer, Anbieter, Senden, ehrlicher Eingang, Wörter, Warten und die Lücken aus der Prüfung sind gebaut, im Alltag aber nicht abgenommen.
  - Fertig, wenn: jede Probe durchgegangen und Auffälliges als eigene Aufgabe eingetragen ist.
  - [ ] Suche: Suchen mit jedem Filter liefert die passenden Mails, Esc führt zurück (mit Demodaten geprüft, Praxistest offen).
  - [ ] Begriffe und Merken: Ein Tag Alltag ohne `Tasks`-Ordner und ohne Pin; Altbestand aus `Tasks` bleibt sichtbar, bis er erledigt ist; Wörter wie in Android.
  - [ ] Ordnerrollen und Postfächer: Dieselben Konten zeigen am Desktop und in Android dieselben Namen (Gmail, IONOS, Fastmail, Proton Bridge geprüft).
  - [ ] Mail-Dienste aus der Anbieterliste: Je ein Konto bei einem Dienst mit `password` und einem mit `app-password` ist ohne Handeingabe von Servern eingerichtet; IMAP und SMTP werden geprüft.
  - [ ] Senden im Kern: Tests gegen den lokalen SMTP-Testserver laufen; eine Mail geht an ein echtes Postfach und liegt danach in „Gesendet“.
  - [ ] Ehrlicher Eingang: Eine Mail, die zehn Tage unentschieden liegt, steht noch da; ein großer Testeingang ist nach „Ins Archiv“ bis auf die letzten 14 Tage und Gemerktes leer; die Tray-Zahl ist null genau bei „Alles entschieden.“
  - [ ] Wörter: Alle Meldungen einmal ausgelöst und mit der Tabelle in `desktop/docs/Review.md` (M8) verglichen, deutsch und englisch.
  - [ ] Warten und Belohnung: Eine wartende Mail nachhaken und abschließen; den Eingang mit zwanzig Mails bis „Alles entschieden.“ durcharbeiten.
  - [ ] Lücken aus der Vollständigkeitsprüfung: In der Vorschau mit Demodaten gesehen, Tests grün; offen ist der Alltag: eine Mail aus dem Papierkorb zurückholen und mit Rückgängig wieder hinlegen, nach dem Anmelden startet Maillet von selbst (deb und AppImage).

## Ideen
<!-- Entwürfe. Nicht ohne ausdrückliche Freigabe umsetzen. -->

### Android

- I4 Kleinere Wünsche aus der Vollständigkeitsprüfung (2026-12-19)
  - Eingebettete Bilder (`cid:`) im Text statt als Anhang; Zoom in HTML-Mails.
  - Ordner umbenennen und löschen; Konto deaktivieren (Feld vorhanden, Schalter fehlt); Entscheidung zum Altbestand später ändern; Archivordner als Auswahl statt Freitext.
  - Aktualisieren durch Ziehen auch in der Ordneransicht; Kopfzeilen einer Mail ansehen.
- I5 Gmails Kategorien (Werbung, Soziales) für „Nebenbei“ nutzen
  - Gmail teilt schon ein; über die IMAP-Erweiterung `X-GM-RAW` abfragbar.
- I6 Weitere Einträge in der Anbieterliste (freenet, AOL, Vodafone, mail.de, Zoho)
  - Nur Daten, kein neuer Code; die Anmeldeart vorher prüfen.

### Desktop

- I1 Schreiben ausbauen (Android-T14)
  - Erledigt: Anhänge und Vorschläge aus „Gesendet“; CardDAV und Postausgang sind T147 und T148. Offen als Idee: Senden über Outlook/Microsoft Graph (`Mail.Send`, neu anmelden).
- I2 Antworten ausbauen (aus den früheren Ideen B5, B6, B11; die Frage „eigener Editor“ ist mit P7/P8 entschieden)
  - Schnellantworten: Textbausteine mit Platzhaltern, per Kürzel wählbar; ein Baustein kann eine Folgeaktion haben („Bin dran“ merkt, „Erledigt“ archiviert).
  - Delegieren: Mail weiterleiten und im selben Schritt „Warte auf: Name“ merken.
  - Antwortschuld: Mails von Menschen mit Frage oder Bitte ohne meine Antwort als Liste „Ich schulde Antworten“ mit Alter.
- I3 Kleinere Wünsche aus der Vollständigkeitsprüfung (2026-12-19)
  - Ordner umbenennen und löschen, Papierkorb und Spam leeren (das Handy kann Leeren).
  - Bilder aus dem Netz je Absender freigeben; Aktionen an der Benachrichtigung (Erledigt, Merken).
  - Kopfzeilen und Quelltext einer Mail ansehen.
