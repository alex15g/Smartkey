package com.smartkey.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

//fn-16b (a15, b23): promo codes checked in the quote and counted atomically in the booking
class Fn16bCouponIntegrationTest extends Fn16bSupport {

    private static final String REFUSED = "the coupon is not valid";

    private static String day(int offset) {
        return LocalDate.now(ZONE).plusDays(offset).toString();
    }

    @Test
    void percentCouponIsAppliedInTheQuoteWhateverTheCaseOrSpaces() throws Exception {
        Fixture fixture = fixture();
        createCoupon(fixture.token(), "SUMMER10", "PERCENT", "10", "null", null, null, null);

        quote(fixture, 30, 32, null, " summer10 ").andExpect(status().isOk())
                .andExpect(jsonPath("$.couponCode").value("SUMMER10"))
                .andExpect(jsonPath("$.couponDiscount").value(40.0))
                .andExpect(jsonPath("$.total").value(460.0));
    }

    @Test
    void fixedCouponIsCappedAtTheAccommodation() throws Exception {
        Fixture fixture = fixture();
        createCoupon(fixture.token(), "TAKE50", "FIXED", "50", "null", null, null, null);
        createCoupon(fixture.token(), "BIGONE", "FIXED", "900", "null", null, null, null);

        quote(fixture, 30, 32, null, "TAKE50").andExpect(jsonPath("$.couponDiscount").value(50.0))
                .andExpect(jsonPath("$.total").value(450.0));
        quote(fixture, 30, 32, null, "BIGONE").andExpect(jsonPath("$.couponDiscount").value(400.0))
                .andExpect(jsonPath("$.total").value(100.0));
    }

    @Test
    void everyReasonToRefuseACodeGivesTheSameAnswer() throws Exception {
        Fixture fixture = fixture();
        Fixture secondCabin = secondCabin(fixture);
        createCoupon(fixture.token(), "EXPIRED", "PERCENT", "10", "null", day(-10), day(-1), null);
        createCoupon(fixture.token(), "LATER", "PERCENT", "10", "null", day(1), day(30), null);
        String off = createCoupon(fixture.token(), "SWITCHEDOFF", "PERCENT", "10", "null", null, null, null);
        send(put("/api/coupons/" + off), fixture.token(),
                couponJson("SWITCHEDOFF", "PERCENT", "10", "null", null, null, null, false)).andExpect(status().isOk());
        createCoupon(fixture.token(), "SECONDCABIN", "PERCENT", "10", "null", null, null, secondCabin.cabinId());
        Fixture other = fixture();
        createCoupon(other.token(), "FOREIGN", "PERCENT", "10", "null", null, null, null);

        for (String code : List.of("NOSUCHCODE", "EXPIRED", "LATER", "SWITCHEDOFF", "SECONDCABIN", "FOREIGN")) {
            quote(fixture, 30, 32, null, code).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value(REFUSED));
        }
        //the same code of the cabin it belongs to still works
        quote(secondCabin, 30, 32, null, "SECONDCABIN").andExpect(status().isOk());
    }

    @Test
    void bookingCountsTheUseAndCopiesTheCouponToTheReservation() throws Exception {
        Fixture fixture = fixture();
        String couponId = createCoupon(fixture.token(), "SUMMER10", "PERCENT", "10", "5", null, null, null);

        MvcResult created = book(fixture, "coupon@example.test", 40, 42, null, "summer10", null)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalPrice").value(460.0))
                .andExpect(jsonPath("$.couponCode").value("SUMMER10"))
                .andExpect(jsonPath("$.couponDiscount").value(40.0)).andReturn();

        assertThat(count("select used_count from coupons where id = ?::uuid", couponId)).isEqualTo(1);
        UUID reservationId = UUID.fromString(readField(created, "id"));
        assertThat(jdbc.queryForObject("select coupon_code from reservations where id = ?", String.class,
                reservationId)).isEqualTo("SUMMER10");

        //a later change of the coupon does not touch the booking
        send(put("/api/coupons/" + couponId), fixture.token(),
                couponJson("SUMMER10", "PERCENT", "50", "5", null, null, null, true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.usedCount").value(1));
        assertThat(jdbc.queryForObject("select coupon_discount from reservations where id = ?", BigDecimal.class,
                reservationId)).isEqualByComparingTo("40");
    }

    @Test
    void lastUseGoesToTheFirstBookingAndTheNextIsRefused() throws Exception {
        Fixture fixture = fixture();
        String couponId = createCoupon(fixture.token(), "ONLYONE", "FIXED", "30", "1", null, null, null);

        book(fixture, "first@example.test", 40, 42, null, "ONLYONE", null).andExpect(status().isCreated());
        book(fixture, "second@example.test", 50, 52, null, "ONLYONE", null).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(REFUSED));

        assertThat(count("select used_count from coupons where id = ?::uuid", couponId)).isEqualTo(1);
        assertThat(count("select count(*) from reservations where cabin_id = ?::uuid", fixture.cabinId()))
                .isEqualTo(1);
    }

    @Test
    void twoBookingsOfDifferentCabinsCannotBothTakeTheLastUse() throws Exception {
        Fixture first = fixture();
        Fixture second = secondCabin(first);
        String couponId = createCoupon(first.token(), "RACE", "FIXED", "30", "1", null, null, null);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Integer> statuses = new ArrayList<>();
        try {
            List<Callable<Integer>> calls = List.of(
                    () -> book(first, "race-a@example.test", 60, 62, null, "RACE", null).andReturn().getResponse()
                            .getStatus(),
                    () -> book(second, "race-b@example.test", 60, 62, null, "RACE", null).andReturn().getResponse()
                            .getStatus());
            for (Future<Integer> future : pool.invokeAll(calls)) {
                statuses.add(future.get());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(statuses).containsExactlyInAnyOrder(201, 422);
        assertThat(count("select used_count from coupons where id = ?::uuid", couponId)).isEqualTo(1);
        assertThat(count("select count(*) from reservations where coupon_code = 'RACE'")).isEqualTo(1);
    }

    @Test
    void aBookingThatFailsDoesNotConsumeTheUse() throws Exception {
        Fixture fixture = fixture();
        String couponId = createCoupon(fixture.token(), "KEEPME", "FIXED", "30", "1", null, null, null);
        book(fixture, "taken@example.test", 40, 42, null, null, null).andExpect(status().isCreated());

        //the dates are taken, so the booking is refused as a whole
        book(fixture, "late@example.test", 40, 42, null, "KEEPME", null).andExpect(status().isConflict());

        assertThat(count("select used_count from coupons where id = ?::uuid", couponId)).isZero();
        book(fixture, "free@example.test", 50, 52, null, "KEEPME", null).andExpect(status().isCreated());
    }

    @Test
    void cancellingDoesNotGiveTheUseBack() throws Exception {
        Fixture fixture = fixture();
        String couponId = createCoupon(fixture.token(), "NOREFUND", "FIXED", "30", "2", null, null, null);
        MvcResult created = book(fixture, "cancel@example.test", 40, 42, null, "NOREFUND", null)
                .andExpect(status().isCreated()).andReturn();

        send(post("/api/reservations/" + readField(created, "id") + "/cancel"), fixture.token(), null)
                .andExpect(status().isOk());

        assertThat(count("select used_count from coupons where id = ?::uuid", couponId)).isEqualTo(1);
    }

    @Test
    void replayWithTheSameKeyDoesNotCountASecondUse() throws Exception {
        Fixture fixture = fixture();
        String couponId = createCoupon(fixture.token(), "REPLAY", "FIXED", "30", "1", null, null, null);
        String key = "coupon-" + UUID.randomUUID();

        MvcResult first = book(fixture, "replay@example.test", 40, 42, null, "REPLAY", key)
                .andExpect(status().isCreated()).andReturn();
        MvcResult second = book(fixture, "replay@example.test", 40, 42, null, "replay", key)
                .andExpect(status().isCreated()).andReturn();

        assertThat(readField(second, "id")).isEqualTo(readField(first, "id"));
        assertThat(count("select used_count from coupons where id = ?::uuid", couponId)).isEqualTo(1);
    }

    @Test
    void sameCodeCanExistInTwoPropertiesButNotTwiceInOne() throws Exception {
        Fixture fixture = fixture();
        Fixture other = fixture();

        createCouponRaw(fixture.token(), "WELCOME", "PERCENT", "10", "null", null, null, null)
                .andExpect(status().isCreated());
        createCouponRaw(other.token(), "WELCOME", "PERCENT", "20", "null", null, null, null)
                .andExpect(status().isCreated());
        createCouponRaw(fixture.token(), "welcome", "PERCENT", "30", "null", null, null, null)
                .andExpect(status().isConflict());

        //each guest gets the discount of the owner whose cabin they are looking at
        quote(fixture, 30, 32, null, "WELCOME").andExpect(jsonPath("$.couponDiscount").value(40.0));
        quote(other, 30, 32, null, "WELCOME").andExpect(jsonPath("$.couponDiscount").value(80.0));
    }

    @Test
    void anotherOwnerCannotSeeOrChangeMyCoupons() throws Exception {
        Fixture fixture = fixture();
        String couponId = createCoupon(fixture.token(), "MINE", "PERCENT", "10", "null", null, null, null);
        String otherToken = registerAndGetToken();
        publishProperty(otherToken);

        send(get("/api/coupons"), otherToken, null).andExpect(status().isOk()).andExpect(jsonPath("$.length()")
                .value(0));
        send(put("/api/coupons/" + couponId), otherToken,
                couponJson("MINE", "PERCENT", "90", "null", null, null, null, true)).andExpect(status().isNotFound());
        createCouponRaw(otherToken, "STOLEN", "PERCENT", "10", "null", null, null, fixture.cabinId())
                .andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("select discount_value from coupons where id = ?::uuid", BigDecimal.class,
                couponId)).isEqualByComparingTo("10");
    }

    @Test
    void invalidCouponDefinitionsAreRefused() throws Exception {
        Fixture fixture = fixture();

        createCouponRaw(fixture.token(), "TOOMUCH", "PERCENT", "101", "null", null, null, null)
                .andExpect(status().isUnprocessableEntity());
        createCouponRaw(fixture.token(), "BACKWARDS", "PERCENT", "10", "null", day(10), day(5), null)
                .andExpect(status().isUnprocessableEntity());
        createCouponRaw(fixture.token(), "ZERO", "FIXED", "0", "null", null, null, null)
                .andExpect(status().isBadRequest());
        createCouponRaw(fixture.token(), "A B", "FIXED", "5", "null", null, null, null)
                .andExpect(status().isBadRequest());
        createCouponRaw(fixture.token(), "NOUSES", "FIXED", "5", "0", null, null, null)
                .andExpect(status().isBadRequest());
    }

    @Test
    void maximumUsesCannotBeLoweredBelowTheUsesSoFar() throws Exception {
        Fixture fixture = fixture();
        String couponId = createCoupon(fixture.token(), "COUNTED", "FIXED", "30", "3", null, null, null);
        book(fixture, "one@example.test", 40, 42, null, "COUNTED", null).andExpect(status().isCreated());
        book(fixture, "two@example.test", 50, 52, null, "COUNTED", null).andExpect(status().isCreated());

        send(put("/api/coupons/" + couponId), fixture.token(),
                couponJson("COUNTED", "FIXED", "30", "1", null, null, null, true))
                .andExpect(status().isUnprocessableEntity());
        send(put("/api/coupons/" + couponId), fixture.token(),
                couponJson("COUNTED", "FIXED", "30", "2", null, null, null, true)).andExpect(status().isOk());
    }
}
