package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.smartkey.shared.error.BusinessRuleException;

//pure pricing logic, no spring and no database
public class PriceCalculator {

    private static final int MONEY_SCALE = 2;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public PriceQuote calculate(PricingPolicy policy, List<SeasonRule> seasons,
                                LocalDate checkIn, LocalDate checkOut, int guests) {
        int nights = (int) ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights < 1) {
            throw new BusinessRuleException("stay must cover at least one night");
        }
        if (guests < 1) {
            throw new BusinessRuleException("at least one guest is required");
        }
        requireMinNights(policy, findSeason(seasons, checkIn), nights);

        List<NightPrice> nightly = new ArrayList<>();
        for (LocalDate night = checkIn; night.isBefore(checkOut); night = night.plusDays(1)) {
            nightly.add(new NightPrice(night, nightPrice(policy, findSeason(seasons, night), night)));
        }

        BigDecimal accommodation = nightly.stream()
                .map(NightPrice::price)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal discount = longStayDiscount(policy, accommodation, nights);
        BigDecimal extraGuests = extraGuestsCost(policy, guests, nights);
        BigDecimal cleaning = money(policy.cleaningFee());
        BigDecimal total = accommodation.subtract(discount).add(extraGuests).add(cleaning);

        return new PriceQuote(policy.currency(), nights, nightly, money(accommodation), discount,
                extraGuests, cleaning, money(total));
    }

    private void requireMinNights(PricingPolicy policy, Optional<SeasonRule> season, int nights) {
        int seasonMin = season.map(SeasonRule::minNights).orElse(0);
        int required = Math.max(policy.minNights(), seasonMin);
        if (nights < required) {
            throw new BusinessRuleException("minimum stay is " + required + " nights");
        }
    }

    private BigDecimal nightPrice(PricingPolicy policy, Optional<SeasonRule> season, LocalDate night) {
        BigDecimal regular = policy.baseNightPrice();
        BigDecimal weekend = policy.weekendNightPrice();
        if (season.isPresent()) {
            regular = season.get().nightPrice();
            weekend = season.get().weekendNightPrice();
        }
        boolean useWeekend = isWeekendNight(night) && weekend != null;
        return money(useWeekend ? weekend : regular);
    }

    private BigDecimal longStayDiscount(PricingPolicy policy, BigDecimal accommodation, int nights) {
        boolean applies = policy.longStayNights() != null && nights >= policy.longStayNights();
        if (!applies) {
            return money(BigDecimal.ZERO);
        }
        return accommodation.multiply(policy.longStayDiscountPercent())
                .divide(HUNDRED, MONEY_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal extraGuestsCost(PricingPolicy policy, int guests, int nights) {
        int extra = Math.max(0, guests - policy.includedGuests());
        return money(policy.extraGuestFee().multiply(BigDecimal.valueOf((long) extra * nights)));
    }

    private Optional<SeasonRule> findSeason(List<SeasonRule> seasons, LocalDate night) {
        return seasons.stream().filter(season -> season.covers(night)).findFirst();
    }

    private boolean isWeekendNight(LocalDate night) {
        DayOfWeek day = night.getDayOfWeek();
        return day == DayOfWeek.FRIDAY || day == DayOfWeek.SATURDAY;
    }

    private BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }
}
