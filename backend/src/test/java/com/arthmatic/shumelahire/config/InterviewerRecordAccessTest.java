package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An interviewer may read a candidate record and change nothing — except their own application.
 *
 * <p>A hiring manager sends a panel member the candidate's link before an interview, and that link
 * used to answer 403 — which makes the record's whole reason for having an address useless. Reading
 * is now permitted; every write route still excludes the role, and that half matters more than the
 * first, so it is pinned here rather than left to review.
 *
 * <p>Register #140 added one deliberate, narrow exception: an interviewer is also a person who can
 * apply for an internal vacancy, and submit/withdraw now admit them — but only for their own
 * application, never anyone else's. {@link #writesStillExcludeInterviewerExceptOwnApplication}
 * still asserts the absolute rule everywhere else; it only carves out those two routes, and only
 * when withdraw's grant is scoped by {@code @applicantAccess.ownsApplication} rather than bare role.
 *
 * <p>Reads the source, because the risk is a divergence between three files: Spring evaluates the
 * URL rule before any {@code @PreAuthorize}, so where the two disagree the annotation is decoration.
 */
class InterviewerRecordAccessTest {

    private static final Path CONTROLLER =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/ApplicationController.java");
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    @Test
    @DisplayName("Both security configs let an interviewer reach the applications API")
    void urlRulesAdmitInterviewer() throws IOException {
        for (Path config : CONFIGS) {
            Matcher m = Pattern.compile(
                    "\"/api/applications/\\*\\*\"\\)\\)\\s*\\.hasAnyRole\\(([^)]*)\\)")
                    .matcher(read(config));
            assertTrue(m.find(), config.getFileName() + ": no /api/applications/** rule found");
            assertTrue(m.group(1).contains("INTERVIEWER"),
                    config.getFileName() + " omits INTERVIEWER, so the annotation would never be reached");
        }
    }

    @Test
    @DisplayName("Reading one application admits the interviewer")
    void readAdmitsInterviewer() throws IOException {
        String source = read(CONTROLLER);
        int at = source.indexOf("public ResponseEntity<?> getApplication(");
        assertTrue(at > 0, "getApplication not found — did it move?");

        String preceding = source.substring(Math.max(0, at - 400), at);
        assertTrue(preceding.contains("INTERVIEWER"),
                "the single-application read must admit INTERVIEWER");
    }

    @Test
    @DisplayName("No write route admits the interviewer, except their own application")
    void writesStillExcludeInterviewerExceptOwnApplication() throws IOException {
        String source = read(CONTROLLER);
        // From each mapping annotation to the method it guards, whatever sits between — including
        // a multi-line @PreAuthorize built from concatenated strings, which a paren-balanced regex
        // cannot walk once one of those strings itself contains a call like ownsApplication(...).
        Matcher mapping = Pattern.compile("@(Post|Put|Patch|Delete)Mapping(\\([^\\n]*\\))?\\n").matcher(source);

        int checked = 0;
        int interviewerWrites = 0;
        while (mapping.find()) {
            int methodAt = source.indexOf("public ResponseEntity", mapping.end());
            assertTrue(methodAt > 0, "no method declaration after " + mapping.group(0));
            String block = source.substring(mapping.start(), methodAt);
            checked++;
            if (!block.contains("INTERVIEWER")) {
                continue;
            }
            interviewerWrites++;
            String mappingArgs = mapping.group(2) == null ? "" : mapping.group(2);
            if (mappingArgs.isEmpty()) {
                // submitApplication: no existing id to scope by. ApplicationController
                // .resolveApplicantForSubmission is what refuses an interviewer naming anyone but
                // themselves — the same guard Applicant and Employee already had.
                continue;
            }
            assertTrue(mappingArgs.contains("/{id}/withdraw") && block.contains("ownsApplication"),
                    "a write route admits INTERVIEWER without scoping it to their own application: "
                            + block.replaceAll("\\s+", " "));
        }
        assertTrue(checked >= 4, "expected to inspect several write routes, saw " + checked);
        assertEquals(2, interviewerWrites,
                "expected exactly submit and withdraw to admit INTERVIEWER — anything else is a "
                        + "wider grant than register #140 decided");
    }
}
