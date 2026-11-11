package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

public record NightPrice(LocalDate date, BigDecimal price) {
}
