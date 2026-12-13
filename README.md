# Flood Monitor REST API – Starter Project

## gRPC-Erweiterung

Der gRPC-Server verwendet die vorhandenen Stationen, den Simulator und die Warnberechnung. REST bleibt parallel verfügbar. Der Python-Client ruft den gRPC-Server direkt über HTTP/2 auf.

### Architektur

| Verantwortung | Code im Projekt |
| --- | --- |
| Domänenmodell | `model` enthält `Station`, `Location`, `Measurement`, `StationStatus`, `WarningLevel` und weitere fachliche Datentypen. |
| Speicherung | `StationRepository` verwaltet die Stationen und den Zugriff auf deren Messhistorien im Arbeitsspeicher. |
| Fachlogik | `SimulationService` erzeugt Messungen, berechnet Warnstufen, filtert Abfragen und wählt passende Live-Messungen für Abos aus. `MeasurementFeed` verteilt neue Messungen. |
| gRPC-Vertrag | `src/main/proto/flood_monitor.proto` definiert RPCs und Nachrichten. Gradle erzeugt daraus Java- und Python-Code. |
| Mapping | `StationMapper` und `MeasurementMapper` übersetzen zwischen Fachobjekten und Protobuf, einschließlich Enums und UTC-Zeitstempeln. |
| gRPC-Implementierung | `FloodMonitorGrpcService` validiert Anfragen und ruft die Fachlogik auf. `MeasurementSubscription` verwaltet den Stream, seinen Puffer und die Aufräumlogik. |
| Fehlerbehandlung | `GrpcErrors` bildet Ausnahmen auf gRPC-Statuscodes ab. Der REST-Controller verwendet den HTTP-Fehlerhandler. |
| Client | `client/flood_monitor.py` verarbeitet Befehle, benutzt die generierten Stubs und zeigt Ergebnisse an. |

Der REST-Controller und der gRPC-Dienst verwenden dieselbe Spring-Instanz des `SimulationService` und dasselbe `StationRepository`. Eine per REST angelegte Station ist deshalb sofort über gRPC sichtbar. Beide Schnittstellen lesen dieselben Messwerte und verwenden dieselbe Warnberechnung. Beispielsweise liefert das REST-Warnungs-Endpoint auch aktuelle Zustände wie `NORMAL` oder `UNKNOWN`, während `ListAlerts` im gRPC-Vertrag aktuelle Warnungen mit `WARNING` oder `CRITICAL` liefert.

### Bauen und starten

Voraussetzungen sind JDK 17 oder 21 und Python ab 3.11. Gradle erzeugt die Java- und Python-Stubs aus `src/main/proto/flood_monitor.proto` und richtet die Python-Umgebung unter `build/` automatisch ein. Mit `-PpythonExecutable=PFAD` kannst du den verwendeten Python-Interpreter wählen.

Starte in einem PowerShell-Terminal den Server:

```powershell
.\gradlew.bat clean build
.\gradlew.bat bootRun
```

Der lokale gRPC-Endpunkt ist standardmäßig `127.0.0.1:9090`. Setze bei Bedarf `GRPC_HOST` und `GRPC_PORT` vor dem Start. Die lokale Beispielverbindung verwendet kein TLS.

Führe in einem zweiten PowerShell-Terminal die gewünschten Aufrufe aus:

```powershell
$env:PYTHONPATH = Join-Path (Get-Location) 'build/generated/python'
$python = '.\build\grpc-python-venv\Scripts\python.exe'
& $python -P client/flood_monitor.py stations --river Donau --active
& $python -P client/flood_monitor.py station 1
& $python -P client/flood_monitor.py latest 1
& $python -P client/flood_monitor.py history 1 --limit 10
& $python -P client/flood_monitor.py alerts
& $python -P client/flood_monitor.py subscribe 1 --stream-timeout 60
```

Unter Linux und macOS lauten die entsprechenden Pfade `./gradlew` und `./build/grpc-python-venv/bin/python`. Setze dort `PYTHONPATH` mit `export PYTHONPATH="$PWD/build/generated/python"`.

`--target HOST:PORT` stellt die Clientadresse um. `--no-active` filtert nach inaktiven Stationen. Ohne Aktivitätsoption werden beide Zustände berücksichtigt. `--warning-level` nimmt `normal`, `warning`, `critical` oder `unknown` an. `history` akzeptiert zusätzlich `--from` und `--to` als ISO-8601-Zeitangaben mit Zeitzone. Der Zeitraum ist einschließlich beider Grenzen. Das Standardlimit beträgt 100, erlaubt sind 1 bis 1000.

### Mehrere Befehle in einer Sitzung

Starte mit denselben Pfaden aus dem Beispiel den interaktiven Client:

```powershell
& $python -P client/flood_monitor.py shell
```

Danach kannst du am Prompt mehrere Befehle hintereinander eingeben:

```text
floodmonitor> stations --river Donau
floodmonitor> latest 1
floodmonitor> history 1 --from 2026-12-01T00:00:00Z --limit 3
floodmonitor> subscribe 1 --stream-timeout 60
```

Die Sitzung verwendet einen blockierenden Kanal für alle Einzelaufrufe und bei Bedarf einen zweiten, asynchronen Kanal für Live-Abos. Strg+C beendet das aktive Abo und führt zurück zum Prompt. Mit `exit` beendest du die Sitzung und schließt beide Kanäle. Fehlermeldungen zeigen den gRPC-Status an. Bei `UNAVAILABLE` weist der Client zusätzlich auf Serverstart und Zieladresse hin.

### Warnstufen und Aktualität

| Messung | Serverseitige Warnstufe |
| --- | --- |
| Pegel unter der Warnschwelle | `NORMAL` |
| Pegel ab der Warnschwelle und unter der kritischen Schwelle | `WARNING` |
| Pegel ab der kritischen Schwelle | `CRITICAL` |
| Keine aktuelle, gültige Messung für die Station | `UNKNOWN` |

Die Frühwarnregel kann bereits ab der Warnschwelle `CRITICAL` auslösen. Dazu muss eine vorherige Messung vorliegen und entweder der Pegel seit dieser Messung um **mehr als 15 cm** gestiegen sein oder der Niederschlag **mehr als 10 mm/h** betragen. Genau 15 cm und genau 10 mm/h lösen für sich keine Hochstufung aus.

Der Server bewertet die neueste Messung als aktuell, wenn ihr UTC-Zeitstempel zwischen der Abfragezeit minus `MEASUREMENT_MAX_AGE_SECONDS` und der Abfragezeit liegt, einschließlich beider Grenzen. Der Standard sind 60 Sekunden. Fehlende Messungen, zukünftige Zeitstempel, ungültige Pegel und Messungen ohne gültigen Stationsstatus führen zu `UNKNOWN`. Inaktive und als `OFFLINE` gemeldete Stationen haben ebenfalls die aktuelle Warnstufe `UNKNOWN`.

`ListStations` nutzt diese aktuelle Warnstufe für den Warnstufenfilter. `ListAlerts` liefert nur aktuelle Warnungen mit `WARNING` oder `CRITICAL`. Beim Abruf historischer oder zuletzt gespeicherter Messungen bleibt die bei der Speicherung ermittelte Warnstufe erhalten. Die Clients können nach Warnstufen filtern. Die Berechnung findet vollständig auf dem Server statt.

`SIMULATION_INTERVAL` setzt den Messabstand in Millisekunden.

Unary-Aufrufe haben eine Deadline von fünf Sekunden. Der Live-Stream liefert neue Messungen der gewählten Station ohne Wiederholung der Historie. Strg+C oder das Erreichen der Stream-Deadline beendet das jeweilige Abo. Die Simulation läuft weiter. Pro Abo werden höchstens 32 ausstehende Nachrichten gepuffert. Läuft der Puffer voll, endet das Abo mit `RESOURCE_EXHAUSTED`.

Die Protobuf-Nachrichten verwenden UTC-Zeitstempel sowie getrennte Enums für Stationsstatus und Warnstufe. Bei der Warnstufe bedeutet `UNKNOWN`, dass keine aktuelle gültige Messung vorliegt. `UNSPECIFIED` steht für ein im Protokoll nicht geliefertes Feld.

### gRPC-Statuscodes

| Status | Wann er beim FloodMonitor auftritt |
| --- | --- |
| `OK` | Der Server hat den Aufruf erfolgreich abgeschlossen. |
| `INVALID_ARGUMENT` | Eine Stations-ID fehlt oder ein Zeitraum, Filter oder Limit ist ungültig. |
| `NOT_FOUND` | Die Station oder die angeforderte Messung fehlt. |
| `DEADLINE_EXCEEDED` | Die Frist des Clients ist abgelaufen. |
| `CANCELLED` | Der Client hat den Aufruf abgebrochen. |
| `UNAVAILABLE` | Der gRPC-Transport kann den Dienst vorübergehend nicht erreichen. |
| `INTERNAL` | Ein unerwarteter Fehler ist im Java-Dienst aufgetreten. Details stehen ausschließlich im Serverlog. |
| `RESOURCE_EXHAUSTED` | Zu einem Abo warten bereits 32 Messungen und der Transport kann beim Eintreffen einer weiteren Messung keine aus der Warteschlange senden. |

Bei einem Stream prüft der Server die Anfrage vor der Registrierung. Ist der Transport bereit, liefert er gepufferte Messungen in ihrer Reihenfolge. Beim Abbruch, bei Ablauf der Deadline oder beim Pufferüberlauf leert der Server den Puffer und entfernt den Listener. Wird eine Station inaktiv oder offline, kann ihr Stream offen bleiben und auf neue Messungen warten.

### Browser-Client

Der vorhandene Webclient läuft weiterhin über die REST-Schnittstelle unter `http://localhost:8080/`. Die Browser-APIs stellen JavaScript die für natives gRPC benötigte Kontrolle über HTTP/2 und die Status-Trailer nicht direkt bereit. Eine Browser-Alternative wäre gRPC-Web mit einem JavaScript-Stub und einem Proxy, der zwischen gRPC-Web und dem nativen gRPC-Server übersetzt. [gRPC-Web-Protokoll](https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-WEB.md) · [gRPC-Web-Tutorial](https://grpc.io/docs/platforms/web/basics/)

[Implementierungslog](docs/GRPC-Log.md)

## Learning Objectives

In this exercise you will learn how to:

1. Set up a basic **Spring Boot** REST application using **Gradle**.
2. Create a **model class** (POJO) and understand JSON serialization.
3. Build a **REST controller** and expose a `GET` endpoint.
4. Test your REST API using a browser or a tool like **Postman** or **curl**.

---

## Project Structure

```
src/main/java/com/example/floodmonitor/
├── FloodMonitorApplication.java   ← Entry point
├── model/
│   └── Station.java               ← Data model (POJO)
└── controller/
    └── StationController.java     ← REST controller
```

---

## Running the Application

### Prerequisites
- Java 17 or higher
- No additional installation required (Gradle Wrapper included)

### Start the application
```bash
./gradlew bootRun
```

The server starts on **http://localhost:8080**.

### Test the endpoint
Open your browser or use curl:
```bash
curl http://localhost:8080/api/v1/stations
```

Expected response (JSON array of stations):
```json
[
  {
    "id": "1",
    "stationName": "Station Vienna",
    "timestamp": "2024-01-15T10:00:00",
    "waterLevel": 2.35,
    "waterTemperature": 8.5,
    "unit": "m"
  },
  ...
]
```

---

## Next Tasks

### Tasks 1
- [ ] Run the application and verify the `/api/v1/stations` endpoint works.
- [ ] Add a new field `waterFlow` (double) to the `Station` model. Verify the new field appears in the JSON response.
- [ ] Add a new endpoint `GET /api/v1/stations/{id}` that returns a single station by its ID.

### Tasks 2
- [ ] Add a `GET /api/v1/stations/count` endpoint that returns the number of stations as a plain integer.
- [ ] Return an appropriate HTTP status code (`404 Not Found`) when a station with the given ID does not exist.
- [ ] Add a `POST /api/v1/stations` endpoint that accepts a JSON body and adds a new station to the (in-memory) list.

### Tasks 3
- [ ] Add XML support: return XML instead of JSON when the client sends `Accept: application/xml`.
- [ ] Integrate **Springdoc OpenAPI** (Swagger UI) to document your API.
