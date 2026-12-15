package com.arthmatic.shumelahire.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The annotated value, with HTML markup stripped, must be at least {@link #min()} characters.
 *
 * Exists because the field it validates can now contain rich-text HTML: a plain {@code @Size}
 * check would count markup characters toward the minimum, so a short bulleted list could pass
 * on tag overhead alone while a long plain paragraph could fail a few characters short. Checking
 * the rendered text instead keeps the bar measuring actual content either way.
 *
 * Null passes; use {@code @NotBlank} alongside if the field is required.
 */
@Documented
@Constraint(validatedBy = MinPlainTextLengthValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface MinPlainTextLength {

    int min();

    String message() default "Must be at least {min} characters (excluding formatting)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
