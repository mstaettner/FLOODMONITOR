# Dokumentation der KI-Prompts – FloodMonitor gRPC

Die folgenden Eingaben stammen aus dem Codex-Gespräch zur Übung GK7.2. Kurze Prompts sind wörtlich aufgeführt. Bei eingefügten längeren Aufgabenblöcken sind Abschnitt und Auftrag zusammengefasst.

| Phase | Eingabe oder eingefügter Aufgabenausschnitt |
| --- | --- |
| Start | „Ich habe folgende gRPC-Aufgabenstellung bekommen. Dafür habe ich ein neues Repo angelegt, ausgehend von einem Repo, dass wir bekommen haben. … Wie soll ich das jetzt machen/wo und wie soll ich arbeiten?“ Dazu wurde die vollständige Aufgabenstellung eingefügt. |
| Projektwahl | „Ich habe jetzt einmal das Hello world repo und das floodmonitor repo. Was soll ich machen, sodass ich mit dem Arbeiten beginnen kann?“ sowie „Das helloworld grpc repo habe ich schon in intelliJ offen“ und „schaue selbst nach was ich machen muss“. |
| Branch und Remote | „Kann ich nicht einfach das lokale Floodmonitor repo mit einem neuen Branch machen“, „aber den remote muss ich ja nicht ändern, wenn ich auf dem grpc branch bleibe, den ich erstellen werde“ und „aber ich kann ja trotzdem auf das floodmonitor repo pushen, nicht?“ |
| Status und erster Commit | „ok was haben wir bis jetzt? Wir sind am Branch grpc im floodmonitor und bereit zum coden, oder?“ und „Erstelle die Commits und pushe auch gleich auf den Branch gRPC“. Dazu kam die Einführung mit der Vorgabe für das Markdown-Log. |
| Teilstand prüfen | „hast du jetzt die ganze aufabe gemacht“ und „welchen teil der angabe hast du gemacht?“ Danach „Prüfe ob, das erledigt ist und fixe ggf.:“ mit Einführung, Datenmodell und Punkt 1 zum Projektaufbau. |
| Punkt 2 | Der Aufgabenblock zum Wiederverwenden und Erweitern der Simulation mit gemeinsamem Live-Feed, Messwertgrenzen und Nebenläufigkeit. |
| Punkt 3 | Der Aufgabenblock zur serverseitigen Warnberechnung mit Pegelschwellen, Alter der Messung und Grenztests für Zusatzregeln. |
| Punkt 4 | Der vollständige Dienstvertrag mit sechs Methoden, Filtern und Feldpräsenz. Ergänzt durch „Erkläre was du gemacht hast und wie es funktioniert“. |
| Erklärung am Code | „erkläre mir amhand der erstellten klassen wie grpc am beispiel meines projekes funktioniert“. |
| Punkt 5 | Der Aufgabenblock zu Statuscodes, Deadlines, Abbruch, Stream-Puffer und Ressourcenfreigabe. Ergänzt durch „Erkläre was du gemacht hast und wie es funktioniert“ und später „Ist das jetzt alles erledigt?“ |
| Punkt 6 | Der Aufgabenblock zum Python-CLI mit synchronem und asynchronem Stub, Kanal-Wiederverwendung, Abbruch und optionaler Browser-Erklärung. |
| Punkt 7 | Der Aufgabenblock zur Trennung von Modell, Repository, Service, Vertrag, Mapping, gRPC, Fehlerbehandlung und Client. |
| Punkt 8 | Der Aufgabenblock mit den 15 Pflicht-Tests und der Anforderung, über generierte Stubs zu testen. |
| Abgabecheck | Die eingefügten Abschnitte „Assessment“, „Submission“ und „Acceptance criteria“ mit der Frage „Ist das alles erfüllt?“ |
| Erneuter Abgabecheck | „Ist alles erledigt? Abgesehen von den Fragestellungen, ist alles erledigt?“ und später „Prüfe ob die Aufgabe komplett richtig umgesetzt ist“, jeweils mit der vollständigen Aufgabenstellung. |

Die zugehörigen Implementierungsschritte, Prüfungen und Korrekturen stehen im [gRPC-Log](GRPC-Log.md). Die [REST-Promptdokumentation](Prompts.md) gehört zur Vorübung.
