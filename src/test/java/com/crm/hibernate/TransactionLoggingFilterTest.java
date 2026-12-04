package com.crm.hibernate;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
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
    void cleanMdc() {
        MDC.clear();
    }

    @Test
    void generatesTransactionIdWhenHeaderMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        String txId = response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER);
        assertNotNull(txId);
        assertFalse(txId.isBlank());
        assertDoesNotThrow(() -> UUID.fromString(txId));
    }

    @Test
    void reusesTransactionIdFromRequestHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        request.addHeader(TransactionLoggingFilter.TRANSACTION_HEADER, "tx-123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertEquals("tx-123", response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER));
    }

    @Test
    void blankHeaderIsIgnoredAndNewIdGenerated() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        request.addHeader(TransactionLoggingFilter.TRANSACTION_HEADER, "   ");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        String txId = response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER);
        assertNotNull(txId);
        assertFalse(txId.isBlank());
    }

    @Test
    void existingMdcValueTakesPrecedenceOverHeader() throws Exception {
        MDC.put(TransactionLoggingFilter.MDC_KEY, "mdc-tx");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        request.addHeader(TransactionLoggingFilter.TRANSACTION_HEADER, "header-tx");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertEquals("mdc-tx", response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER));
        assertEquals("mdc-tx", MDC.get(TransactionLoggingFilter.MDC_KEY));
    }

    @Test
    void mdcContainsTransactionIdDuringChainAndIsRemovedAfter() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        request.addHeader(TransactionLoggingFilter.TRANSACTION_HEADER, "tx-mdc");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenInChain = new AtomicReference<>();

        filter.doFilter(request, response,
                (req, res) -> seenInChain.set(MDC.get(TransactionLoggingFilter.MDC_KEY)));

        assertEquals("tx-mdc", seenInChain.get());
        assertNull(MDC.get(TransactionLoggingFilter.MDC_KEY));
    }

    @Test
    void mdcIsCleanedUpWhenChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain failing = (req, res) -> {
            throw new IllegalStateException("boom");
        };

        assertThrows(IllegalStateException.class, () -> filter.doFilter(request, response, failing));
        assertNull(MDC.get(TransactionLoggingFilter.MDC_KEY));
    }

    @Test
    void healthEndpointBypassesWrappingButStillSetsHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Object> reqSeen = new AtomicReference<>();
        AtomicReference<Object> resSeen = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            reqSeen.set(req);
            resSeen.set(res);
        });

        assertSame(request, reqSeen.get());
        assertSame(response, resSeen.get());
        assertNotNull(response.getHeader(TransactionLoggingFilter.TRANSACTION_HEADER));
    }

    @Test
    void nonHealthEndpointWrapsRequestAndResponse() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Object> reqSeen = new AtomicReference<>();
        AtomicReference<Object> resSeen = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            reqSeen.set(req);
            resSeen.set(res);
        });

        assertNotSame(request, reqSeen.get());
        assertNotSame(response, resSeen.get());
    }

    @Test
    void responseBodyIsCopiedToOriginalResponse() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            HttpServletResponse httpRes = (HttpServletResponse) res;
            httpRes.setStatus(201);
            httpRes.setContentType("application/json");
            httpRes.getWriter().write("{\"ok\":true}");
        });

        assertEquals(201, response.getStatus());
        assertEquals("{\"ok\":true}", response.getContentAsString());
    }

    @Test
    void requestBodyStillReadableByChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/test");
        request.setContent("{\"name\":\"john\"}".getBytes(StandardCharsets.UTF_8));
        request.setContentType("application/json");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> body = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            body.set(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        });

        assertEquals("{\"name\":\"john\"}", body.get());
    }

    @Test
    void sanitizeEmptyBodyReturnsEmptyString() {
        assertEquals("", TransactionLoggingFilter.sanitizeBody(new byte[0]));
    }

    @Test
    void sanitizeRedactsPasswordField() {
        String result = TransactionLoggingFilter.sanitizeBody(
                "{\"username\":\"john\",\"password\":\"secret123\"}".getBytes(StandardCharsets.UTF_8));

        assertTrue(result.contains("\"username\":\"john\""));
        assertTrue(result.contains("\"password\":\"*****\""));
        assertFalse(result.contains("secret123"));
    }

    @Test
    void sanitizeRedactsTokenSecretAndAuthorizationFieldsCaseInsensitively() {
        String json = "{\"accessToken\":\"a\",\"ClientSecret\":\"b\",\"Authorization\":\"c\",\"name\":\"n\"}";

        String result = TransactionLoggingFilter.sanitizeBody(json.getBytes(StandardCharsets.UTF_8));

        assertTrue(result.contains("\"accessToken\":\"*****\""));
        assertTrue(result.contains("\"ClientSecret\":\"*****\""));
        assertTrue(result.contains("\"Authorization\":\"*****\""));
        assertTrue(result.contains("\"name\":\"n\""));
    }

    @Test
    void sanitizeRedactsNestedObjectsAndArrays() {
        String json = "{\"user\":{\"password\":\"p1\"},\"items\":[{\"token\":\"t1\"},{\"id\":1}]}";

        String result = TransactionLoggingFilter.sanitizeBody(json.getBytes(StandardCharsets.UTF_8));

        assertFalse(result.contains("p1"));
        assertFalse(result.contains("t1"));
        assertTrue(result.contains("\"id\":1"));
    }

    @Test
    void sanitizeOmitsScalarJson() {
        assertEquals("[body omitted]", TransactionLoggingFilter.sanitizeBody("\"just a string\"".getBytes(StandardCharsets.UTF_8)));
        assertEquals("[body omitted]", TransactionLoggingFilter.sanitizeBody("123".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void sanitizeOmitsInvalidJson() {
        assertEquals("[body omitted: invalid or non-JSON content]",
                TransactionLoggingFilter.sanitizeBody("not json {".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void sanitizeLeavesNonSensitiveJsonUntouched() {
        String json = "{\"a\":1,\"b\":[1,2,3]}";

        assertEquals(json, TransactionLoggingFilter.sanitizeBody(json.getBytes(StandardCharsets.UTF_8)));
    }
}