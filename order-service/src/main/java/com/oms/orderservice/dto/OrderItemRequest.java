package com.oms.orderservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * unitPrice arriva dal client perché in questo progetto non esiste un
 * product-catalog-service da interrogare per il prezzo: è una
 * semplificazione consapevole per restare a 4 servizi. In un sistema
 * reale il prezzo non sarebbe mai attendibile se fornito dal client
 * (trust boundary), andrebbe risolto lato server da un servizio prodotti.
 */
public record OrderItemRequest(

        @NotBlank(message = "productId è obbligatorio")
        String productId,

        @NotNull
        @Positive(message = "la quantità deve essere maggiore di zero")
        Integer quantity,

        @NotNull
        @DecimalMin(value = "0.01", message = "il prezzo unitario deve essere maggiore di zero")
        BigDecimal unitPrice
) {
}
