package com.oms.orderservice.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nomi dei topic esternalizzati in configurazione invece che come costanti
 * hard-coded: permette di usare nomi diversi tra ambienti (es. suffisso
 * -dev/-prod) senza toccare il codice.
 */
@ConfigurationProperties(prefix = "oms.kafka.topics")
public record KafkaTopicsProperties(String orderEvents) {
}
