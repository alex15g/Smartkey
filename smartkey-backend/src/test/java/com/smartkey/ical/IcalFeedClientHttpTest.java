package com.smartkey.ical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.smartkey.shared.error.BusinessRuleException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

//real http against a local jdk server: status codes, redirects, size limit, timeout and refused connections
class IcalFeedClientHttpTest {

    static final String CALENDAR = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n";

    private HttpServer server;
    private final AtomicInteger redirectTargetHits = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();
    private final IcalFeedClient client = new IcalFeedClient(Duration.ofMillis(500));

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok.ics", exchange -> respond(exchange, 200, CALENDAR.getBytes(StandardCharsets.UTF_8)));
        server.createContext("/error.ics", exchange -> respond(exchange, 500, "boom".getBytes(StandardCharsets.UTF_8)));
        server.createContext("/missing.ics", exchange -> respond(exchange, 404, new byte[0]));
        server.createContext("/redirect.ics", exchange -> {
            exchange.getResponseHeaders().add("Location", "/target.ics");
            respond(exchange, 302, new byte[0]);
        });
        server.createContext("/target.ics", exchange -> {
            redirectTargetHits.incrementAndGet();
            respond(exchange, 200, CALENDAR.getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/huge.ics", exchange -> respond(exchange, 200, new byte[IcalFeedClient.MAX_BYTES + 1]));
        server.createContext("/slow.ics", exchange -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, CALENDAR.getBytes(StandardCharsets.UTF_8));
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void successfulResponseReturnsTheBody() {
        assertThat(new String(client.download(url("/ok.ics")), StandardCharsets.UTF_8)).isEqualTo(CALENDAR);
    }

    @Test
    void nonOkStatusFails() {
        assertFetchFails("/error.ics", "ICAL_FETCH_FAILED");
        assertFetchFails("/missing.ics", "ICAL_FETCH_FAILED");
    }

    @Test
    void redirectIsNotFollowed() {
        assertFetchFails("/redirect.ics", "ICAL_FETCH_FAILED");
        assertThat(redirectTargetHits.get()).isZero();
    }

    @Test
    void bodyOverTheLimitIsRejectedWithItsOwnCategory() {
        assertFetchFails("/huge.ics", "ICAL_TOO_LARGE");
    }

    @Test
    void slowServerTimesOut() {
        long started = System.nanoTime();
        assertFetchFails("/slow.ics", "ICAL_FETCH_FAILED");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void refusedConnectionFails() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        assertThatThrownBy(() -> client.download(URI.create("http://127.0.0.1:" + closedPort + "/feed.ics")))
                .isInstanceOf(IllegalStateException.class).hasMessage("ICAL_FETCH_FAILED");
    }

    @Test
    void fetchRefusesTheLocalServerBeforeAnyRequest() {
        server.createContext("/count.ics", exchange -> {
            requests.incrementAndGet();
            respond(exchange, 200, CALENDAR.getBytes(StandardCharsets.UTF_8));
        });
        int port = server.getAddress().getPort();

        assertThatThrownBy(() -> client.fetch("http://127.0.0.1:" + port + "/count.ics"))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> client.fetch("https://127.0.0.1/count.ics")).isInstanceOf(BusinessRuleException.class);
        assertThat(requests.get()).isZero();
    }

    URI url(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    private void assertFetchFails(String path, String category) {
        assertThatThrownBy(() -> client.download(url(path))).isInstanceOf(IllegalStateException.class).hasMessage(category);
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        }
        exchange.close();
    }
}
