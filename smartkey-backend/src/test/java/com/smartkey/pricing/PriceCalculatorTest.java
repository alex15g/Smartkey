package com.smartkey.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.pricing.domain.CouponTerms;
import com.smartkey.pricing.domain.CouponType;
import com.smartkey.pricing.domain.ExtraMode;
import com.smartkey.pricing.domain.ExtraOption;
import com.smartkey.pricing.domain.PriceCalculator;
import com.smartkey.pricing.domain.PriceQuote;
import com.smartkey.pricing.domain.PricingContext;
import com.smartkey.pricing.domain.PricingPolicy;
import com.smartkey.pricing.domain.SeasonRule;
import com.smartkey.shared.error.BusinessRuleException;

class PriceCalculatorTest {

    private final PriceCalculator calculator = new PriceCalculator();

    //base 200, weekend 250, cleaning 100, 30 per extra guest above 2, 10% from 5 nights
    private final PricingPolicy policy = new PricingPolicy("RON", money("200"), money("250"), money("100"),
            money("30"), 2, 1, 5, money("10"));

    //winter season: 300, weekend 400, minimum 3 nights, end date not included
    private final SeasonRule winter = new SeasonRule(LocalDate.of(2026, 12, 20), LocalDate.of(2027, 1, 3),
            money("300"), money("400"), 3);

    @Test
    void weekdayStayUsesBasePriceAndAddsCleaning() {
        PriceQuote quote = calculate(List.of(), "2026-12-07", "2026-12-09", 2);

        assertThat(quote.nights()).isEqualTo(2);
        assertThat(quote.accommodation()).isEqualByComparingTo("400");
        assertThat(quote.total()).isEqualByComparingTo("500");
    }

    @Test
    void fridayAndSaturdayNightsUseWeekendPrice() {
        PriceQuote quote = calculate(List.of(), "2026-12-10", "2026-12-13", 2);

        assertThat(quote.accommodation()).isEqualByComparingTo("700");
        assertThat(quote.total()).isEqualByComparingTo("800");
    }

    @Test
    void zeroOrMissingWeekendPriceFallsBackToBasePrice() {
        PricingPolicy zero = new PricingPolicy("RON", money("200"), money("0"), money("100"),
                money("30"), 2, 1, 5, money("10"));
        PricingPolicy missing = new PricingPolicy("RON", money("200"), null, money("100"),
                money("30"), 2, 1, 5, money("10"));

        //thursday to sunday: the friday and saturday nights cost the base price, not zero
        for (PricingPolicy unset : List.of(zero, missing)) {
            PriceQuote quote = calculator.calculate(unset, List.of(), LocalDate.of(2026, 12, 10),
                    LocalDate.of(2026, 12, 13), 2);
            assertThat(quote.accommodation()).isEqualByComparingTo("600");
        }
    }

    @Test
    void seasonWithZeroWeekendPriceUsesTheSeasonBasePrice() {
        SeasonRule zeroWeekend = new SeasonRule(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31),
                money("300"), money("0"), 1);

        PriceQuote quote = calculate(List.of(zeroWeekend), "2026-12-10", "2026-12-13", 2);

        assertThat(quote.accommodation()).isEqualByComparingTo("900");
    }

    @Test
    void seasonOverridesBaseAndWeekendPrices() {
        PriceQuote quote = calculate(List.of(winter), "2026-12-25", "2026-12-28", 2);

        assertThat(quote.accommodation()).isEqualByComparingTo("1100");
        assertThat(quote.total()).isEqualByComparingTo("1200");
    }

    @Test
    void seasonEndDateIsNotIncluded() {
        SeasonRule shortSeason = new SeasonRule(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 8),
                money("300"), null, null);

        PriceQuote quote = calculate(List.of(shortSeason), "2026-12-07", "2026-12-09", 2);

        assertThat(quote.accommodation()).isEqualByComparingTo("500");
    }

    @Test
    void seasonMinimumNightsIsEnforcedFromTheCheckInDate() {
        assertThatThrownBy(() -> calculate(List.of(winter), "2026-12-25", "2026-12-27", 2))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("3 nights");
    }

    @Test
    void cabinMinimumNightsIsEnforced() {
        PricingPolicy twoNights = new PricingPolicy("RON", money("200"), null, money("0"), money("0"),
                2, 2, null, money("0"));

        assertThatThrownBy(() -> calculator.calculate(twoNights, List.of(),
                LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 8), 2))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void longStayGetsPercentDiscountOnAccommodation() {
        PriceQuote quote = calculate(List.of(), "2026-12-07", "2026-12-13", 2);

        assertThat(quote.accommodation()).isEqualByComparingTo("1300");
        assertThat(quote.longStayDiscount()).isEqualByComparingTo("130");
        assertThat(quote.total()).isEqualByComparingTo("1270");
    }

    @Test
    void extraGuestsArePaidPerNight() {
        PriceQuote quote = calculate(List.of(), "2026-12-07", "2026-12-09", 4);

        assertThat(quote.extraGuests()).isEqualByComparingTo("120");
        assertThat(quote.total()).isEqualByComparingTo("620");
    }

    @Test
    void emptyStayIsRejected() {
        assertThatThrownBy(() -> calculate(List.of(), "2026-12-07", "2026-12-07", 2))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void seasonWithEndBeforeStartIsRejected() {
        assertThatThrownBy(() -> new SeasonRule(LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 20),
                money("300"), null, null))
                .isInstanceOf(BusinessRuleException.class);
    }

    //policy with the new rules: last minute 15% within 3 days, gap stays up to 2 nights with 20%, minimum 3 nights
    private PricingPolicy rules(int minNights, String lastMinutePercent, String gapPercent) {
        return new PricingPolicy("RON", money("200"), money("250"), money("100"), money("30"), 2, minNights, 5,
                money("10"), 3, money(lastMinutePercent), 2, money(gapPercent));
    }

    private PriceQuote withContext(PricingPolicy rules, String today, boolean fillsGap, String checkIn,
                                   String checkOut) {
        return calculator.calculate(rules, List.of(), LocalDate.parse(checkIn), LocalDate.parse(checkOut), 2,
                new PricingContext(today == null ? null : LocalDate.parse(today), fillsGap));
    }

    @Test
    void lastMinuteDiscountAppliesFromTheLastDayBeforeCheckInBackToTheLimit() {
        PricingPolicy rules = rules(1, "15", "20");

        PriceQuote onTheDay = withContext(rules, "2026-12-07", false, "2026-12-07", "2026-12-09");
        PriceQuote atTheLimit = withContext(rules, "2026-12-04", false, "2026-12-07", "2026-12-09");

        assertThat(onTheDay.lastMinuteDiscount()).isEqualByComparingTo("60");
        assertThat(onTheDay.total()).isEqualByComparingTo("440");
        assertThat(atTheLimit.lastMinuteDiscount()).isEqualByComparingTo("60");
    }

    @Test
    void lastMinuteDiscountDoesNotApplyBeyondTheLimitInThePastOrWhenOff() {
        PricingPolicy rules = rules(1, "15", "20");

        PriceQuote tooEarly = withContext(rules, "2026-12-03", false, "2026-12-07", "2026-12-09");
        PriceQuote pastCheckIn = withContext(rules, "2026-12-08", false, "2026-12-07", "2026-12-09");
        PriceQuote noToday = withContext(rules, null, false, "2026-12-07", "2026-12-09");
        PricingPolicy off = new PricingPolicy("RON", money("200"), money("250"), money("100"), money("30"), 2, 1, 5,
                money("10"), null, money("15"), null, money("0"));
        PriceQuote ruleOff = withContext(off, "2026-12-07", false, "2026-12-07", "2026-12-09");

        assertThat(tooEarly.lastMinuteDiscount()).isEqualByComparingTo("0");
        assertThat(pastCheckIn.lastMinuteDiscount()).isEqualByComparingTo("0");
        assertThat(noToday.lastMinuteDiscount()).isEqualByComparingTo("0");
        assertThat(ruleOff.lastMinuteDiscount()).isEqualByComparingTo("0");
        assertThat(tooEarly.total()).isEqualByComparingTo("500");
    }

    @Test
    void gapStayWaivesMinimumNightsAndGetsTheGapDiscount() {
        PricingPolicy rules = rules(3, "0", "20");

        PriceQuote quote = withContext(rules, null, true, "2026-12-07", "2026-12-09");

        assertThat(quote.gapDiscount()).isEqualByComparingTo("80");
        assertThat(quote.total()).isEqualByComparingTo("420");
    }

    @Test
    void minimumNightsStillAppliesWhenTheStayDoesNotFillAGap() {
        assertThatThrownBy(() -> withContext(rules(3, "0", "20"), null, false, "2026-12-07", "2026-12-09"))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("3 nights");
    }

    @Test
    void stayLongerThanTheGapLimitKeepsMinimumNightsAndGetsNoGapDiscount() {
        PricingPolicy rules = rules(4, "0", "20");

        assertThatThrownBy(() -> withContext(rules, null, true, "2026-12-07", "2026-12-10"))
                .isInstanceOf(BusinessRuleException.class);
        PriceQuote fourNights = withContext(rules, null, true, "2026-12-07", "2026-12-11");
        assertThat(fourNights.gapDiscount()).isEqualByComparingTo("0");
    }

    @Test
    void gapRuleOffIgnoresTheGapFlag() {
        PricingPolicy off = new PricingPolicy("RON", money("200"), money("250"), money("100"), money("30"), 2, 3, 5,
                money("10"), null, money("0"), null, money("20"));

        assertThatThrownBy(() -> withContext(off, null, true, "2026-12-07", "2026-12-09"))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void onlyTheBestAutomaticDiscountApplies() {
        PricingPolicy rules = rules(1, "15", "20");

        //six nights cost 1300: long stay 130, last minute 195
        PriceQuote quote = withContext(rules, "2026-12-07", false, "2026-12-07", "2026-12-13");

        assertThat(quote.longStayDiscount()).isEqualByComparingTo("0");
        assertThat(quote.lastMinuteDiscount()).isEqualByComparingTo("195");
        assertThat(quote.total()).isEqualByComparingTo("1205");
    }

    @Test
    void gapDiscountWinsWhenItIsTheLargest() {
        PricingPolicy rules = rules(1, "15", "30");

        PriceQuote quote = withContext(rules, "2026-12-07", true, "2026-12-07", "2026-12-09");

        assertThat(quote.gapDiscount()).isEqualByComparingTo("120");
        assertThat(quote.lastMinuteDiscount()).isEqualByComparingTo("0");
        assertThat(quote.total()).isEqualByComparingTo("380");
    }

    @Test
    void equalDiscountsAreCountedOnlyOnceAndLongStayWins() {
        PricingPolicy rules = new PricingPolicy("RON", money("200"), money("250"), money("100"), money("30"), 2, 1, 5,
                money("10"), 3, money("10"), null, money("0"));

        PriceQuote quote = withContext(rules, "2026-12-07", false, "2026-12-07", "2026-12-13");

        assertThat(quote.longStayDiscount()).isEqualByComparingTo("130");
        assertThat(quote.lastMinuteDiscount()).isEqualByComparingTo("0");
        assertThat(quote.total()).isEqualByComparingTo("1270");
    }

    private PriceQuote withOffers(String checkIn, String checkOut, List<ExtraOption> extras, CouponTerms coupon) {
        return calculator.calculate(policy, List.of(), LocalDate.parse(checkIn), LocalDate.parse(checkOut), 2,
                new PricingContext(null, false, extras, coupon));
    }

    private static CouponTerms coupon(CouponType type, String value) {
        return new CouponTerms(UUID.randomUUID(), "SUMMER", type, money(value));
    }

    private static ExtraOption extra(String name, ExtraMode mode, String price) {
        return new ExtraOption(UUID.randomUUID(), name, mode, money(price));
    }

    @Test
    void percentCouponReducesTheAccommodation() {
        PriceQuote quote = withOffers("2026-12-07", "2026-12-09", List.of(), coupon(CouponType.PERCENT, "10"));

        assertThat(quote.couponDiscount()).isEqualByComparingTo("40");
        assertThat(quote.couponCode()).isEqualTo("SUMMER");
        assertThat(quote.total()).isEqualByComparingTo("460");
    }

    @Test
    void fixedCouponReducesTheAccommodationAndIsCappedAtIt() {
        PriceQuote small = withOffers("2026-12-07", "2026-12-09", List.of(), coupon(CouponType.FIXED, "50"));
        PriceQuote large = withOffers("2026-12-07", "2026-12-09", List.of(), coupon(CouponType.FIXED, "900"));

        assertThat(small.total()).isEqualByComparingTo("450");
        assertThat(large.couponDiscount()).isEqualByComparingTo("400");
        //only the cleaning fee is left, the total is never negative
        assertThat(large.total()).isEqualByComparingTo("100");
    }

    @Test
    void couponWorksOnWhatIsLeftAfterTheBestAutomaticDiscount() {
        //six nights cost 1300, the long stay discount is 130, so 1170 is left and 10% of it is 117
        PriceQuote quote = withOffers("2026-12-07", "2026-12-13", List.of(), coupon(CouponType.PERCENT, "10"));

        assertThat(quote.longStayDiscount()).isEqualByComparingTo("130");
        assertThat(quote.couponDiscount()).isEqualByComparingTo("117");
        assertThat(quote.total()).isEqualByComparingTo("1153");
    }

    @Test
    void extrasAreChargedPerStayOrPerNightAndAreNotDiscounted() {
        List<ExtraOption> extras = List.of(extra("sauna", ExtraMode.PER_STAY, "50"),
                extra("firewood", ExtraMode.PER_NIGHT, "20"));

        PriceQuote quote = withOffers("2026-12-07", "2026-12-09", extras, coupon(CouponType.PERCENT, "50"));

        assertThat(quote.extras()).extracting("units").containsExactly(1, 2);
        assertThat(quote.extras().get(0).lineTotal()).isEqualByComparingTo("50");
        assertThat(quote.extras().get(1).lineTotal()).isEqualByComparingTo("40");
        assertThat(quote.extrasTotal()).isEqualByComparingTo("90");
        //400 - 200 coupon + 100 cleaning + 90 extras
        assertThat(quote.total()).isEqualByComparingTo("390");
    }

    @Test
    void quoteWithoutOffersHasNoExtrasAndNoCoupon() {
        PriceQuote quote = calculate(List.of(), "2026-12-07", "2026-12-09", 2);

        assertThat(quote.extras()).isEmpty();
        assertThat(quote.extrasTotal()).isEqualByComparingTo("0");
        assertThat(quote.couponDiscount()).isEqualByComparingTo("0");
        assertThat(quote.couponId()).isNull();
    }

    private PriceQuote calculate(List<SeasonRule> seasons, String checkIn, String checkOut, int guests) {
        return calculator.calculate(policy, seasons, LocalDate.parse(checkIn), LocalDate.parse(checkOut), guests);
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }
}
