# FloodMonitor gRPC – Cheatsheet fürs Abgabegespräch

## 1. Was ist gRPC und wie unterscheidet es sich von unserer REST-Schnittstelle?

gRPC lässt einen Client eine entfernte Methode über einen generierten Stub aufrufen. Bei uns ruft Python etwa `ListStations` auf dem Java-Server auf. Der Vertrag definiert den Methodennamen sowie den Typ von Anfrage und Antwort. REST stellt Ressourcen über HTTP-Methoden und Pfade wie `GET /api/v1/stations` bereit. Der REST-Controller kann JSON oder XML liefern. Beide Schnittstellen nutzen denselben FloodMonitor-Service. [gRPC-Grundkonzepte](https://grpc.io/docs/what-is-grpc/core-concepts/) · [REST-Controller](../src/main/java/com/example/floodmonitor/controller/StationController.java)

## 2. Welche Rolle spielt HTTP/2?

Der native gRPC-Transport sendet Protobuf-Nachrichten in einem HTTP/2-Stream. Mehrere unabhängige Aufrufe können sich eine Verbindung teilen. HTTP/2 bietet Flusskontrolle. Am Ende des RPC übermittelt gRPC seinen Status in den Trailern. Im Projekt stellt `grpc-netty-shaded` den Java-Transport bereit. [gRPC über HTTP/2](https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-HTTP2.md) · [Gradle-Konfiguration](../build.gradle)

## 3. Was sind Protocol Buffers und wozu dient die .proto-Datei?

Protocol Buffers beschreiben strukturierte Daten und deren binäre Kodierung. In `flood_monitor.proto` stehen Felder, Typen und Feldnummern sowie Dienst und RPC-Signaturen. Gradle erzeugt daraus Java-Nachrichten, eine Server-Basisklasse und Python-Stubs. Damit verwenden beide Sprachen denselben Vertrag. [Proto3-Sprachleitfaden](https://protobuf.dev/programming-guides/proto3/) · [Projektvertrag](../src/main/proto/flood_monitor.proto)

## 4. Was wird für Java generiert und was schreiben wir selbst?

Generiert werden etwa die Protobuf-Klasse `Station` mit Builder sowie `FloodMonitorServiceGrpc` mit Stubs und `FloodMonitorServiceImplBase`. Handgeschrieben sind `FloodMonitorGrpcService`, die Mapper, die Validierung, die Statuszuordnung und die Fachlogik. Der Dienst erweitert die Basisklasse und implementiert ihre RPC-Methoden. [Generierter gRPC-Java-Code](https://grpc.io/docs/languages/java/generated-code/) · [gRPC-Dienst](../src/main/java/com/example/floodmonitor/grpc/FloodMonitorGrpcService.java)

## 5. Welche vier RPC-Arten gibt es?

| Typ | Nachrichten pro Aufruf | Beispiel |
| --- | --- | --- |
| Unary | Eine Anfrage, eine Antwort | FloodMonitor `GetStation` |
| Server-Streaming | Eine Anfrage, mehrere Antworten | FloodMonitor `SubscribeMeasurements` |
| Client-Streaming | Mehrere Anfragen, eine Antwort | Hypothetischer Upload mehrerer Messungen |
| Bidirektionales Streaming | Beide Seiten können unabhängig mehrere Nachrichten senden | Hypothetischer Dialog mit laufenden Rückmeldungen |

[gRPC-Grundkonzepte zu RPC-Arten](https://grpc.io/docs/what-is-grpc/core-concepts/#service-definition)

## 6. Warum müssen Feldnummern stabil bleiben?

Im binären Format identifiziert die Feldnummer ein Feld. Eine Umnummerierung lässt einen bestehenden Wert für ältere Programme wie ein anderes oder unbekanntes Feld aussehen. Beim Löschen sollten Nummer und Name reserviert werden. Bei der Erweiterung des FloodMonitor blieben die bestehenden Nummern und der RPC `ListStations` gleich. Ein alter Stub kann diesen Aufruf weiterhin verwenden. [Proto3-Feldnummern](https://protobuf.dev/programming-guides/proto3/#assigning) · [Kompatibilitätsnachweis](GRPC-API.md#rückwärtskompatibilität)

## 7. Was unterscheidet ein weggelassenes Feld vom Standardwert?

Bei impliziter Präsenz ist für skalare Standardwerte wie `false` nicht erkennbar, ob sie ausdrücklich gesendet wurden. `optional bool is_active` gibt dem Feld in Proto3 explizite Präsenz. Java prüft mit `hasIsActive()`, ob der Filter existiert. Ohne Feld liefert der Dienst beide Zustände. Explizites `false` liefert nur inaktive Stationen. Nachrichtenfelder wie `Timestamp` und Felder in einem `oneof` haben ebenfalls explizite Präsenz. [Protobuf-Feldpräsenz](https://protobuf.dev/programming-guides/field_presence/)

## 8. Was ist der Unterschied zwischen gRPC- und HTTP-Statuscodes?

HTTP meldet das Ergebnis seiner Anfrage beispielsweise mit `404`. Beim nativen gRPC kann die HTTP-Antwort `200` tragen, obwohl der RPC am Ende `NOT_FOUND` meldet. Der Stub liest den gRPC-Status, und der Python-Client zeigt ihn als `RpcError` an. [gRPC-Statuscodes](https://grpc.io/docs/guides/status-codes/) · [gRPC über HTTP/2](https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-HTTP2.md) · [HTTP-Statuscodes](https://www.rfc-editor.org/rfc/rfc9110.html#name-status-codes)

## 9. Was sind Deadline und Abbruch?

Eine Deadline begrenzt, wie lange der Client auf den RPC wartet. Im Projekt sind es fünf Sekunden pro Unary-Aufruf und standardmäßig 60 Sekunden für ein Abo. Läuft die Frist ab, erhält der Client `DEADLINE_EXCEEDED`. Strg+C bricht das Abo aktiv ab. Der Server räumt in beiden Fällen Listener und Puffer des betroffenen Abos auf. Andere Abos und der Simulator laufen weiter. [gRPC-Deadlines](https://grpc.io/docs/guides/deadlines/) · [gRPC-Abbruch](https://grpc.io/docs/guides/cancellation/)

## 10. Was sind Channel, Stub und Server-Interceptor?

Ein Channel verwaltet die Verbindung zum gRPC-Ziel und wird innerhalb einer Sitzung wiederverwendet. Der Stub stellt die typisierten RPC-Methoden auf einem Channel bereit. Ein Server-Interceptor kann Aufrufe für gemeinsame Aufgaben wie Logging, Authentifizierung oder Metadaten abfangen. Im FloodMonitor übernimmt die gemeinsame Hilfsklasse `GrpcErrors` die Fehlerzuordnung der Handler. [gRPC-Grundkonzepte](https://grpc.io/docs/what-is-grpc/core-concepts/) · [gRPC-Interceptoren](https://grpc.io/docs/guides/interceptors/) · [Fehlerzuordnung](../src/main/java/com/example/floodmonitor/grpc/GrpcErrors.java)

## 11. Weshalb wird natives gRPC nicht wie REST aus Browser-JavaScript aufgerufen?

Browser-APIs stellen JavaScript die Kontrolle über HTTP/2-Frames und die gRPC-Status-Trailer nicht in der erforderlichen Form bereit. Der FloodMonitor-Webclient ruft deshalb weiterhin die REST-Endpunkte auf. gRPC-Web ist eine mögliche Umsetzung mit Browser-Stub und Übersetzung am Proxy. [gRPC-Web-Protokoll](https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-WEB.md) · [Webclient](../src/main/resources/static/index.html)

## 12. Was muss sich bei einem neuen RPC ändern?

Zuerst werden der RPC sowie seine Anfrage- und Antworttypen in `flood_monitor.proto` ergänzt. Der nächste Gradle-Build erzeugt daraus Java- und Python-Code. Anschließend wird die Methode im Java-Dienst implementiert. Fachoperationen gehen in die Serviceschicht und bei Bedarf werden Mapper sowie Statusbehandlung ergänzt. Der Python-Client bekommt einen passenden Befehl und ein Test ruft die Methode über den generierten Stub auf. [gRPC-Java-Tutorial](https://grpc.io/docs/languages/java/basics/) · [Gradle-Konfiguration](../build.gradle)

## 13. Ist gRPC immer schneller oder geeigneter als REST?

Das hängt vom Arbeitsprofil ab. Für FloodMonitor passt REST gut zum vorhandenen Browser-Client und zu gelegentlichen Stationsabfragen. Für laufende Messungen passt das gRPC-Abo, weil ein offener Aufruf jede neue Messung liefert und wiederholte Abfragen entfallen. Binäres Protobuf kann die übertragenen Daten verkleinern. Die tatsächliche Laufzeit hängt unter anderem von der Nachrichtengröße, der Serialisierung, der Zahl gleichzeitiger Clients, wiederverwendeten Verbindungen und der Netzwerklatenz ab.

Für einen fairen Vergleich würde ich denselben Datenbestand und dieselben fachlichen Filter verwenden. Datenmenge, Verbindungsaufbau, TLS, Kompression, Aufwärmphase und Parallelität müssten festgelegt werden. Einzelaufrufe und laufende Updates wären getrennte Szenarien. Geeignete Messgrößen sind p50- und p95-Latenz, Durchsatz, Bytes pro Messung und CPU-Last. Dieses Projekt enthält Funktionsnachweise, aber keinen gemessenen Geschwindigkeitsvergleich. [gRPC-Benchmarking](https://grpc.io/docs/guides/benchmarking/) · [gRPC-Performance-Empfehlungen](https://grpc.io/docs/guides/performance/)

## Kurze Demo fürs Abgabegespräch

1. `clean build` für automatische Java- und Python-Generierung zeigen.
2. `stations --river Donau` und `latest 1` ausführen. Bei `station missing` den gRPC-Status erklären.
3. `subscribe 1` starten und mit Strg+C abbrechen. Danach `station 1` in derselben Shell aufrufen.
4. Den alten Stub gegen den neuen Server zeigen und an der `.proto`-Datei erklären, welche Teile des Vertrags stabil blieben. [Ausführbare Beispiele](GRPC-API.md)
