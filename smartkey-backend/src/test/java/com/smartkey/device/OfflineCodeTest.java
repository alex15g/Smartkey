package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.device.domain.OfflineCode;
import com.smartkey.device.domain.OfflineCodeKind;
import com.smartkey.device.domain.OfflineCodeStatus;

class OfflineCodeTest {

    private static final Instant NOW = Instant.parse("2026-11-20T10:00:00Z");
    private static final Instant UNTIL = NOW.plusSeconds(3600);

    private OfflineCode code() {
        return new OfflineCode(UUID.randomUUID(), 1, UUID.randomUUID(), OfflineCodeKind.BACKUP, "spare",
                "hmac", "salt", "hash", 1000, NOW, UNTIL, 1, NOW);
    }

    @Test
    void freshCodeIsActiveUntilItExpires() {
        OfflineCode code = code();

        assertThat(code.statusAt(NOW)).isEqualTo(OfflineCodeStatus.ACTIVE);
        assertThat(code.isActiveAt(UNTIL.minusSeconds(1))).isTrue();
        assertThat(code.statusAt(UNTIL)).isEqualTo(OfflineCodeStatus.EXPIRED);
        assertThat(code.isActiveAt(UNTIL)).isFalse();
    }

    @Test
    void firstUseWinsAndFlagsTheCodeForReview() {
        OfflineCode code = code();

        assertThat(code.markUsed(NOW.plusSeconds(10))).isTrue();
        assertThat(code.markUsed(NOW.plusSeconds(20))).isFalse();

        assertThat(code.getUsedAt()).isEqualTo(NOW.plusSeconds(10));
        assertThat(code.isNeedsReview()).isTrue();
        assertThat(code.statusAt(NOW.plusSeconds(30))).isEqualTo(OfflineCodeStatus.USED);
        assertThat(code.isActiveAt(NOW.plusSeconds(30))).isFalse();
    }

    @Test
    void revokeWorksOnceAndNeverOnAUsedCode() {
        OfflineCode revoked = code();
        assertThat(revoked.revoke(NOW)).isTrue();
        assertThat(revoked.revoke(NOW)).isFalse();
        assertThat(revoked.statusAt(NOW)).isEqualTo(OfflineCodeStatus.REVOKED);

        OfflineCode used = code();
        used.markUsed(NOW);
        assertThat(used.revoke(NOW)).isFalse();
        assertThat(used.getRevokedAt()).isNull();
    }

    @Test
    void useAfterRevocationIsStillShownAsUsed() {
        OfflineCode code = code();
        code.revoke(NOW);

        assertThat(code.markUsed(NOW.plusSeconds(5))).isTrue();

        assertThat(code.statusAt(NOW.plusSeconds(10))).isEqualTo(OfflineCodeStatus.USED);
        assertThat(code.isNeedsReview()).isTrue();
    }

    @Test
    void reviewClearsTheFlagOnlyForAUsedCode() {
        OfflineCode unused = code();
        assertThat(unused.markReviewed(NOW)).isFalse();

        OfflineCode used = code();
        used.markUsed(NOW);
        assertThat(used.markReviewed(NOW.plusSeconds(60))).isTrue();
        assertThat(used.markReviewed(NOW.plusSeconds(120))).isFalse();

        assertThat(used.isNeedsReview()).isFalse();
        assertThat(used.getReviewedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void windowCheckIncludesTheStartAndExcludesTheEnd() {
        OfflineCode code = code();

        assertThat(code.coversInstant(NOW)).isTrue();
        assertThat(code.coversInstant(NOW.minusSeconds(1))).isFalse();
        assertThat(code.coversInstant(UNTIL)).isFalse();
    }
}
