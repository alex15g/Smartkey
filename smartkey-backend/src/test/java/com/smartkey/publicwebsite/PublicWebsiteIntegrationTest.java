package com.smartkey.publicwebsite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.cabin.service.CabinPhotoService;
import com.smartkey.cabin.service.LocalCabinPhotoStorage;
import com.smartkey.shared.error.BusinessRuleException;

class PublicWebsiteIntegrationTest extends DeviceTestSupport {

    @TempDir
    static Path photoStorage;

    @Autowired
    private CabinPhotoService photos;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate photoJdbc;

    @DynamicPropertySource
    static void photoStorage(DynamicPropertyRegistry registry) {
        registry.add("smartkey.media.storage-path", () -> photoStorage.toString());
    }

    @Test
    void publicProfileAndCabinDetailsAreScopedToVisibleProperty() throws Exception {
        Setup setup = setupAroundNow();
        mvc.perform(get("/api/public/properties/" + setup.propertySlug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test Property"))
                .andExpect(jsonPath("$.paymentMethods[0].method").value("CASH"))
                .andExpect(jsonPath("$.featuredCabins[0].id").value(setup.cabinId()))
                .andExpect(jsonPath("$.ownerId").doesNotExist());
        mvc.perform(get("/api/public/properties/" + setup.propertySlug() + "/cabins/" + setup.cabinId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("cabana lac"))
                .andExpect(jsonPath("$.facilities[0]").value("Wi-Fi"))
                .andExpect(jsonPath("$.houseRules").value("Fara fumat"));
        mvc.perform(get("/api/public/properties/unknown-property"))
                .andExpect(status().isNotFound());
    }

    @Test
    void bookingPersistsPolicyAndPaymentSnapshotsAndBlocksPublicSearch() throws Exception {
        String token = registerAndGetToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        LocalDate checkIn = LocalDate.now(ZoneId.of("Europe/Bucharest")).plusDays(30);
        LocalDate checkOut = checkIn.plusDays(2);
        String search = "/api/public/properties/" + slug + "/search?checkIn=" + checkIn + "&checkOut=" + checkOut + "&guests=2";
        mvc.perform(get(search)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(cabinId));
        mvc.perform(get("/api/public/properties/" + slug + "/search?checkIn=" + checkIn
                        + "&checkOut=" + checkOut + "&guests=5"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

        Instant arrival = checkIn.atTime(15, 0).atZone(ZoneId.of("Europe/Bucharest")).toInstant();
        Instant departure = checkOut.atTime(11, 0).atZone(ZoneId.of("Europe/Bucharest")).toInstant();
        String email = "guest-" + UUID.randomUUID() + "@example.test";
        MvcResult created = mvc.perform(post("/api/public/properties/" + slug + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, email, arrival, departure)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        UUID reservationId = UUID.fromString(readField(created, "id"));
        assertThat(jdbc.queryForObject("select terms_accepted_at from reservations where id = ?",
                java.sql.Timestamp.class, reservationId)).isNotNull();
        assertThat(jdbc.queryForObject("select accepted_terms_version from reservations where id = ?",
                String.class, reservationId)).isEqualTo("terms-1");
        assertThat(jdbc.queryForObject("select accepted_terms_snapshot from reservations where id = ?",
                String.class, reservationId)).isEqualTo("Test terms");
        assertThat(jdbc.queryForObject("select payment_instructions_snapshot from reservations where id = ?",
                String.class, reservationId)).isEqualTo("Pay at property");
        assertThat(jdbc.queryForObject("select payment_status from reservations where id = ?",
                String.class, reservationId)).isEqualTo("NOT_RECORDED");
        mvc.perform(get(search)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void publicAvailabilityIncludesReservationsAndAllowsAdjacentStays() throws Exception {
        PublicFixture fixture = publicFixture();
        mvc.perform(get(availabilityUrl(fixture)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unavailablePeriods").isEmpty());
        Instant firstCheckIn = at(fixture.checkIn(), 15, 0);
        Instant firstCheckOut = at(fixture.checkOut(), 11, 0);
        createReservation(fixture.token(), fixture.cabinId(), firstCheckIn, firstCheckOut);

        assertPublicConflict(fixture);

        LocalDate adjacentCheckIn = fixture.checkOut();
        LocalDate adjacentCheckOut = adjacentCheckIn.plusDays(2);
        String adjacentSearch = searchUrl(fixture, adjacentCheckIn, adjacentCheckOut, 2);
        mvc.perform(get(adjacentSearch)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(fixture.cabinId()));
        String body = publicReservationBody(fixture.slug(), fixture.cabinId(), "adjacent@example.test",
                at(adjacentCheckIn, 0, 0), at(adjacentCheckOut, 0, 0));
        mvc.perform(post("/api/public/properties/" + fixture.slug() + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void publicAvailabilityIncludesActiveTemporaryHolds() throws Exception {
        PublicFixture fixture = publicFixture();
        jdbc.update("insert into calendar_reservation_holds(id,cabin_id,created_by,start_at,end_at,expires_at,reason) "
                        + "values (?,?,?,?,?,?,?)", UUID.randomUUID(), UUID.fromString(fixture.cabinId()),
                fixture.ownerId(), java.sql.Timestamp.from(at(fixture.checkIn(), 15, 0)),
                java.sql.Timestamp.from(at(fixture.checkOut(), 11, 0)),
                java.sql.Timestamp.from(Instant.now().plusSeconds(3600)), "test hold");

        assertPublicConflict(fixture);
    }

    @Test
    void publicAvailabilityIncludesManualCalendarBlocks() throws Exception {
        PublicFixture fixture = publicFixture();
        jdbc.update("insert into calendar_blocks(id,cabin_id,start_at,end_at,reason,created_by) values (?,?,?,?,?,?)",
                UUID.randomUUID(), UUID.fromString(fixture.cabinId()),
                java.sql.Timestamp.from(at(fixture.checkIn(), 15, 0)),
                java.sql.Timestamp.from(at(fixture.checkOut(), 11, 0)), "test block", fixture.ownerId());

        assertPublicConflict(fixture);
    }

    @Test
    void publicAvailabilityIncludesEnabledIcalEvents() throws Exception {
        PublicFixture fixture = publicFixture();
        UUID feedId = UUID.randomUUID();
        jdbc.update("insert into ical_import_feeds(id,cabin_id,feed_url_fingerprint,encryption_nonce,encrypted_feed_url) "
                        + "values (?,?,?,?,?)", feedId, UUID.fromString(fixture.cabinId()),
                UUID.randomUUID().toString().replace("-", ""), new byte[12], new byte[32]);
        jdbc.update("insert into ical_import_events(id,feed_id,external_uid,start_at,end_at) values (?,?,?,?,?)",
                UUID.randomUUID(), feedId, "event-" + UUID.randomUUID(),
                java.sql.Timestamp.from(at(fixture.checkIn(), 15, 0)),
                java.sql.Timestamp.from(at(fixture.checkOut(), 11, 0)));

        assertPublicConflict(fixture);
    }

    @Test
    void publicAvailabilityCombinesReservationsHoldsBlocksAndIcalEvents() throws Exception {
        PublicFixture fixture = publicFixture();
        Instant from = at(fixture.checkIn(), 15, 0);
        Instant to = at(fixture.checkOut(), 11, 0);
        createReservation(fixture.token(), fixture.cabinId(), from, to);
        jdbc.update("insert into calendar_blocks(id,cabin_id,start_at,end_at,reason,created_by) values (?,?,?,?,?,?)",
                UUID.randomUUID(), UUID.fromString(fixture.cabinId()), java.sql.Timestamp.from(from),
                java.sql.Timestamp.from(to), "combined block", fixture.ownerId());
        jdbc.update("insert into calendar_reservation_holds(id,cabin_id,created_by,start_at,end_at,expires_at,reason) "
                        + "values (?,?,?,?,?,?,?)", UUID.randomUUID(), UUID.fromString(fixture.cabinId()),
                fixture.ownerId(), java.sql.Timestamp.from(from), java.sql.Timestamp.from(to),
                java.sql.Timestamp.from(Instant.now().plusSeconds(3600)), "combined hold");
        UUID feedId = UUID.randomUUID();
        jdbc.update("insert into ical_import_feeds(id,cabin_id,feed_url_fingerprint,encryption_nonce,encrypted_feed_url) "
                        + "values (?,?,?,?,?)", feedId, UUID.fromString(fixture.cabinId()),
                UUID.randomUUID().toString().replace("-", ""), new byte[12], new byte[32]);
        jdbc.update("insert into ical_import_events(id,feed_id,external_uid,start_at,end_at) values (?,?,?,?,?)",
                UUID.randomUUID(), feedId, "combined-" + UUID.randomUUID(), java.sql.Timestamp.from(from),
                java.sql.Timestamp.from(to));

        assertPublicConflict(fixture);
        mvc.perform(get(availabilityUrl(fixture)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unavailablePeriods.length()").value(4));
    }

    @Test
    void publicAvailabilityFiltersInactiveCabinsAndGuestCapacity() throws Exception {
        PublicFixture fixture = publicFixture();
        jdbc.update("update cabins set active = false where id = ?", UUID.fromString(fixture.cabinId()));
        mvc.perform(get(searchUrl(fixture, fixture.checkIn(), fixture.checkOut(), 2)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(availabilityUrl(fixture))).andExpect(status().isNotFound());
        String inactiveBody = publicReservationBody(fixture.slug(), fixture.cabinId(),
                "inactive@example.test", at(fixture.checkIn(), 0, 0), at(fixture.checkOut(), 0, 0));
        mvc.perform(post("/api/public/properties/" + fixture.slug() + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(inactiveBody))
                .andExpect(status().isNotFound());

        PublicFixture capacityFixture = publicFixture();
        mvc.perform(get(searchUrl(capacityFixture, capacityFixture.checkIn(), capacityFixture.checkOut(), 5)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        String body = publicReservationBody(capacityFixture.slug(), capacityFixture.cabinId(),
                "capacity@example.test", at(capacityFixture.checkIn(), 0, 0), at(capacityFixture.checkOut(), 0, 0));
        var json = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(body);
        json.put("guestCount", 5);
        mvc.perform(post("/api/public/properties/" + capacityFixture.slug() + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(json.toString()))
                .andExpect(status().isUnprocessableEntity());
    }

    private void assertPublicConflict(PublicFixture fixture) throws Exception {
        mvc.perform(get(searchUrl(fixture, fixture.checkIn(), fixture.checkOut(), 2)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(availabilityUrl(fixture)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unavailablePeriods[0].checkIn").value(fixture.checkIn().toString()))
                .andExpect(jsonPath("$.unavailablePeriods[0].checkOut").value(fixture.checkOut().toString()));
        String body = publicReservationBody(fixture.slug(), fixture.cabinId(),
                "conflict-" + UUID.randomUUID() + "@example.test",
                at(fixture.checkIn(), 0, 0), at(fixture.checkOut(), 0, 0));
        mvc.perform(post("/api/public/properties/" + fixture.slug() + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    private PublicFixture publicFixture() throws Exception {
        String token = registerAndGetToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        LocalDate checkIn = LocalDate.now(ZoneId.of("Europe/Bucharest")).plusDays(50);
        return new PublicFixture(token, slug, cabinId, ownerId(token), checkIn, checkIn.plusDays(2));
    }

    private String searchUrl(PublicFixture fixture, LocalDate checkIn, LocalDate checkOut, int guests) {
        return "/api/public/properties/" + fixture.slug() + "/search?checkIn=" + checkIn
                + "&checkOut=" + checkOut + "&guests=" + guests;
    }

    private String availabilityUrl(PublicFixture fixture) {
        return "/api/public/properties/" + fixture.slug() + "/cabins/" + fixture.cabinId()
                + "/availability?from=" + fixture.checkIn() + "&to=" + fixture.checkOut();
    }

    private Instant at(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(ZoneId.of("Europe/Bucharest")).toInstant();
    }

    private record PublicFixture(String token, String slug, String cabinId, UUID ownerId,
                                 LocalDate checkIn, LocalDate checkOut) { }

    @Test
    void publicBookingRejectsStalePolicyAndMismatchedPropertySlug() throws Exception {
        String token = registerAndGetToken();
        String slug = publishProperty(token);
        String cabinId = createCabin(token);
        Instant checkIn = Instant.now().plusSeconds(10 * 86400L);
        Instant checkOut = checkIn.plusSeconds(2 * 86400L);
        String valid = publicReservationBody(slug, cabinId, "guest@example.test", checkIn, checkOut);
        var body = objectMapper.readTree(valid);
        ((com.fasterxml.jackson.databind.node.ObjectNode) body).put("termsVersion", "old-terms");
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isUnprocessableEntity());
        body = objectMapper.readTree(valid);
        ((com.fasterxml.jackson.databind.node.ObjectNode) body).put("propertySlug", "different-property");
        mvc.perform(post("/api/public/properties/" + slug + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void uploadedImagesAreValidatedOrderedAndOwnerScoped() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String cabinId = createCabin(owner);
        String otherOwner = registerAndGetToken();
        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jZ8sAAAAASUVORK5CYII=");
        var photo = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/cabins/" + cabinId + "/images")
                        .file(new MockMultipartFile("file", "../../unsafe.png", "image/png", png))
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isCreated()).andReturn();
        String photoId = readField(photo, "id");
        String photoUrl = readField(photo, "url");
        mvc.perform(get(photoUrl).header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentType("image/png"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(png));
        mvc.perform(get(photoUrl).header("Authorization", "Bearer " + otherOwner))
                .andExpect(status().isNotFound());
        mvc.perform(get(photoUrl)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/public/cabin-images/" + photoId)).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentType("image/png"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(png));
        mvc.perform(get("/api/cabins/" + cabinId + "/images")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(photoId))
                .andExpect(jsonPath("$[0].url").value(photoUrl));
        mvc.perform(get("/api/cabins/" + cabinId + "/images").header("Authorization", "Bearer " + otherOwner))
                .andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                        "/api/cabins/" + cabinId + "/images/" + photoId)
                        .header("Authorization", "Bearer " + otherOwner))
                .andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                        "/api/cabins/" + cabinId + "/images/" + photoId)
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isNoContent());

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/cabins/" + cabinId + "/images")
                        .file(new MockMultipartFile("file", "payload.txt", "text/plain", "not an image".getBytes()))
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void acceptsValidJpegAndRejectsImagesOverTheFileSizeLimit() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String cabinId = createCabin(owner);
        byte[] jpeg = image("jpeg", 8, 6, BufferedImage.TYPE_INT_RGB);
        var uploaded = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/cabins/" + cabinId + "/images")
                        .file(new MockMultipartFile("file", "valid.jpg", "image/jpeg", jpeg))
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andReturn();
        String photoId = readField(uploaded, "id");
        String photoUrl = readField(uploaded, "url");
        mvc.perform(get(photoUrl).header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentType("image/jpeg"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(jpeg));
        assertThat(Files.exists(photoStorage.resolve(photoJdbc.queryForObject(
                "select storage_key from cabin_photos where id = ?", String.class, UUID.fromString(photoId)))))
                .isTrue();
        String storageKey = photoJdbc.queryForObject(
                "select storage_key from cabin_photos where id = ?", String.class, UUID.fromString(photoId));
        assertThat(new LocalCabinPhotoStorage(photoStorage.toString()).read(storageKey)).containsExactly(jpeg);

        byte[] oversized = new byte[5 * 1024 * 1024 + 1];
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/cabins/" + cabinId + "/images")
                        .file(new MockMultipartFile("file", "large.png", "image/png", oversized))
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void privatePhotoIsAvailableOnlyToItsOwnerAndMissingImagesReturnNotFound() throws Exception {
        String owner = registerAndGetToken();
        String cabinId = createCabin(owner);
        String otherOwner = registerAndGetToken();
        byte[] png = image("png", 3, 2, BufferedImage.TYPE_BYTE_BINARY);
        var uploaded = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/cabins/" + cabinId + "/images")
                        .file(new MockMultipartFile("file", "private.png", "image/png", png))
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isCreated()).andReturn();
        String photoId = readField(uploaded, "id");
        String url = readField(uploaded, "url");

        mvc.perform(get(url).header("Authorization", "Bearer " + owner)).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentType("image/png"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(png));
        mvc.perform(get(url).header("Authorization", "Bearer " + otherOwner)).andExpect(status().isNotFound());
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/public/cabin-images/" + photoId)).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/cabin-images/" + UUID.randomUUID())).andExpect(status().isNotFound());

        String key = photoJdbc.queryForObject("select storage_key from cabin_photos where id = ?",
                String.class, UUID.fromString(photoId));
        Files.delete(photoStorage.resolve(key));
        mvc.perform(get(url).header("Authorization", "Bearer " + owner)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsExcessiveImageDimensionsAndPixelCountsBeforeFullDecode() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String cabinId = createCabin(owner);
        byte[] tooWide = image("png", 8001, 1, BufferedImage.TYPE_BYTE_BINARY);
        byte[] tooManyPixels = image("png", 5000, 5000, BufferedImage.TYPE_BYTE_BINARY);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/cabins/" + cabinId + "/images")
                        .file(new MockMultipartFile("file", "wide.png", "image/png", tooWide))
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/cabins/" + cabinId + "/images")
                        .file(new MockMultipartFile("file", "pixels.png", "image/png", tooManyPixels))
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void enforcesTheOneHundredPhotoCabinLimit() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String cabinId = createCabin(owner);
        UUID ownerId = ownerId(owner);
        UUID cabinUuid = UUID.fromString(cabinId);
        byte[] png = image("png", 1, 1, BufferedImage.TYPE_BYTE_BINARY);

        for (int index = 0; index < CabinPhotoService.MAX_PHOTOS_PER_CABIN; index++) {
            photos.upload(ownerId, cabinUuid,
                    new MockMultipartFile("file", "photo.png", "image/png", png));
        }

        assertThat(photoJdbc.queryForObject("select count(*) from cabin_photos where cabin_id = ?",
                Integer.class, cabinUuid)).isEqualTo(CabinPhotoService.MAX_PHOTOS_PER_CABIN);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> photos.upload(ownerId, cabinUuid,
                new MockMultipartFile("file", "extra.png", "image/png", png)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void removesStoredImageWhenTheDatabaseTransactionRollsBack() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String cabinId = createCabin(owner);
        UUID ownerId = ownerId(owner);
        long before = storedFileCount();
        byte[] png = image("png", 2, 2, BufferedImage.TYPE_BYTE_BINARY);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TransactionTemplate(transactionManager)
                .execute(status -> {
                    photos.upload(ownerId, UUID.fromString(cabinId),
                            new MockMultipartFile("file", "rollback.png", "image/png", png));
                    throw new IllegalStateException("force rollback");
                })).hasMessage("force rollback");

        assertThat(photoJdbc.queryForObject("select count(*) from cabin_photos where cabin_id = ?",
                Integer.class, UUID.fromString(cabinId))).isZero();
        assertThat(storedFileCount()).isEqualTo(before);
    }

    private byte[] image(String format, int width, int height, int imageType) throws IOException {
        BufferedImage image = new BufferedImage(width, height, imageType);
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            ImageIO.write(image, format, output);
            return output.toByteArray();
        }
    }

    private UUID ownerId(String token) throws Exception {
        String payload = token.split("\\.")[1];
        return UUID.fromString(objectMapper.readTree(Base64.getUrlDecoder().decode(payload)).get("sub").asText());
    }

    private long storedFileCount() throws IOException {
        Path storage = photoStorage;
        if (!Files.exists(storage)) return 0;
        try (var files = Files.list(storage)) {
            return files.count();
        }
    }
}
