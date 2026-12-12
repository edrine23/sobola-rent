package com.sobolarent.platform.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

/**
 * A password that meets {@link PasswordPolicy}. Each broken rule is reported as its own message, so
 * the app can list them all at once. Null is valid; add {@code @NotBlank} when required.
 *
 * <p>The "not your own name, email or phone" rule needs the other fields, so the use case checks
 * it with {@link PasswordPolicy#violations(String, java.util.Collection)}.
 */
@Documented
@Constraint(validatedBy = StrongPassword.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface StrongPassword {

    String message() default "{validation.password.weak}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<StrongPassword, String> {
        @Override
        public boolean isValid(String password, ConstraintValidatorContext context) {
            if (password == null) {
                return true;
            }
            List<PasswordPolicy.Violation> violations = PasswordPolicy.violations(password);
            if (violations.isEmpty()) {
                return true;
            }
            context.disableDefaultConstraintViolation();
            for (PasswordPolicy.Violation violation : violations) {
                context.buildConstraintViolationWithTemplate("{" + violation.messageKey() + "}")
                        .addConstraintViolation();
            }
            return false;
        }
    }
}
