package com.sms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableScheduling;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Scope;
import org.springframework.web.client.RestClient;

@SpringBootApplication
@EnableScheduling
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
public class SmsBackendApplication {
	@Bean
	Clock applicationClock() {
		return Clock.systemUTC();
	}

	/** Boot 4 ships this builder in spring-boot-restclient, which this project does not depend on. */
	@Bean
	@Scope("prototype")
	RestClient.Builder restClientBuilder() {
		return RestClient.builder();
	}

	/** Jackson 2 mapper for code still on com.fasterxml; Boot 4 only provides a Jackson 3 one. */
	@Bean
	com.fasterxml.jackson.databind.ObjectMapper legacyObjectMapper() {
		return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
	}

	public static void main(String[] args) {
		SpringApplication.run(SmsBackendApplication.class, args);
	}

}
