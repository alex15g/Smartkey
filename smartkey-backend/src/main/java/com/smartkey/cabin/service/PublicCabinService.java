package com.smartkey.cabin.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.domain.CabinPhotoRepository;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.calendar.AvailabilityPeriod;
import com.smartkey.calendar.CalendarBlockGateway;
import com.smartkey.pricing.service.PricingGateway;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyRepository;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class PublicCabinService {

    private final CabinRepository cabins;
    private final CabinPhotoRepository photos;
    private final PropertyRepository properties;
    private final CalendarBlockGateway availability;
    private final PricingGateway pricing;

    public PublicCabinService(CabinRepository cabins, CabinPhotoRepository photos, PropertyRepository properties,
                              CalendarBlockGateway availability, PricingGateway pricing) {
        this.pricing = pricing;
        this.cabins = cabins;
        this.photos = photos;
        this.properties = properties;
        this.availability = availability;
    }

    @Transactional(readOnly = true)
    public List<PublicCabinView> list(String slug) {
        requireProperty(slug);
        return cabins.findPublicByPropertySlug(slug).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public PublicCabinView get(String slug, UUID cabinId) {
        return view(publicCabin(slug, cabinId));
    }

    @Transactional(readOnly = true)
    public PublicAvailabilityView availability(String slug, UUID cabinId, LocalDate from, LocalDate to) {
        Cabin cabin = publicCabin(slug, cabinId);
        validateRange(from, to);
        ZoneId zone = ZoneId.of(cabin.getProperty().getTimezone());
        var fromInstant = from.atStartOfDay(zone).toInstant();
        var toInstant = to.atStartOfDay(zone).toInstant();
        List<PublicAvailabilityView.UnavailablePeriod> unavailable = availability
                .findUnavailablePeriods(cabinId, fromInstant, toInstant).stream()
                .map(period -> toPublicPeriod(period, zone))
                .toList();
        return new PublicAvailabilityView(cabinId, zone.getId(), from, to, unavailable);
    }

    @Transactional(readOnly = true)
    public List<PublicCabinView> search(String slug, LocalDate checkIn, LocalDate checkOut, int guests) {
        Property property = requireProperty(slug);
        validateRange(checkIn, checkOut);
        if (guests < 1) throw new BusinessRuleException("guest count must be positive");
        ZoneId zone = ZoneId.of(property.getTimezone());
        var arrival = checkIn.atTime(property.getCheckInTime()).atZone(zone).toInstant();
        var departure = checkOut.atTime(property.getCheckOutTime()).atZone(zone).toInstant();
        return availability.findAvailablePublicCabinIds(slug, arrival, departure, guests).stream()
                .map(id -> publicCabin(slug, id)).map(this::view).toList();
    }

    private PublicAvailabilityView.UnavailablePeriod toPublicPeriod(AvailabilityPeriod period, ZoneId zone) {
        return new PublicAvailabilityView.UnavailablePeriod(period.startAt().atZone(zone).toLocalDate(),
                period.endAt().atZone(zone).toLocalDate());
    }

    private Property requireProperty(String slug) {
        return properties.findBySlugAndPublicVisibleTrue(slug)
                .orElseThrow(() -> new NotFoundException("property not found"));
    }

    private Cabin publicCabin(String slug, UUID cabinId) {
        return cabins.findPublicByIdAndPropertySlug(cabinId, slug)
                .orElseThrow(() -> new NotFoundException("cabin not found"));
    }

    private PublicCabinView view(Cabin cabin) {
        Property property = cabin.getProperty();
        List<PublicCabinView.Photo> cabinPhotos = photos.findAllByCabinIdOrderBySortOrderAsc(cabin.getId()).stream()
                .map(photo -> new PublicCabinView.Photo(photo.getId(),
                        "/api/public/cabin-images/" + photo.getId(), photo.getSortOrder()))
                .toList();
        var starting = pricing.startingPrice(cabin.getId());
        return new PublicCabinView(cabin.getId(), property.getSlug(), property.getName(), property.getLocation(),
                cabin.getName(), cabin.getDescription(), cabin.getCapacity(), cabin.getFacilities(),
                cabin.getHouseRules(), property.getTimezone(), property.getCurrency(), property.getCheckInTime(),
                property.getCheckOutTime(), cabinPhotos, cabin.isInstantBooking(),
                starting.map(PricingGateway.StartingPrice::nightPrice).orElse(null),
                starting.map(PricingGateway.StartingPrice::currency).orElse(null));
    }

    private void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || !to.isAfter(from) || to.isAfter(from.plusYears(1))) {
            throw new BusinessRuleException("date range must be valid and no longer than one year");
        }
    }
}
