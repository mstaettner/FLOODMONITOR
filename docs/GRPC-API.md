# FloodMonitor gRPC API

Der Dienstname ist `floodmonitor.v1.FloodMonitorService`. Der Server lauscht standardmäßig lokal auf `127.0.0.1:9090` ohne TLS. [Server- und Clientstart](../README.md#bauen-und-starten) · [Protobuf-Vertrag](../src/main/proto/flood_monitor.proto) · [Lokale Konfiguration](grpc-local.properties)

## Aufrufe und Filter

| RPC | Pflichtfelder | Optionale Filter und Antwort |
| --- | --- | --- |
| `ListStations` | – | `river`, `is_active`, aktuelle `warning_level`. Gibt eine Liste mit Stationen zurück. |
| `GetStation` | `station_id` | Gibt Stationsdaten mit Position und Pegelschwellen zurück. |
| `GetLatestMeasurement` | `station_id` | Gibt die zeitlich neueste gespeicherte Messung zurück, auch wenn sie für aktuelle Warnungen bereits zu alt ist. |
| `ListMeasurements` | `station_id` | `from`, `to`, `limit`, gespeicherte `warning_level`. Sortierung nach Zeit absteigend. Beide Zeitgrenzen sind inklusiv. |
| `ListAlerts` | – | `river`, aktuelle `warning_level`. Liefert pro Station höchstens die neueste gültige Messung, wenn sie aktuell ist und `WARNING` oder `CRITICAL` hat. |
| `SubscribeMeasurements` | `station_id` | Optionale `warning_level`. Sendet neue Messungen der Station nach Registrierung als Server-Stream. |

Weggelassenes `is_active` lässt beide Zustände zu. Explizites `false` wählt nur inaktive Stationen. Der Flussfilter vergleicht den Namen ohne Unterscheidung der Groß- und Kleinschreibung. Das Historienlimit ist standardmäßig 100. Explizit sind 1 bis 1000 erlaubt. Ein umgekehrter Zeitraum, ein leerer Flussfilter, ein ungültiger Enum-Wert oder eine fehlende Pflicht-ID ergibt `INVALID_ARGUMENT`. Unbekannte Stationen und fehlende neueste Messungen ergeben `NOT_FOUND`. Bei gültigen Listenfiltern ohne Treffer erhält der Client eine leere Liste. [Vollständige Statusübersicht](../README.md#grpc-statuscodes)

## Datenmodell und Mapping

| Domäne | Protobuf | Datentyp und Einheit |
| --- | --- | --- |
| `Station` / `Location` | `Station` / `Location` | Text-ID, Name, Fluss, Koordinaten in Dezimalgrad, drei Pegelschwellen in cm, Aktiv-Flag |
| `Measurement` | `Measurement` | Text-ID der Station, UTC-Zeitstempel in Sekunden und Nanosekunden, Pegel in cm, Abfluss in m³/s, Regen in mm/h, Temperatur in °C, Batterie in % |
| `StationStatus` | `STATION_STATUS_*` | `ONLINE`, `MAINTENANCE`, `OFFLINE` oder der Protobuf-Nullwert `UNSPECIFIED` |
| `WarningLevel` | `WARNING_LEVEL_*` | `NORMAL`, `WARNING`, `CRITICAL`, fachliches `UNKNOWN` oder der Protobuf-Nullwert `UNSPECIFIED` |

`UNSPECIFIED` ist der Protobuf-Nullwert. `UNKNOWN` ist eine fachliche Warnstufe, etwa bei einer Station ohne aktuelle gültige Messung. Explizites `UNSPECIFIED` und unbekannte numerische Werte sind als Warnstufenfilter ungültig. Der Server mappt die Zeitstempel auf `google.protobuf.Timestamp` in UTC. [Stationsmapper](../src/main/java/com/example/floodmonitor/grpc/StationMapper.java) · [Messwertmapper](../src/main/java/com/example/floodmonitor/grpc/MeasurementMapper.java)

Die Simulation schreibt neue Messungen standardmäßig alle 10 Sekunden für aktive, betriebsbereite Stationen. Die aktuelle Warnstufe verwendet eine Altersgrenze von standardmäßig 60 Sekunden. Die bei der Speicherung ermittelte Warnstufe bleibt beim Lesen einer historischen Messung erhalten. [Simulations- und Warnregeln](../README.md#warnstufen-und-aktualität)

## Beispiele und Inspektion

Nach dem Gradle-Build und dem Serverstart im Projektverzeichnis ausführen:

```powershell
$env:PYTHONPATH = Join-Path (Get-Location) 'build/generated/python'
$python = '.\build\grpc-python-venv\Scripts\python.exe'
& $python -P client/flood_monitor.py stations --river Donau --active
& $python -P client/flood_monitor.py station 1
& $python -P client/flood_monitor.py latest 1
& $python -P client/flood_monitor.py history 1 --from 2026-12-01T00:00:00Z --limit 3
& $python -P client/flood_monitor.py alerts --warning-level warning
& $python -P client/flood_monitor.py subscribe 1 --stream-timeout 15
```

Der folgende Befehl inspiziert die Dienstbeschreibung anhand des generierten Protobuf-Descriptors:

```powershell
@'
from flood_monitor_pb2 import DESCRIPTOR

service = DESCRIPTOR.services_by_name["FloodMonitorService"]
print(service.full_name)
for method in service.methods:
    kind = "server stream" if method.server_streaming else "unary"
    print(method.name, method.input_type.name, method.output_type.name, kind)
'@ | & $python -P -
```

Einzelaufrufe haben fünf Sekunden Deadline. Bei Abos gelten 60 Sekunden, sofern `--stream-timeout` nichts anderes festlegt. Strg+C und eine abgelaufene Deadline entfernen das Abo. Der Server leert dabei auch die Warteschlange des Abos. Wartet bei 32 gepufferten Messungen eine weitere und der Transport kann nichts senden, endet der RPC mit `RESOURCE_EXHAUSTED`. [Konsolennachweis](GRPC-Log.md#laufender-test-auf-port-19090)

## Rückwärtskompatibilität

Commit [`5358a22`](https://github.com/mstaettner/FLOODMONITOR/commit/5358a22) enthielt nur `ListStations`. Mit der Erweiterung kamen fünf RPCs hinzu. Der Paket- und Dienstname sowie Namen, Typen und Feldnummern der vorhandenen Nachrichten blieben stabil. Der frühere Stub kann weiterhin `ListStations` auf dem aktuellen Server ausführen. [Protobuf-Änderungsregeln](https://protobuf.dev/programming-guides/proto3/#updating)

Lass den aktuellen Server auf Port 9090 laufen. Erzeuge in einem zweiten PowerShell-Terminal die Python-Stubs ausschließlich aus dem alten Vertrag:

```powershell
$python = '.\build\grpc-python-venv\Scripts\python.exe'
$legacy = Join-Path (Get-Location) 'build/legacy-client'
New-Item -ItemType Directory -Force -Path $legacy | Out-Null
$proto = Join-Path $legacy 'flood_monitor.proto'
git show '5358a22:src/main/proto/flood_monitor.proto' | Set-Content -LiteralPath $proto -Encoding ascii
& $python -m grpc_tools.protoc -I $legacy "--python_out=$legacy" "--grpc_python_out=$legacy" $proto

$env:PYTHONPATH = $legacy
@'
import grpc
from flood_monitor_pb2 import DESCRIPTOR, ListStationsRequest
from flood_monitor_pb2_grpc import FloodMonitorServiceStub

methods = list(DESCRIPTOR.services_by_name["FloodMonitorService"].methods_by_name)
assert methods == ["ListStations"], methods

with grpc.insecure_channel("127.0.0.1:9090") as channel:
    stub = FloodMonitorServiceStub(channel)
    assert not hasattr(stub, "GetStation")
    stations = stub.ListStations(ListStationsRequest(), timeout=5).stations
    assert {station.id for station in stations} == {"1", "2", "3"}
    danube = stub.ListStations(ListStationsRequest(river="Donau"), timeout=5).stations
    assert {station.id for station in danube} == {"1", "2"}
    print("Old stub methods:", ", ".join(methods))
    print("Old stub, current server:", [station.id for station in stations])
    print("Old stub, Donau filter:", [station.id for station in danube])
'@ | & $python -P -
$env:PYTHONPATH = Join-Path (Get-Location) 'build/generated/python'
```

Beobachtete Ausgabe am aktuellen Server:

```text
Old stub methods: ListStations
Old stub, current server: ['1', '2', '3']
Old stub, Donau filter: ['1', '2']
```
