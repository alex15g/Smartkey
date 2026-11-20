package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

//what the guest bought, copied at booking time so later price edits do not change it
@Entity
@Table(name = "reservation_extras")
public class ReservationExtra {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Column(name = "extra_id", updatable = false)
    private UUID extraId;

    @Column(nullable = false, length = 120, updatable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "pricing_mode", nullable = false, length = 20, updatable = false)
    private ExtraMode mode;

    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal unitPrice;

    @Column(nullable = false, updatable = false)
    private int units;

    @Column(name = "line_total", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal lineTotal;

    protected ReservationExtra() {
        //for jpa
    }

    public ReservationExtra(UUID reservationId, ExtraLine line) {
        this.reservationId = reservationId;
        this.extraId = line.extraId();
        this.name = line.name();
        this.mode = line.mode();
        this.unitPrice = line.unitPrice();
        this.units = line.units();
        this.lineTotal = line.lineTotal();
    }

    public ExtraLine toLine() {
        return new ExtraLine(extraId, name, mode, unitPrice, units, lineTotal);
    }
}
