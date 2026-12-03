package com.smartkey.owner;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.reservation.service.ReservationCheckedOutEvent;

//shared helpers for the FN-15 tests: staff accounts, checked-out tasks and small images
abstract class Fn15Support extends DeviceTestSupport {

    private static final Path MEDIA = createMediaDirectory();

    @Autowired
    protected OwnerOperationsService operationsService;

    @DynamicPropertySource
    static void mediaStorage(DynamicPropertyRegistry registry) {
        registry.add("smartkey.media.storage-path", MEDIA::toString);
    }

    protected static Path mediaRoot() {
        return MEDIA;
    }

    private static Path createMediaDirectory() {
        try {
            return Files.createTempDirectory("smartkey-fn15-media");
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    protected UUID checkedOutTask(Setup setup) {
        operationsService.onCheckedOut(new ReservationCheckedOutEvent(UUID.fromString(setup.reservationId()), java.time.Instant.now()));
        return jdbc.queryForObject("select id from cleaning_tasks where reservation_id=?", UUID.class,
                UUID.fromString(setup.reservationId()));
    }

    protected UUID ownerIdOf(Setup setup) {
        return jdbc.queryForObject("select p.owner_id from cabins c join properties p on p.id=c.property_id "
                + "where c.id=?", UUID.class, UUID.fromString(setup.cabinId()));
    }

    protected String acceptStaff(Setup setup, String permission) throws Exception {
        String email = "staff-" + UUID.randomUUID() + "@example.test";
        var invitation = mvc.perform(post("/api/owner/team/invitations")
                        .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"cabinId\":\"" + setup.cabinId()
                                + "\",\"permission\":\"" + permission + "\"}"))
                .andExpect(status().isOk()).andReturn();
        String path = objectMapper.readTree(invitation.getResponse().getContentAsString()).get("path").asText();
        String token = path.substring(path.lastIndexOf('/') + 1);
        mvc.perform(post("/api/public/staff-invitations/" + token + "/accept").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"A-strong-test-password\"}")).andExpect(status().isNoContent());
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"A-strong-test-password\"}"))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(login.getResponse().getContentAsString()).get("accessToken").asText();
    }

    protected String bearer(String token) {
        return "Bearer " + token;
    }

    protected int notifications(String category, UUID sourceId) {
        return jdbc.queryForObject("select count(*) from owner_notifications where category=? and source_id=?",
                Integer.class, category, sourceId);
    }

    protected int auditCount(UUID ownerId, String action) {
        return jdbc.queryForObject("select count(*) from owner_audit_log where owner_id=? and action=?",
                Integer.class, ownerId, action);
    }

    protected byte[] image(String format) throws IOException {
        BufferedImage image = new BufferedImage(8, 6, "png".equals(format) ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
}
