package com.smartkey.ical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.smartkey.shared.error.BusinessRuleException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

//real http against a local jdk server: status codes, redirects, size limit, timeout, refused connections,
//chunked bodies and the rule that the connection goes to the address that was checked
class IcalFeedClientHttpTest {

    static final String CALENDAR = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n";
    //this name is never resolvable, a download that still works did not do a dns lookup
    static final String FEED_HOST = "feed.example.test";

    private HttpServer server;
    private final AtomicInteger redirectTargetHits = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<String> seenHost = new AtomicReference<>();
    private final AtomicReference<String> seenRequestLine = new AtomicReference<>();
    private final InetAddress loopback = InetAddress.getLoopbackAddress();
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
        server.createContext("/headers.ics", exchange -> {
            seenHost.set(exchange.getRequestHeaders().getFirst("Host"));
            seenRequestLine.set(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            respond(exchange, 200, CALENDAR.getBytes(StandardCharsets.UTF_8));
        });
        //a length of zero makes the jdk server answer with transfer-encoding chunked
        server.createContext("/chunked.ics", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream output = exchange.getResponseBody()) {
                byte[] body = CALENDAR.getBytes(StandardCharsets.UTF_8);
                output.write(body, 0, 10);
                output.flush();
                output.write(body, 10, body.length - 10);
            }
            exchange.close();
        });
        server.createContext("/huge-chunked.ics", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(new byte[IcalFeedClient.MAX_BYTES + 1]);
            } catch (IOException ex) {
                //the client closes the connection once the limit is hit
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void successfulResponseReturnsTheBody() {
        assertThat(new String(client.download(url("/ok.ics"), loopback), StandardCharsets.UTF_8)).isEqualTo(CALENDAR);
    }

    @Test
    void chunkedBodyIsDecoded() {
        assertThat(new String(client.download(url("/chunked.ics"), loopback), StandardCharsets.UTF_8))
                .isEqualTo(CALENDAR);
    }

    @Test
    void chunkedBodyOverTheLimitIsRejected() {
        assertFetchFails("/huge-chunked.ics", "ICAL_TOO_LARGE");
    }

    @Test
    void connectionGoesToTheGivenAddressAndKeepsTheHostName() {
        byte[] body = client.download(URI.create("http://" + FEED_HOST + ":" + server.getAddress().getPort()
                + "/headers.ics?token=a%20b"), loopback);

        assertThat(body).isNotEmpty();
        assertThat(seenHost.get()).isEqualTo(FEED_HOST + ":" + server.getAddress().getPort());
        assertThat(seenRequestLine.get()).isEqualTo("GET /headers.ics?token=a%20b");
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
        assertThatThrownBy(() -> client.download(URI.create("http://" + FEED_HOST + ":" + closedPort + "/feed.ics"),
                loopback)).isInstanceOf(IllegalStateException.class).hasMessage("ICAL_FETCH_FAILED");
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

    @Test
    void fetchResolvesTheHostOnlyOnce() {
        AtomicInteger lookups = new AtomicInteger();
        IcalFeedClient counting = new IcalFeedClient(Duration.ofMillis(500), host -> {
            lookups.incrementAndGet();
            return new InetAddress[] {loopback};
        });

        assertThatThrownBy(() -> counting.fetch("https://" + FEED_HOST + "/feed.ics"))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(lookups.get()).isOne();
    }

    @Test
    void oneNonPublicAnswerRejectsTheWholeHost() throws UnknownHostException {
        InetAddress publicAddress = InetAddress.getByAddress(new byte[] {8, 8, 8, 8});
        IcalFeedClient mixed = new IcalFeedClient(Duration.ofMillis(500),
                host -> new InetAddress[] {publicAddress, loopback});

        assertThatThrownBy(() -> mixed.fetch("https://" + FEED_HOST + "/feed.ics"))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void nonPublicRangesAreRejected() {
        List<String> ranges = List.of("::1", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1", "0.1.2.3", "10.0.0.1",
                "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1", "192.0.2.1", "198.18.0.1",
                "224.0.0.1", "240.0.0.1", "255.255.255.255");
        for (String literal : ranges) {
            IcalFeedClient single = new IcalFeedClient(Duration.ofMillis(500),
                    host -> new InetAddress[] {InetAddress.getByName(literal)});
            assertThatThrownBy(() -> single.fetch("https://" + FEED_HOST + "/feed.ics"))
                    .as(literal).isInstanceOf(BusinessRuleException.class);
        }
    }

    @Test
    void failedLookupIsAFetchFailure() {
        IcalFeedClient unknown = new IcalFeedClient(Duration.ofMillis(500), host -> {
            throw new UnknownHostException(host);
        });

        assertThatThrownBy(() -> unknown.fetch("https://" + FEED_HOST + "/feed.ics"))
                .isInstanceOf(IllegalStateException.class).hasMessage("ICAL_FETCH_FAILED");
    }

    URI url(String path) {
        return URI.create("http://" + FEED_HOST + ":" + server.getAddress().getPort() + path);
    }

    private void assertFetchFails(String path, String category) {
        assertThatThrownBy(() -> client.download(url(path), loopback)).isInstanceOf(IllegalStateException.class)
                .hasMessage(category);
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
