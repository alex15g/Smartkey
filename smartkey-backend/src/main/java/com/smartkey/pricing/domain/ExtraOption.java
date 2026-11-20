package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.util.UUID;

//an extra the guest selected, already checked against the cabin and the property
public record ExtraOption(UUID id, String name, ExtraMode mode, BigDecimal price) {
}
