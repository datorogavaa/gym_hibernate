package com.crm.hibernate;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class TransactionLoggingFilterTest {

    private final TransactionLoggingFilter filter = new TransactionLoggingFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void logsSanitizedRequestAndResponseAndPreservesResponse() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(TransactionLoggingFilter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/trainees");
        request.setContent("{\"password\":\"p\\\"ass\",\"nested\":{\"accessToken\":\"request-token\"}}"
                .getBytes(StandardCharsets.UTF_8));
        request.addHeader(TransactionLoggingFilter.TRANSACTION_HEADER, "tx-123");
        MockHttpServletResponse response = new MockHttpServletResponse();
        String responseBody = "{\"username\":\"user\",\"password\":\"response-password\",\"token\":\"response-token\"}";
        AtomicReference<String> idInChain = new AtomicReference<>();
        try {
            filter.doFilter(request, response, (req, res) -> {
                idInChain.set(MDC.get(TransactionLoggingFilter.MDC_KEY));
                req.getInputStream().readAllBytes();
                res.setContentType("application/json");
                res.getWriter().write(responseBody);
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertEquals("tx-123", idInChain.get());
        assertEquals("tx-123", response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER));
        assertEquals(responseBody, response.getContentAsString());
        assertNull(MDC.get(TransactionLoggingFilter.MDC_KEY));
        String logs = appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                .reduce("", (a, b) -> a + b);
        assertTrue(logs.contains("\"password\":\"*****\""));
        assertTrue(logs.contains("\"accessToken\":\"*****\""));
        assertTrue(logs.contains("\"token\":\"*****\""));
        assertFalse(logs.contains("response-password"));
        assertFalse(logs.contains("response-token"));
        assertFalse(logs.contains("request-token"));
    }

    @Test
    void generatesIdAndLogsUnauthorizedResponse() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(TransactionLoggingFilter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/trainings");
        MockHttpServletResponse response = new MockHttpServletResponse();
        try {
            filter.doFilter(request, response, (req, res) ->
                    ((jakarta.servlet.http.HttpServletResponse) res).setStatus(401));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
        assertNotNull(UUID.fromString(response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER)));
        assertTrue(appender.list.stream().filter(event -> event.getLevel() == Level.INFO)
                .anyMatch(event -> event.getFormattedMessage().contains("status=401")));
    }

    @Test
    void restoresExistingMdcWhenChainFails() {
        MDC.put(TransactionLoggingFilter.MDC_KEY, "existing");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/trainings");
        request.addHeader(TransactionLoggingFilter.TRANSACTION_HEADER, "incoming");
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThrows(ServletException.class, () -> filter.doFilter(request, response, (req, res) -> {
            assertEquals("existing", MDC.get(TransactionLoggingFilter.MDC_KEY));
            throw new ServletException("failure");
        }));
        assertEquals("existing", MDC.get(TransactionLoggingFilter.MDC_KEY));
        assertEquals("existing", response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER));
    }

    @Test
    void healthChecksKeepTransactionIdWithoutLoggingBodies() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        request.addHeader(TransactionLoggingFilter.TRANSACTION_HEADER, "health-id");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            assertEquals("health-id", MDC.get(TransactionLoggingFilter.MDC_KEY));
            res.getWriter().write("UP");
        });
        assertEquals("health-id", response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER));
        assertEquals("UP", response.getContentAsString());
        assertNull(MDC.get(TransactionLoggingFilter.MDC_KEY));
    }

    @Test
    void sanitizesSensitiveFieldsRecursivelyAndOmitsInvalidContent() {
        String json = "{\"PASSWORD\":\"secret\",\"nested\":[{\"authorization\":\"Bearer value\","
                + "\"clientSecret\":\"abc\"}]}";
        String sanitized = TransactionLoggingFilter.sanitizeBody(json.getBytes(StandardCharsets.UTF_8));
        assertEquals("{\"PASSWORD\":\"*****\",\"nested\":[{\"authorization\":\"*****\","
                + "\"clientSecret\":\"*****\"}]}", sanitized);
        assertEquals("[body omitted: invalid or non-JSON content]",
                TransactionLoggingFilter.sanitizeBody("{\"password\":\"bad".getBytes(StandardCharsets.UTF_8)));
        assertEquals("[body omitted]", TransactionLoggingFilter.sanitizeBody("\"secret\"".getBytes(StandardCharsets.UTF_8)));
    }
}
