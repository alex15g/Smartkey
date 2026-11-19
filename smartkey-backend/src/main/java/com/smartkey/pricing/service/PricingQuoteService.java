package com.smartkey.pricing.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.calendar.AvailabilityPeriod;
import com.smartkey.calendar.CalendarBlockGateway;
import com.smartkey.pricing.domain.CabinPricingRepository;
import com.smartkey.pricing.domain.PriceCalculator;
import com.smartkey.pricing.domain.PriceQuote;
import com.smartkey.pricing.domain.PricingContext;
import com.smartkey.pricing.domain.PricingPolicy;
import com.smartkey.pricing.domain.Season;
import com.smartkey.pricing.domain.SeasonRepository;
import com.smartkey.pricing.domain.SeasonRule;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.shared.error.NotFoundException;

@Service
public class PricingQuoteService implements PricingGateway {

    private final CabinPricingRepository pricings;
    private final SeasonRepository seasons;
    private final CabinRepository cabins;
    private final CalendarBlockGateway calendar;
    private final Clock clock;
    private final PriceCalculator calculator = new PriceCalculator();
    private final ZoneId zone;

    public PricingQuoteService(CabinPricingRepository pricings, SeasonRepository seasons, CabinRepository cabins,
                               CalendarBlockGateway calendar, Clock clock,
                               @Value("${smartkey.pricing.zone:Europe/Bucharest}") String zone) {
        this.pricings = pricings;
        this.seasons = seasons;
        this.cabins = cabins;
        this.calendar = calendar;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PriceQuote> quote(UUID cabinId, Instant checkIn, Instant checkOut, int guests) {
        return pricings.findById(cabinId).map(pricing -> {
            List<SeasonRule> rules = seasons.findByCabinIdOrderByStartDateAsc(cabinId).stream()
                    .map(Season::toRule)
                    .toList();
            ZoneId propertyZone = cabins.findById(cabinId).map(cabin -> cabin.getProperty() == null
                    ? zone : ZoneId.of(cabin.getProperty().getTimezone())).orElse(zone);
            PricingPolicy policy = pricing.toPolicy();
            PricingContext context = new PricingContext(clock.instant().atZone(propertyZone).toLocalDate(),
                    fillsGap(policy, cabinId, checkIn, checkOut, propertyZone));
            return calculator.calculate(policy, rules, localDate(checkIn, propertyZone),
                    localDate(checkOut, propertyZone), guests, context);
        });
    }

    //both neighbours must end on the check-in date and start on the check-out date, without overlapping the stay
    private boolean fillsGap(PricingPolicy policy, UUID cabinId, Instant checkIn, Instant checkOut,
                             ZoneId propertyZone) {
        if (policy.gapMaxNights() == null || !checkIn.isBefore(checkOut)) {
            return false;
        }
        LocalDate inDate = localDate(checkIn, propertyZone);
        LocalDate outDate = localDate(checkOut, propertyZone);
        List<AvailabilityPeriod> nearby = calendar.findUnavailablePeriods(cabinId,
                checkIn.minus(1, ChronoUnit.DAYS), checkOut.plus(1, ChronoUnit.DAYS));
        boolean before = nearby.stream().anyMatch(period -> !period.endAt().isAfter(checkIn)
                && localDate(period.endAt(), propertyZone).equals(inDate));
        boolean after = nearby.stream().anyMatch(period -> !period.startAt().isBefore(checkOut)
                && localDate(period.startAt(), propertyZone).equals(outDate));
        return before && after;
    }

    @Transactional(readOnly = true)
    public PriceQuote quoteRequired(UUID cabinId, Instant checkIn, Instant checkOut, int guests) {
        return quote(cabinId, checkIn, checkOut, guests)
                .orElseThrow(() -> new NotFoundException("pricing is not configured for cabin: " + cabinId));
    }

    private LocalDate localDate(Instant instant, ZoneId propertyZone) {
        return instant.atZone(propertyZone).toLocalDate();
    }
}
