package com.smartkey.pricing.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.pricing.domain.CabinPricingRepository;
import com.smartkey.pricing.domain.PriceCalculator;
import com.smartkey.pricing.domain.PriceQuote;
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
    private final PriceCalculator calculator = new PriceCalculator();
    private final ZoneId zone;

    public PricingQuoteService(CabinPricingRepository pricings, SeasonRepository seasons, CabinRepository cabins,
                               @Value("${smartkey.pricing.zone:Europe/Bucharest}") String zone) {
        this.pricings = pricings;
        this.seasons = seasons;
        this.cabins = cabins;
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
            return calculator.calculate(pricing.toPolicy(), rules, localDate(checkIn, propertyZone),
                    localDate(checkOut, propertyZone), guests);
        });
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
