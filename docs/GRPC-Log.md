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
