package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

//an optional paid add-on of a property, limited to one cabin when cabinId is set
@Entity
@Table(name = "cabin_extras")
public class CabinExtra {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "property_id", nullable = false, updatable = false)
    private UUID propertyId;

    @Column(name = "cabin_id")
    private UUID cabinId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(name = "pricing_mode", nullable = false, length = 20)
    private ExtraMode mode;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CabinExtra() {
        //for jpa
    }

    public CabinExtra(UUID propertyId, Instant now) {
        this.propertyId = propertyId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void apply(UUID cabinId, String name, String description, BigDecimal price, ExtraMode mode,
                      boolean active, Instant now) {
        this.cabinId = cabinId;
        this.name = name;
        this.description = description;
        this.price = price;
        this.mode = mode;
        this.active = active;
        this.updatedAt = now;
    }

    public ExtraOption toOption() {
        return new ExtraOption(id, name, mode, price);
    }

    public UUID getId() { return id; }
    public UUID getPropertyId() { return propertyId; }
    public UUID getCabinId() { return cabinId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public BigDecimal getPrice() { return price; }
    public ExtraMode getMode() { return mode; }
    public boolean isActive() { return active; }
}
