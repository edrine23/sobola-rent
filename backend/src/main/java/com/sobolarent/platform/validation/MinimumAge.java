package com.sobolarent.platform.validation;

import com.sobolarent.platform.time.BusinessClock;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;
import java.time.Period;

/**
 * A date of birth that is not in the future and at least {@link #value()} years ago (default 18,
 * because tenancy agreements are contracts), counted on today's Kampala date. Null is valid; add
 * {@code @NotNull} when required.
 */
@Documented
@Constraint(validatedBy = MinimumAge.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface MinimumAge {

    int value() default 18;

    String message() default "{validation.minimum-age}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** Spring builds validators as beans, so the {@link BusinessClock} is injected and tests control it. */
    class Validator implements ConstraintValidator<MinimumAge, LocalDate> {

        private final BusinessClock clock;
        private int minimumAge;

        public Validator(BusinessClock clock) {
            this.clock = clock;
        }

        @Override
        public void initialize(MinimumAge annotation) {
            this.minimumAge = annotation.value();
        }

        @Override
        public boolean isValid(LocalDate dateOfBirth, ConstraintValidatorContext context) {
            if (dateOfBirth == null) {
                return true;
            }
            LocalDate today = clock.today();
            return !dateOfBirth.isAfter(today)
                    && Period.between(dateOfBirth, today).getYears() >= minimumAge;
        }
    }
}
