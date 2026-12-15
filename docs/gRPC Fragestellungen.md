# Fragestellungen gRPC Floodmonitor Martin Stättner, 4DHIT
## What is gRPC, and how does its communication model differ from the REST interface in the previous exercise?
gRPC ist ein Framework für entfernte Methodenaufrufe, während es bei REST über HTTP Methoden, zB. GET, Daten abgerufen werden könnnen. 

## What role does HTTP/2 play in gRPC?
HTTP/2 transportiert die gRPC Aufrufe.

## What are Protocol Buffers, and what is the purpose of a .proto file?
Protobufs ist Googles, sprachneutraler, plattformunabhängiger Mechanismus um strukturierte Daten im kompakten Binärformat zu serialisieren. (wie XML, nur kleiner und schneller) <br>
.proto-Dateien sind Dateien, die im Protobuf-Format, die Datenstruktur und ggf. RPC-Dienste definiert.

## Which parts of the Java code are generated, and which parts must developers implement?
Erzeugt werden die Nachrichtenklasse, zB. Measurement, die Service-Basisklasse usw. <br>
Selbst erstellt werden muss die konkrete Serverimplementierung, die Mapper, Error-Handling und die Server-Konfiguration.

## How do unary, server-streaming, client-streaming, and bidirectional-streaming RPCs differ?
unary: Eine Anfrage, eine Antwort
Server-Streaming: Eine Anfrage, mehrere Antworten
Client Streaming: Mehrere Anfragen, eine Antwort
Bidirektional: Mehrerre Anfragen, mehrere Antworten

## Why must Protocol Buffer field numbers remain stable?
Für die Identifizierung bei der Binärübertragung.

## How do an omitted scalar field and a field containing its default value differ? How can field presence be represented?
Weggelassene Felder werden nicht gesendet, bei dem Standardwert wird dieses trotzdem geschickt. Präsenz kann mit optional repräsentiert werden.

## How do gRPC status codes differ from HTTP status codes?
HTTP melden Status der HTTP-Anfrage, während gRPC das Error-Handling zusätzlich separat macht. (GrpcErrors-Klasse)

## What are deadlines and cancellation, and why are they important for long-running streams?
Deadlines legen fest, wie lange ein Subscription dauert, während Cancellations die Subscription vollständig beendet, wichtig ist es um unnötige Streams zB. früher beenden zu können.

## What are the responsibilities of a channel, a stub, and a server interceptor?
Channel verwaltet die Verbindung, ein Stub stellt die gRPC-Methoden bereit und ein Interceptor kann aus Aufrufe für Logging abfangen.

## Why is a native gRPC service not consumed from browser JavaScript in exactly the same way as a REST endpoint?
Weil die HTTP/2 Featurers, die gRPC braucht, nicht dem JS des Browser zur Verfügung stehen.  

## What must change when a new RPC is added to this project?
Der RPC muss im .proto-File ergänzt werden.

## Is gRPC always faster or more suitable than REST? Explain which workload and measurement conditions matter.
Nein, unterschiedlich je nach Anwendungsfall, es kommt auf die Anzahl der Clients, die Cients selbst an, Hardware; Netzwerk usw. sind auch entscheident.

## Quellen
https://stackoverflow.com/questions/52508386/what-does-grpc-over-http-2-means <br>
https://adaptiv.nz/protobuf-what-is-it-why-you-should-care-and-when-should-you-use-it-3/ <br>
https://www.javapedia.net/spring-grpc-interview-questions/11702/what-is-aproto-file-and-what-is-it-used-for <br>
https://www.resumelens.org/blog/grpc/the-anatomy-of-a-protocol-buffers-message-definition <br>
https://dev.to/mubashirtaj/grpc-vs-rest-how-to-choose-for-internal-apis-4gj0
