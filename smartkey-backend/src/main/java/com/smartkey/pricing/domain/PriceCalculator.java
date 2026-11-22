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
        return calculate(policy, seasons, checkIn, checkOut, guests, PricingContext.NONE);
    }

    public PriceQuote calculate(PricingPolicy policy, List<SeasonRule> seasons,
                                LocalDate checkIn, LocalDate checkOut, int guests, PricingContext context) {
        int nights = (int) ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights < 1) {
            throw new BusinessRuleException("stay must cover at least one night");
        }
        if (guests < 1) {
            throw new BusinessRuleException("at least one guest is required");
        }
        boolean gap = isGapStay(policy, context, nights);
        if (!gap) {
            requireMinNights(policy, findSeason(seasons, checkIn), nights);
        }

        List<NightPrice> nightly = new ArrayList<>();
        for (LocalDate night = checkIn; night.isBefore(checkOut); night = night.plusDays(1)) {
            nightly.add(new NightPrice(night, nightPrice(policy, findSeason(seasons, night), night)));
        }

        BigDecimal accommodation = nightly.stream()
                .map(NightPrice::price)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        //only the best automatic discount applies, on a tie the first one in this order wins
        BigDecimal longStay = longStayDiscount(policy, accommodation, nights);
        BigDecimal lastMinute = lastMinuteDiscount(policy, context, accommodation, checkIn);
        BigDecimal gapDiscount = gap ? percentOf(accommodation, policy.gapDiscountPercent()) : money(BigDecimal.ZERO);
        BigDecimal best = longStay.max(lastMinute).max(gapDiscount);
        if (longStay.compareTo(best) != 0) {
            longStay = money(BigDecimal.ZERO);
        }
        if (lastMinute.compareTo(best) != 0 || longStay.signum() > 0) {
            lastMinute = money(BigDecimal.ZERO);
        }
        if (gapDiscount.compareTo(best) != 0 || longStay.signum() > 0 || lastMinute.signum() > 0) {
            gapDiscount = money(BigDecimal.ZERO);
        }
        //the coupon only reduces the accommodation that is left after the automatic discount
        BigDecimal afterDiscount = accommodation.subtract(best);
        BigDecimal couponDiscount = couponDiscount(context.coupon(), afterDiscount);
        BigDecimal extraGuests = extraGuestsCost(policy, guests, nights);
        BigDecimal cleaning = money(policy.cleaningFee());
        List<ExtraLine> extraLines = context.extras().stream().map(extra -> extraLine(extra, nights)).toList();
        BigDecimal extrasTotal = extraLines.stream().map(ExtraLine::lineTotal)
                .reduce(money(BigDecimal.ZERO), BigDecimal::add);
        BigDecimal total = afterDiscount.subtract(couponDiscount).add(extraGuests).add(cleaning).add(extrasTotal);

        CouponTerms coupon = context.coupon();
        return new PriceQuote(policy.currency(), nights, nightly, money(accommodation), longStay, lastMinute,
                gapDiscount, couponDiscount, extraGuests, cleaning, extraLines, extrasTotal,
                coupon == null ? null : coupon.id(), coupon == null ? null : coupon.code(), money(total));
    }

    //a fixed coupon never takes more than the accommodation that is left
    private BigDecimal couponDiscount(CouponTerms coupon, BigDecimal accommodation) {
        if (coupon == null) {
            return money(BigDecimal.ZERO);
        }
        BigDecimal discount = coupon.type() == CouponType.PERCENT
                ? percentOf(accommodation, coupon.value())
                : money(coupon.value());
        return discount.min(accommodation).max(money(BigDecimal.ZERO));
    }

    private ExtraLine extraLine(ExtraOption extra, int nights) {
        int units = extra.mode() == ExtraMode.PER_NIGHT ? nights : 1;
        BigDecimal unitPrice = money(extra.price());
        return new ExtraLine(extra.id(), extra.name(), extra.mode(), unitPrice, units,
                money(unitPrice.multiply(BigDecimal.valueOf(units))));
    }

    //a stay that fills a short gap between two others, the gap rule must be configured
    private boolean isGapStay(PricingPolicy policy, PricingContext context, int nights) {
        return context.fillsGap() && policy.gapMaxNights() != null && nights <= policy.gapMaxNights();
    }

    //the discount applies from the check-in date back to lastMinuteDays days before it, both days included
    private BigDecimal lastMinuteDiscount(PricingPolicy policy, PricingContext context, BigDecimal accommodation,
                                          LocalDate checkIn) {
        if (policy.lastMinuteDays() == null || context.today() == null) {
            return money(BigDecimal.ZERO);
        }
        long daysUntil = ChronoUnit.DAYS.between(context.today(), checkIn);
        boolean applies = daysUntil >= 0 && daysUntil <= policy.lastMinuteDays();
        return applies ? percentOf(accommodation, policy.lastMinuteDiscountPercent()) : money(BigDecimal.ZERO);
    }

    private BigDecimal percentOf(BigDecimal amount, BigDecimal percent) {
        return amount.multiply(percent).divide(HUNDRED, MONEY_SCALE, RoundingMode.HALF_UP);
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
        //a missing or zero weekend price means not set, the regular price applies
        boolean useWeekend = isWeekendNight(night) && weekend != null && weekend.signum() > 0;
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
