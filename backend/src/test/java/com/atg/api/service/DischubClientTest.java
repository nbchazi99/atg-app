package com.atg.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DischubClientTest {

    @Test
    void createOrderSendsRequiredMerchantName() throws Exception {
        ObjectMapper json = new ObjectMapper();
        AtomicReference<JsonNode> requestBody = new AtomicReference<>();
        AtomicReference<String> apiKey = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/orders/create/", exchange -> {
            requestBody.set(json.readTree(exchange.getRequestBody()));
            apiKey.set(exchange.getRequestHeaders().getFirst("X-Api-Key"));
            byte[] response = "{\"status\":\"success\",\"ecocash_status\":\"pending\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();

        try {
            DischubClient client = new DischubClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "test-api-key", "merchant@example.com", "Accurate Trading Group", json);

            DischubClient.OrderCreated created = client.createOrder(
                    "PMT123", "+263771234567", new BigDecimal("12.50"), "+263771234567");

            assertTrue(created.ok());
            assertEquals("test-api-key", apiKey.get());
            assertEquals("Accurate Trading Group", requestBody.get().path("recipient_name").asText());
            assertEquals("merchant@example.com", requestBody.get().path("recipient").asText());
            assertEquals("ecocash", requestBody.get().path("payment_method").asText());
            assertEquals("+263771234567",
                    requestBody.get().path("payment_details").path("ecocash_number").asText());
            assertTrue(requestBody.get().path("redirect_url").isMissingNode());
            assertTrue(requestBody.get().path("callback_url").isMissingNode());
            assertTrue(requestBody.get().path("mode").isMissingNode());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void recognizesBothCancelledStatusSpellingsAsFailed() {
        DischubClient.ProviderStatus ukSpelling = new DischubClient.ProviderStatus(
                true, "cancelled", null, null, null, null, null, null, null, null);
        DischubClient.ProviderStatus usSpelling = new DischubClient.ProviderStatus(
                true, "CANCELED", null, null, null, null, null, null, null, null);
        DischubClient.ProviderStatus pending = new DischubClient.ProviderStatus(
                true, "pending", null, null, null, null, null, null, null, null);

        assertTrue(ukSpelling.isFailed());
        assertTrue(usSpelling.isFailed());
        assertFalse(pending.isFailed());
    }
}
