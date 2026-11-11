package com.smartkey.pricing.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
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
    private final Clock clock;

    public PricingConfigService(CabinPricingRepository pricings, SeasonRepository seasons,
                                CabinGateway cabins, Clock clock) {
        this.pricings = pricings;
        this.seasons = seasons;
        this.cabins = cabins;
        this.clock = clock;
    }

    @Transactional
    public CabinPricing save(UUID cabinId, UUID ownerId, PricingPolicy policy) {
        cabins.requireOwnedBy(cabinId, ownerId);
        CabinPricing pricing = pricings.findById(cabinId).orElseGet(() -> new CabinPricing(cabinId));
        pricing.apply(policy, clock.instant());
        return pricings.save(pricing);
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
        try {
            return seasons.saveAndFlush(new Season(cabinId, name, rule));
        } catch (DataIntegrityViolationException ex) {
            //the database exclusion constraint rejected the dates
            throw new ConflictException("the season overlaps another season of this cabin");
        }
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
        seasons.delete(season);
    }
}
