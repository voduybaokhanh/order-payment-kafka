package com.orderflow.common.kafka;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import com.orderflow.common.events.Topics;

/**
 * Retry + dead-letter policy and topic declarations, shared so both services fail the same way.
 * A record that keeps failing is retried with exponential backoff, then published to
 * {@code <topic>.DLT} and the partition moves on (no head-of-line blocking forever).
 */
@AutoConfiguration(after = KafkaAutoConfiguration.class)
public class KafkaReliabilityAutoConfiguration {

    @Bean
    KafkaAdmin.NewTopics orderflowTopics(@Value("${orderflow.kafka.partitions:3}") int partitions) {
        return new KafkaAdmin.NewTopics(
                topic(Topics.ORDERS_CREATED, partitions),
                topic(Topics.dlt(Topics.ORDERS_CREATED), partitions),
                topic(Topics.PAYMENTS_PROCESSED, partitions),
                topic(Topics.dlt(Topics.PAYMENTS_PROCESSED), partitions));
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<Object, Object> template,
            ProducerFactory<Object, Object> producerFactory,
            @Value("${orderflow.kafka.retry.max-retries:3}") int maxRetries,
            @Value("${orderflow.kafka.retry.initial-interval-ms:500}") long initialIntervalMs) {

        // A message that fails to deserialize reaches the DLT as its original bytes, so the template
        // for byte[] values must use ByteArraySerializer. Order matters: byte[] before Object.
        var bytesTemplate = new KafkaTemplate<Object, Object>(
                ((DefaultKafkaProducerFactory<Object, Object>) producerFactory)
                        .copyWithConfigurationOverride(Map.of(
                                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class)));
        Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
        templates.put(byte[].class, bytesTemplate);
        templates.put(Object.class, template);

        var backOff = new ExponentialBackOff(initialIntervalMs, 2.0);
        backOff.setMaxAttempts(maxRetries);
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(templates,
                // Spring Kafka's default name is "<topic>-dlt" and keeps the source partition; use our own
                // name and let the producer pick the partition so DLT partition count never has to match.
                (record, ex) -> new TopicPartition(Topics.dlt(record.topic()), -1)), backOff);
    }

    private static org.apache.kafka.clients.admin.NewTopic topic(String name, int partitions) {
        return TopicBuilder.name(name).partitions(partitions).replicas(1).build();
    }
}
