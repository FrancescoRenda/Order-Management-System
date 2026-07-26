package com.oms.orderservice.service;

import com.oms.orderservice.domain.Order;
import com.oms.orderservice.domain.OrderItem;
import com.oms.orderservice.dto.CreateOrderRequest;
import com.oms.orderservice.dto.OrderItemRequest;
import com.oms.orderservice.event.OrderPersistedEvent;
import com.oms.orderservice.exception.OrderNotFoundException;
import com.oms.orderservice.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Transactional
    public Order createOrder(CreateOrderRequest request) {
        List<OrderItem> items = request.items().stream()
                .map(this::toOrderItem)
                .toList();

        Order order = Order.create(request.customerId(), items);
        orderRepository.save(order);

        // Pubblicato qui, ma consegnato a Kafka solo dopo il commit di
        // questa transazione (vedi OrderCreatedEventListener).
        applicationEventPublisher.publishEvent(new OrderPersistedEvent(order));

        return order;
    }

    @Transactional(readOnly = true)
    public Order getOrder(UUID orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    @Transactional(readOnly = true)
    public List<Order> getOrdersByCustomer(String customerId) {
        return orderRepository.findByCustomerId(customerId);
    }

    @Transactional(readOnly = true)
    public List<Order> getAllOrders() {
        return orderRepository.findAll();
    }

    private OrderItem toOrderItem(OrderItemRequest request) {
        return OrderItem.of(request.productId(), request.quantity(), request.unitPrice());
    }
}
