package com.arthmatic.shumelahire.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Binds and validates the exact JSON the create-job-posting form sends.
 *
 * <p>{@code @NotBlank(message = "Job title is required")} sat on {@code requisitionId}, not
 * {@code title} — so {@code title} had no validation at all, and every create request without a
 * {@code requisitionId} (which is every one, until the Requisition-to-JobPosting linkage was wired
 * up) was rejected with the misleading message "Job title is required". No test exercised this DTO
 * before, so nothing caught it.</p>
 */
class JobPostingCreateRequestValidationTest {

    /** What the ordinary create form sends: no requisitionId, a 100+ character description. */
    private static final String CREATE_REQUEST_JSON = """
            {
              "title": "Dealmaker",
              "department": "Corporate Finance",
              "location": "Sandton",
              "employmentType": "FULL_TIME",
              "experienceLevel": "MID_LEVEL",
              "description": "This role is responsible for originating, structuring and executing transactions across the corporate finance portfolio, working closely with deal teams."
            }
            """;

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private JobPostingCreateRequest bind(String json) throws Exception {
        return mapper.readValue(json, JobPostingCreateRequest.class);
    }

    private Set<String> violations(JobPostingCreateRequest request) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            return validator.validate(request).stream()
                    .map(ConstraintViolation::getPropertyPath)
                    .map(Object::toString)
                    .collect(Collectors.toSet());
        }
    }

    @Test
    @DisplayName("The ordinary create payload — no requisitionId — has zero violations")
    void ordinaryCreateHasNoViolations() throws Exception {
        JobPostingCreateRequest request = bind(CREATE_REQUEST_JSON);

        assertEquals(Set.of(), violations(request),
                "a violation here means every standalone job posting creation 400s, which is "
                        + "exactly the bug this test exists for");
    }

    @Test
    @DisplayName("Omitting the title is refused, with the title named as the problem")
    void missingTitleIsRefused() throws Exception {
        String json = CREATE_REQUEST_JSON.replace("\"title\": \"Dealmaker\",", "");
        JobPostingCreateRequest request = bind(json);

        assertTrue(violations(request).contains("title"),
                "title has zero validation today if this still passes — the constraint was "
                        + "misplaced onto requisitionId instead");
    }

    @Test
    @DisplayName("A requisitionId is accepted, and still passes validation")
    void requisitionIdIsAcceptedAndStillValid() throws Exception {
        String json = CREATE_REQUEST_JSON.replace(
                "\"title\": \"Dealmaker\",",
                "\"requisitionId\": \"f0a490f9-f330-43fb-8a50-a0a9f474e11d\", \"title\": \"Dealmaker\",");
        JobPostingCreateRequest request = bind(json);

        assertEquals("f0a490f9-f330-43fb-8a50-a0a9f474e11d", request.getRequisitionId());
        assertEquals(Set.of(), violations(request));
    }
}
