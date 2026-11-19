package com.smartkey.ical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.DeviceTestSupport;

//fn-05: an imported event and a reservation are the same booking only after the owner links them
class IcalLinkIntegrationTest extends DeviceTestSupport {

    private static final Instant CHECK_IN = Instant.parse("2027-04-10T12:00:00Z");
    private static final Instant CHECK_OUT = Instant.parse("2027-04-13T08:00:00Z");
    private static final String STAY = event("airbnb-1", "20270410", "20270413");
    private static final String OTHER = event("airbnb-2", "20270420", "20270422");

    @MockitoSpyBean
    private IcalFeedClient feedClient;

    @Test
    void manualFirstOverlapIsAConflictUntilTheOwnerLinksItAndRepeatedSyncsKeepTheLink() throws Exception {
        Owner owner = owner();
        String reservationId = createReservation(owner.token(), owner.cabinId(), CHECK_IN, CHECK_OUT);
        sync(owner, STAY);
        sync(owner, STAY);

        JsonNode event = onlyEvent(owner);
        String eventId = event.get("id").asText();
        assertThat(event.get("state").asText()).isEqualTo("CONFLICT");
        assertThat(event.get("conflicted").asBoolean()).isTrue();
        assertThat(notifications(owner, "ICAL_CONFLICT")).isEqualTo(1);

        mvc.perform(get("/api/ical/events/" + eventId + "/candidates").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reservationId").value(reservationId))
                .andExpect(jsonPath("$[0].exactMatch").value(true));

        link(owner, eventId, reservationId).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("LINKED"))
                .andExpect(jsonPath("$.conflicted").value(false))
                .andExpect(jsonPath("$.linkedReservationId").value(reservationId))
                .andExpect(jsonPath("$.linkedGuestName").value("ion popescu"));
        assertThat(audits(owner, "ICAL_EVENT_LINKED")).isEqualTo(1);

        sync(owner, STAY);
        sync(owner, STAY);
        JsonNode synced = onlyEvent(owner);
        assertThat(synced.get("id").asText()).isEqualTo(eventId);
        assertThat(synced.get("state").asText()).isEqualTo("LINKED");
        assertThat(notifications(owner, "ICAL_CONFLICT")).isEqualTo(1);

        //the linked event does not block edits of its own reservation
        mvc.perform(put("/api/reservations/" + reservationId).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"guestName\":\"ion popescu\",\"guestEmail\":\"ion@example.com\",\"guestCount\":3,"
                                + "\"checkIn\":\"" + CHECK_IN + "\",\"checkOut\":\"" + CHECK_OUT + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void importFirstClaimCreatesOneLinkedReservationWithoutConflictOrDuplicate() throws Exception {
        Owner owner = owner();
        sync(owner, STAY);
        String eventId = onlyEvent(owner).get("id").asText();

        //without the claim the imported event blocks the manual booking
        mvc.perform(post("/api/reservations/manual").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(reservationBody(owner.cabinId(), CHECK_IN, CHECK_OUT)))
                .andExpect(status().isConflict());

        String reservationId = readField(claim(owner, eventId, owner.cabinId(), CHECK_IN, CHECK_OUT)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("AIRBNB_ICAL"))
                .andExpect(jsonPath("$.status").value("CONFIRMED")).andReturn(), "id");

        JsonNode event = onlyEvent(owner);
        assertThat(event.get("state").asText()).isEqualTo("LINKED");
        assertThat(event.get("linkedReservationId").asText()).isEqualTo(reservationId);
        claim(owner, eventId, owner.cabinId(), CHECK_IN, CHECK_OUT).andExpect(status().isConflict());

        sync(owner, STAY);
        sync(owner, STAY);
        assertThat(onlyEvent(owner).get("state").asText()).isEqualTo("LINKED");
        assertThat(jdbc.queryForObject("select count(*) from reservations where cabin_id = ?", Integer.class,
                UUID.fromString(owner.cabinId()))).isEqualTo(1);
        assertThat(notifications(owner, "ICAL_CONFLICT")).isZero();
        assertThat(audits(owner, "ICAL_EVENT_LINKED")).isEqualTo(1);
        assertThat(audits(owner, "RESERVATION_CREATED")).isEqualTo(1);
    }

    @Test
    void unlinkingIsAuditedAndTheOverlapBecomesAConflictAgain() throws Exception {
        Owner owner = owner();
        String reservationId = createReservation(owner.token(), owner.cabinId(), CHECK_IN, CHECK_OUT);
        sync(owner, STAY);
        String eventId = onlyEvent(owner).get("id").asText();
        link(owner, eventId, reservationId).andExpect(status().isOk());

        unlink(owner, eventId).andExpect(status().isNoContent());

        JsonNode event = onlyEvent(owner);
        assertThat(event.get("state").asText()).isEqualTo("CONFLICT");
        assertThat(event.get("linkedReservationId").isNull()).isTrue();
        assertThat(audits(owner, "ICAL_EVENT_UNLINKED")).isEqualTo(1);
        unlink(owner, eventId).andExpect(status().isUnprocessableEntity());
        sync(owner, STAY);
        assertThat(onlyEvent(owner).get("state").asText()).isEqualTo("CONFLICT");
    }

    @Test
    void changedDatesOfALinkedEventAreFlaggedOnceAndTheReservationIsNotChanged() throws Exception {
        Owner owner = owner();
        String reservationId = createReservation(owner.token(), owner.cabinId(), CHECK_IN, CHECK_OUT);
        sync(owner, STAY);
        String eventId = onlyEvent(owner).get("id").asText();
        link(owner, eventId, reservationId).andExpect(status().isOk());

        String moved = event("airbnb-1", "20270411", "20270414");
        sync(owner, moved);
        sync(owner, moved);

        assertThat(onlyEvent(owner).get("state").asText()).isEqualTo("DATES_CHANGED");
        assertThat(notifications(owner, "ICAL_DATES_CHANGED")).isEqualTo(1);
        mvc.perform(get("/api/reservations/" + reservationId).header("Authorization", bearer(owner)))
                .andExpect(jsonPath("$.checkIn").value(CHECK_IN.toString()))
                .andExpect(jsonPath("$.checkOut").value(CHECK_OUT.toString()));

        //linking again confirms the new dates
        link(owner, eventId, reservationId).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("LINKED"));
        sync(owner, moved);
        assertThat(onlyEvent(owner).get("state").asText()).isEqualTo("LINKED");
        assertThat(notifications(owner, "ICAL_DATES_CHANGED")).isEqualTo(1);
    }

    @Test
    void linkedEventRemovedFromTheFeedKeepsTheReservationAndStopsBlocking() throws Exception {
        Owner owner = owner();
        sync(owner, STAY + OTHER);
        String eventId = events(owner, false).get(0).get("id").asText();
        String reservationId = readField(claim(owner, eventId, owner.cabinId(), CHECK_IN, CHECK_OUT)
                .andExpect(status().isCreated()).andReturn(), "id");

        sync(owner, OTHER);
        sync(owner, OTHER);

        assertThat(events(owner, false)).hasSize(1);
        JsonNode removed = events(owner, true).get(0);
        assertThat(removed.get("id").asText()).isEqualTo(eventId);
        assertThat(removed.get("state").asText()).isEqualTo("REMOVED");
        assertThat(removed.get("removedAt").isNull()).isFalse();
        assertThat(notifications(owner, "ICAL_REMOVED")).isEqualTo(1);
        mvc.perform(get("/api/reservations/" + reservationId).header("Authorization", bearer(owner)))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        //the reservation and the other event still block, the removed event does not add a period
        assertThat(unavailablePeriods(owner)).hasSize(2);
        link(owner, eventId, reservationId).andExpect(status().isUnprocessableEntity());

        unlink(owner, eventId).andExpect(status().isNoContent());
        assertThat(events(owner, true)).hasSize(1);
        assertThat(audits(owner, "ICAL_EVENT_UNLINKED")).isEqualTo(1);
    }

    @Test
    void unlinkedEventThatLeavesTheFeedIsDeletedAndStopsBlocking() throws Exception {
        Owner owner = owner();
        sync(owner, STAY + OTHER);
        sync(owner, OTHER);

        assertThat(events(owner, true)).hasSize(1);
        assertThat(unavailablePeriods(owner)).hasSize(1);
        assertThat(notifications(owner, "ICAL_REMOVED")).isZero();
    }

    @Test
    void invalidLinksAndClaimsAreRejected() throws Exception {
        Owner owner = owner();
        String later = createReservation(owner.token(), owner.cabinId(),
                Instant.parse("2027-05-10T12:00:00Z"), Instant.parse("2027-05-12T08:00:00Z"));
        String overlapping = createReservation(owner.token(), owner.cabinId(), CHECK_IN, CHECK_OUT);
        String otherCabin = createCabin(owner.token());
        sync(owner, STAY + OTHER);
        JsonNode events = events(owner, false);
        String stayId = events.get(0).get("id").asText();
        String otherId = events.get(1).get("id").asText();

        link(owner, stayId, later).andExpect(status().isUnprocessableEntity());
        claim(owner, otherId, owner.cabinId(), Instant.parse("2027-06-01T12:00:00Z"),
                Instant.parse("2027-06-03T08:00:00Z")).andExpect(status().isUnprocessableEntity());
        claim(owner, otherId, otherCabin, Instant.parse("2027-04-20T12:00:00Z"),
                Instant.parse("2027-04-22T08:00:00Z")).andExpect(status().isUnprocessableEntity());
        link(owner, UUID.randomUUID().toString(), overlapping).andExpect(status().isNotFound());

        //a cancelled reservation cannot be linked
        mvc.perform(post("/api/reservations/" + overlapping + "/cancel").header("Authorization", bearer(owner)))
                .andExpect(status().isOk());
        link(owner, stayId, overlapping).andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select count(*) from ical_import_events where linked_reservation_id is not null "
                + "and feed_id in (select id from ical_import_feeds where cabin_id = ?)", Integer.class,
                UUID.fromString(owner.cabinId()))).isZero();
        //the stored conflict flag is refreshed by the next sync
        sync(owner, STAY + OTHER);
        assertThat(onlyEventState(owner, stayId)).isEqualTo("IMPORTED");
    }

    @Test
    void reservationAlreadyLinkedToAnotherEventCannotBeLinkedAgain() throws Exception {
        Owner owner = owner();
        String reservationId = createReservation(owner.token(), owner.cabinId(),
                Instant.parse("2027-04-10T12:00:00Z"), Instant.parse("2027-04-21T08:00:00Z"));
        sync(owner, STAY + OTHER);
        JsonNode events = events(owner, false);

        link(owner, events.get(0).get("id").asText(), reservationId).andExpect(status().isOk());
        link(owner, events.get(1).get("id").asText(), reservationId).andExpect(status().isConflict());
    }

    @Test
    void anotherOwnerCannotSeeLinkUnlinkOrClaimTheEvent() throws Exception {
        Owner owner = owner();
        String reservationId = createReservation(owner.token(), owner.cabinId(), CHECK_IN, CHECK_OUT);
        sync(owner, STAY);
        String eventId = onlyEvent(owner).get("id").asText();
        Owner intruder = owner();
        String intruderReservation = createReservation(intruder.token(), intruder.cabinId(), CHECK_IN, CHECK_OUT);

        mvc.perform(get("/api/ical/events/" + eventId + "/candidates").header("Authorization", bearer(intruder)))
                .andExpect(status().isNotFound());
        link(intruder, eventId, intruderReservation).andExpect(status().isNotFound());
        claim(intruder, eventId, intruder.cabinId(), CHECK_IN, CHECK_OUT).andExpect(status().isNotFound());
        //the owner cannot link a reservation of somebody else either
        link(owner, eventId, intruderReservation).andExpect(status().isNotFound());

        link(owner, eventId, reservationId).andExpect(status().isOk());
        unlink(intruder, eventId).andExpect(status().isNotFound());
        assertThat(onlyEvent(owner).get("state").asText()).isEqualTo("LINKED");
        mvc.perform(post("/api/ical/events/" + eventId + "/link").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservationId\":\"" + reservationId + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    private record Owner(String token, String slug, String cabinId, UUID ownerId, String feedUrl) {
    }

    private Owner owner() throws Exception {
        String token = createVerifiedOwnerToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        UUID ownerId = jdbc.queryForObject("select p.owner_id from cabins c join properties p on p.id = c.property_id "
                + "where c.id = ?", UUID.class, UUID.fromString(cabinId));
        String feedUrl = "https://calendar.example.test/export/" + UUID.randomUUID() + ".ics";
        mvc.perform(post("/api/ical/import-feeds/cabins/" + cabinId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"" + feedUrl + "\"}"))
                .andExpect(status().isOk());
        return new Owner(token, slug, cabinId, ownerId, feedUrl);
    }

    private void sync(Owner owner, String events) throws Exception {
        doReturn(calendar(events).getBytes(StandardCharsets.UTF_8)).when(feedClient).fetch(owner.feedUrl());
        UUID feedId = jdbc.queryForObject("select id from ical_import_feeds where cabin_id = ?", UUID.class,
                UUID.fromString(owner.cabinId()));
        mvc.perform(post("/api/ical/import-feeds/" + feedId + "/sync").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lastErrorCategory").doesNotExist());
    }

    private JsonNode events(Owner owner, boolean includeRemoved) throws Exception {
        String body = mvc.perform(get("/api/ical/events?from=2027-01-01T00:00:00Z&to=2028-01-01T00:00:00Z&cabinId="
                        + owner.cabinId() + "&includeRemoved=" + includeRemoved).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private JsonNode onlyEvent(Owner owner) throws Exception {
        JsonNode events = events(owner, true);
        assertThat(events).hasSize(1);
        return events.get(0);
    }

    private String onlyEventState(Owner owner, String eventId) throws Exception {
        for (JsonNode event : events(owner, true)) {
            if (event.get("id").asText().equals(eventId)) return event.get("state").asText();
        }
        throw new AssertionError("event not listed: " + eventId);
    }

    private ResultActions link(Owner owner, String eventId, String reservationId) throws Exception {
        return mvc.perform(post("/api/ical/events/" + eventId + "/link").header("Authorization", bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reservationId\":\"" + reservationId + "\"}"));
    }

    private ResultActions unlink(Owner owner, String eventId) throws Exception {
        return mvc.perform(delete("/api/ical/events/" + eventId + "/link").header("Authorization", bearer(owner)));
    }

    private ResultActions claim(Owner owner, String eventId, String cabinId, Instant checkIn, Instant checkOut)
            throws Exception {
        return mvc.perform(post("/api/ical/events/" + eventId + "/reservation").header("Authorization", bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content(reservationBody(cabinId, checkIn, checkOut)));
    }

    private JsonNode unavailablePeriods(Owner owner) throws Exception {
        String body = mvc.perform(get("/api/public/properties/" + owner.slug() + "/cabins/" + owner.cabinId()
                        + "/availability?from=2027-04-01&to=2027-05-31"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("unavailablePeriods");
    }

    private int notifications(Owner owner, String category) {
        return jdbc.queryForObject("select count(*) from owner_notifications where owner_id = ? and category = ?",
                Integer.class, owner.ownerId(), category);
    }

    private int audits(Owner owner, String action) {
        return jdbc.queryForObject("select count(*) from owner_audit_log where owner_id = ? and action = ?",
                Integer.class, owner.ownerId(), action);
    }

    private static String bearer(Owner owner) {
        return "Bearer " + owner.token();
    }

    private static String reservationBody(String cabinId, Instant checkIn, Instant checkOut) {
        return "{\"cabinId\":\"" + cabinId + "\",\"guestName\":\"maria airbnb\",\"guestEmail\":\"maria@example.com\","
                + "\"guestCount\":2,\"checkIn\":\"" + checkIn + "\",\"checkOut\":\"" + checkOut + "\"}";
    }

    private static String calendar(String events) {
        return "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//test//EN\r\n" + events + "END:VCALENDAR\r\n";
    }

    private static String event(String uid, String start, String end) {
        return "BEGIN:VEVENT\r\nUID:" + uid + "\r\nDTSTART;VALUE=DATE:" + start + "\r\nDTEND;VALUE=DATE:" + end
                + "\r\nSUMMARY:Reserved\r\nEND:VEVENT\r\n";
    }
}
