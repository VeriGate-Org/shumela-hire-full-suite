package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.dto.PublicApplicationRequest;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.service.PublicApplicationService;
import com.arthmatic.shumelahire.service.PublicApplicationService.DuplicateApplicationException;
import com.arthmatic.shumelahire.service.PublicApplicationService.JobNotOpenException;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;

/**
 * The application form for a signed-in applicant: the same questions, CV and qualifications as
 * the public form ({@link PublicApplicationController}), filed against the caller's own applicant
 * record. Their answers update their profile, so the form is also how a candidate keeps it current.
 *
 * <p>POST /api/applications/form, multipart: {@code application} (JSON), {@code cv}, and optional
 * {@code qualifications}. The applicant is resolved from the session; nothing in the payload can
 * name someone else.</p>
 */
@RestController
@RequestMapping("/api/applications/form")
public class ApplicationFormController {

    private static final Logger logger = LoggerFactory.getLogger(ApplicationFormController.class);

    private final PublicApplicationService publicApplicationService;
    private final ApplicantDataRepository applicantRepository;
    private final Validator validator;

    public ApplicationFormController(PublicApplicationService publicApplicationService,
                                     ApplicantDataRepository applicantRepository,
                                     Validator validator) {
        this.publicApplicationService = publicApplicationService;
        this.applicantRepository = applicantRepository;
        this.validator = validator;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('APPLICANT')")
    public ResponseEntity<?> apply(@RequestPart("application") PublicApplicationRequest request,
                                   @RequestPart(value = "cv", required = false) MultipartFile cv,
                                   @RequestPart(value = "qualifications", required = false)
                                   List<MultipartFile> qualifications,
                                   @RequestPart(value = "rightToWorkProof", required = false)
                                   MultipartFile rightToWorkProof,
                                   Authentication authentication) {
        String email = authenticatedEmail(authentication);
        if (email == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new ErrorResponse("Your session does not carry an email address."));
        }
        // The form requires an email; the account's is the one that counts.
        request.setEmail(email);

        ResponseEntity<?> invalid = PublicApplicationController.validationProblem(validator, request);
        if (invalid != null) return invalid;

        try {
            Applicant applicant = applicantRepository.findByEmail(email.toLowerCase(Locale.ROOT))
                    .or(() -> applicantRepository.findByEmail(email))
                    .orElseThrow(() -> new IllegalArgumentException("Your applicant profile could not be found."));
            return PublicApplicationController.created(
                    publicApplicationService.applyAsApplicant(
                            applicant.getId(), request, cv, qualifications, rightToWorkProof));
        } catch (DuplicateApplicationException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(e.getMessage()));
        } catch (JobNotOpenException e) {
            return ResponseEntity.status(HttpStatus.GONE).body(new ErrorResponse(e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error filing signed-in application for job {}", request.getJobId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("We could not submit your application. Please try again."));
        }
    }

    private static String authenticatedEmail(Authentication authentication) {
        if (authentication == null) return null;
        if (authentication.getPrincipal() instanceof Jwt jwt) return jwt.getClaimAsString("email");
        if (authentication.getPrincipal() instanceof User user) return user.getEmail();
        return null;
    }
}
