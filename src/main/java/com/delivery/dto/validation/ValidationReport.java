package com.delivery.dto.validation;

import java.util.List;

public record ValidationReport(List<ConstraintViolation> violations) {
    public ValidationReport { violations = List.copyOf(violations); }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isValid() { return violations.isEmpty(); }
    public List<String> affectedOrderIds() {
        return violations.stream().map(ConstraintViolation::orderId).filter(java.util.Objects::nonNull).distinct().toList();
    }
}
