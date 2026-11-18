package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.device.domain.EventType;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.messaging.smtp.MailDeliveryException;

class OwnerNotificationIntegrationTest extends DeviceTestSupport {

    @MockitoBean
    private EmailSender emailSender;

    @Autowired
    private OwnerNotificationDispatcher dispatcher;

    @Test
    void deviceAlertCreatesOwnerNotificationAndCanBeMarkedRead() throws Exception {
        Setup setup = setupAroundNow();
        sendEvent(setup, EventType.TAMPER, 1);

        MvcResult result = mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].category").value("DEVICE_TAMPER"))
                .andExpect(jsonPath("$.items[0].emailStatus").value("PENDING"))
                .andReturn();
        UUID notificationId = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString())
                .path("items").get(0).path("id").asText());

        mvc.perform(patch("/api/owner/notifications/{id}/read", notificationId)
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(0))
                .andExpect(jsonPath("$.items[0].readAt").isNotEmpty());
    }

    @Test
    void publicBookingRequestCreatesNotificationAndEmailOutboxItem() throws Exception {
        Setup setup = setupAroundNow();
        Instant checkIn = Instant.now().plus(8, ChronoUnit.DAYS);
        Instant checkOut = Instant.now().plus(10, ChronoUnit.DAYS);
        String request = publicReservationBody(setup.propertySlug(), setup.cabinId(), "guest@example.test", checkIn, checkOut);

        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].category").value("RESERVATION_REQUEST"))
                .andExpect(jsonPath("$.items[0].title").value("Cerere nouă de rezervare"));
    }

    @Test
    void dispatcherSendsWithStableNotificationIdAndMarksEmailSent() throws Exception {
        Setup setup = setupAroundNow();
        jdbc.update("update owner_notifications set email_status='SKIPPED' where email_status in ('PENDING','RETRYING','PROCESSING')");
        sendEvent(setup, EventType.TAMPER, 1);
        when(emailSender.isConfigured()).thenReturn(true);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        verify(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));
        mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].emailStatus").value("SENT"));
    }

    @Test
    void transientEmailFailureIsRetriedWithoutSendingRealMail() throws Exception {
        Setup setup = setupAroundNow();
        jdbc.update("update owner_notifications set email_status='SKIPPED' where email_status in ('PENDING','RETRYING','PROCESSING')");
        sendEvent(setup, EventType.TAMPER, 1);
        when(emailSender.isConfigured()).thenReturn(true);
        doThrow(new MailDeliveryException("SMTP_TEMPORARY_FAILURE", true))
                .when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));

        assertThat(dispatcher.dispatchDue()).isZero();

        mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].emailStatus").value("RETRYING"));
    }

    @Test
    void ownerCannotReadAnotherOwnersNotification() throws Exception {
        Setup setup = setupAroundNow();
        sendEvent(setup, EventType.TAMPER, 1);
        MvcResult result = mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + setup.token()))
                .andReturn();
        UUID notificationId = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString())
                .path("items").get(0).path("id").asText());
        String anotherOwner = createVerifiedOwnerToken();

        mvc.perform(patch("/api/owner/notifications/{id}/read", notificationId)
                        .header("Authorization", "Bearer " + anotherOwner))
                .andExpect(status().isNotFound());
    }
}
