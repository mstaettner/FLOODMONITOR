# gRPC-Implementierungslog

## Erster Meilenstein

1. **Vertrag definiert.** `src/main/proto/flood_monitor.proto` beschreibt `ListStations` im Paket `floodmonitor.v1`. Für die Filter verwenden wir optionale Felder, damit etwa `false` von einem weggelassenen Aktivitätsfilter unterscheidbar ist.
2. **Codegenerierung eingerichtet.** Gradle erzeugt Java-Nachrichten und gRPC-Stubs automatisch. Der Python-Client erzeugt seinen Stub aus derselben Datei mit `grpcio-tools`. Generierte Dateien werden nicht eingecheckt.
3. **Server angeschlossen.** Der gRPC-Dienst delegiert die Abfrage an den vorhandenen `SimulationService`. Der Mapper übersetzt Stationsdaten in Protobuf-Nachrichten. Die gemeinsame Statuszuordnung meldet ungültige Filter als `INVALID_ARGUMENT`. Spring verwaltet den Netty-Server für den lokalen gRPC-Endpunkt.
4. **Python-Client ergänzt.** Der Client ruft den Server über den generierten synchronen Stub auf. Er meldet gRPC-Fehler, setzt eine Deadline und schließt den Channel beim Verlassen.
5. **Integrationstests ergänzt.** Ein generierter Java-Stub prüft alle Stationen, explizit inaktive Stationen und einen ungültigen Enum-Wert über einen In-Process-Server.

## Probleme bei der Umsetzung

- Beim ersten Python-Start führte eine überzählige schließende Klammer zu einem Syntaxfehler. Nach der Korrektur startete der generierte Client.
- Auf dem Branch war bereits die Löschung von `.idea/modules.xml` vorgemerkt. Die gRPC-Commits enthalten ausschließlich die für diesen Meilenstein bearbeiteten Dateien.

## Prüfung

Gradle hat mit JDK 21 den Protobuf-Code erzeugt und die bestehenden Tests sowie die gRPC-Integrationstests erfolgreich ausgeführt. Beim separaten Test des laufenden Netty-Servers auf Port 19090 lieferte der Python-Client:

```text
1   Station Vienna     Donau     active=True
2   Station Linz       Donau     active=True
3   Station Salzburg   Salzach   active=True
```

Der Aufruf mit `--river Donau` lieferte Wien und Linz.

- Die Git-Diff-Prüfung meldete überzählige Leerzeilen am Dateiende. Sie wurden vor dem Commit entfernt.

## AI-Prompt

> Erstelle die Commits und pushe auch gleich auf den Branch gRPC

Ergänzt durch den mitgeschickten Einführungstext der Übung und den vorher besprochenen ersten Aufruf `ListStations`.

## Links

- [Arbeitsbranch auf GitHub](https://github.com/mstaettner/FLOODMONITOR/tree/gRPC)
- [gRPC für Java](https://grpc.io/docs/languages/java/basics/)
- [gRPC Python Quickstart](https://grpc.io/docs/languages/python/quickstart/)

## Abgleich mit der Aufgabenstellung

1. **Vertrag erweitert.** Zu `ListStations` kamen Stationsdetails, letzte Messung, Messhistorie, aktuelle Warnungen und serverseitiges Streaming. Die Feldnummern und der Name des bestehenden Aufrufs sind gleich geblieben.
2. **Messungen abgebildet.** Der Mapper übernimmt Stations-ID, alle Messwerte, Zeitstempel in UTC mit Nanosekunden und die beiden fachlichen Enums. Die vorhandenen Domänenklassen bleiben die Datenbasis.
3. **Simulation angebunden.** Der vorhandene Simulator veröffentlicht eine Messung nach dem Speichern an die bereits registrierten Abonnenten. Der begrenzte Puffer berücksichtigt die Bereitschaft des Clients. Abbruch und Deadline entfernen das Abo. Gleichzeitige Zugriffe auf Messhistorien verwenden threadsichere Listen.
4. **Warnungen gefiltert.** Die bestehende serverseitige Warnberechnung bleibt maßgeblich. Als aktuelle gRPC-Warnung zählt eine frische, gültige Messung mit `WARNING` oder `CRITICAL`. Die vorhandene Frühwarnregel kann ab der Warnschwelle bei mehr als 15 cm Anstieg pro Intervall oder mehr als 10 mm/h Regen `CRITICAL` ergeben.
5. **Python-Generierung automatisiert.** Der erste Stand benötigte einen separaten manuellen Aufruf zur Stub-Erzeugung. Jetzt baut Gradle die Java- und Python-Stubs gemeinsam. Die Python-Startbeispiele verwenden `-P`, damit alte generierte Dateien im Clientordner auch bei bestehenden Arbeitskopien keine Vorrangstellung haben.
6. **Client und Tests erweitert.** Der synchrone Stub bedient die Unary-RPCs. Der asynchrone Stub verarbeitet das Live-Abo. In-Process-Tests decken zusätzlich Zeitstempel und Enums, Historienfilter, Limits, aktuelle Warnungen und das Ende eines gekündigten Abos ab.

## Laufender Test auf Port 19090

Der Python-Client hat alle sechs RPCs gegen den laufenden Java-Server aufgerufen. In diesem Lauf gab es bei `ListAlerts` keine aktuelle Warnung. Ein separater Integrationstest enthält eine aktive Warnung und einen veralteten kritischen Messwert. Beim Live-Test wurde für Station 1 unter anderem Folgendes ausgegeben:

```text
1 2026-12-13T22:14:10.616684300Z | water=243.04 cm | flow=18.94 m³/s | rain=8.8 mm/h
1 2026-12-13T22:14:10.865249600Z | water=246.4 cm | flow=19.34 m³/s | rain=4.2 mm/h
gRPC DEADLINE_EXCEEDED: Stream removed (Deadline Exceeded)
```

Nach Ablauf der Stream-Deadline war der Unary-Aufruf für Station 1 weiterhin erfolgreich.

## Unterschied zur REST-Übung

REST liefert Ressourcendarstellungen als JSON oder XML. Bei gRPC beschreibt die `.proto`-Datei aufrufbare Methoden und ihr Nachrichtenformat. Die generierten Stubs übertragen binäre Protobuf-Nachrichten über HTTP/2. Der Live-Stream hält einen einzigen RPC offen und sendet weitere Messwerte bei ihrer Entstehung. Beim REST-Abruf neuer Messungen wären wiederholte Einzelabfragen nötig.

## Prüfung von Punkt 2 – Messsimulation

- Der bestehende Simulator startet mit den Stationen Wien, Linz und Salzburg. Der eine Spring-Zeitplan läuft standardmäßig alle 10.000 ms. Mit `SIMULATION_INTERVAL` lässt sich der Abstand ändern.
- Bei aktiven Stationen mit Status `ONLINE` geht der vorherige Pegel in die nächste Messung ein. Ab mehr als 3 mm/h Regen steigt der Pegel im Modell um 0,8 cm je mm/h. Bei weniger Regen schwankt er leicht. Der modellierte Abfluss ist `5 × Pegel_in_Metern^1,5`. Der Pegel ist mindestens null. Der Simulator verringert den vorherigen Batteriestand um 0,2 Prozentpunkte und begrenzt ihn auf 0 bis 100 Prozent. Inaktive Stationen und Stationen, deren letzte Messung `OFFLINE` oder `MAINTENANCE` meldet, erzeugen bis zur Wiederaufnahme des Betriebs keine weiteren Messungen.
- Jede generierte Messung wird gespeichert und danach an die bereits registrierten Abonnenten veröffentlicht. Das Öffnen eines Abos startet keinen zusätzlichen Simulationslauf. Gleichzeitige Simulationsaufrufe laufen nacheinander. Messhistorien und Abonnentenlisten unterstützen gleichzeitige Leser.
- Bei der Prüfung fiel auf, dass zwei gleichzeitige REST-Registrierungen eine ID aus demselben Stationszähler ableiten konnten. Die automatische ID-Vergabe und das Speichern erfolgen jetzt im selben synchronisierten Repository-Aufruf. Bereits vergebene IDs werden bei der Auswahl übersprungen und doppelte explizite IDs abgelehnt.
- Der Gradle-Build lief mit 37 erfolgreichen Tests. Dazu gehören die Messwertgrenzen, das Überspringen inaktiver und abgeschalteter Stationen, konkurrierende Stationsregistrierungen und zwei gRPC-Abos mit derselben gespeicherten Messung. Beim laufenden Java-Server mit 250 ms Messintervall empfingen zwei getrennte Python-Channels dieselben drei neuen Messungen für Station 1.

## Prüfung von Punkt 3 – Warnstufen

- REST und gRPC behandelten alte Messungen unterschiedlich. Stationsfilter und aktuelle Warnmeldungen verwenden jetzt dieselbe Prüfung gegen die serverseitige UTC-Zeit. Der Grenzwert ist standardmäßig 60 Sekunden einschließlich des Grenzzeitpunkts. Eine ältere oder zukünftige Messung führt ebenso zu `UNKNOWN` wie ein ungültiger Pegel, fehlender Status oder eine inaktive bzw. abgeschaltete Station.
- Übernommene Messungen erhalten ihre Warnstufe vor dem Speichern auf dem Server. Das gilt jetzt für alle mitgelieferten Messungen in zeitlicher Reihenfolge.
- Die bestehende Frühwarnregel bleibt erhalten. Ab der Warnschwelle reicht ein Anstieg von mehr als 15 cm seit der vorherigen Messung oder Regen von mehr als 10 mm/h. In beiden Fällen muss eine vorherige Messung vorliegen. Die Tests decken die Werte exakt an und knapp über beiden Grenzen ab. Sie prüfen ebenfalls beide Pegelschwellen, `UNKNOWN`, die Zeitgrenze mit einer festen Uhr und den Erhalt historischer Warnstufen.
- Der Gradle-Build lief mit 49 erfolgreichen Tests.
- Im laufenden Server mit einem konfigurierten Höchstalter von einer Sekunde lieferten REST und gRPC nach Ablauf der Frist dieselben drei Stationen mit aktueller Warnstufe UNKNOWN.

## Prüfung von Punkt 5 – gRPC-Statuscodes und Aufruflebenszyklus

- Bei der Prüfung fiel auf, dass die generische Behandlung von `IllegalArgumentException` auch Meldungen aus unerwarteten internen Fehlern an Clients weiterreichen konnte. Nur explizit markierte Fehler der Anfragevalidierung werden jetzt als `INVALID_ARGUMENT` mit einer Erklärung weitergegeben. Interne Fehler liefern `INTERNAL` mit einer allgemeinen Meldung.
- Beim Streaming werden Mapping- und Sendefehler zusammen mit der Aufräumlogik behandelt. Ein volles Abo versucht zunächst, den Puffer zu leeren, falls der Transport gerade wieder bereit geworden ist. Ist der Puffer weiterhin voll, endet es einmalig mit `RESOURCE_EXHAUSTED`.
- Tests mit einem kontrolliert gebremsten Observer prüfen die 32 ausstehenden Nachrichten, den Abschluss bei der 33. Messung, die Reihenfolge beim erneuten Senden und das Verwerfen des Puffers beim Abbruch. In-Process-Integrationstests prüfen ungültige Stream-Anfragen vor der Registrierung, `DEADLINE_EXCEEDED` beim verzögerten Einzelaufruf, den Listener-Abbau bei Deadline und Abbruch sowie `UNAVAILABLE` und die neutrale `INTERNAL`-Beschreibung.
- Der Gradle-Build lief mit 58 erfolgreichen Tests.

## Prüfung von Punkt 6 – Python-Client

- Einzeln aufgerufene Befehle blieben verfügbar. Für mehrere Abfragen verwendet der neue Befehl `shell` einen blockierenden Kanal und bei Bedarf einen asynchronen Kanal. Die generierten Stubs werden dabei je Kanal einmal erstellt. Die Sitzung schließt beim Verlassen beide Kanäle vor dem Schließen des Event-Loops.
- Der Client zeigt bei Stationsdetails jetzt auch die Koordinaten und Pegelschwellen. Messzeilen enthalten ID, UTC-Zeitstempel, Wasserstand, Abfluss, Niederschlag, Temperatur, Batteriestand, technischen Status und Warnstufe. Bei einer nicht erreichbaren Gegenstelle nennt die Fehlermeldung Serverstart und Zieladresse.
- Vier Python-Regressionstests laufen jetzt über Gradle. Sie prüfen Kanal-Wiederverwendung und Schließen, die Felder des Historienfilters, das Weiterlaufen der Sitzung nach Strg+C und die Weitergabe eines Abbruchs an den RPC.
- Am laufenden Java-Server hat eine einzige Shell-Sitzung alle sechs Befehle ausgeführt. Ein erster Live-Stream lieferte Messungen und wurde durch ein ausgelöstes Tastaturinterrupt-Signal abgebrochen. Der nächste Stationsabruf funktionierte. Ein zweites Abo lieferte weitere Messungen und endete bei seiner konfigurierten Deadline. Danach war ein weiterer Einzelaufruf erfolgreich. Der Aufruf einer unbekannten Station zeigte `NOT_FOUND`.
- Die Browser-Erklärung in der README beschreibt die bestehende REST-Anbindung und verweist auf die offizielle gRPC-Web-Dokumentation.

## Prüfung von Punkt 7 – Architektur

- Messhistorien wurden bisher direkt im Service aus den Stationsobjekten gelesen und erweitert. Lesen und Speichern der Messungen laufen jetzt über das gemeinsame `StationRepository`. Der bestehende Datenbestand bleibt die einzige Quelle für beide Schnittstellen.
- Die Auswahl von Live-Messungen nach Stations-ID und Warnstufe liegt jetzt im `SimulationService`. `MeasurementSubscription` kümmert sich um Protobuf-Übertragung, Puffer, Abbruch und Freigabe des Abos. Mapping und Fehlerzuordnung bleiben eigene Komponenten.
- Der Test `SharedTransportIntegrationTest` startet REST und gRPC im selben Spring-Kontext. Eine per REST angelegte Station wird per generiertem gRPC-Stub gelesen. Beide Schnittstellen liefern für die anschließend im gemeinsamen Repository gespeicherte Messung denselben Pegel, Zeitstempel und Warnzustand.
- Gradle-Build erfolgreich mit 59 Java- und vier Python-Tests. Die Zuordnung der Klassen zu ihren Verantwortungen steht in der README.

## Prüfung von Punkt 8 – Pflichtfälle der automatisierten Tests

Die gRPC-Integrationstests verwenden generierte Java-Stubs und überwiegend einen In-Process-Server mit zugehörigem Channel. Die Tests setzen feste Historien und Zeitstempel. Der Simulator wird für Streaming-Tests manuell ausgelöst. Die Aktualitätsgrenze der Warnstufe wird in `WarningCalculationTest` mit einer festen Uhr geprüft.

| Nr. | Pflichtfall | Automatisierter Nachweis |
| --- | --- | --- |
| 1 | Alle Stationen abrufen | `FloodMonitorGrpcServiceTest.listsAllStationsWithLocation` |
| 2 | Bekannte Station abrufen | `FloodMonitorMeasurementsTest.retrievesExistingStationAndRejectsUnknownId` |
| 3 | Unbekannte Station liefert `NOT_FOUND` | `FloodMonitorMeasurementsTest.retrievesExistingStationAndRejectsUnknownId` |
| 4 | Neueste gespeicherte Messung abrufen | `FloodMonitorMeasurementsTest.mapsLatestMeasurementWithTimestampAndEnums` |
| 5 | Zeitraum filtern | `FloodMonitorMeasurementsTest.filtersInclusivePeriodWithMeasurementsOnBothSides` |
| 6 | `from > to` zurückweisen | `FloodMonitorMeasurementsTest.rejectsReversedPeriod` |
| 7 | Weggelassenes `isActive` von `false` unterscheiden | Die Tests `listsAllStationsWithLocation` und `explicitFalseSelectsOnlyInactiveStations` verwenden dieselbe aktive und inaktive Stationsauswahl. |
| 8 | `NORMAL`, `WARNING` und `CRITICAL` an den Pegelschwellen | `FloodMonitorMeasurementsTest.returnsTheServerCalculatedLevelAtThresholds` und `WarningCalculationTest` |
| 9 | Standardlimit anwenden und ungültige Limits ablehnen | `FloodMonitorMeasurementsTest.defaultsToOneHundredMeasurements` und `rejectsLimitsOutsideTheAllowedRange` |
| 10 | Leere Liste ohne passende Messungen | `FloodMonitorMeasurementsTest.returnsAnEmptyListWhenNoMeasurementMatchesBothFilters` |
| 11 | Mehrere neue Messungen per Stream empfangen | `FloodMonitorMeasurementsTest.streamsOnlyNewMatchingMeasurementsAndAllowsCancellation` |
| 12 | Andere Station oder Warnstufe ausschließen | `FloodMonitorMeasurementsTest.streamExcludesOtherStationsAndWrongWarningsWithControlledSamples` |
| 13 | Abo nach Client-Abbruch entfernen | `GrpcLifecycleTest.cancellationRemovesTheStreamListenerWhileServerStaysAvailable` |
| 14 | `DEADLINE_EXCEEDED` bei verzögertem Aufruf beobachten | `GrpcLifecycleTest.deadlineOnDelayedUnaryCallIsReportedByGrpc` |
| 15 | Zeitstempel und Enums beim Mapping erhalten | `FloodMonitorMeasurementsTest.mapsLatestMeasurementWithTimestampAndEnums` mit mehreren Status- und Warnstufenwerten und Nanosekunden |

Der frühere Historientest ersetzte seine Testhistorie beim Anlegen des zweiten Messwerts. Er verwendet jetzt eine gemeinsame feste Historie und prüft beide Zeitgrenzen unabhängig vom Limit. Der Gradle-Build lief mit 72 Java- und vier Python-Tests.

## Abgabecheck

Ein frischer Checkout von `95c08bb` hat mit JDK 21 und Python 3.14 `gradlew.bat clean build` erfolgreich ausgeführt. Gradle hat die Java- und Python-Stubs neu erzeugt. Alle 72 Java- und vier Python-Tests waren erfolgreich. Die Zuordnung zu den 15 Pflicht-Tests steht oben.

Der Kompatibilitätstest erzeugte einen Python-Stub ausschließlich aus `flood_monitor.proto` des alten Commits `5358a22`. Dieser Stub kannte nur `ListStations`. Gegen den aktuellen Java-Server erhielt er alle drei Stationen und bei `river=Donau` die beiden erwarteten Stationen. Der aktuelle Descriptor listete fünf Unary-RPCs und den Server-Stream. [Reproduktion und Konsolenausgabe](GRPC-API.md#rückwärtskompatibilität)

Die [API-Referenz](GRPC-API.md) dokumentiert Filter, Datentypen, Statuscodes und Inspektionsbefehle. Das [Cheatsheet](GRPC-Cheatsheet.md) beantwortet alle 13 Fragen mit Quellen und enthält einen Ablauf für das Abgabegespräch. Die [Promptdokumentation](GRPC-Prompts.md) ordnet die Eingaben den Umsetzungsschritten zu.

### Reflexion

Am meisten Nacharbeit verursachten die unterschiedlichen Anforderungen von gespeicherten und aktuellen Warnstufen, die Unterscheidung zwischen weggelassenem `is_active` und explizitem `false` sowie der Stream-Abschluss bei Abbruch und Rückstau. Eine feste Testuhr, getrennte Tests für Filtergrenzen und kontrollierte Stream-Tests machen die jeweiligen Zustände reproduzierbar. Die Prüfung mit einem alten Stub kontrolliert die Kompatibilität auf der Verbindungsebene.

## Erneute Prüfung der vollständigen Aufgabe

Der frische Checkout von `f16d789` hat Java- und Python-Stubs neu erzeugt und die bisherigen 72 Java- und vier Python-Tests bestanden. Bei der zusätzlichen Prüfung der gemeinsamen REST/gRPC-Datenbasis wurde ein Grenzfall sichtbar. REST akzeptierte eine Station ohne Name, Fluss und Standort mit HTTP 201. Solche fehlenden Textfelder können das Protobuf-Mapping bei einer Stationsabfrage abbrechen.

Der gemeinsame Service weist unvollständige Stationsdaten jetzt vor dem Speichern zurück. Der ergänzte Integrationstest beobachtete vor der Korrektur HTTP 201. Nach der Korrektur prüft er HTTP 400, die Abwesenheit des Datensatzes im Repository sowie erfolgreiche gRPC-Listenaufrufe mit und ohne Flussfilter. Der vollständige Gradle-Build lief danach mit 73 Java- und vier Python-Tests.
