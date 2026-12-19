package com.arthmatic.shumelahire.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationReferenceTest {

    @Test
    void readsAsPrefixYearAndAnEightCharacterCode() {
        String reference = ApplicationReference.of("87173b20-59d8-4c1e-9f1a-2d3c4b5a6f70",
                LocalDateTime.of(2026, 12, 19, 10, 0));
        assertThat(reference).matches("APP-2026-[0-9A-HJKMNP-TV-Z]{8}");
    }

    @Test
    void isStableForTheSameApplication() {
        LocalDateTime when = LocalDateTime.of(2026, 3, 1, 9, 0);
        assertThat(ApplicationReference.of("abc", when)).isEqualTo(ApplicationReference.of("abc", when));
    }

    @Test
    void neverUsesLettersThatReadAsDigits() {
        for (int i = 0; i < 2000; i++) {
            assertThat(ApplicationReference.code(UUID.randomUUID().toString())).doesNotContain("I", "L", "O", "U");
        }
    }

    @Test
    void distinctApplicationsGetDistinctCodes() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 20_000; i++) {
            codes.add(ApplicationReference.code(UUID.randomUUID().toString()));
        }
        assertThat(codes).hasSize(20_000);
    }

    @Test
    void omitsTheYearWhenTheDateIsUnknownAndNothingWithoutAnId() {
        assertThat(ApplicationReference.of("abc", null)).matches("APP-[0-9A-Z]{8}");
        assertThat(ApplicationReference.of(null, LocalDateTime.now())).isNull();
    }
}
