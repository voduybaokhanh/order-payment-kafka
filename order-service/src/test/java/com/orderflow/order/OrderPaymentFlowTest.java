package com.orderflow.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.kafka.KafkaContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.events.PaymentProcessed;
import com.orderflow.common.events.PaymentProcessed.Status;
import com.orderflow.common.events.Topics;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class OrderPaymentFlowTest {

    @Autowired MockMvc mvc;
    @Autowired KafkaContainer kafka;
    @Autowired KafkaTemplate<String, Object> template;
    @Autowired ObjectMapper mapper;

    @Test
    void paidResultMovesPendingOrderToPaid() throws Exception {
        UUID id = createOrder("c-paid", "50.00");
        sendPayment(id, Status.PAID);
        awaitStatus(id, "PAID");
    }

    @Test
    void declinedResultMovesOrderToPaymentFailed() throws Exception {
        UUID id = createOrder("c-declined", "99999.00");
        sendPayment(id, Status.DECLINED);
        awaitStatus(id, "PAYMENT_FAILED");
    }

    @Test
    void duplicateOrConflictingEventDoesNotOverwriteFinalStatus() throws Exception {
        UUID id = createOrder("c-dup", "10.00");
        sendPayment(id, Status.PAID);
        awaitStatus(id, "PAID");

        sendPayment(id, Status.PAID);
        sendPayment(id, Status.DECLINED);
        // Marker on another order proves the consumer already drained the two events above.
        UUID marker = createOrder("c-marker", "1.00");
        sendPayment(marker, Status.PAID);
        awaitStatus(marker, "PAID");

        assertThat(statusOf(id)).isEqualTo("PAID");
    }

    @Test
    void resultForUnknownOrderGoesToDltAfterRetriesExhausted() {
        UUID ghost = UUID.randomUUID();
        sendPayment(ghost, Status.PAID);

        var dlt = KafkaTestReader.awaitMatching(kafka.getBootstrapServers(),
                Topics.dlt(Topics.PAYMENTS_PROCESSED), r -> ghost.toString().equals(r.key()), Duration.ofSeconds(30));
        assertThat(dlt).as("record on payments.processed.DLT").isPresent();
    }

    @Test
    void orderListIsNewestFirstAndFiltersByCustomerId() throws Exception {
        String customer = "c-list-" + UUID.randomUUID();
        UUID first = createOrder(customer, "1.00");
        UUID second = createOrder(customer, "2.00");
        createOrder("someone-else", "3.00");

        String body = mvc.perform(get("/orders").param("customerId", customer))
                .andReturn().getResponse().getContentAsString();
        JsonNode list = mapper.readTree(body);

        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("id").asText()).isEqualTo(second.toString());
        assertThat(list.get(1).get("id").asText()).isEqualTo(first.toString());
    }

    private UUID createOrder(String customerId, String amount) throws Exception {
        String body = mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\",\"amount\":" + amount + "}"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(body).get("id").asText());
    }

    private void sendPayment(UUID orderId, Status status) {
        template.send(Topics.PAYMENTS_PROCESSED, orderId.toString(),
                new PaymentProcessed(UUID.randomUUID(), orderId, status, null, Instant.now()));
    }

    private String statusOf(UUID id) throws Exception {
        String body = mvc.perform(get("/orders/" + id)).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("status").asText();
    }

    private void awaitStatus(UUID id, String expected) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(statusOf(id)).isEqualTo(expected));
    }
}
