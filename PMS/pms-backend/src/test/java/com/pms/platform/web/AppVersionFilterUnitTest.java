package com.pms.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AppVersionFilterUnitTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void rejectsOlderMobileVersionWith426AndUpgradeRequiredCode() throws Exception {
        AppVersionFilter filter = new AppVersionFilter("1.2.0", "", mapper);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/work-orders");
        req.addHeader(AppVersionFilter.PLATFORM_HEADER, "mobile");
        req.addHeader(AppVersionFilter.VERSION_HEADER, "1.1.9");
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);
        FilterChain chain = (r, s) -> called.set(true);

        MDC.put(CorrelationIdFilter.MDC_KEY, "cid-426");
        try {
            filter.doFilter(req, res, chain);
        } finally {
            MDC.clear();
        }

        assertThat(called.get()).isFalse();
        assertThat(res.getStatus()).isEqualTo(426);
        assertThat(res.getContentAsString()).contains("\"code\":\"UPGRADE_REQUIRED\"");
        assertThat(res.getContentAsString()).contains("\"correlationId\":\"cid-426\"");
    }

    @Test
    void allowsMatchingOrNewerVersion() throws Exception {
        AppVersionFilter filter = new AppVersionFilter("1.2.0", "", mapper);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/work-orders");
        req.addHeader(AppVersionFilter.PLATFORM_HEADER, "mobile");
        req.addHeader(AppVersionFilter.VERSION_HEADER, "1.2.0+42");
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);

        filter.doFilter(req, res, (r, s) -> called.set(true));

        assertThat(called.get()).isTrue();
        assertThat(res.getStatus()).isEqualTo(200);
    }
}
