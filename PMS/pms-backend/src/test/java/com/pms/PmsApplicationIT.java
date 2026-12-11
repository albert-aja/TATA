package com.pms;

import static org.assertj.core.api.Assertions.assertThat;

import com.pms.support.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PmsApplicationIT extends PostgresIT {

    @Autowired ApplicationContext context;
    @LocalServerPort int port;

    @Test
    void contextLoadsAndHealthIsUp() {
        assertThat(context).isNotNull();
        var response = RestClient.create("http://localhost:" + port)
                .get().uri("/actuator/health").retrieve().toEntity(String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("UP");
    }
}
