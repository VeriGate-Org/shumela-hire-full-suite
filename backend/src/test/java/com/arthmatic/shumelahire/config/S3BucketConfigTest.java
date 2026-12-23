package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The storage bucket the application reads has to be the one the infrastructure sets.
 *
 * <p><b>This exists because the two disagreed in production and nothing noticed.</b>
 * {@code application.yml} resolved the bucket from {@code S3_BUCKET}; the CDK stack injects it as
 * {@code S3_DOCUMENTS_BUCKET}. Nothing anywhere set {@code S3_BUCKET}, so the property fell through
 * to its literal default — a bucket outside the stack, which the Lambda role is not granted on —
 * while the real provisioned bucket sat empty. Dev escaped only because
 * {@code application-cloud.yml} happens to override the same key; prod had no override.
 *
 * <p>A name mismatch between config and infrastructure is invisible in review (both files are
 * individually correct), invisible at compile time, and invisible in every test that stubs storage.
 * It shows up only as a runtime failure in a deployed environment, which is the most expensive
 * place to find it. This reads both sides and compares them.
 *
 * <p>Deliberately a text check against the CDK source rather than a synthesized template: the
 * point is to fail the moment the two spellings drift apart, with no build step in between.
 */
class S3BucketConfigTest {

    private static final Path APPLICATION_YML = Path.of("src/main/resources/application.yml");
    private static final Path SERVERLESS_STACK = Path.of("../infra/cdk/ShumelaHireServerlessStack.cs");

    /** The env var names `s3.bucket` resolves from, outermost first. */
    private java.util.List<String> bucketEnvVarsInConfig() throws IOException {
        String yml = Files.readString(APPLICATION_YML);
        Matcher line = Pattern.compile("^\\s*bucket:\\s*(.+)$", Pattern.MULTILINE).matcher(yml);
        assertTrue(line.find(), "application.yml no longer declares an s3 bucket property");

        java.util.List<String> names = new java.util.ArrayList<>();
        Matcher placeholder = Pattern.compile("\\$\\{([A-Z0-9_]+)").matcher(line.group(1));
        while (placeholder.find()) {
            names.add(placeholder.group(1));
        }
        return names;
    }

    @Test
    @DisplayName("The bucket resolves from the variable the CDK stack actually sets")
    void configReadsTheVariableTheStackSets() throws IOException {
        String stack = Files.readString(SERVERLESS_STACK);
        Matcher assigned = Pattern.compile("\\[\"(S3_[A-Z_]+)\"\\]\\s*=").matcher(stack);

        java.util.Set<String> setByStack = new java.util.LinkedHashSet<>();
        while (assigned.find()) {
            setByStack.add(assigned.group(1));
        }
        assertTrue(setByStack.contains("S3_DOCUMENTS_BUCKET"),
                "the stack no longer sets S3_DOCUMENTS_BUCKET; found " + setByStack);

        assertTrue(bucketEnvVarsInConfig().contains("S3_DOCUMENTS_BUCKET"),
                "application.yml's s3.bucket must resolve from a variable the stack sets "
                        + setByStack + " — it reads " + bucketEnvVarsInConfig()
                        + ", so a deployed environment would fall through to the literal default");
    }

    @Test
    @DisplayName("Every profile that overrides the bucket also honours that variable")
    void profileOverridesHonourTheSameVariable() throws IOException {
        for (String profile : new String[]{"application-cloud.yml", "application-prod.yml"}) {
            Path path = Path.of("src/main/resources/" + profile);
            String yml = Files.readString(path);
            Matcher line = Pattern.compile("^\\s*bucket:\\s*(.+)$", Pattern.MULTILINE).matcher(yml);
            // A profile with no override inherits the base, which the test above already covers.
            if (!line.find()) continue;

            assertTrue(line.group(1).contains("S3_DOCUMENTS_BUCKET"),
                    profile + " overrides s3.bucket but does not resolve S3_DOCUMENTS_BUCKET ("
                            + line.group(1).trim() + "), so it would ignore the stack's own bucket");
        }
    }

    @Test
    @DisplayName("A hand-set S3_BUCKET still wins, so an environment can override by hand")
    void handSetOverrideStillTakesPrecedence() throws IOException {
        assertEquals("S3_BUCKET", bucketEnvVarsInConfig().get(0),
                "S3_BUCKET should remain the outermost placeholder so it overrides the stack value");
    }
}
