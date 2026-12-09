package com.orderflow.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.aws.AwsProperties;
import com.orderflow.common.events.ReceiptReady;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;

/**
 * Long-polls the receipt-ready queue and stores the receipt key on the order.
 *
 * <p>A message is deleted only after the DB update committed. Anything that fails (malformed body, unknown order,
 * DB error) leaves the message in the queue: SQS redelivers it after the visibility timeout and moves it to the
 * DLQ after maxReceiveCount, so a bad message can neither crash the poller nor be lost.
 */
@Component
@ConditionalOnProperty(name = "orderflow.aws.receipt-consumer.enabled", havingValue = "true")
class ReceiptConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ReceiptConsumer.class);
    private static final long ERROR_BACKOFF_MS = 2_000;

    private final SqsClient sqs;
    private final AwsProperties aws;
    private final OrderService orders;
    private final ObjectMapper json;
    private final int waitSeconds;
    private final int visibilitySeconds;

    private volatile boolean running;
    private Thread poller;

    ReceiptConsumer(SqsClient sqs, AwsProperties aws, OrderService orders, ObjectMapper json,
            @Value("${orderflow.aws.receipt-consumer.wait-time-seconds}") int waitSeconds,
            @Value("${orderflow.aws.receipt-consumer.visibility-timeout-seconds}") int visibilitySeconds) {
        this.sqs = sqs;
        this.aws = aws;
        this.orders = orders;
        this.json = json;
        this.waitSeconds = waitSeconds;
        this.visibilitySeconds = visibilitySeconds;
    }

    @Override
    public void start() {
        running = true;
        poller = new Thread(this::pollLoop, "receipt-consumer");
        poller.setDaemon(true);
        poller.start();
    }

    @Override
    public void stop() {
        running = false;
        if (poller != null) {
            poller.interrupt();
            try {
                poller.join(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void pollLoop() {
        String queueUrl = null;
        while (running) {
            try {
                if (queueUrl == null) {
                    queueUrl = sqs.getQueueUrl(r -> r.queueName(aws.receiptQueue())).queueUrl();
                    log.info("receipt.consumer.started queue={} queueUrl={} waitSeconds={} visibilitySeconds={}",
                            aws.receiptQueue(), queueUrl, waitSeconds, visibilitySeconds);
                }
                String url = queueUrl;
                var response = sqs.receiveMessage(r -> r.queueUrl(url).maxNumberOfMessages(10)
                        .waitTimeSeconds(waitSeconds).visibilityTimeout(visibilitySeconds));
                for (Message message : response.messages()) {
                    handle(url, message);
                }
            } catch (Exception e) {
                if (!running) {
                    return; // interrupted by stop()
                }
                log.error("receipt.consumer.poll.failed queue={} error={}", aws.receiptQueue(), e.toString(), e);
                sleepQuietly();
            }
        }
    }

    private void handle(String queueUrl, Message message) {
        ReceiptReady event;
        try {
            event = json.readValue(message.body(), ReceiptReady.class);
            if (event == null || event.orderId() == null || event.receiptKey() == null || event.receiptKey().isBlank()) {
                throw new IllegalArgumentException("orderId and receiptKey are required");
            }
        } catch (Exception e) {
            log.error("receipt.message.invalid messageId={} body={} error={}", message.messageId(), message.body(),
                    e.toString());
            return;
        }
        try {
            orders.attachReceipt(event);
        } catch (Exception e) {
            log.error("receipt.message.failed messageId={} orderId={} receiptKey={} error={}", message.messageId(),
                    event.orderId(), event.receiptKey(), e.toString());
            return;
        }
        try {
            sqs.deleteMessage(r -> r.queueUrl(queueUrl).receiptHandle(message.receiptHandle()));
        } catch (Exception e) {
            // The update is already committed and idempotent, so the redelivery is a harmless no-op.
            log.error("receipt.message.delete.failed messageId={} orderId={} error={}", message.messageId(),
                    event.orderId(), e.toString());
        }
    }

    private void sleepQuietly() {
        try {
            Thread.sleep(ERROR_BACKOFF_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
