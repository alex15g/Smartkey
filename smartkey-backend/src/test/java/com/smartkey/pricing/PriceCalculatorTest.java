package com.smartkey.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.smartkey.pricing.domain.PriceCalculator;
import com.smartkey.pricing.domain.PriceQuote;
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

    private PriceQuote calculate(List<SeasonRule> seasons, String checkIn, String checkOut, int guests) {
        return calculator.calculate(policy, seasons, LocalDate.parse(checkIn), LocalDate.parse(checkOut), guests);
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }
}
