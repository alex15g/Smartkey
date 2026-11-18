package com.smartkey.owner;

import java.time.Clock;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.EventType;
import com.smartkey.device.service.DeviceAlertEvent;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationCreatedEvent;

@Service
public class OwnerNotificationService {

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
        String body = "Dispozitivul " + event.deviceId() + ", slot "
                + (event.slotNumber() == null ? "necunoscut" : event.slotNumber())
                + " a raportat evenimentul " + event.type() + ". Verifică starea cutiei în portal.";
        notifications.insert(event.ownerId(), "DEVICE_" + event.type(), title, body,
                "KEY_BOX", event.keyBoxId(), event.eventId(), clock.instant());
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
