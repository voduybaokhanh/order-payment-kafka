package com.orderflow.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import org.apache.kafka.common.KafkaException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.kafka.KafkaContainer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.events.Topics;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class OutboxRelayTest {

    @Autowired MockMvc mvc;
    @Autowired KafkaContainer kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    // Raw type: Boot registers the bean as KafkaTemplate<?, ?>, so a parameterized spy cannot be resolved.
    @SuppressWarnings("rawtypes")
    @MockitoSpyBean KafkaTemplate template;

    @Test
    @SuppressWarnings("unchecked")
    void orderIsAcceptedAndEventSentExactlyOnceWhenBrokerFailsFirstAttempt() throws Exception {
        // The broker boundary is faked: the first send fails, the retry goes to the real broker.
        doThrow(new KafkaException("broker unavailable")).doCallRealMethod()
                .when(template).send(eq(Topics.ORDERS_CREATED), anyString(), any());

        String body = mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"c-outbox\",\"amount\":42.00}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String orderId = mapper.readTree(body).get("id").asText();

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM outbox_events WHERE event_key = ? AND sent_at IS NOT NULL",
                        Integer.class, orderId)).isEqualTo(1));

        verify(template, atLeast(2)).send(eq(Topics.ORDERS_CREATED), eq(orderId), any());
        var records = KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.ORDERS_CREATED, Duration.ofSeconds(4));
        assertThat(records).filteredOn(r -> orderId.equals(r.key())).hasSize(1);
    }
}
