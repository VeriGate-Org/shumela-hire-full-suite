package com.arthmatic.shumelahire.validation;

import jakarta.validation.ConstraintValidatorContext;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A short bulleted list should not pass on tag overhead alone, and a long plain paragraph should
 * not fail a few characters short of the raw-length threshold it used to be checked against.
 */
class MinPlainTextLengthValidatorTest {

    private final ConstraintValidatorContext context = Mockito.mock(ConstraintValidatorContext.class);

    private MinPlainTextLengthValidator validatorWithMin(int min) {
        MinPlainTextLengthValidator validator = new MinPlainTextLengthValidator();
        MinPlainTextLength annotation = Mockito.mock(MinPlainTextLength.class);
        Mockito.when(annotation.min()).thenReturn(min);
        validator.initialize(annotation);
        return validator;
    }

    @Test
    void nullIsValid() {
        assertTrue(validatorWithMin(100).isValid(null, context));
    }

    @Test
    void countsPlainTextNotMarkup() {
        String shortList = "<ul><li>a</li><li>b</li></ul>"; // under 100 visible chars, lots of markup
        assertFalse(validatorWithMin(100).isValid(shortList, context));
    }

    @Test
    void longPlainParagraphPassesEvenWrappedInTags() {
        String content = "<p>" + "x".repeat(100) + "</p>";
        assertTrue(validatorWithMin(100).isValid(content, context));
    }

    @Test
    void exactlyAtTheThresholdPasses() {
        assertTrue(validatorWithMin(5).isValid("<p>12345</p>", context));
    }

    @Test
    void oneCharacterUnderFails() {
        assertFalse(validatorWithMin(5).isValid("<p>1234</p>", context));
    }
}
