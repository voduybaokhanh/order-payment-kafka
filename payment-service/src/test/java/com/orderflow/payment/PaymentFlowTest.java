package com.orderflow.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.orderflow.common.events.OrderCreated;
import com.orderflow.common.events.Topics;

@SpringBootTest
@Import({ TestcontainersConfig.class, PaymentFlowTest.FlakyGatewayConfig.class })
class PaymentFlowTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    /** Fails the first N calls per order, then behaves like the real simulated gateway. */
    static class FlakyGateway implements PaymentGateway {
        final Map<UUID, Integer> failuresLeft = new ConcurrentHashMap<>();
        private final PaymentGateway real = new SimulatedPaymentGateway();

        @Override
        public Decision decide(UUID orderId, BigDecimal amount) {
            Integer left = failuresLeft.get(orderId);
            if (left != null && left > 0) {
                failuresLeft.put(orderId, left - 1);
                throw new IllegalStateException("gateway down for " + orderId);
            }
            return real.decide(orderId, amount);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FlakyGatewayConfig {
        @Bean
        @Primary
        FlakyGateway flakyGateway() {
            return new FlakyGateway();
        }
    }

    @Autowired KafkaTemplate<String, Object> kafkaTemplate;
    @Autowired KafkaContainer kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired FlakyGateway gateway;

    @Test
    void validOrderIsPaidAndResultIsPublished() throws Exception {
        UUID orderId = send("100.00");

        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(orderId)).isEqualTo("PAID"));
        var results = awaitResults(orderId, 1);

        JsonNode event = KafkaTestReader.json(results.get(0).value());
        assertThat(event.get("orderId").asText()).isEqualTo(orderId.toString());
        assertThat(event.get("status").asText()).isEqualTo("PAID");
        assertThat(event.get("reason").isNull()).isTrue();
    }

    @Test
    void amountOverLimitIsDeclinedWithReason() throws Exception {
        UUID orderId = send("10000.01");

        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(orderId)).isEqualTo("DECLINED"));
        JsonNode event = KafkaTestReader.json(awaitResults(orderId, 1).get(0).value());
        assertThat(event.get("status").asText()).isEqualTo("DECLINED");
        assertThat(event.get("reason").asText()).isEqualTo("amount exceeds limit");
        assertThat(jdbc.queryForObject("select reason from payments where order_id = ?", String.class, orderId))
                .isEqualTo("amount exceeds limit");
    }

    @Test
    void orderCreatedDeliveredTwiceCreatesOnePaymentAndConsistentResult() throws Exception {
        var event = event("50.00");
        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();
        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();

        var results = awaitResults(event.orderId(), 2);

        assertThat(countPayments(event.orderId())).isEqualTo(1);
        assertThat(results).allSatisfy(r -> {
            assertThat(KafkaTestReader.json(r.value()).get("status").asText()).isEqualTo("PAID");
            assertThat(r.key()).isEqualTo(event.orderId().toString());
        });
    }

    @Test
    void gatewayFailingTwiceThenSucceedingYieldsOnePaidPaymentViaRetry() throws Exception {
        var event = event("70.00");
        gateway.failuresLeft.put(event.orderId(), 2);
        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();

        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(event.orderId())).isEqualTo("PAID"));
        awaitResults(event.orderId(), 1);
        assertThat(countPayments(event.orderId())).isEqualTo(1);
        assertThat(gateway.failuresLeft.get(event.orderId())).isZero();
    }

    @Test
    void gatewayAlwaysFailingSendsRecordToDltAfterRetriesAndCreatesNoPayment() throws Exception {
        var event = event("80.00");
        gateway.failuresLeft.put(event.orderId(), Integer.MAX_VALUE);
        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();

        await().atMost(WAIT).untilAsserted(() -> assertThat(
                KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.ORDERS_CREATED + ".DLT", Duration.ofSeconds(1))
                        .stream().filter(r -> event.orderId().toString().equals(r.key())).toList()).hasSize(1));

        assertThat(countPayments(event.orderId())).isZero();
        assertThat(KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.PAYMENTS_PROCESSED, Duration.ofSeconds(1))
                .stream().filter(r -> event.orderId().toString().equals(r.key()))).isEmpty();
    }

    @Test
    void nonJsonBytesGoToDltVerbatimAndListenerStillHandlesNextEvent() throws Exception {
        String poison = "not-json-" + UUID.randomUUID();
        var props = Map.<String, Object>of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        try (var producer = new KafkaProducer<String, String>(props)) {
            producer.send(new ProducerRecord<>(Topics.ORDERS_CREATED, "poison", poison)).get();
        }

        await().atMost(WAIT).untilAsserted(() -> assertThat(
                KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.ORDERS_CREATED + ".DLT", Duration.ofSeconds(1))
                        .stream().map(ConsumerRecord::value)).contains(poison));

        UUID orderId = send("5.00");
        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(orderId)).isEqualTo("PAID"));
    }

    private OrderCreated event(String amount) {
        return new OrderCreated(UUID.randomUUID(), UUID.randomUUID(), "c-1", new BigDecimal(amount), Instant.now());
    }

    private UUID send(String amount) throws Exception {
        var event = event(amount);
        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();
        return event.orderId();
    }

    private String statusOf(UUID orderId) {
        return jdbc.query("select status from payments where order_id = ?", (rs, i) -> rs.getString(1), orderId)
                .stream().findFirst().orElse(null);
    }

    private int countPayments(UUID orderId) {
        return jdbc.queryForObject("select count(*) from payments where order_id = ?", Integer.class, orderId);
    }

    /** Waits until exactly {@code expected} results for the order are visible on payments.processed. */
    private List<ConsumerRecord<String, String>> awaitResults(UUID orderId, int expected) {
        var holder = new Object() { List<ConsumerRecord<String, String>> found = List.of(); };
        await().atMost(WAIT).untilAsserted(() -> {
            holder.found = KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.PAYMENTS_PROCESSED, Duration.ofSeconds(1))
                    .stream().filter(r -> orderId.toString().equals(r.key())).toList();
            assertThat(holder.found).hasSize(expected);
        });
        return holder.found;
    }
}
