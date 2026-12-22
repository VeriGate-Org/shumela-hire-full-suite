package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.dto.PublicApplicationRequest;
import com.arthmatic.shumelahire.service.PublicApplicationService;
import com.arthmatic.shumelahire.service.PublicApplicationService.DuplicateApplicationException;
import com.arthmatic.shumelahire.service.PublicApplicationService.JobNotOpenException;
import com.arthmatic.shumelahire.service.PublicApplicationService.Result;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Apply for an advertised role without an account — the TalentLink-style public application form.
 *
 * <p>POST /api/public/applications, multipart: an {@code application} part holding
 * {@link PublicApplicationRequest} as JSON, a {@code cv} file part, optionally up to five
 * {@code qualifications} file parts (certificates or transcripts), and optionally a
 * {@code rightToWorkProof} file part — required by the service layer whenever the declared
 * {@code rightToWorkStatus} is not {@code SOUTH_AFRICAN_CITIZEN} (register #55). Public like the
 * rest of /api/public/**, tenant-resolved like candidate registration, and rate limited per
 * client.</p>
 */
@RestController
@RequestMapping("/api/public/applications")
public class PublicApplicationController {

    private static final Logger logger = LoggerFactory.getLogger(PublicApplicationController.class);

    private final PublicApplicationService publicApplicationService;
    private final Validator validator;

    public PublicApplicationController(PublicApplicationService publicApplicationService, Validator validator) {
        this.publicApplicationService = publicApplicationService;
        this.validator = validator;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> apply(@RequestPart("application") PublicApplicationRequest request,
                                   @RequestPart(value = "cv", required = false) MultipartFile cv,
                                   @RequestPart(value = "qualifications", required = false)
                                   List<MultipartFile> qualifications,
                                   @RequestPart(value = "rightToWorkProof", required = false)
                                   MultipartFile rightToWorkProof) {
        ResponseEntity<?> invalid = validationProblem(validator, request);
        if (invalid != null) return invalid;

        try {
            return created(publicApplicationService.apply(request, cv, qualifications, rightToWorkProof));
        } catch (DuplicateApplicationException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(e.getMessage()));
        } catch (JobNotOpenException e) {
            return ResponseEntity.status(HttpStatus.GONE).body(new ErrorResponse(e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error filing public application for job {}", request.getJobId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("We could not submit your application. Please try again."));
        }
    }

    /**
     * Every rule the form breaks, in one readable message — rather than Spring's generic 400 for a
     * multipart part. Null when the form is valid. Shared with the signed-in form endpoint.
     */
    static ResponseEntity<?> validationProblem(Validator validator, PublicApplicationRequest request) {
        Set<ConstraintViolation<PublicApplicationRequest>> violations = validator.validate(request);
        if (violations.isEmpty()) return null;
        List<String> messages = violations.stream()
                .sorted(Comparator.comparing(v -> v.getPropertyPath().toString()))
                .map(ConstraintViolation::getMessage)
                .distinct()
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", String.join(" ", messages));
        body.put("errors", messages);
        return ResponseEntity.badRequest().body(body);
    }

    static ResponseEntity<?> created(Result result) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("applicationId", result.applicationId());
        body.put("referenceNumber", result.referenceNumber());
        body.put("jobTitle", result.jobTitle());
        body.put("hasAccount", result.hasAccount());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }
}
