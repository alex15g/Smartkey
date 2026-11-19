package com.smartkey.owner;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

//collects the fields that changed into one short audit detail, free text is never copied
public final class AuditChanges {

    private final List<String> parts = new ArrayList<>();

    //short values are written as "label old -> new"
    public AuditChanges value(String label, Object oldValue, Object newValue) {
        if (!Objects.equals(normalize(oldValue), normalize(newValue))) {
            parts.add(label + " " + text(oldValue) + " -> " + text(newValue));
        }
        return this;
    }

    //long or personal values only name the field
    public AuditChanges touched(String label, Object oldValue, Object newValue) {
        if (!Objects.equals(normalize(oldValue), normalize(newValue))) {
            parts.add(label);
        }
        return this;
    }

    public String toDetail() {
        return parts.isEmpty() ? "no changes" : String.join("; ", parts);
    }

    //money and percent values have two decimals in the database
    private static Object normalize(Object value) {
        return value instanceof BigDecimal number ? number.setScale(2, RoundingMode.HALF_UP) : value;
    }

    public static String text(Object value) {
        Object normalized = normalize(value);
        return normalized instanceof BigDecimal number ? number.toPlainString()
                : normalized == null ? "none" : normalized.toString();
    }
}
