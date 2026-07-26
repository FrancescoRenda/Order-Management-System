package com.oms.orderservice.repository;

import com.oms.orderservice.domain.Order;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * items è una @OneToMany lazy per default. Con spring.jpa.open-in-view=false
 * la sessione Hibernate si chiude alla fine della transazione del service:
 * se il chiamante (es. il controller) accede a order.getItems() fuori da
 * quella transazione su un'entità caricata "al bisogno", Hibernate lancia
 * LazyInitializationException. @EntityGraph forza il fetch di items nella
 * stessa query, dentro la transazione — la soluzione corretta è caricare
 * subito ciò che serve, non riaprire la sessione (anti-pattern
 * Open-Session-In-View, che nasconde N+1 query e problemi di performance).
 */
public interface OrderRepository extends JpaRepository<Order, UUID> {

    @Override
    @EntityGraph(attributePaths = "items")
    Optional<Order> findById(UUID id);

    @EntityGraph(attributePaths = "items")
    List<Order> findByCustomerId(String customerId);

    @Override
    @EntityGraph(attributePaths = "items")
    List<Order> findAll();
}
