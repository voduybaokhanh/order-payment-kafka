package com.orderflow.payment;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.aws.AwsProperties;
import com.orderflow.common.events.ReceiptReady;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Stores the receipt in S3, then announces it on SQS. The object is built only from the stored payment row
 * (no clock), so a redelivered event overwrites the key with identical bytes. SQS is at-least-once:
 * consumers must tolerate a duplicate {@link ReceiptReady}.
 */
@Component
class ReceiptArchiver {

    private static final Logger log = LoggerFactory.getLogger(ReceiptArchiver.class);

    private final S3Client s3;
    private final SqsClient sqs;
    private final AwsProperties aws;
    private final ObjectMapper json;
    private volatile String queueUrl;

    ReceiptArchiver(S3Client s3, SqsClient sqs, AwsProperties aws, ObjectMapper json) {
        this.s3 = s3;
        this.sqs = sqs;
        this.aws = aws;
        this.json = json;
    }

    void archive(Payment payment) {
        String key = ReceiptReady.keyFor(payment.getOrderId());
        try {
            s3.putObject(r -> r.bucket(aws.receiptsBucket()).key(key).contentType("application/json"),
                    RequestBody.fromString(receiptJson(payment)));
            String message = json.writeValueAsString(new ReceiptReady(payment.getOrderId(), key));
            sqs.sendMessage(r -> r.queueUrl(queueUrl()).messageBody(message));
        } catch (SdkException | JsonProcessingException e) {
            log.error("receipt.archive.failed orderId={} key={}", payment.getOrderId(), key, e);
            throw new ReceiptDeliveryException("Could not archive receipt for " + payment.getOrderId(), e);
        }
        log.info("receipt.archived orderId={} key={}", payment.getOrderId(), key);
    }

    private String receiptJson(Payment payment) throws JsonProcessingException {
        Map<String, Object> receipt = new LinkedHashMap<>();
        receipt.put("orderId", payment.getOrderId());
        receipt.put("status", payment.getStatus());
        receipt.put("amount", payment.getAmount());
        receipt.put("reason", payment.getReason());
        receipt.put("processedAt", payment.getCreatedAt());
        return json.writeValueAsString(receipt);
    }

    private String queueUrl() {
        if (queueUrl == null) {
            queueUrl = sqs.getQueueUrl(r -> r.queueName(aws.receiptQueue())).queueUrl();
        }
        return queueUrl;
    }
}
