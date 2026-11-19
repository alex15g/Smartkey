package com.smartkey.owner;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

//alerts the owner once per reservation when the guest has no delivered codes shortly before arrival
@Service
public class OwnerAccessWatchdog {

    static final String CATEGORY = "ACCESS_CODES_MISSING";

    private final OwnerNotificationRepository notifications;
    private final OwnerNotificationProperties properties;

    public OwnerAccessWatchdog(OwnerNotificationRepository notifications, OwnerNotificationProperties properties) {
        this.notifications = notifications;
        this.properties = properties;
    }

    @Transactional
    public int notifyMissingAccessCodes(Instant now) {
        var candidates = notifications.findStaysWithoutDeliveredCodes(now, now.plus(properties.missingCodesLead()),
                now.minus(properties.missingCodesGrace()));
        for (var stay : candidates) {
            String title = "Oaspetele nu a primit codurile de acces";
            String body = "Rezervarea pentru " + stay.cabinName() + " (" + stay.guestName() + ") începe în curând, "
                    + "dar mesajul cu codurile de acces nu a fost livrat. Verifică mesajele rezervării și, dacă este "
                    + "nevoie, emite coduri noi din pagina rezervării și trimite-le oaspetelui.";
            notifications.insert(stay.ownerId(), CATEGORY, title, body, "RESERVATION", stay.reservationId(),
                    stay.reservationId(), now);
        }
        return candidates.size();
    }
}
