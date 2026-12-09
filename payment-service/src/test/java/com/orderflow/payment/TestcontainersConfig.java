package com.orderflow.payment;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfig {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>("postgres:17.2-alpine");
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer("apache/kafka:3.8.0");
    }

    @Bean
    AwsEmulatorContainer awsEmulator() {
        return new AwsEmulatorContainer();
    }

    @Bean
    DynamicPropertyRegistrar awsEndpoint(AwsEmulatorContainer emulator) {
        return registry -> registry.add("orderflow.aws.endpoint-url", emulator::endpoint);
    }
}
