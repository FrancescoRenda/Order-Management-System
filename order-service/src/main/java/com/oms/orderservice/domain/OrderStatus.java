package com.oms.orderservice.domain;

/**
 * PENDING -> CONFIRMED se stock riservato e pagamento completato.
 * PENDING -> CANCELLED se stock rifiutato oppure pagamento fallito.
 * La transizione viene decisa da order-service quando aggrega gli esiti di
 * inventory-service e payment-service (logica non ancora implementata in
 * questo step: qui un ordine nasce e resta PENDING).
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    CANCELLED
}
