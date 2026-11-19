package com.smartkey.pricing.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.owner.AuditChanges;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.pricing.domain.CabinPricing;
import com.smartkey.pricing.domain.CabinPricingRepository;
import com.smartkey.pricing.domain.PricingPolicy;
import com.smartkey.pricing.domain.Season;
import com.smartkey.pricing.domain.SeasonRepository;
import com.smartkey.pricing.domain.SeasonRule;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

//owner side: every method checks that the cabin belongs to the owner
@Service
public class PricingConfigService {

    private final CabinPricingRepository pricings;
    private final SeasonRepository seasons;
    private final CabinGateway cabins;
    private final OwnerAuditService audit;
    private final Clock clock;

    public PricingConfigService(CabinPricingRepository pricings, SeasonRepository seasons,
                                CabinGateway cabins, OwnerAuditService audit, Clock clock) {
        this.pricings = pricings;
        this.seasons = seasons;
        this.cabins = cabins;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public CabinPricing save(UUID cabinId, UUID ownerId, PricingPolicy policy) {
        cabins.requireOwnedBy(cabinId, ownerId);
        CabinPricing existing = pricings.findById(cabinId).orElse(null);
        //the first save has no old values
        PricingPolicy before = existing == null ? null : existing.toPolicy();
        CabinPricing pricing = existing == null ? new CabinPricing(cabinId) : existing;
        pricing.apply(policy, clock.instant());
        CabinPricing saved = pricings.save(pricing);
        audit.record(ownerId, "PRICING_UPDATED", "CABIN", cabinId, describe(before, policy));
        return saved;
    }

    @Transactional(readOnly = true)
    public CabinPricing get(UUID cabinId, UUID ownerId) {
        cabins.requireOwnedBy(cabinId, ownerId);
        return pricings.findById(cabinId)
                .orElseThrow(() -> new NotFoundException("pricing is not configured for cabin: " + cabinId));
    }

    @Transactional
    public Season addSeason(UUID cabinId, UUID ownerId, String name, SeasonRule rule) {
        cabins.requireOwnedBy(cabinId, ownerId);
        Season created;
        try {
            created = seasons.saveAndFlush(new Season(cabinId, name, rule));
        } catch (DataIntegrityViolationException ex) {
            //the database exclusion constraint rejected the dates
            throw new ConflictException("the season overlaps another season of this cabin");
        }
        audit.record(ownerId, "SEASON_CREATED", "SEASON", created.getId(), describe(cabinId, name, rule));
        return created;
    }

    @Transactional(readOnly = true)
    public List<Season> listSeasons(UUID cabinId, UUID ownerId) {
        cabins.requireOwnedBy(cabinId, ownerId);
        return seasons.findByCabinIdOrderByStartDateAsc(cabinId);
    }

    @Transactional
    public void deleteSeason(UUID cabinId, UUID seasonId, UUID ownerId) {
        cabins.requireOwnedBy(cabinId, ownerId);
        Season season = seasons.findByIdAndCabinId(seasonId, cabinId)
                .orElseThrow(() -> new NotFoundException("season not found: " + seasonId));
        String removed = describe(cabinId, season.getName(), season.toRule());
        seasons.delete(season);
        audit.record(ownerId, "SEASON_DELETED", "SEASON", seasonId, removed);
    }

    private String describe(PricingPolicy before, PricingPolicy after) {
        AuditChanges changes = new AuditChanges();
        change(changes, "currency", before, after, PricingPolicy::currency);
        change(changes, "baseNightPrice", before, after, PricingPolicy::baseNightPrice);
        change(changes, "weekendNightPrice", before, after, PricingPolicy::weekendNightPrice);
        change(changes, "cleaningFee", before, after, PricingPolicy::cleaningFee);
        change(changes, "extraGuestFee", before, after, PricingPolicy::extraGuestFee);
        change(changes, "includedGuests", before, after, PricingPolicy::includedGuests);
        change(changes, "minNights", before, after, PricingPolicy::minNights);
        change(changes, "longStayNights", before, after, PricingPolicy::longStayNights);
        change(changes, "longStayDiscountPercent", before, after, PricingPolicy::longStayDiscountPercent);
        change(changes, "lastMinuteDays", before, after, PricingPolicy::lastMinuteDays);
        change(changes, "lastMinuteDiscountPercent", before, after, PricingPolicy::lastMinuteDiscountPercent);
        change(changes, "gapMaxNights", before, after, PricingPolicy::gapMaxNights);
        change(changes, "gapDiscountPercent", before, after, PricingPolicy::gapDiscountPercent);
        return changes.toDetail();
    }

    private void change(AuditChanges changes, String label, PricingPolicy before, PricingPolicy after,
                        Function<PricingPolicy, Object> field) {
        changes.value(label, before == null ? null : field.apply(before), field.apply(after));
    }

    private String describe(UUID cabinId, String name, SeasonRule rule) {
        return "cabin=" + cabinId + " name=" + name + " " + rule.startDate() + ".." + rule.endDate()
                + " night=" + AuditChanges.text(rule.nightPrice())
                + " weekend=" + AuditChanges.text(rule.weekendNightPrice())
                + " minNights=" + AuditChanges.text(rule.minNights());
    }
}
