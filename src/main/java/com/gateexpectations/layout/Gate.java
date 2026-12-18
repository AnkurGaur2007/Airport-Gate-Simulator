package com.gateexpectations.layout;

import com.gateexpectations.model.SizeClass;
import java.util.Objects;

/** A contact gate. {@code pos} is meters from the pier root. */
public record Gate(String id, Pier pier, int pos, SizeClass sizeClass, boolean internationalCapable) {
    public Gate {
        Objects.requireNonNull(id, "gate id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("gate id must not be blank");
        }
        Objects.requireNonNull(pier, "pier");
        Objects.requireNonNull(sizeClass, "sizeClass");
        if (pos < 0) {
            throw new IllegalArgumentException("gate position must be >= 0: " + id);
        }
    }

    public Hall hall() {
        return pier.hall();
    }
}
