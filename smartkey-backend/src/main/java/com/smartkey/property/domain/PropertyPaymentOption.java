package com.smartkey.property.domain;

import java.util.UUID;

import com.smartkey.reservation.domain.OfflinePaymentMethod;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "property_payment_methods", uniqueConstraints =
        @UniqueConstraint(columnNames = {"property_id", "method"}))
public class PropertyPaymentOption {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "property_id", nullable = false)
    private Property property;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfflinePaymentMethod method;

    @Column(nullable = false)
    private boolean enabled;

    @Column(nullable = false, columnDefinition = "text")
    private String instructions;

    protected PropertyPaymentOption() {
    }

    public PropertyPaymentOption(Property property, OfflinePaymentMethod method, boolean enabled, String instructions) {
        this.property = property;
        this.method = method;
        this.enabled = enabled;
        this.instructions = instructions;
    }

    public void update(boolean enabled, String instructions) {
        this.enabled = enabled;
        this.instructions = instructions;
    }

    public UUID getId() { return id; }
    public Property getProperty() { return property; }
    public OfflinePaymentMethod getMethod() { return method; }
    public boolean isEnabled() { return enabled; }
    public String getInstructions() { return instructions; }
}
