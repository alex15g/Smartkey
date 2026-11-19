package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.service.DeviceAlertEvent;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.messaging.smtp.MailDeliveryException;

class OwnerNotificationIntegrationTest extends DeviceTestSupport {

    @MockitoBean
    private EmailSender emailSender;

    //a configured encryption key keeps guest messages from failing at creation and adding failure notifications
    @org.springframework.test.context.DynamicPropertySource
    static void messagingKey(org.springframework.test.context.DynamicPropertyRegistry registry) {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        registry.add("smartkey.messaging.encryption-key", () -> java.util.Base64.getEncoder().encodeToString(key));
    }

    @Autowired
    private OwnerNotificationDispatcher dispatcher;

    @Autowired
    private OwnerNotificationService notificationService;

    @Autowired
    private TransactionTemplate transactions;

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

    @Test
    void permanentEmailFailureIsFailedAndNeverRetried() throws Exception {
        UUID notificationId = freshAlertNotification();
        when(emailSender.isConfigured()).thenReturn(true);
        doThrow(new MailDeliveryException("SMTP_REJECTED", false))
                .when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));

        assertThat(dispatcher.dispatchDue()).isZero();
        makeDue(notificationId);
        assertThat(dispatcher.dispatchDue()).isZero();

        verify(emailSender, times(1)).send(any(UUID.class), anyString(), any(EmailContent.class));
        assertThat(emailState(notificationId)).containsEntry("email_status", "FAILED")
                .containsEntry("email_attempts", 1).containsEntry("email_last_error", "SMTP_REJECTED");
    }

    @Test
    void transientFailuresWaitForTheirRetryTimeAndStopAfterFiveAttempts() throws Exception {
        UUID notificationId = freshAlertNotification();
        when(emailSender.isConfigured()).thenReturn(true);
        doThrow(new MailDeliveryException("SMTP_TEMPORARY_FAILURE", true))
                .when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));

        dispatcher.dispatchDue();
        //the retry is scheduled in the future, an immediate second run must not send again
        dispatcher.dispatchDue();
        verify(emailSender, times(1)).send(any(UUID.class), anyString(), any(EmailContent.class));
        assertThat(emailState(notificationId)).containsEntry("email_status", "RETRYING");

        for (int attempt = 2; attempt <= 5; attempt++) {
            makeDue(notificationId);
            dispatcher.dispatchDue();
        }
        makeDue(notificationId);
        dispatcher.dispatchDue();

        verify(emailSender, times(5)).send(any(UUID.class), anyString(), any(EmailContent.class));
        assertThat(emailState(notificationId)).containsEntry("email_status", "FAILED").containsEntry("email_attempts", 5);
    }

    @Test
    void retriedEmailIsSentWithTheSameNotificationId() throws Exception {
        UUID notificationId = freshAlertNotification();
        when(emailSender.isConfigured()).thenReturn(true);
        doThrow(new MailDeliveryException("SMTP_TEMPORARY_FAILURE", true)).doNothing()
                .when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));

        dispatcher.dispatchDue();
        makeDue(notificationId);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        verify(emailSender, times(2)).send(eq(notificationId), anyString(), any(EmailContent.class));
        assertThat(emailState(notificationId)).containsEntry("email_status", "SENT").containsEntry("email_attempts", 2);
    }

    @Test
    void abandonedProcessingLeaseIsClaimedAgain() throws Exception {
        UUID notificationId = freshAlertNotification();
        jdbc.update("update owner_notifications set email_status='PROCESSING', email_processing_at=now() - interval '10 minutes'"
                + " where id=?", notificationId);
        when(emailSender.isConfigured()).thenReturn(true);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(emailState(notificationId)).containsEntry("email_status", "SENT");
    }

    @Test
    void unconfiguredSenderLeavesTheOutboxUntouched() throws Exception {
        UUID notificationId = freshAlertNotification();
        when(emailSender.isConfigured()).thenReturn(false);

        assertThat(dispatcher.dispatchDue()).isZero();

        verify(emailSender, never()).send(any(UUID.class), anyString(), any(EmailContent.class));
        assertThat(emailState(notificationId)).containsEntry("email_status", "PENDING").containsEntry("email_attempts", 0);
    }

    @Test
    void sameAlertPublishedTwiceCreatesOneNotification() throws Exception {
        Setup setup = setupAroundNow();
        UUID ownerId = boxOf(setup).getOwnerId();
        DeviceAlertEvent alert = new DeviceAlertEvent(UUID.randomUUID(), UUID.fromString(setup.keyBoxId()), ownerId,
                setup.deviceId(), EventType.TAMPER, 1, Instant.now());

        transactions.executeWithoutResult(status -> notificationService.onDeviceAlert(alert));
        transactions.executeWithoutResult(status -> notificationService.onDeviceAlert(alert));

        assertThat(jdbc.queryForObject("select count(*) from owner_notifications where source_id = ?", Integer.class,
                alert.eventId())).isEqualTo(1);
    }

    //a single due notification, so the dispatcher does not pick up rows left by other tests
    private UUID freshAlertNotification() throws Exception {
        Setup setup = setupAroundNow();
        jdbc.update("update owner_notifications set email_status='SKIPPED' where email_status in ('PENDING','RETRYING','PROCESSING')");
        sendEvent(setup, EventType.TAMPER, 1);
        return jdbc.queryForObject("select n.id from owner_notifications n join key_boxes b on b.owner_id = n.owner_id "
                + "where b.id = ? and n.category = 'DEVICE_TAMPER'", UUID.class, UUID.fromString(setup.keyBoxId()));
    }

    private void makeDue(UUID notificationId) {
        jdbc.update("update owner_notifications set email_next_attempt_at = now() - interval '1 second' where id = ?",
                notificationId);
    }

    private java.util.Map<String, Object> emailState(UUID notificationId) {
        return jdbc.queryForMap("select email_status, email_attempts, email_last_error from owner_notifications where id = ?",
                notificationId);
    }
}
