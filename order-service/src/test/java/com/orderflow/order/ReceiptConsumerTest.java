package com.orderflow.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.aws.AwsEmulatorTestConfig;
import com.orderflow.common.aws.AwsProperties;
import com.orderflow.common.events.ReceiptReady;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;

// Short poll and visibility timeout so redeliveries (and the move to the DLQ) happen within seconds.
@SpringBootTest(properties = {
        "orderflow.aws.provision-resources=true",
        "orderflow.aws.receipt-consumer.enabled=true",
        "orderflow.aws.receipt-consumer.wait-time-seconds=1",
        "orderflow.aws.receipt-consumer.visibility-timeout-seconds=1" })
@AutoConfigureMockMvc
@Import({ TestcontainersConfig.class, AwsEmulatorTestConfig.class })
class ReceiptConsumerTest {

    private static final Duration WAIT = Duration.ofSeconds(40);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired SqsClient sqs;
    @Autowired AwsProperties aws;

    @Test
    void receiptReadyMessageSetsReceiptKeyOnOrder() throws Exception {
        UUID orderId = createOrder();
        mvc.perform(get("/orders/" + orderId)).andExpect(jsonPath("$.receiptKey").isEmpty());

        sendReceipt(new ReceiptReady(orderId, ReceiptReady.keyFor(orderId)));

        awaitReceiptKey(orderId, ReceiptReady.keyFor(orderId));
    }

    @Test
    void duplicateMessageIsHarmless() throws Exception {
        UUID orderId = createOrder();
        var event = new ReceiptReady(orderId, ReceiptReady.keyFor(orderId));

        sendReceipt(event);
        awaitReceiptKey(orderId, event.receiptKey());
        sendReceipt(event);
        // A later message on the same queue proves the duplicate was consumed before we assert.
        UUID marker = createOrder();
        sendReceipt(new ReceiptReady(marker, ReceiptReady.keyFor(marker)));
        awaitReceiptKey(marker, ReceiptReady.keyFor(marker));

        mvc.perform(get("/orders/" + orderId)).andExpect(jsonPath("$.receiptKey").value(event.receiptKey()));
    }

    @Test
    void messageForUnknownOrderIsNotDeletedAndLandsInDlq() throws Exception {
        String body = mapper.writeValueAsString(new ReceiptReady(UUID.randomUUID(), "receipts/unknown.json"));
        sqs.sendMessage(r -> r.queueUrl(queueUrl(aws.receiptQueue())).messageBody(body));

        awaitInDlq(body);
    }

    @Test
    void malformedBodyDoesNotStopTheConsumer() throws Exception {
        String malformed = "{not-json-" + UUID.randomUUID();
        sqs.sendMessage(r -> r.queueUrl(queueUrl(aws.receiptQueue())).messageBody(malformed));
        UUID orderId = createOrder();
        sendReceipt(new ReceiptReady(orderId, ReceiptReady.keyFor(orderId)));

        awaitReceiptKey(orderId, ReceiptReady.keyFor(orderId));
        awaitInDlq(malformed); // kept, not deleted, so it ends in the DLQ
    }

    private UUID createOrder() throws Exception {
        String body = mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"c-1\",\"amount\":10.00}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(body).get("id").asText());
    }

    private void sendReceipt(ReceiptReady event) throws Exception {
        String body = mapper.writeValueAsString(event);
        sqs.sendMessage(r -> r.queueUrl(queueUrl(aws.receiptQueue())).messageBody(body));
    }

    private void awaitReceiptKey(UUID orderId, String key) {
        await().atMost(WAIT).untilAsserted(() -> mvc.perform(get("/orders/" + orderId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.receiptKey").value(key)));
    }

    private void awaitInDlq(String body) {
        String dlqUrl = queueUrl(AwsProperties.dlq(aws.receiptQueue()));
        await().atMost(WAIT).untilAsserted(() -> assertThat(
                sqs.receiveMessage(r -> r.queueUrl(dlqUrl).maxNumberOfMessages(10).visibilityTimeout(0)).messages())
                .extracting(Message::body).contains(body));
    }

    private String queueUrl(String name) {
        return sqs.getQueueUrl(r -> r.queueName(name)).queueUrl();
    }
}
