package com.arthmatic.shumelahire.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Register #55: the six real South African citizenship / right-to-work categories, captured
 * separately from the voluntary, reporting-only EE {@code Applicant.citizenshipStatus} field.
 */
class RightToWorkStatusTest {

    @Test
    @DisplayName("The six expected values exist, with naturalised citizenship distinct from birthright citizenship")
    void valuesAreTheSixExpectedCategories() {
        assertThat(RightToWorkStatus.values()).containsExactly(
                RightToWorkStatus.SOUTH_AFRICAN_CITIZEN,
                RightToWorkStatus.NATURALIZED_SA_CITIZEN,
                RightToWorkStatus.PERMANENT_RESIDENT,
                RightToWorkStatus.WORK_PERMIT_VISA_HOLDER,
                RightToWorkStatus.ASYLUM_SEEKER,
                RightToWorkStatus.FOREIGN_NATIONAL_OTHER);
    }

    @Test
    @DisplayName("SOUTH_AFRICAN_CITIZEN and NATURALIZED_SA_CITIZEN are distinct values")
    void naturalizedIsNotTheSameAsBirthright() {
        assertThat(RightToWorkStatus.SOUTH_AFRICAN_CITIZEN).isNotEqualTo(RightToWorkStatus.NATURALIZED_SA_CITIZEN);
    }
}
