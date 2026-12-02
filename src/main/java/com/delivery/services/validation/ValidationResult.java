package com.delivery.services.validation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Результат проверки жёстких ограничений плана доставки.
 */
public class ValidationResult {

    private final boolean valid;
    private final List<ConstraintViolation> violations;

    public ValidationResult(boolean valid, List<ConstraintViolation> violations) {
        this.valid = valid;
        this.violations = violations == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(violations));
    }

    public static ValidationResult ok() {
        return new ValidationResult(true, Collections.emptyList());
    }

    public static ValidationResult invalid(List<ConstraintViolation> violations) {
        return new ValidationResult(false, violations);
    }

    public boolean isValid() {
        return valid;
    }

    public List<ConstraintViolation> getViolations() {
        return violations;
    }
}