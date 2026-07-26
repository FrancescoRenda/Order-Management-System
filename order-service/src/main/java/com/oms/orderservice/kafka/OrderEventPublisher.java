package com.oms.orderservice.kafka;

import com.oms.orderservice.domain.Order;
import com.oms.orderservice.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventPublisher {

    // Header separato dal payload: permette in futuro a un consumer che
    // legge più tipi di evento dallo stesso topic (order-events porterà
    // anche StockReserved/StockRejected da inventory-service) di fare
    // routing leggendo solo l'header, senza deserializzare tutto il body
    // per capire di che evento si tratta.
    private static final String EVENT_TYPE_HEADER = "eventType";
    private static final String EVENT_TYPE_ORDER_CREATED = "OrderCreated";

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final KafkaTopicsProperties topics;

    public void publishOrderCreated(Order order) {
        var payload = new OrderCreatedEvent(
                UUID.randomUUID(),
                order.getId(),
                order.getCustomerId(),
                order.getItems().stream()
                        .map(item -> new OrderCreatedEvent.OrderItemPayload(
                                item.getProductId(), item.getQuantity(), item.getUnitPrice()))
                        .toList(),
                order.getTotalAmount(),
                Instant.now()
        );

        // Key = orderId: garantisce che tutti gli eventi relativi allo
        // stesso ordine finiscano nella stessa partizione e vengano quindi
        // consumati in ordine da un dato consumer group. Ordini diversi
        // possono finire su partizioni diverse e quindi essere processati
        // in parallelo.
        var message = MessageBuilder
                .withPayload(payload)
                .setHeader(KafkaHeaders.TOPIC, topics.orderEvents())
                .setHeader(KafkaHeaders.KEY, order.getId().toString())
                .setHeader(EVENT_TYPE_HEADER, EVENT_TYPE_ORDER_CREATED.getBytes(StandardCharsets.UTF_8))
                .build();

        kafkaTemplate.send(message).whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("Pubblicazione OrderCreated fallita per ordine {}", order.getId(), ex);
            } else {
                log.info("OrderCreated pubblicato per ordine {} (partizione {})",
                        order.getId(), result.getRecordMetadata().partition());
            }
        });
    }
}
