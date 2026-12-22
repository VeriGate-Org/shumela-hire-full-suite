package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Everything that names the Employee role, listed.
 *
 * <p>An employee signs in to view and apply for internal jobs, and nothing else. HR self-service
 * used to be open to the role with no check on whose record was asked for, bank details included.
 * Interviewing is a separate role. A new endpoint for employees has to be added here on purpose.
 */
class EmployeeRoleAuthorisationTest {

    private static final Path CONTROLLERS = Path.of("src/main/java/com/arthmatic/shumelahire/controller");
    private static final Pattern MAPPING = Pattern.compile("@(Get|Post|Put|Patch|Delete)Mapping\\b");
    private static final Pattern METHOD = Pattern.compile("^    public [^;{=]*?\\b(\\w+)\\(", Pattern.MULTILINE);

    private static final Set<String> ALLOWED = Set.of(
            "ApplicantController.createApplicant",
            "ApplicationController.canApplicantApplyForJob",
            "ApplicationController.submitApplication",
            "ApplicationController.withdrawApplication",
            "CvUploadController.upload",
            "OfferController.acceptOffer",
            "OfferController.declineOffer",
            "OfferController.getNegotiationStatusOptions",
            "OfferController.getOffer",
            "OfferController.getOfferStatusOptions",
            "OfferController.getOfferTypeOptions",
            "OfferController.recordCandidateViewed",
            "OfferController.startNegotiation",
            "PopiaComplianceController.createOwnDsar",
            "ScreeningController.getAnswersByApplication",
            "ScreeningController.getQuestionsByJobPosting",
            "ScreeningController.saveAnswer",
            "ScreeningController.saveBulkAnswers");

    /** Endpoints that name the role, on the method or through a class rule the method inherits. */
    private Set<String> admitted() throws IOException {
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(CONTROLLERS)) {
            for (Path file : files.filter(f -> f.toString().endsWith("Controller.java")).toList()) {
                String source = Files.readString(file).replace("\r\n", "\n");
                int body = source.indexOf("\npublic class ");
                if (body < 0) continue;
                boolean classAdmits = lastRule(source.substring(0, body)).contains("'EMPLOYEE'");
                String name = file.getFileName().toString().replace(".java", "");
                int from = body;
                Matcher method = METHOD.matcher(source);
                method.region(body, source.length());
                while (method.find()) {
                    String above = source.substring(from, method.start());
                    above = above.substring(above.lastIndexOf("\n    }\n") + 1);
                    from = method.end();
                    Matcher mapping = MAPPING.matcher(above);
                    if (!mapping.find()) continue;
                    String own = lastRule(above);
                    if (own.isEmpty() ? classAdmits : own.contains("'EMPLOYEE'")) {
                        found.add(name + "." + method.group(1));
                    }
                }
            }
        }
        return found;
    }

    private String lastRule(String text) {
        int at = text.lastIndexOf("@PreAuthorize(");
        return at < 0 ? "" : text.substring(at);
    }

    @Test
    @DisplayName("An employee can apply for a job and follow that application, and nothing more")
    void exactlyThese() throws IOException {
        assertEquals(new TreeSet<>(ALLOWED), admitted());
    }
}
