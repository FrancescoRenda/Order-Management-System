package com.oms.orderservice.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.domain.Persistable;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * L'id è generato in application layer (non da un GeneratedValue del DB):
 * ci serve disponibile subito dopo la costruzione, sia per restituirlo al
 * chiamante REST in modo sincrono, sia come partition key dell'evento
 * Kafka pubblicato dopo il salvataggio, senza un secondo giro verso il DB.
 *
 * Questo però rompe l'euristica di default con cui Spring Data JPA decide
 * se save() deve fare un INSERT o un UPDATE: di norma controlla se l'id è
 * null (nuovo -> persist) o valorizzato (esistente -> merge). Con un id
 * assegnato a mano l'id non è MAI null, quindi senza correggere questa
 * euristica ogni save() verrebbe trattato come un merge su un'entità
 * "già esistente" — un giro in più (un SELECT prima dell'INSERT) e, nel
 * nostro caso, il motivo per cui i campi @CreatedDate/@LastModifiedDate
 * risultavano null sull'istanza restituita al chiamante (merge() applica
 * i callback JPA alla copia gestita che ritorna, non all'istanza
 * originale che continuiamo a usare). Implementare Persistable&lt;UUID&gt;
 * con un flag isNew esplicito ripristina la scelta corretta (persist).
 *
 * Niente equals/hashCode: su una entity JPA generarli da Lombok è rischioso
 * (rompono facilmente con i proxy Hibernate su relazioni lazy); qui non ci
 * serve identità applicativa oltre a quella di default.
 */
@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@EntityListeners(AuditingEntityListener.class)
public class Order implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // Non mappato su colonna: usato solo da Persistable.isNew() per dire a
    // Spring Data JPA "questa è un'istanza mai salvata, fai un persist()".
    // Torna false dopo il primo salvataggio o dopo un caricamento da DB,
    // cosa che conta se in futuro questa stessa istanza venisse riusata
    // per un save() successivo (es. transizione di stato PENDING -> CONFIRMED).
    @Transient
    private boolean isNew = true;

    private Order(UUID id, String customerId, List<OrderItem> items) {
        this.id = id;
        this.customerId = customerId;
        this.status = OrderStatus.PENDING;
        this.items = items;
        this.totalAmount = items.stream()
                .map(OrderItem::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        items.forEach(item -> item.assignTo(this));
    }

    public static Order create(String customerId, List<OrderItem> items) {
        return new Order(UUID.randomUUID(), customerId, items);
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNew = false;
    }
}
