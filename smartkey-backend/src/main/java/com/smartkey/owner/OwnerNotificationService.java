package com.smartkey.owner;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.service.DeviceAlertEvent;
import com.smartkey.device.service.DeviceNoticeEvent;
import com.smartkey.ical.IcalEventAlert;
import com.smartkey.messaging.domain.MessageType;
import com.smartkey.messaging.service.GuestMessageFailedEvent;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.GuestCancelledReservationEvent;
import com.smartkey.reservation.domain.StayTimeKind;
import com.smartkey.reservation.service.InstantBookingConfirmedEvent;
import com.smartkey.reservation.service.ReservationCheckedInEvent;
import com.smartkey.reservation.service.ReservationCheckedOutEvent;
import com.smartkey.reservation.service.ReservationNoShowEvent;
import com.smartkey.reservation.service.ReservationCreatedEvent;
import com.smartkey.reservation.service.StayTimeRequestedEvent;

@Service
public class OwnerNotificationService {

    private static final DateTimeFormatter ICAL_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final OwnerNotificationRepository notifications;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public OwnerNotificationService(OwnerNotificationRepository notifications, JdbcTemplate jdbc, Clock clock) {
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onDeviceAlert(DeviceAlertEvent event) {
        String title = "Alertă dispozitiv: " + event.type();
        String body = alertBody(event);
        notifications.insert(event.ownerId(), "DEVICE_" + event.type(), title, body,
                "KEY_BOX", event.keyBoxId(), event.eventId(), clock.instant());
    }

    //each restore is its own device event, so a later outage and restore notify again
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onDeviceNotice(DeviceNoticeEvent event) {
        if (event.type() != EventType.POWER_RESTORED) return;
        String title = "Alimentarea cutiei a revenit";
        String body = "Dispozitivul " + event.deviceId() + " a raportat revenirea alimentării la " + event.at()
                + " (UTC). Nu este nevoie de nicio acțiune dacă cutia funcționează normal.";
        notifications.insertInAppOnly(event.ownerId(), "DEVICE_POWER_RESTORED", title, body,
                "KEY_BOX", event.keyBoxId(), event.eventId(), clock.instant());
    }

    //a stay is checked in once, so the reservation id is a stable source
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCheckedIn(ReservationCheckedInEvent event) {
        var reservation = reservationSummary(event.reservationId());
        if (reservation == null) return;
        String title = "Oaspetele a ridicat cheia";
        String body = reservation.get("guest_name") + " a ridicat cheia pentru " + reservation.get("cabin_name")
                + ". Sejurul a început.";
        notifications.insertInAppOnly((UUID) reservation.get("owner_id"), "RESERVATION_CHECKED_IN", title, body,
                "RESERVATION", event.reservationId(), event.reservationId(), clock.instant());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCheckedOut(ReservationCheckedOutEvent event) {
        var reservation = reservationSummary(event.reservationId());
        if (reservation == null) return;
        String title = "Cheia a fost returnată";
        String body = reservation.get("guest_name") + " a returnat cheia pentru " + reservation.get("cabin_name")
                + ", iar ușa cutiei este închisă. Sejurul s-a încheiat.";
        notifications.insertInAppOnly((UUID) reservation.get("owner_id"), "RESERVATION_CHECKED_OUT", title, body,
                "RESERVATION", event.reservationId(), event.reservationId(), clock.instant());
    }

    //a reservation ends as no-show once, so the reservation id is a stable source
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onNoShow(ReservationNoShowEvent event) {
        var reservation = reservationSummary(event.reservationId());
        if (reservation == null) return;
        String title = "Oaspetele nu s-a prezentat";
        String body = reservation.get("guest_name") + " nu s-a prezentat pentru " + reservation.get("cabin_name")
                + ", cu sosire " + reservation.get("check_in_at") + ". Rezervarea a fost închisă ca neprezentare, "
                + "codurile de acces au fost revocate, iar oaspetele nu a primit niciun mesaj.";
        notifications.insertInAppOnly((UUID) reservation.get("owner_id"), "RESERVATION_NO_SHOW", title, body,
                "RESERVATION", event.reservationId(), event.reservationId(), clock.instant());
    }

    //unlock problems tell the owner what to do, never which code was used
    private String alertBody(DeviceAlertEvent event) {
        String where = "Dispozitivul " + event.deviceId() + ", slot "
                + (event.slotNumber() == null ? "necunoscut" : event.slotNumber());
        if (event.type() == EventType.UNAUTHORIZED_DOOR_OPEN && DeviceEvent.OFFLINE_DETAIL.equals(event.detail())) {
            return where + ": ușa s-a deschis la " + event.at() + " (UTC), în timp ce cutia era fără conexiune "
                    + "(mod degradat), fără un cod de rezervă folosit înainte. Cutia a raportat deschiderea abia după "
                    + "reconectare; verifică fizic cutia și cheia.";
        }
        return switch (event.type()) {
            case COMMAND_FAILED, UNLOCK_UNCONFIRMED -> where + ": comanda trimisă cutiei (de exemplu o deblocare) "
                    + "nu a fost confirmată. Codul folosit de oaspete nu se reactivează automat, pentru că ușa "
                    + "s-ar fi putut deschide. Verifică împreună cu oaspetele dacă a primit cheia și, dacă nu, "
                    + "emite coduri noi din pagina rezervării.";
            case DEVICE_MESSAGE_REJECTED -> where + " a trimis un mesaj care nu a putut fi procesat. Mesajul a fost "
                    + "păstrat pentru investigare; verifică firmware-ul și conexiunea cutiei.";
            case KEY_STATE_CONFLICT -> where + " a raportat scoaterea cheii cu ușa închisă. Starea cheii nu a fost "
                    + "schimbată; verifică fizic cutia.";
            case BACKUP_CODE_USED -> where + ": un cod de rezervă a deschis cutia în modul degradat. Verifică în "
                    + "portal dacă folosirea a fost legitimă și confirmă-o; codul nu mai poate fi folosit.";
            case SLOT_STATE_RECONCILED -> where + ": la reconectare, senzorii cutiei au raportat o stare a ușii sau "
                    + "a cheii diferită de cea cunoscută. Starea compartimentului a fost corectată, rezervarea nu a "
                    + "fost schimbată; verifică fizic cutia și starea rezervării.";
            case ARRIVAL_KEY_MISSING -> where + ": oaspetele a introdus codul de sosire valid, iar cutia s-a deschis, "
                    + "dar senzorul arată că cheia nu este în compartiment. Sosirea nu este înregistrată până când "
                    + "cheia nu este scoasă din cutie și ușa nu este închisă. Verifică unde se află cheia.";
            case DOOR_LEFT_OPEN -> where + ": ușa a rămas deschisă mai mult decât limita permisă. Verifică dacă "
                    + "oaspetele a închis ușa; notificarea nu se repetă până când ușa este închisă și deschisă din nou.";
            case STAFF_CARD_REJECTED -> where + ": un card RFID a fost respins. Cardul nu este înregistrat, a fost revocat "
                    + "sau nu are voie la această cabană. Dacă îl recunoști, verifică lista de carduri din secțiunea Echipă.";
            default -> where + " a raportat evenimentul " + event.type() + ". Verifică starea cutiei în portal.";
        };
    }

    //a conflict and a removal are reported once per event, a date change once per new period
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onIcalAlert(IcalEventAlert alert) {
        String period = alert.cabinName() + " (" + ICAL_DATE.format(alert.startDate()) + " – "
                + ICAL_DATE.format(alert.endDate()) + ")";
        UUID sourceId = alert.eventId();
        String title;
        String body;
        switch (alert.type()) {
            case CONFLICT -> {
                title = "Conflict în calendarul importat";
                body = "Un eveniment importat prin iCal pentru " + period + " se suprapune cu o rezervare sau o "
                        + "blocare existentă. Dacă este aceeași rezervare, leag-o explicit din secțiunea "
                        + "Sincronizare iCal; altfel rezolvă suprapunerea cu platforma externă.";
            }
            case DATES_CHANGED -> {
                title = "Datele unui eveniment iCal legat s-au schimbat";
                body = "Evenimentul importat legat de o rezervare are acum perioada " + period + ". Rezervarea nu "
                        + "a fost modificată automat. Verifică datele și confirmă-le din secțiunea Sincronizare iCal.";
                sourceId = UUID.nameUUIDFromBytes((alert.eventId() + "|" + alert.startDate() + "|" + alert.endDate())
                        .getBytes(StandardCharsets.UTF_8));
            }
            default -> {
                title = "Eveniment iCal legat eliminat din calendarul extern";
                body = "Evenimentul importat pentru " + period + " nu mai apare în calendarul extern. Rezervarea "
                        + "legată a rămas neschimbată; verifică dacă oaspetele a anulat pe platforma externă.";
            }
        }
        notifications.insert(alert.ownerId(), "ICAL_" + alert.type().name(), title, body,
                "ICAL_EVENT", alert.eventId(), sourceId, clock.instant());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onReservationCreated(ReservationCreatedEvent event) {
        if (event.status() != ReservationStatus.PENDING) return;
        var reservation = reservationSummary(event.reservationId());
        if (reservation == null) return;
        var now = clock.instant();
        UUID ownerId = (UUID) reservation.get("owner_id");
        String title = "Cerere nouă de rezervare";
        String body = "A sosit o cerere pentru " + reservation.get("cabin_name") + ", de la "
                + reservation.get("guest_name") + ", cu sosire " + reservation.get("check_in_at") + ".";
        notifications.insert(ownerId, "RESERVATION_REQUEST", title, body,
                "RESERVATION", event.reservationId(), event.reservationId(), now);
    }

    //an instant booking never passes through the request step, so the owner is told it is already confirmed
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onInstantBookingConfirmed(InstantBookingConfirmedEvent event) {
        var reservation = reservationSummary(event.reservationId());
        if (reservation == null) return;
        String title = "Rezervare confirmată automat";
        String body = "Rezervarea pentru " + reservation.get("cabin_name") + ", de la "
                + reservation.get("guest_name") + ", cu sosire " + reservation.get("check_in_at")
                + ", a fost confirmată automat (rezervare instant).";
        notifications.insert((UUID) reservation.get("owner_id"), "RESERVATION_INSTANT_CONFIRMED", title, body,
                "RESERVATION", event.reservationId(), event.reservationId(), clock.instant());
    }

    //a reservation can be cancelled once, so the reservation id is a stable source
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onGuestCancelled(GuestCancelledReservationEvent event) {
        var reservation = reservationSummary(event.reservationId());
        if (reservation == null) return;
        String title = "Oaspetele a anulat rezervarea";
        String body = reservation.get("guest_name") + " a anulat rezervarea pentru " + reservation.get("cabin_name")
                + " cu sosire " + reservation.get("check_in_at") + ". Perioada este din nou liberă în calendar.";
        notifications.insert((UUID) reservation.get("owner_id"), "GUEST_CANCELLATION", title, body,
                "RESERVATION", event.reservationId(), event.reservationId(), clock.instant());
    }

    //each request has its own id, so every request notifies the owner once
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onStayTimeRequested(StayTimeRequestedEvent event) {
        var reservation = reservationSummary(event.reservationId());
        if (reservation == null) return;
        boolean early = event.kind() == StayTimeKind.EARLY_CHECK_IN;
        String what = early ? "check-in mai devreme" : "check-out mai târziu";
        String title = early ? "Cerere de check-in mai devreme" : "Cerere de check-out mai târziu";
        String body = reservation.get("guest_name") + " a cerut " + what + " pentru " + reservation.get("cabin_name")
                + ". Aprobă sau refuză cererea din portal.";
        notifications.insert((UUID) reservation.get("owner_id"), "STAY_TIME_REQUEST", title, body,
                "RESERVATION", event.reservationId(), event.requestId(), clock.instant());
    }

    //each message row reaches the failed state once, so the message id is a stable source
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onGuestMessageFailed(GuestMessageFailedEvent event) {
        var reservation = reservationSummary(event.reservationId());
        String where = reservation == null ? "o rezervare"
                : "rezervarea lui " + reservation.get("guest_name") + " pentru " + reservation.get("cabin_name");
        String title;
        String body;
        if (event.type() == MessageType.D4_ACCESS_CODES) {
            title = "Codurile de acces nu au putut fi trimise";
            body = "Mesajul cu codurile de acces pentru " + where + " a eșuat (" + event.errorCategory()
                    + "). Oaspetele nu are codurile. Emite coduri noi din pagina rezervării și transmite-le "
                    + "oaspetelui.";
        } else {
            title = "Mesaj către oaspete eșuat";
            body = "Mesajul " + event.type() + " pentru " + where + " nu a putut fi livrat (" + event.errorCategory()
                    + "). Verifică jurnalul de mesaje și configurarea emailului.";
        }
        notifications.insert(event.ownerId(), "GUEST_MESSAGE_FAILED", title, body,
                "RESERVATION", event.reservationId(), event.messageId(), clock.instant());
    }

    //a task notifies once: the task id is the source, so a reopened task does not repeat the message
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCleaningTaskCompleted(CleaningTaskCompletedEvent event) {
        var rows = jdbc.queryForList("select p.owner_id,c.name as cabin_name from cleaning_tasks t "
                + "join cabins c on c.id=t.cabin_id join properties p on p.id=c.property_id where t.id=?", event.taskId());
        if (rows.isEmpty()) return;
        String title = "Cabana este pregătită";
        String body = "Curățenia pentru " + rows.get(0).get("cabin_name") + " a fost încheiată. Cabana este gata de "
                + "următorii oaspeți.";
        notifications.insert((UUID) rows.get(0).get("owner_id"), "CABIN_CLEAN", title, body,
                "CLEANING_TASK", event.taskId(), event.taskId(), clock.instant());
    }

    //the notification title stays fixed because the incident title is free text from staff
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onIncidentReported(IncidentReportedEvent event) {
        var rows = jdbc.queryForList("select p.owner_id,c.name as cabin_name,i.title from incidents i "
                + "join cabins c on c.id=i.cabin_id join properties p on p.id=c.property_id where i.id=?",
                event.incidentId());
        if (rows.isEmpty()) return;
        String title = "Incident raportat de personal";
        String body = "Personalul a raportat un incident pentru " + rows.get(0).get("cabin_name") + ": \""
                + rows.get(0).get("title") + "\". Vezi detaliile în secțiunea Incidente.";
        notifications.insert((UUID) rows.get(0).get("owner_id"), "INCIDENT_REPORTED", title, body,
                "INCIDENT", event.incidentId(), event.incidentId(), clock.instant());
    }

    private Map<String, Object> reservationSummary(UUID reservationId) {
        var rows = jdbc.queryForList("select p.owner_id,c.name as cabin_name,r.guest_name,r.check_in_at "
                + "from reservations r join cabins c on c.id=r.cabin_id "
                + "join properties p on p.id=c.property_id where r.id=?", reservationId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
