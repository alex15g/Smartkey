package com.smartkey.owner;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.service.DeviceAlertEvent;
import com.smartkey.ical.IcalEventAlert;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationCreatedEvent;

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

    //unlock problems tell the owner what to do, never which code was used
    private String alertBody(DeviceAlertEvent event) {
        String where = "Dispozitivul " + event.deviceId() + ", slot "
                + (event.slotNumber() == null ? "necunoscut" : event.slotNumber());
        return switch (event.type()) {
            case COMMAND_FAILED, UNLOCK_UNCONFIRMED -> where + ": comanda trimisă cutiei (de exemplu o deblocare) "
                    + "nu a fost confirmată. Codul folosit de oaspete nu se reactivează automat, pentru că ușa "
                    + "s-ar fi putut deschide. Verifică împreună cu oaspetele dacă a primit cheia și, dacă nu, "
                    + "emite coduri noi din pagina rezervării.";
            case DEVICE_MESSAGE_REJECTED -> where + " a trimis un mesaj care nu a putut fi procesat. Mesajul a fost "
                    + "păstrat pentru investigare; verifică firmware-ul și conexiunea cutiei.";
            case KEY_STATE_CONFLICT -> where + " a raportat scoaterea cheii cu ușa închisă. Starea cheii nu a fost "
                    + "schimbată; verifică fizic cutia.";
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
        var rows = jdbc.queryForList("select p.owner_id,c.name as cabin_name,r.guest_name,r.check_in_at "
                        + "from reservations r join cabins c on c.id=r.cabin_id "
                        + "join properties p on p.id=c.property_id where r.id=?", event.reservationId());
        if (rows.isEmpty()) return;
        var reservation = rows.get(0);
        var now = clock.instant();
        UUID ownerId = (UUID) reservation.get("owner_id");
        String title = "Cerere nouă de rezervare";
        String body = "A sosit o cerere pentru " + reservation.get("cabin_name") + ", de la "
                + reservation.get("guest_name") + ", cu sosire " + reservation.get("check_in_at") + ".";
        notifications.insert(ownerId, "RESERVATION_REQUEST", title, body,
                "RESERVATION", event.reservationId(), event.reservationId(), now);
    }
}
