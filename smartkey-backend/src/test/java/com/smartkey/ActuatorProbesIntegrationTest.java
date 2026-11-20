package com.smartkey;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

import com.smartkey.support.PostgresTestBase;

//same management settings as application-production.yml, on a random management port
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "management.endpoints.web.exposure.include=health",
        "management.endpoint.health.probes.enabled=true",
        "management.endpoint.health.show-details=never",
        "management.endpoint.health.group.liveness.include=livenessState",
        "management.endpoint.health.group.readiness.include=readinessState,db",
        "management.health.mail.enabled=false"})
class ActuatorProbesIntegrationTest extends PostgresTestBase {

    @LocalManagementPort
    private int managementPort;

    @LocalServerPort
    private int serverPort;

    private HttpResponse<String> get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void livenessAndReadinessAreOpenOnTheManagementPortWithoutDetails() throws Exception {
        for (String path : new String[] {"/actuator/health/liveness", "/actuator/health/readiness", "/actuator/health"}) {
            HttpResponse<String> response = get(managementPort, path);
            assertThat(response.statusCode()).as(path).isEqualTo(200);
            assertThat(response.body()).as(path).contains("\"status\":\"UP\"")
                    .doesNotContain("components").doesNotContain("details").doesNotContain("jdbc");
        }
    }

    @Test
    void otherActuatorEndpointsAreNotAvailable() throws Exception {
        for (String path : new String[] {"/actuator/env", "/actuator/beans", "/actuator/metrics", "/actuator/heapdump"}) {
            assertThat(get(managementPort, path).statusCode()).as(path).isIn(401, 404);
        }
    }

    @Test
    void theApplicationPortDoesNotServeActuator() throws Exception {
        for (String path : new String[] {"/actuator/health", "/actuator/health/liveness"}) {
            assertThat(get(serverPort, path).statusCode()).as(path).isIn(401, 404);
        }
    }
}
