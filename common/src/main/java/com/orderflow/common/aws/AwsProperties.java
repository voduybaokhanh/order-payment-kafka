package com.orderflow.common.aws;

import java.net.URI;

import software.amazon.awssdk.regions.Region;

/** {@code endpoint} is null for real AWS. */
public record AwsProperties(URI endpoint, Region region, String receiptsBucket, String receiptQueue) {

    /** Dead-letter queue of a queue; the single naming rule, same idea as {@code Topics.dlt}. */
    public static String dlq(String queue) {
        return queue + "-dlq";
    }

    public static final int MAX_RECEIVE_COUNT = 3;
}
