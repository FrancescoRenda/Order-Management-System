package com.oms.orderservice.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateOrderRequest(

        @NotBlank(message = "customerId è obbligatorio")
        String customerId,

        @NotEmpty(message = "un ordine deve contenere almeno un articolo")
        @Size(max = 50, message = "troppi articoli in un singolo ordine")
        @Valid
        List<OrderItemRequest> items
) {
}
