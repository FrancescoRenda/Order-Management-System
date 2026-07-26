# Order Management System

Progetto portfolio: sistema di gestione ordini a microservizi con
comunicazione event-driven via **Kafka**, **database-per-service** e
pattern **SAGA coreografata** con compensazione. Costruito per dimostrare
competenze non coperte dal mio stack quotidiano (Java/Spring/JSF/Hibernate/
Oracle/Angular/Azure AD in ambito enterprise).

> Stato del progetto: in costruzione, un servizio alla volta. Questo
> README viene aggiornato ad ogni step. Attuale: `order-service` completo
> (API REST + persistenza + produzione `OrderCreated`) — vedi il suo
> [README](order-service/README.md) per le scelte tecniche nel dettaglio.

## Perché questo progetto

Nel mio lavoro attuale non uso messaging asincrono tra servizi né pattern
di consistenza distribuita: le applicazioni sono monolitiche o comunicano
in modo sincrono. Questo progetto è un ambiente controllato per
implementare (e poter spiegare a fondo in colloquio) i pattern che in un
contesto a microservizi diventano centrali: comunicazione per eventi,
isolamento dei dati per servizio, e gestione delle transazioni distribuite
senza 2PC.

## Architettura

```mermaid
flowchart LR
    subgraph Client
        FE[Angular Frontend]
    end

    FE -- "POST /orders" --> OS[order-service]
    FE -- "GET /orders/:id (polling)" --> OS

    OS -- "salva ordine PENDING" --> ODB[(orders_db)]
    OS -- "pubblica OrderCreated" --> T1[["topic: order-events"]]

    T1 -- consuma --> IS[inventory-service]
    T1 -- consuma --> PS[payment-service]

    IS -- "verifica/riserva stock" --> IDB[(inventory_db)]
    IS -- "pubblica StockReserved / StockRejected" --> T1

    PS -- "elabora pagamento (mock)" --> PDB[(payment_db)]
    PS -- "pubblica PaymentCompleted / PaymentFailed" --> T2[["topic: payment-events"]]

    T1 -- consuma esiti stock --> OS
    T2 -- consuma esiti pagamento --> OS
    OS -- "se PaymentFailed dopo stock riservato: pubblica StockReleased (compensazione)" --> T2
    T2 -- consuma --> IS

    T1 -- consuma --> NS[notification-service]
    T2 -- consuma --> NS
    NS -- "logga/simula notifica" --> LOG[/log/]
```

**Perché SAGA coreografata e non orchestrata**: con 3 servizi partecipanti
e un flusso lineare (riserva stock + pagamento in parallelo, poi
aggregazione), un orchestratore centrale (es. Camunda o un saga-service
dedicato) sarebbe overengineering. La coreografia — ogni servizio reagisce
agli eventi altrui senza un coordinatore centrale — è la scelta più
semplice che dimostra comunque il pattern. Lo svantaggio che so spiegare
in colloquio: la logica del flusso complessivo non è in un unico posto ma
distribuita tra i consumer, il che rende più difficile capire "cosa
succede dopo" solo leggendo un servizio.

### Servizi

| Servizio | Responsabilità | Database | Topic pubblicati | Topic consumati |
|---|---|---|---|---|
| `order-service` | Crea ordini, aggrega gli esiti, stato finale ordine | `orders_db` | `order-events` | `order-events`, `payment-events` |
| `inventory-service` | Verifica/riserva stock, rilascia su compensazione | `inventory_db` | `order-events` (esiti stock) | `order-events`, `payment-events` (per `StockReleased`) |
| `payment-service` | Elabora pagamento mock | `payment_db` | `payment-events` | `order-events` |
| `notification-service` | Logga/simula notifica esito | nessuno (stateless) | — | `order-events`, `payment-events` |

Nota sui topic: `order-events` porta sia `OrderCreated` (pubblicato da
order-service) sia gli esiti dello stock (`StockReserved`/`StockRejected`,
pubblicati da inventory-service). Sono nello stesso topic perché
riguardano lo stesso aggregato concettuale (l'ordine) e la stessa
partition key (`orderId`) — tenerli insieme preserva l'ordinamento tra
"ordine creato" e "stock riservato per quell'ordine". `payment-events` è
separato perché riguarda un bounded context diverso (pagamenti) con un
proprio ciclo di vita, e in un sistema reale potrebbe avere policy di
retention, ACL o volumi di traffico differenti.

### Stati dell'ordine

```
PENDING --> CONFIRMED   (stock riservato E pagamento completato)
PENDING --> CANCELLED   (stock rifiutato OPPURE pagamento fallito)
```

Il caso interessante da discutere in colloquio è la compensazione: se lo
stock viene riservato ma il pagamento fallisce dopo, `order-service`
porta l'ordine a `CANCELLED` e pubblica un evento che dice a
`inventory-service` di rilasciare la riserva già fatta — non c'è
transazione distribuita, c'è un'azione correttiva esplicita innescata da
un evento.

## Struttura del repository

```
order-management-system/
├── pom.xml                    # parent Maven (packaging pom, dependency management)
├── docker-compose.yml         # Kafka (KRaft) + un Postgres per servizio
├── order-service/             # fatto: API REST, persistenza, produce OrderCreated
├── inventory-service/         # (prossimo step)
├── payment-service/           # (a seguire)
├── notification-service/      # (a seguire)
└── order-management-frontend/ # Angular (ultimo step)
```

Ogni servizio è un modulo Maven indipendente con il proprio `pom.xml`,
aggiunto al parent (`<modules>`) solo quando viene effettivamente creato —
niente moduli segnaposto vuoti nel reactor.

## Come far girare il progetto in locale

Prerequisiti: Docker Desktop, JDK 21, Maven 3.9+ (o il wrapper `./mvnw`
una volta aggiunto), Node.js 20+ per il frontend (quando sarà presente).

1. Avviare l'infrastruttura (Kafka + i tre Postgres):

   ```bash
   docker compose up -d
   ```

   Verifica che tutto sia sano:

   ```bash
   docker compose ps
   ```

   Tutti i servizi devono risultare `healthy`. `kafka-init` è previsto che
   finisca ed esca con stato `exited (0)`: è un job una tantum che crea i
   topic, non un servizio long-running.

2. UI Kafka (topic, partizioni, messaggi, consumer group) disponibile su
   [http://localhost:8090](http://localhost:8090).

3. I database Postgres sono raggiungibili da host per debug/ispezione con
   un client SQL:

   | Servizio | Host | Porta | Database | Utente | Password |
   |---|---|---|---|---|---|
   | order-db | localhost | 5432 | orders_db | order_user | order_pass |
   | inventory-db | localhost | 5433 | inventory_db | inventory_user | inventory_pass |
   | payment-db | localhost | 5434 | payment_db | payment_user | payment_pass |

   (Credenziali di sviluppo locale, non pensate per essere sicure — va
   bene così per un progetto portfolio, ma lo dico esplicitamente perché
   in un contesto bancario reale sarebbe un problema da segnalare.)

4. Avviare i singoli servizi Spring Boot da IDE o con
   `mvn spring-boot:run` (istruzioni dettagliate nel README di ciascun
   servizio, mano a mano che vengono creati).

5. Per fermare tutto e ripulire i volumi (reset completo dei dati):

   ```bash
   docker compose down -v
   ```

## Stack tecnico

- **Java 21**, **Spring Boot 3.4**
- **Spring Kafka** per produzione/consumo eventi
- **Spring Data JPA** + **Postgres** per la persistenza per-servizio
- **Docker Compose** per l'infrastruttura locale (Kafka in modalità KRaft,
  senza Zookeeper)
- **Angular** per il frontend minimale (creazione ordini + stato via
  polling)

## Roadmap del progetto (per step)

- [x] Scaffolding: parent Maven, `docker-compose.yml`, struttura repo
- [x] `order-service`: API REST, persistenza, produzione `OrderCreated`
- [ ] `inventory-service`: consumo evento, riserva stock, idempotenza
- [ ] `payment-service`: consumo evento, pagamento mock
- [ ] Logica di aggregazione stato ordine + compensazione SAGA in `order-service`
- [ ] `notification-service`
- [ ] Frontend Angular
- [ ] README per singolo servizio + rifinitura documentazione generale
