package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "seasons")
public class Season {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "cabin_id", nullable = false, updatable = false)
    private UUID cabinId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "night_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal nightPrice;

    @Column(name = "weekend_night_price", precision = 10, scale = 2)
    private BigDecimal weekendNightPrice;

    @Column(name = "min_nights")
    private Integer minNights;

    protected Season() {
        //for jpa
    }

    public Season(UUID cabinId, String name, SeasonRule rule) {
        this.cabinId = cabinId;
        this.name = name;
        this.startDate = rule.startDate();
        this.endDate = rule.endDate();
        this.nightPrice = rule.nightPrice();
        this.weekendNightPrice = rule.weekendNightPrice();
        this.minNights = rule.minNights();
    }

    public SeasonRule toRule() {
        return new SeasonRule(startDate, endDate, nightPrice, weekendNightPrice, minNights);
    }

    public UUID getId() {
        return id;
    }

    public UUID getCabinId() {
        return cabinId;
    }

    public String getName() {
        return name;
    }
}
