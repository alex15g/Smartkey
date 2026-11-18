package com.smartkey.demo;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.smartkey.auth.domain.User;
import com.smartkey.auth.domain.UserRepository;
import com.smartkey.auth.domain.UserRole;
import com.smartkey.cabin.service.CabinPhotoService;
import com.smartkey.cabin.service.CabinService;
import com.smartkey.pricing.domain.PricingPolicy;
import com.smartkey.pricing.service.PricingConfigService;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyRepository;
import com.smartkey.property.service.PropertyProfileService;
import com.smartkey.property.web.UpdateOwnerPropertyProfileRequest;
import com.smartkey.reservation.domain.OfflinePaymentMethod;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.reservation.domain.ReservationSource;
import com.smartkey.reservation.domain.StayPeriod;

@Component
@Profile("demo")
@ConditionalOnProperty(prefix = "smartkey.demo", name = "enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final String DEMO_EMAIL = "demo@smartkey.local";
    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");
    private static final List<String> PHOTOS = List.of("cabin-exterior.jpg", "cabin-living-room.jpg",
            "cabin-bedroom.jpg", "cabin-kitchen.jpg", "cabin-bathroom.jpg", "cabin-terrace.jpg",
            "cabin-mountain-view.jpg");

    private final UserRepository users;
    private final PropertyRepository properties;
    private final CabinService cabins;
    private final PropertyProfileService profiles;
    private final PricingConfigService pricing;
    private final CabinPhotoService photos;
    private final ReservationRepository reservations;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final String demoPassword;

    public DemoDataSeeder(UserRepository users, PropertyRepository properties, CabinService cabins,
                          PropertyProfileService profiles, PricingConfigService pricing, CabinPhotoService photos,
                          ReservationRepository reservations, PasswordEncoder passwordEncoder, Clock clock,
                          @Value("${smartkey.demo.password:}") String demoPassword) {
        this.users = users;
        this.properties = properties;
        this.cabins = cabins;
        this.profiles = profiles;
        this.pricing = pricing;
        this.photos = photos;
        this.reservations = reservations;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.demoPassword = demoPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (demoPassword.length() < 12) {
            throw new IllegalStateException("SMARTKEY_DEMO_PASSWORD must contain at least 12 characters");
        }
        if (users.existsByEmail(DEMO_EMAIL)) return;

        Instant now = clock.instant();
        User owner = users.save(new User(DEMO_EMAIL, passwordEncoder.encode(demoPassword), UserRole.OWNER, now, true));
        Property property = properties.save(new Property(owner, "Cabana Molid - Apuseni", now));
        profiles.update(owner.getId(), new UpdateOwnerPropertyProfileRequest("cabana-molid-apuseni",
                "Cabana Molid - Apuseni", "O cabană luminoasă la marginea pădurii, cu vedere spre Munții Apuseni.",
                "Munții Apuseni, România", "demo@smartkey.local", null, true, LocalTime.of(15, 0),
                LocalTime.of(11, 0), ZONE.getId(), "RON", "demo-v1",
                "Rezervarea este confirmată după acceptarea gazdei. Respectați regulile proprietății.",
                "demo-cancel-v1", "Anulare gratuită cu cel puțin 48 de ore înainte de sosire.", true, 48,
                List.of(new UpdateOwnerPropertyProfileRequest.PaymentMethodSetting("CASH", true,
                                "Plata se face la proprietate."),
                        new UpdateOwnerPropertyProfileRequest.PaymentMethodSetting("BANK_TRANSFER", true,
                                "Detaliile de plată se stabilesc direct cu gazda."),
                        new UpdateOwnerPropertyProfileRequest.PaymentMethodSetting("REVOLUT", true,
                                "Plata prin Revolut se confirmă direct cu gazda."))));

        var cabin = cabins.createForOwner(owner.getId(), "Cabana Premium",
                "Cabana cu două dormitoare, living cu șemineu și terasă privată.", 6,
                "Fără fumat în interior. Liniște după ora 22:00.",
                List.of("șemineu", "terasă", "bucătărie utilată", "parcare"), true);
        pricing.save(cabin.getId(), owner.getId(), new PricingPolicy("RON", new BigDecimal("520.00"),
                new BigDecimal("590.00"), new BigDecimal("120.00"), new BigDecimal("60.00"), 4, 2, 5,
                new BigDecimal("8.00")));
        for (String photo : PHOTOS) photos.upload(owner.getId(), cabin.getId(), photoFile(photo));

        createReservation(cabin.getId(), "Ana Demo", "ana@example.test", 2,
                LocalDate.now(ZONE).minusDays(45), LocalDate.now(ZONE).minusDays(42), ReservationSource.MANUAL, true);
        createReservation(cabin.getId(), "Mara Exemplu", "mara@example.test", 4,
                LocalDate.now(ZONE).plusDays(10), LocalDate.now(ZONE).plusDays(13), ReservationSource.AIRBNB_ICAL, false);
        createReservation(cabin.getId(), "Alex Oaspete", "alex@example.test", 3,
                LocalDate.now(ZONE).plusDays(20), LocalDate.now(ZONE).plusDays(23), ReservationSource.DIRECT, false);
    }

    private void createReservation(UUID cabinId, String guest, String email, int guestCount, LocalDate checkIn,
                                   LocalDate checkOut, ReservationSource source, boolean checkedOut) {
        Instant arrival = checkIn.atTime(15, 0).atZone(ZONE).toInstant();
        Instant departure = checkOut.atTime(11, 0).atZone(ZONE).toInstant();
        Reservation reservation = Reservation.create(cabinId, guest, email, guestCount,
                new StayPeriod(arrival, departure), source, clock.instant());
        long nights = java.time.temporal.ChronoUnit.DAYS.between(checkIn, checkOut);
        reservation.applyPrice(BigDecimal.valueOf(nights).multiply(new BigDecimal("520.00")), "RON");
        if (checkedOut) {
            reservation.markCheckedIn();
            reservation.markCheckedOut();
        }
        reservations.save(reservation);
    }

    private MultipartFile photoFile(String name) {
        try {
            byte[] content = new ClassPathResource("demo-images/" + name).getContentAsByteArray();
            return new DemoMultipartFile(name, content);
        } catch (IOException exception) {
            throw new IllegalStateException("a demo image could not be loaded");
        }
    }

    private record DemoMultipartFile(String filename, byte[] content) implements MultipartFile {
        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return filename; }
        @Override public String getContentType() { return "image/jpeg"; }
        @Override public boolean isEmpty() { return content.length == 0; }
        @Override public long getSize() { return content.length; }
        @Override public byte[] getBytes() { return content.clone(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(content); }
        @Override public void transferTo(File destination) throws IOException { java.nio.file.Files.write(destination.toPath(), content); }
    }
}
