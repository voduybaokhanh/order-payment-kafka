package com.orderflow.common.aws;

import org.springframework.beans.factory.SmartInitializingSingleton;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/**
 * Runs before message listeners start (SmartInitializingSingleton), so the first event never races
 * the resource creation. Failures propagate: a service without its bucket/queue must not start.
 */
class ReceiptResourcesInitializer implements SmartInitializingSingleton {

    private final S3Client s3;
    private final SqsClient sqs;
    private final AwsProperties props;

    ReceiptResourcesInitializer(S3Client s3, SqsClient sqs, AwsProperties props) {
        this.s3 = s3;
        this.sqs = sqs;
        this.props = props;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try {
            s3.createBucket(b -> b.bucket(props.receiptsBucket()));
        } catch (BucketAlreadyOwnedByYouException alreadyThere) {
            // idempotent
        }
        String dlqUrl = sqs.createQueue(q -> q.queueName(AwsProperties.dlq(props.receiptQueue()))).queueUrl();
        String dlqArn = sqs.getQueueAttributes(q -> q.queueUrl(dlqUrl).attributeNames(QueueAttributeName.QUEUE_ARN))
                .attributes().get(QueueAttributeName.QUEUE_ARN);
        String redrive = "{\"deadLetterTargetArn\":\"" + dlqArn + "\",\"maxReceiveCount\":\""
                + AwsProperties.MAX_RECEIVE_COUNT + "\"}";
        sqs.createQueue(q -> q.queueName(props.receiptQueue())
                .attributes(java.util.Map.of(QueueAttributeName.REDRIVE_POLICY, redrive)));
    }
}
