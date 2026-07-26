package com.oms.orderservice.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Contratto pubblicato sul topic "order-events" quando un ordine viene
 * creato. Vive solo qui, in order-service: niente libreria condivisa
 * importata anche da inventory-service/payment-service.
 *
 * Perché non condividerlo: una libreria comune eviterebbe di duplicare
 * questa definizione, ma accoppierebbe a compile-time servizi pensati per
 * essere deployabili in modo indipendente — un cambio alla libreria
 * costringerebbe a ricompilare e ridistribuire tutti i consumer insieme.
 * Ogni consumer si terrà la propria copia minima (solo i campi che gli
 * servono) dello stesso schema JSON: è il prezzo dell'indipendenza tra
 * servizi. In un sistema con più team in produzione la soluzione più
 * robusta sarebbe Avro/Protobuf con uno Schema Registry, che dà un
 * contratto verificato senza accoppiamento a livello di codice Java; qui
 * non lo introduco per non aggiungere un altro componente infrastrutturale
 * a un progetto già abbastanza ampio.
 *
 * eventId è distinto da orderId: identifica *questo specifico evento*
 * (utile ai consumer per la deduplicazione/idempotenza), mentre orderId
 * identifica l'aggregato a cui l'evento si riferisce ed è anche la
 * partition key con cui viene pubblicato.
 */
public record OrderCreatedEvent(
        UUID eventId,
        UUID orderId,
        String customerId,
        List<OrderItemPayload> items,
        BigDecimal totalAmount,
        Instant occurredAt
) {
    public record OrderItemPayload(
            String productId,
            Integer quantity,
            BigDecimal unitPrice
    ) {
    }
}
