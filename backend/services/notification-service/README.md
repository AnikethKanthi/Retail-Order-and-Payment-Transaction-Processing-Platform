# Notification Service

Maven module: `com.aniketh.retail:notification-service`.

Consumes the five versioned retail Kafka topics and logs receipt.
See the [Kafka event contracts and setup](../../../docs/kafka-event-design.md).
The service requires no database.

From `backend/` in PowerShell:

```powershell
.\mvnw.cmd -pl services/notification-service -am clean verify
$env:RETAIL_EVENTS_ENABLED = "true"
$env:KAFKA_BOOTSTRAP_SERVERS = "localhost:9092"
java -jar services/notification-service/target/notification-service-0.1.0-SNAPSHOT.jar
```

The health endpoint listens on port `8084` by default. Set `SERVER_PORT` to
override it.
