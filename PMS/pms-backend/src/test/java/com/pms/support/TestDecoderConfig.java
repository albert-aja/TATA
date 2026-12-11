package com.pms.support;

import com.pms.platform.identity.IssuerDecoderFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class TestDecoderConfig {
    @Bean
    @Primary
    IssuerDecoderFactory testIssuerDecoderFactory() {
        return issuer -> TestJwts.decoder();
    }
}
