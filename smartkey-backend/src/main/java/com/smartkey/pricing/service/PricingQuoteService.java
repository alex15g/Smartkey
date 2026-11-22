package com.smartkey.pricing.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.calendar.AvailabilityPeriod;
import com.smartkey.calendar.CalendarBlockGateway;
import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.pricing.domain.CabinExtra;
import com.smartkey.pricing.domain.CabinExtraRepository;
import com.smartkey.pricing.domain.CabinPricingRepository;
import com.smartkey.pricing.domain.Coupon;
import com.smartkey.pricing.domain.CouponRepository;
import com.smartkey.pricing.domain.CouponTerms;
import com.smartkey.pricing.domain.ExtraOption;
import com.smartkey.pricing.domain.PriceCalculator;
import com.smartkey.pricing.domain.PriceQuote;
import com.smartkey.pricing.domain.PricingContext;
import com.smartkey.pricing.domain.PricingPolicy;
import com.smartkey.pricing.domain.ReservationExtra;
import com.smartkey.pricing.domain.ReservationExtraRepository;
import com.smartkey.pricing.domain.Season;
import com.smartkey.pricing.domain.SeasonRepository;
import com.smartkey.pricing.domain.SeasonRule;
import com.smartkey.property.domain.Property;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class PricingQuoteService implements PricingGateway {

    public static final String COUPON_REFUSED = "the coupon is not valid";

    private final CabinPricingRepository pricings;
    private final SeasonRepository seasons;
    private final CabinRepository cabins;
    private final CalendarBlockGateway calendar;
    private final CabinExtraRepository extras;
    private final CouponRepository coupons;
    private final ReservationExtraRepository reservationExtras;
    private final Clock clock;
    private final PriceCalculator calculator = new PriceCalculator();
    private final ZoneId zone;

    public PricingQuoteService(CabinPricingRepository pricings, SeasonRepository seasons, CabinRepository cabins,
                               CalendarBlockGateway calendar, CabinExtraRepository extras, CouponRepository coupons,
                               ReservationExtraRepository reservationExtras, Clock clock,
                               @Value("${smartkey.pricing.zone:Europe/Bucharest}") String zone) {
        this.pricings = pricings;
        this.seasons = seasons;
        this.cabins = cabins;
        this.calendar = calendar;
        this.extras = extras;
        this.coupons = coupons;
        this.reservationExtras = reservationExtras;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PriceQuote> quote(UUID cabinId, Instant checkIn, Instant checkOut, int guests) {
        return quote(cabinId, checkIn, checkOut, guests, List.of(), null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PriceQuote> quote(UUID cabinId, Instant checkIn, Instant checkOut, int guests,
                                      List<UUID> extraIds, String couponCode) {
        return pricings.findById(cabinId).map(pricing -> {
            List<SeasonRule> rules = seasons.findByCabinIdOrderByStartDateAsc(cabinId).stream()
                    .map(Season::toRule)
                    .toList();
            Property property = cabins.findById(cabinId).map(Cabin::getProperty).orElse(null);
            ZoneId propertyZone = property == null ? zone : ZoneId.of(property.getTimezone());
            LocalDate today = clock.instant().atZone(propertyZone).toLocalDate();
            PricingPolicy policy = pricing.toPolicy();
            PricingContext context = new PricingContext(today,
                    fillsGap(policy, cabinId, checkIn, checkOut, propertyZone),
                    selectedExtras(property, cabinId, extraIds), selectedCoupon(property, cabinId, couponCode, today));
            return calculator.calculate(policy, rules, localDate(checkIn, propertyZone),
                    localDate(checkOut, propertyZone), guests, context);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StartingPrice> startingPrice(UUID cabinId) {
        return pricings.findById(cabinId).flatMap(pricing -> {
            ZoneId propertyZone = cabins.findById(cabinId).map(Cabin::getProperty)
                    .map(property -> ZoneId.of(property.getTimezone())).orElse(zone);
            LocalDate today = clock.instant().atZone(propertyZone).toLocalDate();
            List<BigDecimal> prices = new ArrayList<>();
            addPositive(prices, pricing.toPolicy().baseNightPrice());
            addPositive(prices, pricing.toPolicy().weekendNightPrice());
            for (Season season : seasons.findByCabinIdOrderByStartDateAsc(cabinId)) {
                SeasonRule rule = season.toRule();
                if (rule.endDate().isBefore(today)) continue;
                addPositive(prices, rule.nightPrice());
                addPositive(prices, rule.weekendNightPrice());
            }
            //no real price configured yet: show no starting price
            if (prices.isEmpty()) return Optional.empty();
            return Optional.of(new StartingPrice(Collections.min(prices), pricing.toPolicy().currency()));
        });
    }

    //a zero or missing price means not set, it must not become the lowest price
    private static void addPositive(List<BigDecimal> prices, BigDecimal price) {
        if (price != null && price.signum() > 0) prices.add(price);
    }

    @Transactional(readOnly = true)
    public PriceQuote quoteRequired(UUID cabinId, Instant checkIn, Instant checkOut, int guests) {
        return quoteRequired(cabinId, checkIn, checkOut, guests, List.of(), null);
    }

    @Transactional(readOnly = true)
    public PriceQuote quoteRequired(UUID cabinId, Instant checkIn, Instant checkOut, int guests,
                                    List<UUID> extraIds, String couponCode) {
        return quote(cabinId, checkIn, checkOut, guests, extraIds, couponCode)
                .orElseThrow(() -> new NotFoundException("pricing is not configured for cabin: " + cabinId));
    }

    @Override
    @Transactional
    public void redeemCoupon(UUID couponId, UUID cabinId) {
        ZoneId propertyZone = cabins.findById(cabinId)
                .map(cabin -> cabin.getProperty() == null ? zone : ZoneId.of(cabin.getProperty().getTimezone()))
                .orElse(zone);
        LocalDate today = clock.instant().atZone(propertyZone).toLocalDate();
        if (coupons.redeem(couponId, today) != 1) {
            throw new BusinessRuleException(COUPON_REFUSED);
        }
    }

    @Override
    @Transactional
    public void recordExtras(UUID reservationId, PriceQuote quote) {
        quote.extras().forEach(line -> reservationExtras.save(new ReservationExtra(reservationId, line)));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasExtras(UUID reservationId) {
        return reservationExtras.existsByReservationId(reservationId);
    }

    //codes are stored in capital letters without spaces around them
    public static String normalizeCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    //an extra of another property or cabin, or one that is switched off, is refused like a missing one
    private List<ExtraOption> selectedExtras(Property property, UUID cabinId, List<UUID> extraIds) {
        Set<UUID> ids = extraIds == null ? Set.of() : new LinkedHashSet<>(extraIds);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<CabinExtra> found = property == null ? List.of()
                : extras.findAvailableByIds(ids, property.getId(), cabinId);
        if (found.size() != ids.size()) {
            throw new BusinessRuleException("a selected extra is not available");
        }
        return found.stream().map(CabinExtra::toOption).toList();
    }

    //every reason to refuse a code gives the same message, so codes cannot be guessed one by one
    private CouponTerms selectedCoupon(Property property, UUID cabinId, String couponCode, LocalDate today) {
        String code = normalizeCode(couponCode);
        if (code == null) {
            return null;
        }
        Coupon coupon = property == null ? null
                : coupons.findByPropertyIdAndCode(property.getId(), code).orElse(null);
        boolean forThisCabin = coupon != null && (coupon.getCabinId() == null || coupon.getCabinId().equals(cabinId));
        if (!forThisCabin || !coupon.isUsableOn(today)) {
            throw new BusinessRuleException(COUPON_REFUSED);
        }
        return coupon.toTerms();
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

    private LocalDate localDate(Instant instant, ZoneId propertyZone) {
        return instant.atZone(propertyZone).toLocalDate();
    }
}
