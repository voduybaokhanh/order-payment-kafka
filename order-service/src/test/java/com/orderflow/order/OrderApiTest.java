package com.orderflow.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.kafka.KafkaContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.events.Topics;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class OrderApiTest {

    @Autowired MockMvc mvc;
    @Autowired KafkaContainer kafka;
    @Autowired ObjectMapper mapper;

    @Test
    void createOrderStoresPendingAndPublishesOrderCreatedKeyedByOrderId() throws Exception {
        String body = mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"c-1\",\"amount\":120.50}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String orderId = mapper.readTree(body).get("id").asText();

        var records = KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.ORDERS_CREATED, Duration.ofSeconds(5));
        var mine = records.stream().filter(r -> orderId.equals(r.key())).toList();

        assertThat(mine).hasSize(1);
        JsonNode event = KafkaTestReader.json(mine.get(0).value());
        assertThat(event.get("orderId").asText()).isEqualTo(orderId);
        assertThat(event.get("customerId").asText()).isEqualTo("c-1");
        assertThat(event.get("amount").decimalValue()).isEqualByComparingTo("120.50");
        assertThat(event.get("eventId").asText()).isNotBlank();

        mvc.perform(get("/orders/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void invalidInputReturns400AndPublishesNoEvent() throws Exception {
        for (String bad : new String[] {
                "{\"customerId\":\"\",\"amount\":10}",
                "{\"customerId\":\"c-1\",\"amount\":0}",
                "{\"customerId\":\"c-1\",\"amount\":-5}",
                "{\"customerId\":\"c-1\",\"amount\":1.234}",
                "{\"customerId\":\"c-1\"}" }) {
            mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest());
        }
        var records = KafkaTestReader.readAll(kafka.getBootstrapServers(), Topics.ORDERS_CREATED, Duration.ofSeconds(2));
        assertThat(records).noneMatch(r -> r.value().contains("\"customerId\":\"\""));
    }

    @Test
    void unknownOrderReturns404ProblemDetail() throws Exception {
        mvc.perform(get("/orders/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").exists());
    }
}
