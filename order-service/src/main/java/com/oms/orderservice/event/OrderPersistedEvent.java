package com.oms.orderservice.event;

import com.oms.orderservice.domain.Order;

/**
 * Evento Spring interno (NON un evento Kafka) pubblicato subito dopo
 * order.save() nella stessa transazione. Serve solo a differire la
 * pubblicazione su Kafka a dopo il commit del DB, tramite un
 * @TransactionalEventListener(phase = AFTER_COMMIT) — vedi
 * kafka.OrderCreatedEventListener.
 *
 * Perché: senza questo passaggio, se il metodo che salva l'ordine va in
 * rollback dopo aver "pubblicato" l'evento (es. per un errore successivo
 * nella stessa transazione), l'evento Kafka partirebbe comunque per un
 * ordine che nel DB non esiste.
 *
 * Limite noto: questo NON risolve il problema del dual write in generale.
 * DB e Kafka restano due sistemi non transazionali tra loro: un crash del
 * processo esattamente tra il commit e la pubblicazione perderebbe
 * comunque l'evento. La soluzione completa è il transactional outbox
 * pattern (scrivere l'evento in una tabella outbox nella STESSA
 * transazione dell'ordine, e un processo separato — polling o CDC con
 * Debezium — che la legge e pubblica su Kafka con retry, garantendo
 * "almeno una volta" senza mai perdere eventi). Non l'ho implementato per
 * tenere lo scope gestibile, ma è un compromesso che so argomentare.
 */
public record OrderPersistedEvent(Order order) {
}
