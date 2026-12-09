package com.orderflow.common.aws;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** Starts the AWS Emulator and points the services' S3/SQS clients at it. Shared by every module's integration tests. */
@TestConfiguration(proxyBeanMethods = false)
public class AwsEmulatorTestConfig {

    @Bean
    AwsEmulatorContainer awsEmulator() {
        return new AwsEmulatorContainer();
    }

    @Bean
    DynamicPropertyRegistrar awsEndpoint(AwsEmulatorContainer emulator) {
        return registry -> registry.add("orderflow.aws.endpoint-url", emulator::endpoint);
    }
}
