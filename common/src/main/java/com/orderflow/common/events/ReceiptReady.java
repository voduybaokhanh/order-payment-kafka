package com.orderflow.common.events;

import java.util.UUID;

/** SQS message body sent to queue {@code receipt-ready} once a receipt is stored in S3. */
public record ReceiptReady(UUID orderId, String receiptKey) {

    /** Single naming rule for the S3 object key of an order's receipt. */
    public static String keyFor(UUID orderId) {
        return "receipts/" + orderId + ".json";
    }
}
