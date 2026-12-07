package com.orderflow.order;

import java.util.UUID;

class OrderNotFoundException extends RuntimeException {

    OrderNotFoundException(UUID orderId) {
        super("Order not found: " + orderId);
    }
}
