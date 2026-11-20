package com.smartkey.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

//fn-16b: every owner edit of extras and coupons is audited with old and new values and no free text
class Fn16bAuditIntegrationTest extends Fn16bSupport {

    @Test
    void extraCreateAndUpdateAreAuditedWithoutTheDescription() throws Exception {
        Fixture fixture = fixture();

        String id = createExtra(fixture.token(), "sauna", "PER_STAY", "50", null, true);
        assertThat(latestAudit(fixture, "EXTRA_CREATED")).isEqualTo(
                "name none -> sauna; price none -> 50.00; mode none -> PER_STAY; active none -> true");

        send(put("/api/extras/" + id), fixture.token(), "{\"name\":\"sauna\",\"description\":\"secret-text-4711\","
                + "\"price\":60,\"mode\":\"PER_NIGHT\",\"active\":false}").andExpect(status().isOk());
        assertThat(latestAudit(fixture, "EXTRA_UPDATED")).isEqualTo(
                "price 50.00 -> 60.00; mode PER_STAY -> PER_NIGHT; active true -> false; description");
        assertThat(String.join("|", jdbc.queryForList("select coalesce(detail, '') from owner_audit_log "
                + "where owner_id = ?::uuid", String.class, ownerIdOf(fixture)))).doesNotContain("secret-text-4711");
        assertThat(jdbc.queryForObject("select entity_type from owner_audit_log where entity_id = ?::uuid "
                + "and action = 'EXTRA_CREATED'", String.class, id)).isEqualTo("EXTRA");

        send(put("/api/extras/" + id), fixture.token(), "{\"name\":\"sauna\",\"description\":\"secret-text-4711\","
                + "\"price\":60,\"mode\":\"PER_NIGHT\",\"active\":false}").andExpect(status().isOk());
        assertThat(latestAudit(fixture, "EXTRA_UPDATED")).isEqualTo("no changes");
    }

    @Test
    void couponCreateAndUpdateAreAuditedWithOldAndNewValues() throws Exception {
        Fixture fixture = fixture();

        String id = createCoupon(fixture.token(), "summer10", "PERCENT", "10", "5", "2027-06-01", "2027-08-31", null);
        assertThat(latestAudit(fixture, "COUPON_CREATED")).isEqualTo("code none -> SUMMER10; type none -> PERCENT; "
                + "value none -> 10.00; validFrom none -> 2027-06-01; validTo none -> 2027-08-31; maxUses none -> 5; "
                + "active none -> true");

        send(put("/api/coupons/" + id), fixture.token(),
                couponJson("SUMMER10", "FIXED", "25", "null", "2027-06-01", "2027-09-15", null, false))
                .andExpect(status().isOk());
        assertThat(latestAudit(fixture, "COUPON_UPDATED")).isEqualTo("type PERCENT -> FIXED; value 10.00 -> 25.00; "
                + "validTo 2027-08-31 -> 2027-09-15; maxUses 5 -> none; active true -> false");
        assertThat(jdbc.queryForObject("select entity_type from owner_audit_log where entity_id = ?::uuid "
                + "and action = 'COUPON_CREATED'", String.class, id)).isEqualTo("COUPON");
    }

    @Test
    void anotherOwnerChangesNothingAndNothingIsAudited() throws Exception {
        Fixture fixture = fixture();
        String extraId = createExtra(fixture.token(), "sauna", "PER_STAY", "50", null, true);
        String couponId = createCoupon(fixture.token(), "MINE", "PERCENT", "10", "null", null, null, null);
        Fixture other = fixture();
        String otherToken = other.token();

        send(put("/api/extras/" + extraId), otherToken, "{\"name\":\"x\",\"price\":1,\"mode\":\"PER_STAY\"}")
                .andExpect(status().isNotFound());
        send(put("/api/coupons/" + couponId), otherToken,
                couponJson("MINE", "PERCENT", "90", "null", null, null, null, true)).andExpect(status().isNotFound());
        createExtraRaw(otherToken, "stolen", "PER_STAY", "1", fixture.cabinId(), true)
                .andExpect(status().isNotFound());

        assertThat(count("select count(*) from owner_audit_log where owner_id = ?::uuid and "
                + "(action like 'EXTRA_%' or action like 'COUPON_%')", ownerIdOf(other))).isZero();
        assertThat(count("select count(*) from owner_audit_log where owner_id = ?::uuid and action = 'EXTRA_UPDATED'",
                ownerIdOf(fixture))).isZero();
    }
}
