package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.util.UUID;

//units is the number of nights for a per-night extra and 1 for a per-stay extra
public record ExtraLine(UUID extraId, String name, ExtraMode mode, BigDecimal unitPrice, int units,
                        BigDecimal lineTotal) {
}
