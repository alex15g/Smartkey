package com.smartkey.ical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.DeviceTestSupport;

//the feed client is a spy: url validation and the ssrf checks are real, only the remote calendar is simulated
class IcalIntegrationTest extends DeviceTestSupport {

    private static final String FEED_SECRET = "feed-secret-7f3a9c";
    private static final String FEED_URL = "https://calendar.example.test/export/" + FEED_SECRET + ".ics";
    private static final String TWO_EVENTS = calendar(
            event("airbnb-1", "20270410", "20270413", "Airbnb guest"),
            event("airbnb-2", "20270420", "20270422", "Not available"));

    @MockitoSpyBean
    private IcalFeedClient feedClient;

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void feedUrlIsStoredEncryptedAndNeverReturnedOrLogged(CapturedOutput output) throws Exception {
        Owner owner = owner();

        String feedId = addFeed(owner, FEED_URL).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true)).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(objectMapper.readTree(feedId).get("id").asText());

        byte[] stored = jdbc.queryForObject("select encrypted_feed_url from ical_import_feeds where id = ?",
                byte[].class, id);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(FEED_SECRET);
        assertThat(jdbc.queryForObject("select feed_url_fingerprint from ical_import_feeds where id = ?", String.class, id))
                .hasSize(64).doesNotContain(FEED_SECRET);
        String listed = mvc.perform(get("/api/ical/import-feeds").header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(listed).doesNotContain(FEED_SECRET);

        doThrow(new IllegalStateException("ICAL_FETCH_FAILED")).when(feedClient).fetch(anyString());
        sync(owner, id).andExpect(status().isOk());
        assertThat(output.getAll()).doesNotContain(FEED_SECRET);
    }

    @Test
    void successfulImportBlocksPublicAvailabilityAndListsEvents() throws Exception {
        Owner owner = owner();
        UUID feedId = feedOf(owner, FEED_URL);
        doReturn(bytes(TWO_EVENTS)).when(feedClient).fetch(FEED_URL);

        sync(owner, feedId).andExpect(status().isOk())
                .andExpect(jsonPath("$.lastErrorCategory").doesNotExist())
                .andExpect(jsonPath("$.lastSyncedAt").exists());

        JsonNode events = events(owner);
        assertThat(events).hasSize(2);
        assertThat(events.get(0).get("summary").asText()).isEqualTo("Airbnb guest");
        assertThat(unavailablePeriods(owner)).hasSize(2);
        assertThat(unavailablePeriods(owner).get(0).get("checkIn").asText()).isEqualTo("2027-04-10");
        assertThat(unavailablePeriods(owner).get(0).get("checkOut").asText()).isEqualTo("2027-04-13");
    }

    @Test
    void repeatedImportsReplaceEventsAndDuplicateUidsDoNotFailTheFeed() throws Exception {
        Owner owner = owner();
        UUID feedId = feedOf(owner, FEED_URL);
        doReturn(bytes(TWO_EVENTS)).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk());
        sync(owner, feedId).andExpect(status().isOk());
        assertThat(events(owner)).hasSize(2);

        doReturn(bytes(calendar(event("airbnb-1", "20270410", "20270413", "first"),
                event("airbnb-1", "20270410", "20270414", "override"),
                event("airbnb-3", "20270501", "20270503", "later")))).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk()).andExpect(jsonPath("$.lastErrorCategory").doesNotExist());

        JsonNode events = events(owner);
        assertThat(events).hasSize(2);
        assertThat(events.get(0).get("summary").asText()).isEqualTo("first");
        assertThat(jdbc.queryForObject("select count(*) from ical_import_events where feed_id = ? and external_uid = 'airbnb-2'",
                Integer.class, feedId)).isZero();
    }

    @Test
    void failedFetchAndMalformedCalendarKeepTheLastGoodImport() throws Exception {
        Owner owner = owner();
        UUID feedId = feedOf(owner, FEED_URL);
        doReturn(bytes(TWO_EVENTS)).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk());

        doThrow(new IllegalStateException("ICAL_FETCH_FAILED")).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk())
                .andExpect(jsonPath("$.lastErrorCategory").value("ICAL_FETCH_FAILED"));
        assertThat(events(owner)).hasSize(2);

        doReturn(bytes("BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:x\r\n")).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk())
                .andExpect(jsonPath("$.lastErrorCategory").value("INVALID_FEED"));
        assertThat(events(owner)).hasSize(2);
        assertThat(jdbc.queryForObject("select next_sync_at > now() from ical_import_feeds where id = ?",
                Boolean.class, feedId)).isTrue();

        doReturn(bytes(calendar(event("airbnb-9", "20270601", "20270602", "recovered")))).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk()).andExpect(jsonPath("$.lastErrorCategory").doesNotExist());
        assertThat(events(owner)).hasSize(1);
    }

    @Test
    void invalidAndPrivateUrlsAreRejected() throws Exception {
        Owner owner = owner();

        addFeed(owner, "http://calendar.example.test/feed.ics").andExpect(status().isUnprocessableEntity());
        addFeed(owner, "https://localhost/feed.ics").andExpect(status().isUnprocessableEntity());
        addFeed(owner, "https://user:pass@calendar.example.test/feed.ics").andExpect(status().isUnprocessableEntity());
        addFeed(owner, "https://calendar.example.test:8443/feed.ics").andExpect(status().isUnprocessableEntity());
        addFeed(owner, "file:///etc/passwd").andExpect(status().isUnprocessableEntity());
        addFeed(owner, " ").andExpect(status().isBadRequest());
        assertThat(feedCount(owner)).isZero();

        //an address literal passes the syntax check, the real client refuses it before any request is sent
        for (String url : new String[] {"https://127.0.0.1/feed.ics", "https://10.1.2.3/feed.ics",
                "https://169.254.169.254/latest/meta-data", "https://[::1]/feed.ics"}) {
            UUID feedId = feedOf(owner, url);
            sync(owner, feedId).andExpect(jsonPath("$.lastErrorCategory").value("INVALID_FEED"));
        }
        assertThat(events(owner)).isEmpty();
    }

    @Test
    void sameFeedCannotBeAddedTwiceToACabin() throws Exception {
        Owner owner = owner();
        addFeed(owner, FEED_URL).andExpect(status().isOk());
        addFeed(owner, FEED_URL).andExpect(status().isConflict());
        assertThat(feedCount(owner)).isEqualTo(1);
    }

    @Test
    void deletingAFeedRemovesItsEventsAndFreesTheDates() throws Exception {
        Owner owner = owner();
        UUID feedId = feedOf(owner, FEED_URL);
        doReturn(bytes(TWO_EVENTS)).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk());

        mvc.perform(delete("/api/ical/import-feeds/" + feedId).header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNoContent());

        assertThat(feedCount(owner)).isZero();
        assertThat(events(owner)).isEmpty();
        assertThat(unavailablePeriods(owner)).isEmpty();
        mvc.perform(delete("/api/ical/import-feeds/" + feedId).header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void anotherOwnerCannotSeeOrChangeTheFeed() throws Exception {
        Owner owner = owner();
        UUID feedId = feedOf(owner, FEED_URL);
        doReturn(bytes(TWO_EVENTS)).when(feedClient).fetch(FEED_URL);
        sync(owner, feedId).andExpect(status().isOk());
        String intruder = createVerifiedOwnerToken();

        mvc.perform(post("/api/ical/import-feeds/cabins/" + owner.cabinId()).header("Authorization", "Bearer " + intruder)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"https://other.example.test/a.ics\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/ical/import-feeds?cabinId=" + owner.cabinId()).header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/ical/import-feeds").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/ical/events?from=2027-01-01T00:00:00Z&to=2028-01-01T00:00:00Z")
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/ical/import-feeds/" + feedId + "/sync").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/ical/import-feeds/" + feedId).header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/ical/export-feeds/cabins/" + owner.cabinId()).header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/ical/import-feeds")).andExpect(status().isUnauthorized());

        assertThat(feedCount(owner)).isEqualTo(1);
        assertThat(events(owner)).hasSize(2);
    }

    @Test
    void exportFeedPublishesBusyPeriodsWithoutGuestDataAndCanBeRotatedAndRevoked() throws Exception {
        Owner owner = owner();
        createReservation(owner.token(), owner.cabinId(), Instant.parse("2027-04-01T13:00:00Z"),
                Instant.parse("2027-04-03T09:00:00Z"));
        mvc.perform(post("/api/calendar/blocks/cabins/" + owner.cabinId()).header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startAt\":\"2027-04-05T13:00:00Z\",\"endAt\":\"2027-04-06T09:00:00Z\",\"reason\":\"repairs\"}"))
                .andExpect(status().isOk());

        String firstUrl = exportUrl(owner);
        String firstToken = firstUrl.substring(firstUrl.lastIndexOf('/') + 1, firstUrl.length() - 4);
        assertThat(jdbc.queryForObject("select count(*) from ical_export_tokens where token_hash = ?", Integer.class,
                firstToken)).isZero();
        String body = mvc.perform(get("/api/public/ical/" + firstToken + ".ics"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("SUMMARY:Reserved", "SUMMARY:Unavailable", "DTSTART:20270401T130000Z")
                .doesNotContain("ion popescu", "ion@example.com", "repairs");
        mvc.perform(get("/api/ical/export-feeds/cabins/" + owner.cabinId()).header("Authorization", "Bearer " + owner.token()))
                .andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.url").doesNotExist());

        String secondUrl = exportUrl(owner);
        String secondToken = secondUrl.substring(secondUrl.lastIndexOf('/') + 1, secondUrl.length() - 4);
        mvc.perform(get("/api/public/ical/" + firstToken + ".ics")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/ical/" + secondToken + ".ics")).andExpect(status().isOk());

        mvc.perform(delete("/api/ical/export-feeds/cabins/" + owner.cabinId()).header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/public/ical/" + secondToken + ".ics")).andExpect(status().isNotFound());
    }

    @Test
    void realHttpFailuresReportTheirCategoryAndKeepTheLastGoodImport() throws Exception {
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        byte[] good = bytes(TWO_EVENTS);
        server.createContext("/good.ics", exchange -> serve(exchange, 200, good));
        server.createContext("/error.ics", exchange -> serve(exchange, 503, bytes("down")));
        server.createContext("/huge.ics", exchange -> serve(exchange, 200, new byte[IcalFeedClient.MAX_BYTES + 1]));
        server.createContext("/redirect.ics", exchange -> {
            exchange.getResponseHeaders().add("Location", "/good.ics");
            serve(exchange, 301, new byte[0]);
        });
        server.start();
        try {
            //the ssrf checks of fetch are tested elsewhere, here the real download talks to the local server
            IcalFeedClient realHttp = new IcalFeedClient(java.time.Duration.ofSeconds(2));
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            java.util.concurrent.atomic.AtomicReference<String> path = new java.util.concurrent.atomic.AtomicReference<>("/good.ics");
            doAnswer(invocation -> realHttp.download(java.net.URI.create(base + path.get()),
                    java.net.InetAddress.getLoopbackAddress()))
                    .when(feedClient).fetch(FEED_URL);
            Owner owner = owner();
            UUID feedId = feedOf(owner, FEED_URL);

            sync(owner, feedId).andExpect(jsonPath("$.lastErrorCategory").doesNotExist());
            assertThat(events(owner)).hasSize(2);

            path.set("/error.ics");
            sync(owner, feedId).andExpect(jsonPath("$.lastErrorCategory").value("ICAL_FETCH_FAILED"));
            path.set("/huge.ics");
            sync(owner, feedId).andExpect(jsonPath("$.lastErrorCategory").value("ICAL_TOO_LARGE"));
            path.set("/redirect.ics");
            sync(owner, feedId).andExpect(jsonPath("$.lastErrorCategory").value("ICAL_FETCH_FAILED"));

            assertThat(events(owner)).hasSize(2);
            assertThat(unavailablePeriods(owner)).hasSize(2);
        } finally {
            server.stop(0);
        }
    }

    private static void serve(com.sun.net.httpserver.HttpExchange exchange, int status, byte[] body) throws java.io.IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        }
        exchange.close();
    }

    private record Owner(String token, String slug, String cabinId) {
    }

    private Owner owner() throws Exception {
        String token = createVerifiedOwnerToken();
        String slug = publishProperty(token);
        return new Owner(token, slug, createCabin(token));
    }

    private ResultActions addFeed(Owner owner, String url) throws Exception {
        return mvc.perform(post("/api/ical/import-feeds/cabins/" + owner.cabinId())
                .header("Authorization", "Bearer " + owner.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of("url", url))));
    }

    private UUID feedOf(Owner owner, String url) throws Exception {
        MvcResult result = addFeed(owner, url).andExpect(status().isOk()).andReturn();
        return UUID.fromString(readField(result, "id"));
    }

    private ResultActions sync(Owner owner, UUID feedId) throws Exception {
        return mvc.perform(post("/api/ical/import-feeds/" + feedId + "/sync").header("Authorization", "Bearer " + owner.token()));
    }

    private JsonNode events(Owner owner) throws Exception {
        String body = mvc.perform(get("/api/ical/events?from=2027-01-01T00:00:00Z&to=2028-01-01T00:00:00Z&cabinId="
                        + owner.cabinId()).header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private JsonNode unavailablePeriods(Owner owner) throws Exception {
        String body = mvc.perform(get("/api/public/properties/" + owner.slug() + "/cabins/" + owner.cabinId()
                        + "/availability?from=2027-04-01&to=2027-05-31"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("unavailablePeriods");
    }

    private int feedCount(Owner owner) {
        return jdbc.queryForObject("select count(*) from ical_import_feeds where cabin_id = ?", Integer.class,
                UUID.fromString(owner.cabinId()));
    }

    private String exportUrl(Owner owner) throws Exception {
        MvcResult result = mvc.perform(post("/api/ical/export-feeds/cabins/" + owner.cabinId())
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk()).andReturn();
        return readField(result, "url");
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String calendar(String... events) {
        return "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//test//EN\r\n" + String.join("", events) + "END:VCALENDAR\r\n";
    }

    private static String event(String uid, String start, String end, String summary) {
        return "BEGIN:VEVENT\r\nUID:" + uid + "\r\nDTSTART;VALUE=DATE:" + start + "\r\nDTEND;VALUE=DATE:" + end
                + "\r\nSUMMARY:" + summary + "\r\nEND:VEVENT\r\n";
    }
}
