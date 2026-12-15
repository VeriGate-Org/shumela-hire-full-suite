package com.arthmatic.shumelahire.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class MinPlainTextLengthValidator implements ConstraintValidator<MinPlainTextLength, String> {

    private int min;

    @Override
    public void initialize(MinPlainTextLength constraintAnnotation) {
        this.min = constraintAnnotation.min();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        String plainText = value.replaceAll("<[^>]*>", "").trim();
        return plainText.length() >= min;
    }
}
