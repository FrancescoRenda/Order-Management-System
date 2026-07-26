# order-service

Punto di ingresso del sistema. Espone l'API REST per creare e consultare
ordini, li persiste su Postgres (`orders_db`) e pubblica l'evento
`OrderCreated` su Kafka (topic `order-events`).

## Cosa fa (e cosa non fa ancora)

In questo step order-service è solo **produttore**: crea l'ordine con stato
`PENDING` e pubblica l'evento. Non consuma ancora gli esiti di stock/
pagamento — quella parte (aggregazione dello stato finale
`CONFIRMED`/`CANCELLED` e compensazione SAGA) arriva dopo aver costruito
`inventory-service` e `payment-service`, perché prima serve qualcuno che
pubblichi quegli eventi.

## API

| Metodo | Path | Descrizione |
|---|---|---|
| `POST` | `/api/orders` | Crea un ordine (stato iniziale `PENDING`), pubblica `OrderCreated` |
| `GET` | `/api/orders/{id}` | Dettaglio ordine |
| `GET` | `/api/orders?customerId=...` | Ordini di un cliente (senza filtro: tutti) |

Esempio richiesta:

```bash
curl -X POST http://localhost:8081/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "customer-42",
    "items": [
      { "productId": "widget-1", "quantity": 2, "unitPrice": 19.90 }
    ]
  }'
```

Risposta (`201 Created`, header `Location` con l'URL della risorsa):

```json
{
  "id": "82978897-88c8-42ad-a211-2a7894dfd01d",
  "customerId": "customer-42",
  "status": "PENDING",
  "totalAmount": 39.80,
  "items": [
    { "id": "...", "productId": "widget-1", "quantity": 2, "unitPrice": 19.90 }
  ],
  "createdAt": "2026-07-26T19:43:09.633375Z",
  "updatedAt": "2026-07-26T19:43:09.633375Z"
}
```

Errori in formato [RFC 7807](https://www.rfc-editor.org/rfc/rfc7807)
(`ProblemDetail` di Spring): `400` per validazione, `404` per ordine non
trovato.

## Decisioni tecniche (per il colloquio)

### ID generato in application layer, non dal DB

`Order.create()` assegna `UUID.randomUUID()` prima di salvare, invece di
usare `@GeneratedValue`. Serve per due motivi: restituire l'id al
chiamante REST in modo sincrono (niente giro extra per leggerlo dopo
l'insert), e usarlo subito come partition key dell'evento Kafka.

Contropartita: rompe l'euristica di default di Spring Data JPA per
decidere `persist()` vs `merge()` in `save()` (normalmente: id null =
nuovo). Con id sempre valorizzato, ogni `save()` verrebbe trattato come un
`merge()` su un'entità "già esistente" — un `SELECT` in più prima
dell'`INSERT`, e i campi `@CreatedDate`/`@LastModifiedDate` restano `null`
sull'istanza che il chiamante continua a usare (perché `merge()` applica i
callback JPA alla copia gestita che *restituisce*, non all'oggetto
originale). L'ho scoperto testando l'endpoint per davvero, non a tavolino.
Fix: `Order implements Persistable<UUID>` con un flag `isNew` transient,
azzerato via `@PostPersist`/`@PostLoad` — vedi i commenti in
[`Order.java`](src/main/java/com/oms/orderservice/domain/Order.java).

### `open-in-view: false` + `@EntityGraph`

`spring.jpa.open-in-view` di default è `true` in Spring Boot: tiene aperta
la sessione Hibernate per tutta la richiesta HTTP, che permette al lazy
loading di "funzionare sempre" ma nasconde N+1 query e accoppia la
transazione DB alla durata della response HTTP (pessima idea con un
client lento o una serializzazione costosa). L'ho disattivato
esplicitamente.

Conseguenza diretta, incontrata testando `GET /api/orders/{id}`:
`items` è una `@OneToMany` lazy: caricare un `Order` con
`findById()` e poi accedere a `getItems()` nel controller (fuori dalla
transazione del service, quindi a sessione chiusa) lancia
`LazyInitializationException`. Il fix corretto non è riaprire la sessione,
è dichiarare esplicitamente cosa serve caricare: `OrderRepository` usa
`@EntityGraph(attributePaths = "items")` sui metodi di lettura, così
`items` viene fetchato nella stessa query, dentro la transazione.

### Evento pubblicato dopo il commit, non nello stesso metodo

`OrderService.createOrder()` pubblica un `OrderPersistedEvent` (Spring
`ApplicationEvent` interno, non Kafka) tramite `ApplicationEventPublisher`.
Un `@TransactionalEventListener(phase = AFTER_COMMIT)` separato
(`OrderCreatedEventListener`) è quello che chiama davvero
`KafkaTemplate.send(...)`. Se il metodo transazionale va in rollback dopo
aver "pubblicato" l'evento Spring, Kafka non riceve nulla.

Questo **non** risolve il problema generale del dual write (DB e Kafka
restano due sistemi non transazionali tra loro: un crash del processo
esattamente tra commit e invio perderebbe comunque l'evento). La
soluzione completa è il **transactional outbox pattern**: scrivere
l'evento in una tabella outbox nella stessa transazione dell'ordine, e un
processo separato (polling o CDC con Debezium) che la legge e pubblica su
Kafka con retry, garantendo "at-least-once" senza perdite. Non l'ho
implementato per tenere lo scope gestibile — è un compromesso esplicito,
non una svista, e so argomentare quando lo introdurrei (throughput alto,
requisiti di non-perdita più stringenti di quelli di un progetto
portfolio).

### Schema Postgres via Flyway, non Hibernate `ddl-auto`

`ddl-auto: validate`: Hibernate verifica che le entity corrispondano allo
schema ma non lo modifica mai. Lo schema è versionato in
[`V1__create_orders_tables.sql`](src/main/resources/db/migration/V1__create_orders_tables.sql).
In un contesto bancario, lasciare che l'ORM alteri lo schema in produzione
non è quasi mai accettabile: serve uno storico di migrazioni revisionabile
e riproducibile.

### Contratto evento non condiviso tra servizi

[`OrderCreatedEvent`](src/main/java/com/oms/orderservice/event/OrderCreatedEvent.java)
vive solo in order-service, non in una libreria comune importata anche
dagli altri servizi. Una libreria condivisa eviterebbe la duplicazione ma
accoppierebbe a compile-time servizi pensati per essere deployabili in
modo indipendente. Ogni consumer futuro (inventory-service,
payment-service) si terrà la propria copia minima dello stesso schema
JSON. In un sistema di produzione con più team la soluzione più robusta
sarebbe Avro/Protobuf + Schema Registry; qui non la introduco per non
aggiungere un altro componente infrastrutturale.

Coerentemente, il producer Kafka ha `spring.json.add.type.headers: false`:
senza, `JsonSerializer` aggiungerebbe un header `__TypeId__` con il nome
completo della classe Java del producer, che un consumer in un altro
servizio non ha (e non deve avere) sul classpath.

### Partition key = orderId

`OrderEventPublisher` pubblica con key = `order.getId().toString()`. Tutti
gli eventi dello stesso ordine finiscono quindi sulla stessa partizione e
vengono consumati in ordine da un dato consumer group; ordini diversi
possono finire su partizioni diverse ed essere processati in parallelo.

Un header custom `eventType` (separato dal payload) accompagna il
messaggio: `order-events` porterà in futuro anche gli esiti pubblicati da
inventory-service (`StockReserved`/`StockRejected`), quindi un consumer
potrà instradare in base all'header senza deserializzare l'intero body
solo per capire di che evento si tratta.

### Idempotenza: solo lato producer, per ora

`enable.idempotence: true` + `acks: all` garantiscono che i retry di rete
del producer non creino duplicati sul broker (idempotenza
producer-to-broker). Non riguarda un eventuale consumer che riceve lo
stesso messaggio due volte (redelivery dopo un crash prima del commit
dell'offset, rebalance, ecc.) — quello richiede idempotenza lato
consumer (es. tabella di eventi processati, upsert), rilevante quando
costruiremo inventory-service e payment-service.

## Bug trovati testando davvero (non solo a compile-time)

Il codice compila senza garantire che funzioni. Prima di considerare lo
step concluso ho impacchettato il jar, avviato l'app contro
l'infrastruttura Docker reale, e chiamato l'API con `curl`. Sono emersi 3
problemi non visibili dalla sola lettura del codice, tutti corretti prima
di consegnare:

1. **Jar non eseguibile**: `mvn package` produceva un jar senza
   `Main-Class` perché il binding del goal `repackage` del
   `spring-boot-maven-plugin` alla fase `package` non è automatico quando
   non si eredita da `spring-boot-starter-parent` (scelta deliberata, vedi
   [pom.xml del progetto](../pom.xml)). Va dichiarato esplicitamente.
2. **`@PathVariable UUID id` andava in errore a runtime**
   (`IllegalArgumentException: Name for argument ... not specified`):
   serve il flag `-parameters` al compilatore per conservare i nomi dei
   parametri via reflection — anche questo automatico solo ereditando da
   `spring-boot-starter-parent`.
3. **`createdAt`/`updatedAt` null** e **`LazyInitializationException`** su
   `GET /api/orders/{id}`: i due problemi di `persist()` vs `merge()` e
   `open-in-view`/`@EntityGraph` descritti sopra.

## Come avviarlo in locale

Presuppone l'infrastruttura del [docker-compose](../docker-compose.yml)
già attiva (`docker compose up -d` dalla root del repo).

```bash
mvn -pl order-service -am spring-boot:run
```

oppure, pacchettizzato:

```bash
mvn -pl order-service -am package
java -jar order-service/target/order-service.jar
```

L'app parte su `http://localhost:8081`. Health check:
`http://localhost:8081/actuator/health`.

## Test

```bash
mvn -pl order-service -am test
```

- `OrderServiceTest`: unit test del service layer con Mockito (nessun DB,
  nessun Kafka).
- `OrderServiceIntegrationTest`: end-to-end con Testcontainers (Postgres +
  Kafka reali, un'istanza dedicata per il test run, separata dai
  container di `docker-compose.yml`). Verifica sia la persistenza sia che
  l'evento venga effettivamente pubblicato sul topic con il payload
  atteso. Richiede Docker attivo.
