package com.smartkey.cabin.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.OrderColumn;

import com.smartkey.property.domain.Property;

@Entity
@Table(name = "cabins")
public class Cabin {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "property_id")
    private Property property;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    @Column(nullable = false)
    private int capacity;

    @Column(name = "house_rules", nullable = false, columnDefinition = "text")
    private String houseRules = "";

    @Column(nullable = false)
    private boolean featured;

    @ElementCollection
    @CollectionTable(name = "cabin_facilities", joinColumns = @JoinColumn(name = "cabin_id"))
    @OrderColumn(name = "position")
    @Column(name = "facility", nullable = false, length = 100)
    private List<String> facilities = new ArrayList<>();

    @Column(nullable = false)
    private boolean active;

    @Column(name = "instant_booking", nullable = false)
    private boolean instantBooking;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Cabin() {
        // for jpa
    }

    public Cabin(String name, String description, int capacity, Instant createdAt) {
        this(null, name, description, capacity, createdAt);
    }

    public Cabin(Property property, String name, String description, int capacity, Instant createdAt) {
        this.property = property;
        this.name = name;
        this.description = description;
        this.capacity = capacity;
        this.active = true;
        this.createdAt = createdAt;
    }

    public void deactivate() {
        this.active = false;
    }

    public void updatePublicContent(String name, String description, int capacity, String houseRules,
                                    List<String> facilities, boolean featured) {
        this.name = name;
        this.description = description;
        this.capacity = capacity;
        this.houseRules = houseRules;
        this.facilities = new ArrayList<>(facilities);
        this.featured = featured;
    }

    public void changeInstantBooking(boolean instantBooking) {
        this.instantBooking = instantBooking;
    }

    public UUID getId() {
        return id;
    }

    public Property getProperty() {
        return property;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public int getCapacity() {
        return capacity;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getHouseRules() { return houseRules; }
    public List<String> getFacilities() { return List.copyOf(facilities); }
    public boolean isFeatured() { return featured; }
    public boolean isInstantBooking() { return instantBooking; }
}
