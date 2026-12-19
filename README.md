# SWEN3 Paperless

Paperless verwaltet Dokumente und Kommentare. Nach dem Upload liest Tesseract den Text aus.
Elasticsearch macht ihn durchsuchbar. Google Gemini erstellt eine Zusammenfassung, die neben
den Dokumentdaten erscheint. Ein separater Dienst importiert Zugriffsprotokolle aus XML-Dateien.

[Release v0.6.0](https://github.com/kokoloko99/swen3-paperless/releases/tag/v0.6.0) · [Änderungen](CHANGELOG.md) · [Issues](https://github.com/kokoloko99/swen3-paperless/issues) · [Kanban](https://github.com/users/kokoloko99/projects/2) · [CI](https://github.com/kokoloko99/swen3-paperless/actions)

## Lokal starten

Docker mit Linux-Containern und Docker Compose genügt für den Betrieb. Alle Befehle
laufen im Projektordner. Die Beispiele verwenden PowerShell.

1. Bei der ersten Einrichtung `Copy-Item .env.example .env` ausführen. Eine vorhandene `.env` behalten.
2. Für Zusammenfassungen `GEMINI_API_KEY` in `.env` setzen. Das Modell ist über `GEMINI_MODEL` konfigurierbar.
   **Der erkannte Text wird an Google Gemini gesendet.** Nur freigegebene Testdokumente verwenden.
   Ohne gültigen Schlüssel bleiben Upload und Suche nutzbar, die Zusammenfassung schlägt fehl.
3. Die Dienste starten und den Status prüfen.

```powershell
docker compose up -d --build
docker compose ps
```

[Paperless öffnen](http://localhost/) und mit **user / user** anmelden. Keycloak und Kibana
brauchen beim ersten Start etwas Zeit. Beim Umstieg von Port 8081 auf 80 die alte
Compose-Umgebung zuerst mit `docker compose down` stoppen. Der nächste Start lädt die
aktualisierten Keycloak-Weiterleitungen. Benannte Datenvolumes bleiben erhalten.

## Upload, Suche und Kommentare ausprobieren

1. Eine PDF-Datei mit dem Wort „Hello“ im Text hochladen, etwa `Beispiel.pdf`.
   Die Oberfläche akzeptiert PDF, PNG, JPEG und TIFF bis 1 MB pro Datei.
2. Das Dokument geöffnet lassen. Die Oberfläche fragt den Status alle zwei Sekunden ab.
   **In Bearbeitung** wechselt zu **Fertig** mit Zusammenfassung oder **Fehlgeschlagen** mit Hinweis.
3. Nach „Hello“ suchen und den Treffer öffnen. Die Suche prüft OCR-Text und Dateinamen.
   Sie liefert bis zu 50 Treffer. „Zuletzt geöffnet“ zeigt den Verlauf dieses Browsers.
4. Unter „Kommentare“ Autor und Text eingeben, den Kommentar hinzufügen und wieder löschen.
   Der Autor ist frei eingebbar. Die Kommentare sind über die Dokument-ID zugeordnet.

## Architektur und Datenfluss

```mermaid
flowchart LR
    UI[Browser und NGINX] -->|Anmeldung| KC[Keycloak]
    UI -->|REST mit JWT| API[Spring Boot API]
    API -->|Metadaten und Kommentare| DB[(PostgreSQL)]
    API -->|Original| M[(MinIO)]
    API -->|Dokument-ID über RabbitMQ| OCR[Tesseract und Poppler]
    M --> OCR
    OCR -->|Text| Q{RabbitMQ}
    Q --> Indexer --> ES[(Elasticsearch)]
    API -->|Suche| ES
    Q --> AI[GenAI-Worker]
    AI <--> Gemini
    AI -->|Ergebnis über RabbitMQ| API
    API -->|Zusammenfassung und Status| DB
    XML[XML-Dateien] --> Batch[Batch-Worker] --> DB
    Logs[ECS-Logs] --> Logstash --> ES --> Kibana
```

| Modul | Aufgabe |
| --- | --- |
| [paperless-ui](paperless-ui) | NGINX liefert HTML, CSS und JavaScript aus und leitet API-Aufrufe weiter. Keycloak übernimmt die Anmeldung mit PKCE. |
| [paperless-rest](paperless-rest) | Controller nehmen Anfragen an. Services steuern die Abläufe. Repositorys und JPA speichern Daten, Flyway verwaltet Migrationen. |
| [paperless-ocr-worker](paperless-ocr-worker) | Lädt das Original aus MinIO, bereitet PDFs mit Poppler vor und erkennt Text mit Tesseract. |
| [paperless-indexing-worker](paperless-indexing-worker) | Indexiert den Text unter der Dokument-ID in Elasticsearch. |
| [paperless-genai-worker](paperless-genai-worker) | Ruft Gemini auf und liefert die Zusammenfassung an REST zurück. |
| [paperless-batch-worker](paperless-batch-worker) | Importiert externe Zugriffe in einer Transaktion pro XML-Datei. |

REST trennt Dokumente und Kommentare fachlich. MapStruct übersetzt zwischen DTOs,
Geschäftsmodellen und Datenbankobjekten. Spring injiziert die Abhängigkeiten über Konstruktoren.
RabbitMQ transportiert beim Upload nur die Referenz auf das Original. Zwei getrennte
Warteschlangen für den OCR-Text erlauben, dass die Indexierung auch bei einem Gemini-Ausfall
weiterläuft. [Details zu OCR, Indexierung und Logs](docs/sprint-4.md)

## Dienste und lokale Zugänge

| Dienst | Adresse | Zugang |
| --- | --- | --- |
| Weboberfläche | http://localhost/ | user / user |
| REST | http://localhost:8080/api/v1/documents | Bearer-Token |
| Keycloak | http://localhost:8082 | admin / admin; Realm paperless |
| PostgreSQL | localhost:5434 | paperless / paperless; Datenbank paperless |
| RabbitMQ AMQP / Verwaltung | localhost:5672 / http://localhost:15672 | paperless / paperless |
| MinIO S3 / Console | http://localhost:9000 / http://localhost:9001 | paperless / paperless-secret |
| Elasticsearch | http://localhost:9200 | Ohne Anmeldung im lokalen Setup |
| Kibana | http://localhost:5601 | Dokumente und Logs untersuchen |
| Logstash API | http://localhost:9600 | Pipeline-Statistiken |

Die Zugänge dienen der lokalen Entwicklung. MinIO-Zugangsdaten lassen sich mit
`MINIO_ROOT_USER` und `MINIO_ROOT_PASSWORD` ersetzen. OCR und Indexierung laufen
als eigenständige Worker ohne HTTP-Port. Die lokale REST-Entwicklung verwendet
Port 8083; Docker verwendet 8080.

## REST-API

Alle Endpunkte erfordern einen JWT im Header `Authorization: Bearer <token>`.

| Methode | Pfad | Ergebnis |
| --- | --- | --- |
| POST | /api/v1/documents | Multipart-Feld file hochladen; 201 |
| GET | /api/v1/documents?query=Hello | Volltextsuche, 200 |
| GET | /api/v1/documents/{id} | Metadaten; 200 |
| DELETE | /api/v1/documents/{id} | Dokument und Kommentare löschen; 204 |
| POST | /api/v1/documents/{id}/comments | JSON mit author und text; 201 |
| GET | /api/v1/documents/{id}/comments | Kommentarliste; 200 |
| DELETE | /api/v1/documents/{id}/comments/{commentId} | Kommentar löschen; 204 |

Beispiele: [documents.http](documents.http). [openapi.yaml](openapi.yaml) beschreibt
bisher die Dokument-Endpunkte; die Kommentar-Endpunkte sind noch zu ergänzen.
DELETE ist idempotent. Ungültige Angaben liefern 400, fehlende Anmeldung 401,
fehlende Ressourcen 404 und technische Speicher-/Versandfehler 503.

## Integrationstests und XML-Import

Docker und JDK 21 werden benötigt. In PowerShell im Projektordner ausführen.
Testcontainers startet PostgreSQL und RabbitMQ. Der REST-Test erstellt, liest und
löscht einen Kommentar über MockMvc mit Testbenutzer. Der Worker-Test prüft
XML-Import, Dateifilter, Löschen nach Erfolg und Rollback bei Fehlern.

```powershell
.\paperless-rest\gradlew.bat -p paperless-rest test --tests "*SummaryMessagingIntegrationTest.fullCommentStory*" --rerun-tasks
.\paperless-rest\gradlew.bat -p paperless-batch-worker clean check bootJar
```

Der Worker liest täglich um 01:00 Uhr (Wien) `access-*.xml` aus
`./tmp/access-logs/inbox`. In `.env` lassen sich `BATCH_CRON` (sechs Felder),
`BATCH_INPUT_FOLDER` und `BATCH_FILENAME_PATTERN` (Glob) ändern.
Nur vollständige Dateien in den Eingang legen. Das Wurzelelement `accessLogs`
braucht `sourceSystem` und mindestens ein leeres `access` mit `documentId` (UUID),
`timestamp` (ISO 8601 mit Offset) und `action` (VIEW oder DOWNLOAD).
Nach dem Datenbank-Commit löscht der Worker die Datei. Fehlerhafte Dateien bleiben
liegen. Erneutes Einspielen oder ein fehlgeschlagenes Löschen kann Duplikate erzeugen.

### Demo mit den [beiden XML-Dateien](examples/access-logs)

Zum Testen mit Standardordner und Standardfilter alle zehn Sekunden einlesen.

```powershell
$env:BATCH_CRON = '*/10 * * * * *'
New-Item -ItemType Directory -Force ./tmp/access-logs/inbox
Copy-Item ./examples/access-logs/*.xml ./tmp/access-logs/inbox/
docker compose up -d --build batch-worker
docker compose logs -f batch-worker
```

Nach zwei `Imported`-Meldungen Strg+C drücken. Die Beispiele ergeben in einer
leeren Tabelle fünf Zugriffe (3 VIEW, 2 DOWNLOAD). Danach den Zeitplan zurücksetzen.

```powershell
docker compose exec postgres psql -U paperless -d paperless -c "SELECT * FROM batch.access_log ORDER BY accessed_at"
docker compose exec postgres psql -U paperless -d paperless -c "SELECT action, count(*) FROM batch.access_log GROUP BY action"
Get-ChildItem ./tmp/access-logs/inbox
Remove-Item Env:BATCH_CRON
docker compose up -d batch-worker
```

## Tests und Coverage

Mit JDK 21 und laufendem Docker starten die Tests ihre eigenen Testcontainer.

```powershell
.\paperless-rest\gradlew.bat -p paperless-rest check
.\paperless-rest\gradlew.bat -p paperless-ocr-worker check
.\paperless-rest\gradlew.bat -p paperless-indexing-worker check
.\paperless-rest\gradlew.bat -p paperless-genai-worker check
.\paperless-rest\gradlew.bat -p paperless-batch-worker check
```

Unter Linux/macOS `bash paperless-rest/gradlew` statt der BAT-Datei verwenden.
JUnit und Mockito prüfen Geschäftslogik, Adapter, Nachrichtenverträge und Fehlerfälle.
MockMvc prüft die API. Testcontainers stellt PostgreSQL, RabbitMQ und Elasticsearch bereit.
`check` erzwingt in jedem Modul mindestens **71 % Zeilenabdeckung**.
GitHub Actions führt alle fünf Java-Module aus und stellt die Berichte als Artefakte bereit.

Berichte je Modul: `build/reports/tests/test/index.html` und
`build/reports/jacoco/test/html/index.html`.

## Fehlerdiagnose und Erfahrungen

```powershell
docker compose logs --tail 50 rest ocr-worker indexing-worker genai-worker
docker compose exec rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged
```

Eine Bestätigung von RabbitMQ belegt die Zustellung an den Broker. Für den weiteren
Verlauf die Dokument-ID in den Worker-Logs verfolgen. Endgültig abgewiesene Nachrichten
landen in der zugehörigen `.dead`-Queue. In Kibana lassen sich `paperless-logs-*`
und `paperless-documents` als Datenansichten anlegen.

Ein defektes PDF kann die Prüfung von Dateiname und MIME-Typ bestehen. Erst die
Texterkennung erkennt in diesem Fall den Fehler. Deshalb zeigt die Oberfläche den
Verarbeitungsstatus getrennt vom erfolgreichen Upload.

## Grenzen und Projektverlauf

- Das Projekt ist für die lokale Entwicklung ausgelegt. Der Browser speichert Tokens und Verlauf in localStorage.
- Löschen entfernt Metadaten und Kommentare. MinIO-Originale und Indexeinträge bleiben bestehen
  ([#25](https://github.com/kokoloko99/swen3-paperless/issues/25)). Die Suche filtert gelöschte Dokumente aus.
- PostgreSQL, MinIO und RabbitMQ bilden keine gemeinsame Transaktion.
- Die Oberfläche läuft im Browser. Eine separate Smartphone-App ist nicht enthalten.

Die [Volltextsuche](https://github.com/kokoloko99/swen3-paperless/issues/26),
[Gemini-Integration](https://github.com/kokoloko99/swen3-paperless/issues/41) und
[Batch-Verarbeitung](https://github.com/kokoloko99/swen3-paperless/issues/42) sind auf dem Board dokumentiert.
Für v0.6.0 gehen die Änderungen von `develop` per Pull Request nach `main`.
