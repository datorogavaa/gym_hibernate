package com.crm.hibernate.integration.security;

import com.crm.hibernate.TransactionLoggingFilter;
import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkloadFeignConfigTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void interceptorAddsJwtAndTransactionId() {
        ServiceJwtProvider jwtProvider = mock(ServiceJwtProvider.class);
        when(jwtProvider.generateToken()).thenReturn("service-token");
        MDC.put(TransactionLoggingFilter.MDC_KEY, "tx-42");
        RequestTemplate template = new RequestTemplate();

        new WorkloadFeignConfig()
                .workloadRequestInterceptor(jwtProvider)
                .apply(template);

        assertEquals("Bearer service-token",
                template.headers().get(HttpHeaders.AUTHORIZATION).iterator().next());
        assertEquals("tx-42",
                template.headers().get(TransactionLoggingFilter.TRANSACTION_HEADER).iterator().next());
    }

    @Test
    void interceptorWorksWhenTransactionIdIsMissing() {
        ServiceJwtProvider jwtProvider = mock(ServiceJwtProvider.class);
        when(jwtProvider.generateToken()).thenReturn("service-token");
        RequestTemplate template = new RequestTemplate();

        new WorkloadFeignConfig()
                .workloadRequestInterceptor(jwtProvider)
                .apply(template);

        assertEquals("Bearer service-token",
                template.headers().get(HttpHeaders.AUTHORIZATION).iterator().next());
    }
}
