package com.orderflow.payment;

/** S3 or SQS rejected a receipt step; the payment is already stored and the record is retried, then dead-lettered. */
class ReceiptDeliveryException extends RuntimeException {

    ReceiptDeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
