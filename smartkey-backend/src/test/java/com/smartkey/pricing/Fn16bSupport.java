package com.smartkey.pricing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.DeviceTestSupport;

//shared steps of the extras and coupons tests: every night costs 200, cleaning 100, no automatic discount
abstract class Fn16bSupport extends DeviceTestSupport {

    protected static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");

    private static final String PRICING = "{\"currency\":\"RON\",\"baseNightPrice\":200,\"cleaningFee\":100,"
            + "\"extraGuestFee\":30,\"includedGuests\":2,\"minNights\":1,\"longStayDiscountPercent\":0}";

    protected record Fixture(String token, String slug, String cabinId) {
    }

    //an owner with a public property and a priced cabin
    protected Fixture fixture() throws Exception {
        String token = registerAndGetToken();
        Fixture fixture = new Fixture(token, publishProperty(token), createCabin(token));
        priceCabin(token, fixture.cabinId());
        return fixture;
    }

    protected void priceCabin(String token, String cabinId) throws Exception {
        send(put("/api/cabins/" + cabinId + "/pricing"), token, PRICING).andExpect(status().isOk());
    }

    //a second priced cabin of the same owner, so of the same property
    protected Fixture secondCabin(Fixture fixture) throws Exception {
        String cabinId = createCabin(fixture.token());
        priceCabin(fixture.token(), cabinId);
        return new Fixture(fixture.token(), fixture.slug(), cabinId);
    }

    //local day and hour in the property zone, so a daylight saving change cannot move the stay
    protected static Instant at(int days, int hour) {
        return LocalDate.now(ZONE).plusDays(days).atTime(hour, 0).atZone(ZONE).toInstant();
    }

    protected ResultActions send(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    protected ResultActions createExtraRaw(String token, String name, String mode, String price, String cabinId,
                                           boolean active) throws Exception {
        String cabin = cabinId == null ? "null" : "\"" + cabinId + "\"";
        return send(post("/api/extras"), token, "{\"name\":\"" + name + "\",\"description\":\"d-" + name
                + "\",\"price\":" + price + ",\"mode\":\"" + mode + "\",\"cabinId\":" + cabin
                + ",\"active\":" + active + "}");
    }

    protected String createExtra(String token, String name, String mode, String price, String cabinId,
                                 boolean active) throws Exception {
        return readField(createExtraRaw(token, name, mode, price, cabinId, active).andExpect(status().isCreated())
                .andReturn(), "id");
    }

    protected ResultActions createCouponRaw(String token, String code, String type, String value, String maxUses,
                                            String validFrom, String validTo, String cabinId) throws Exception {
        return send(post("/api/coupons"), token, couponJson(code, type, value, maxUses, validFrom, validTo, cabinId,
                true));
    }

    protected static String couponJson(String code, String type, String value, String maxUses, String validFrom,
                                       String validTo, String cabinId, boolean active) {
        return "{\"code\":\"" + code + "\",\"type\":\"" + type + "\",\"value\":" + value + ",\"maxUses\":" + maxUses
                + ",\"validFrom\":" + (validFrom == null ? "null" : "\"" + validFrom + "\"")
                + ",\"validTo\":" + (validTo == null ? "null" : "\"" + validTo + "\"")
                + ",\"cabinId\":" + (cabinId == null ? "null" : "\"" + cabinId + "\"") + ",\"active\":" + active + "}";
    }

    protected String createCoupon(String token, String code, String type, String value, String maxUses,
                                  String validFrom, String validTo, String cabinId) throws Exception {
        return readField(createCouponRaw(token, code, type, value, maxUses, validFrom, validTo, cabinId)
                .andExpect(status().isCreated()).andReturn(), "id");
    }

    protected ResultActions quote(Fixture fixture, int fromDays, int toDays, List<String> extraIds, String coupon)
            throws Exception {
        var request = get("/api/public/cabins/" + fixture.cabinId() + "/quote")
                .param("checkIn", at(fromDays, 15).toString()).param("checkOut", at(toDays, 11).toString())
                .param("guests", "2");
        if (extraIds != null && !extraIds.isEmpty()) {
            request.param("extras", String.join(",", extraIds));
        }
        if (coupon != null) {
            request.param("coupon", coupon);
        }
        return mvc.perform(request);
    }

    protected ResultActions book(Fixture fixture, String email, int fromDays, int toDays, List<String> extraIds,
                                 String coupon, String idempotencyKey) throws Exception {
        ObjectNode body = (ObjectNode) objectMapper.readTree(publicReservationBody(fixture.slug(), fixture.cabinId(),
                email, at(fromDays, 15), at(toDays, 11)));
        if (extraIds != null) {
            var array = body.putArray("extraIds");
            extraIds.forEach(array::add);
        }
        if (coupon != null) {
            body.put("couponCode", coupon);
        }
        var request = post("/api/public/properties/" + fixture.slug() + "/reservations")
                .contentType(MediaType.APPLICATION_JSON).content(body.toString());
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(request);
    }

    protected String ownerIdOf(Fixture fixture) {
        return jdbc.queryForObject("select p.owner_id::text from cabins c join properties p on p.id = c.property_id "
                + "where c.id = ?", String.class, UUID.fromString(fixture.cabinId()));
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    protected String latestAudit(Fixture fixture, String action) {
        return jdbc.queryForObject("select detail from owner_audit_log where owner_id = ?::uuid and action = ? "
                + "order by created_at desc, id desc limit 1", String.class, ownerIdOf(fixture), action);
    }
}
