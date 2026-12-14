package com.pms.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterUnitTest {

    @Test
    void acceptsSafeIncomingIdAndGeneratesFallbackForMissingOrUnsafeInput() {
        assertThat(CorrelationIdFilter.resolveCorrelationId("req-abc_123.xyz"))
                .isEqualTo("req-abc_123.xyz");
        assertThat(CorrelationIdFilter.resolveCorrelationId("bad value with spaces"))
                .hasSize(36);
        assertThat(CorrelationIdFilter.resolveCorrelationId(null))
                .hasSize(36);
    }

    @Test
    void setsMdcDuringFilterAndClearsAfterward() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/work-orders");
        req.addHeader(CorrelationIdFilter.HEADER, "trace-99");
        MockHttpServletResponse res = new MockHttpServletResponse();

        String[] observedMdc = new String[1];
        FilterChain chain = (request, response) -> observedMdc[0] = MDC.get(CorrelationIdFilter.MDC_KEY);

        filter.doFilter(req, res, chain);

        assertThat(observedMdc[0]).isEqualTo("trace-99");
        assertThat(res.getHeader(CorrelationIdFilter.HEADER)).isEqualTo("trace-99");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }
}
