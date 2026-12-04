package com.crm.hibernate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Transaction-level logging: generates (or accepts) a transactionId, puts it into MDC so every log line
 * of the request carries it, echoes it in the response header, and logs endpoint, request body,
 * response status and response body. Runs before Spring Security so 401/403 are logged too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TransactionLoggingFilter extends OncePerRequestFilter {

    public static final String TRANSACTION_HEADER = "X-Transaction-Id";
    public static final String MDC_KEY = "transactionId";
    private static final Logger log = LoggerFactory.getLogger(TransactionLoggingFilter.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        String previousTxId = MDC.get(MDC_KEY);
        String txId = previousTxId;
        if (txId == null || txId.isBlank()) {
            txId = request.getHeader(TRANSACTION_HEADER);
        }
        if (txId == null || txId.isBlank()) {
            txId = UUID.randomUUID().toString();
        }
        MDC.put(MDC_KEY, txId);
        response.setHeader(TRANSACTION_HEADER, txId);

        try {
            if (request.getRequestURI().startsWith("/actuator/health")) {
                chain.doFilter(request, response);
                return;
            }

            ContentCachingRequestWrapper req = new ContentCachingRequestWrapper(request);
            ContentCachingResponseWrapper res = new ContentCachingResponseWrapper(response);
            long startTime = System.currentTimeMillis();
            log.info("[transaction] START {} {}", request.getMethod(), request.getRequestURI());
            try {
                chain.doFilter(req, res);
            } finally {
                log.info("[transaction] END {} {} time={}ms request={} -> status={} response={}",
                        request.getMethod(), request.getRequestURI(), System.currentTimeMillis() - startTime,
                        sanitizeBody(req.getContentAsByteArray()), res.getStatus(),
                        sanitizeBody(res.getContentAsByteArray()));
                res.copyBodyToResponse();
            }
        } finally {
            if (previousTxId == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previousTxId);
            }
        }
    }

    static String sanitizeBody(byte[] body) {
        if (body.length == 0) {
            return "";
        }
        try {
            JsonNode json = objectMapper.readTree(body);
            if (json == null || !json.isContainerNode()) {
                return "[body omitted]";
            }
            redactSensitiveFields(json);
            return objectMapper.writeValueAsString(json);
        } catch (IOException e) {
            return "[body omitted: invalid or non-JSON content]";
        }
    }

    private static void redactSensitiveFields(JsonNode node) {
        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            Iterator<Map.Entry<String, JsonNode>> fields = object.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String name = field.getKey().toLowerCase(Locale.ROOT);
                if (name.contains("password") || name.contains("token") || name.contains("secret")
                        || name.contains("authorization")) {
                    object.put(field.getKey(), "*****");
                } else {
                    redactSensitiveFields(field.getValue());
                }
            }
        } else if (node.isArray()) {
            node.forEach(TransactionLoggingFilter::redactSensitiveFields);
        }
    }
}
