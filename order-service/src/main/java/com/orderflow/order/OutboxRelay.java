package com.orderflow.order;

import java.time.Clock;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.events.OrderCreated;

/**
 * Publishes outbox rows to Kafka. A row is marked sent only after the broker acks it, so delivery is
 * at-least-once (a crash between ack and commit republishes); payment-service is idempotent per order.
 * shortcut: polling relay and OrderCreated is the only payload type, upgrade to CDC (Debezium) or a type column.
 */
@Component
class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long PUBLISH_TIMEOUT_SECONDS = 10;

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, Object> kafka;
    private final ObjectMapper json;
    private final Clock clock;

    OutboxRelay(OutboxRepository outbox, KafkaTemplate<String, Object> kafka, ObjectMapper json, Clock clock) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.json = json;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${orderflow.outbox.poll-interval-ms:100}")
    @Transactional
    void publishPending() {
        for (OutboxEvent event : outbox.lockUnsentBatch()) {
            try {
                var payload = json.readValue(event.getPayload(), OrderCreated.class);
                kafka.send(event.getTopic(), event.getKey(), payload).get(PUBLISH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (JsonProcessingException | ExecutionException | TimeoutException | RuntimeException e) {
                // Stop the batch so events of one key are never reordered; the next tick retries this row.
                log.error("outbox.publish.failed eventId={} topic={} key={}",
                        event.getId(), event.getTopic(), event.getKey(), e);
                return;
            }
            event.markSent(clock.instant());
        }
    }
}
