package com.pms.platform.identity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class CorsIT extends PostgresIT {

    @Autowired MockMvc mvc;

    @Test void preflightFromConfiguredWebOriginIsGranted() throws Exception {
        mvc.perform(options("/api/v1/me")
                .header("Origin", "http://localhost:5174")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization"))
           .andExpect(status().isOk())
           .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5174"));
    }

    @Test void preflightAllowsIdempotencyKeyAndCorrelationIdHeaders() throws Exception {
        mvc.perform(options("/api/v1/shipments")
                .header("Origin", "http://localhost:5174")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key,x-correlation-id"))
           .andExpect(status().isOk())
           .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5174"));
    }

    @Test void preflightFromOtherOriginGetsNoGrant() throws Exception {
        mvc.perform(options("/api/v1/me")
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "GET"))
           .andExpect(status().isForbidden())
           .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test void allowedOriginStillNeedsAToken() throws Exception {
        mvc.perform(get("/api/v1/me").header("Origin", "http://localhost:5174")).andExpect(status().isUnauthorized());
    }
}
