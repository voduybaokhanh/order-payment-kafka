package com.orderflow.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.aws.AwsProperties;
import com.orderflow.common.events.OrderCreated;
import com.orderflow.common.events.ReceiptReady;
import com.orderflow.common.events.Topics;

import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

// Same @Import as PaymentFlowTest so Spring reuses its context (one Postgres, Kafka and emulator for both classes).
@SpringBootTest
@Import({ TestcontainersConfig.class, PaymentFlowTest.FlakyGatewayConfig.class })
class ReceiptArchiveTest {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired KafkaTemplate<String, Object> kafkaTemplate;
    @Autowired KafkaContainer kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired S3Client s3;
    @Autowired SqsClient sqs;
    @Autowired AwsProperties aws;

    @Test
    void paidPaymentWritesReceiptToS3AndSendsSqsMessage() throws Exception {
        var event = send("100.00");

        await().atMost(WAIT).untilAsserted(() -> assertThat(receipt(event.orderId())).isNotNull());
        JsonNode receipt = JSON.readTree(receipt(event.orderId()));
        assertThat(receipt.get("orderId").asText()).isEqualTo(event.orderId().toString());
        assertThat(receipt.get("status").asText()).isEqualTo("PAID");
        assertThat(receipt.get("amount").decimalValue()).isEqualByComparingTo("100.00");

        var messages = awaitMessages(event.orderId(), 1);
        var body = JSON.readValue(messages.get(0).body(), ReceiptReady.class);
        assertThat(body).isEqualTo(new ReceiptReady(event.orderId(), "receipts/" + event.orderId() + ".json"));
    }

    @Test
    void eventDeliveredTwiceOverwritesSameKeyWithIdenticalContent() throws Exception {
        var event = event("50.00");
        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();
        await().atMost(WAIT).untilAsserted(() -> assertThat(receipt(event.orderId())).isNotNull());
        String first = receipt(event.orderId());

        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();
        awaitMessages(event.orderId(), 2); // second delivery finished its S3 + SQS steps

        assertThat(receipt(event.orderId())).isEqualTo(first);
        var keys = s3.listObjectsV2(ListObjectsV2Request.builder().bucket(aws.receiptsBucket())
                .prefix("receipts/" + event.orderId()).build()).contents().stream().map(S3Object::key).toList();
        assertThat(keys).containsExactly("receipts/" + event.orderId() + ".json");
    }

    @Test
    void s3FailureSendsRecordToDltButPaymentIsStillSaved() throws Exception {
        // Dropping the bucket makes PutObject fail with NoSuchBucket, standing in for an S3 outage.
        s3.listObjectsV2(r -> r.bucket(aws.receiptsBucket())).contents()
                .forEach(o -> s3.deleteObject(r -> r.bucket(aws.receiptsBucket()).key(o.key())));
        s3.deleteBucket(b -> b.bucket(aws.receiptsBucket()));
        try {
            var event = send("80.00");

            await().atMost(WAIT).untilAsserted(() -> assertThat(
                    KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.dlt(Topics.ORDERS_CREATED), Duration.ofSeconds(1))
                            .stream().filter(r -> event.orderId().toString().equals(r.key())).toList()).hasSize(1));
            assertThat(jdbc.queryForObject("select status from payments where order_id = ?", String.class, event.orderId()))
                    .isEqualTo("PAID");
        } finally {
            s3.createBucket(b -> b.bucket(aws.receiptsBucket()));
        }
    }

    @Test
    void shouldDeadLetterEventAndKeepPaymentWhenSqsSendFails() throws Exception {
        // Deleting the queue makes SendMessage fail with QueueDoesNotExist after S3 PutObject succeeded.
        String queueUrl = sqs.getQueueUrl(r -> r.queueName(aws.receiptQueue())).queueUrl();
        sqs.deleteQueue(r -> r.queueUrl(queueUrl));
        try {
            var event = send("90.00");

            await().atMost(WAIT).untilAsserted(() -> assertThat(
                    KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.dlt(Topics.ORDERS_CREATED), Duration.ofSeconds(1))
                            .stream().filter(r -> event.orderId().toString().equals(r.key())).toList()).hasSize(1));
            assertThat(receipt(event.orderId())).isNotNull(); // S3 step succeeded before SQS failed
            assertThat(jdbc.queryForObject("select count(*) from payments where order_id = ?", Integer.class, event.orderId()))
                    .isEqualTo(1);
        } finally {
            // Same shape as ReceiptResourcesInitializer, so later tests still see the redrive policy.
            String dlqUrl = sqs.getQueueUrl(r -> r.queueName(AwsProperties.dlq(aws.receiptQueue()))).queueUrl();
            String dlqArn = sqs.getQueueAttributes(q -> q.queueUrl(dlqUrl).attributeNames(QueueAttributeName.QUEUE_ARN))
                    .attributes().get(QueueAttributeName.QUEUE_ARN);
            String redrive = "{\"deadLetterTargetArn\":\"" + dlqArn + "\",\"maxReceiveCount\":\""
                    + AwsProperties.MAX_RECEIVE_COUNT + "\"}";
            sqs.createQueue(q -> q.queueName(aws.receiptQueue()).attributes(Map.of(QueueAttributeName.REDRIVE_POLICY, redrive)));
        }
    }

    @Test
    void messageReceivedBeyondMaxReceiveCountMovesToDlq() {
        String queueUrl = sqs.getQueueUrl(r -> r.queueName(aws.receiptQueue())).queueUrl();
        String dlqUrl = sqs.getQueueUrl(r -> r.queueName(AwsProperties.dlq(aws.receiptQueue()))).queueUrl();
        String body = "poison-" + UUID.randomUUID();
        sqs.sendMessage(r -> r.queueUrl(queueUrl).messageBody(body));

        await().atMost(WAIT).untilAsserted(() -> {
            // Receive without deleting and with no visibility timeout: every receive counts toward maxReceiveCount.
            sqs.receiveMessage(r -> r.queueUrl(queueUrl).maxNumberOfMessages(10).visibilityTimeout(0));
            var inDlq = sqs.receiveMessage(r -> r.queueUrl(dlqUrl).maxNumberOfMessages(10).visibilityTimeout(0)).messages();
            assertThat(inDlq).extracting(Message::body).contains(body);
        });
    }

    private OrderCreated event(String amount) {
        return new OrderCreated(UUID.randomUUID(), UUID.randomUUID(), "c-1", new BigDecimal(amount), Instant.now());
    }

    private OrderCreated send(String amount) throws Exception {
        var event = event(amount);
        kafkaTemplate.send(Topics.ORDERS_CREATED, event.orderId().toString(), event).get();
        return event;
    }

    /** Receipt body, or null while the object does not exist. */
    private String receipt(UUID orderId) {
        try {
            return s3.getObject(r -> r.bucket(aws.receiptsBucket()).key("receipts/" + orderId + ".json"),
                    ResponseTransformer.toBytes()).asUtf8String();
        } catch (software.amazon.awssdk.services.s3.model.NoSuchKeyException e) {
            return null;
        }
    }

    /** Collects messages for the order until {@code expected} arrived; others' messages stay hidden by the visibility timeout. */
    private List<Message> awaitMessages(UUID orderId, int expected) {
        String queueUrl = sqs.getQueueUrl(r -> r.queueName(aws.receiptQueue())).queueUrl();
        var found = new ArrayList<Message>();
        await().atMost(WAIT).untilAsserted(() -> {
            sqs.receiveMessage(r -> r.queueUrl(queueUrl).maxNumberOfMessages(10).visibilityTimeout(60)).messages().stream()
                    .filter(m -> m.body().contains(orderId.toString())).forEach(found::add);
            assertThat(found).hasSize(expected);
        });
        return found;
    }
}
