package com.orderflow.common.aws;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import software.amazon.awssdk.core.client.config.SdkAdvancedClientOption;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * S3 and SQS clients shared by the services. Credentials always come from the SDK default chain
 * (env, profile, role), never from code. {@code AWS_ENDPOINT_URL} unset means real AWS; set it
 * (e.g. {@code https://127.0.0.1:9297} for the AWS Emulator) to redirect both clients.
 */
@AutoConfiguration
public class AwsAutoConfiguration {

    @Bean
    AwsProperties awsProperties(
            @Value("${orderflow.aws.endpoint-url:${AWS_ENDPOINT_URL:}}") String endpointUrl,
            // Default only so context startup never fails in services that do not use AWS.
            @Value("${orderflow.aws.region:${AWS_REGION:us-east-1}}") String region,
            @Value("${orderflow.aws.receipts-bucket:${RECEIPTS_BUCKET:orderflow-receipts}}") String receiptsBucket,
            @Value("${orderflow.aws.receipt-queue:${RECEIPT_QUEUE:receipt-ready}}") String receiptQueue) {
        return new AwsProperties(endpointUrl.isBlank() ? null : URI.create(endpointUrl), Region.of(region),
                receiptsBucket, receiptQueue);
    }

    @Bean(destroyMethod = "close")
    S3Client s3Client(AwsProperties props) {
        var builder = S3Client.builder().region(props.region());
        if (props.endpoint() != null) {
            // Path-style: the emulator is addressed by IP, so bucket.host virtual-hosting cannot resolve.
            builder.endpointOverride(props.endpoint()).forcePathStyle(true)
                    .overrideConfiguration(c -> c.putAdvancedOption(SdkAdvancedClientOption.DISABLE_HOST_PREFIX_INJECTION, true));
        }
        return builder.build();
    }

    @Bean(destroyMethod = "close")
    SqsClient sqsClient(AwsProperties props) {
        var builder = SqsClient.builder().region(props.region());
        if (props.endpoint() != null) {
            builder.endpointOverride(props.endpoint())
                    .overrideConfiguration(c -> c.putAdvancedOption(SdkAdvancedClientOption.DISABLE_HOST_PREFIX_INJECTION, true));
        }
        return builder.build();
    }

    /** Creates bucket, DLQ and queue (idempotent) at startup, like KafkaAdmin does for topics. Opt-in. */
    @Bean
    @ConditionalOnProperty(
            name = "orderflow.aws.provision-resources", havingValue = "true")
    ReceiptResourcesInitializer receiptResourcesInitializer(S3Client s3, SqsClient sqs, AwsProperties props) {
        return new ReceiptResourcesInitializer(s3, sqs, props);
    }
}
