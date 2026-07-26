package com.oms.orderservice.service;

import com.oms.orderservice.domain.Order;
import com.oms.orderservice.domain.OrderStatus;
import com.oms.orderservice.dto.CreateOrderRequest;
import com.oms.orderservice.dto.OrderItemRequest;
import com.oms.orderservice.event.OrderPersistedEvent;
import com.oms.orderservice.exception.OrderNotFoundException;
import com.oms.orderservice.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderRepository, applicationEventPublisher);
    }

    @Test
    void createOrder_computesTotalAndPersistsWithPendingStatus() {
        var request = new CreateOrderRequest("customer-1", List.of(
                new OrderItemRequest("product-a", 2, new BigDecimal("10.00")),
                new OrderItemRequest("product-b", 1, new BigDecimal("5.50"))
        ));

        Order created = orderService.createOrder(request);

        assertThat(created.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(created.getTotalAmount()).isEqualByComparingTo("25.50");
        assertThat(created.getItems()).hasSize(2);
        verify(orderRepository).save(created);
        // any(OrderPersistedEvent.class) e non any(): ApplicationEventPublisher
        // ha due overload, publishEvent(ApplicationEvent) e publishEvent(Object).
        // Un any() "nudo" viene risolto a compile-time sull'overload sbagliato
        // (ApplicationEvent) mentre il codice reale chiama quello con Object,
        // e la verify fallisce con "wanted but not invoked" pur essendoci
        // un'invocazione registrata sull'altro overload. Tipizzare il matcher
        // risolve l'ambiguità.
        verify(applicationEventPublisher).publishEvent(any(OrderPersistedEvent.class));
    }

    @Test
    void getOrder_throwsWhenNotFound() {
        UUID missingId = UUID.randomUUID();
        when(orderRepository.findById(missingId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getOrder(missingId))
                .isInstanceOf(OrderNotFoundException.class);
    }
}
