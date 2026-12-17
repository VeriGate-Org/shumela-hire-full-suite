package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.ScreeningAnswer;
import com.arthmatic.shumelahire.entity.ScreeningQuestion;
import com.arthmatic.shumelahire.repository.ScreeningAnswerDataRepository;
import com.arthmatic.shumelahire.repository.ScreeningQuestionDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.ScreeningAnswerItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the ScreeningAnswer entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     SCREENING_ANSWER#{id}
 *   GSI2PK: SA_APP#{applicationId}                                        GSI2SK: SCREENING_ANSWER#{screeningQuestionId}
 *   GSI4PK: SA_APPQ#{tenantId}#{applicationId}#{screeningQuestionId}      GSI4SK: SCREENING_ANSWER#{id}
 * </pre>
 */
@Repository
public class DynamoScreeningAnswerRepository extends DynamoRepository<ScreeningAnswerItem, ScreeningAnswer>
        implements ScreeningAnswerDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final ScreeningQuestionDataRepository questionRepository;

    public DynamoScreeningAnswerRepository(DynamoDbClient dynamoDbClient,
                                            DynamoDbEnhancedClient enhancedClient,
                                            String dynamoDbTableName,
                                            ScreeningQuestionDataRepository questionRepository) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, ScreeningAnswerItem.class);
        this.questionRepository = questionRepository;
    }

    @Override
    protected String entityType() {
        return "SCREENING_ANSWER";
    }

    // -- ScreeningAnswerDataRepository implementation -------------------------

    @Override
    public List<ScreeningAnswer> findByApplicationId(String applicationId) {
        return queryGsiAll("GSI2", "SA_APP#" + applicationId);
    }

    @Override
    public Optional<ScreeningAnswer> findByApplicationIdAndScreeningQuestionId(String applicationId, String screeningQuestionId) {
        String tenantId = currentTenantId();
        return findByGsiUnique("GSI4", "SA_APPQ#" + tenantId + "#" + applicationId + "#" + screeningQuestionId);
    }

    @Override
    public List<ScreeningAnswer> findByApplicationIdOrderedByQuestionDisplay(String applicationId) {
        return findByApplicationId(applicationId).stream()
                .sorted(Comparator.comparing(
                        a -> a.getScreeningQuestion() != null && a.getScreeningQuestion().getDisplayOrder() != null
                                ? a.getScreeningQuestion().getDisplayOrder() : Integer.MAX_VALUE))
                .collect(Collectors.toList());
    }

    @Override
    public long countMissingRequiredAnswersByApplicationId(String applicationId) {
        return findByApplicationId(applicationId).stream()
                .filter(a -> a.getScreeningQuestion() != null
                        && Boolean.TRUE.equals(a.getScreeningQuestion().getIsRequired())
                        && (a.getAnswerValue() == null || a.getAnswerValue().isBlank()))
                .count();
    }

    @Override
    public long countInvalidAnswersByApplicationId(String applicationId) {
        return findByApplicationId(applicationId).stream()
                .filter(a -> Boolean.FALSE.equals(a.getIsValid()))
                .count();
    }

    @Override
    public long countRequiredAnswersByApplicationId(String applicationId) {
        return findByApplicationId(applicationId).stream()
                .filter(a -> a.getScreeningQuestion() != null
                        && Boolean.TRUE.equals(a.getScreeningQuestion().getIsRequired()))
                .count();
    }

    @Override
    public long countTotalAnswersByApplicationId(String applicationId) {
        return findByApplicationId(applicationId).size();
    }

    @Override
    public List<ScreeningAnswer> findValidAnswersByJobPostingId(String jobPostingId) {
        Set<String> questionIds = questionIdsForJobPosting(jobPostingId);
        return findAll().stream()
                .filter(a -> Boolean.TRUE.equals(a.getIsValid())
                        && a.getScreeningQuestion() != null
                        && questionIds.contains(a.getScreeningQuestion().getId()))
                .collect(Collectors.toList());
    }

    @Override
    public List<ScreeningAnswer> findByJobPostingId(String jobPostingId) {
        // Register #44's export must show every answer, not only the ones that already passed
        // format validation — so no isValid filter here, unlike findValidAnswersByJobPostingId.
        Set<String> questionIds = questionIdsForJobPosting(jobPostingId);
        return findAll().stream()
                .filter(a -> a.getScreeningQuestion() != null
                        && questionIds.contains(a.getScreeningQuestion().getId()))
                .collect(Collectors.toList());
    }

    /**
     * Resolves to the questions for a job posting rather than filtering on
     * {@code ScreeningAnswer.getScreeningQuestion().getJobPostingId()} directly: {@code toEntity()}
     * below only ever hydrates the question side of that relationship as an id-only stub (see its
     * comment), so {@code jobPostingId} is always null on an answer's question and a filter on it
     * would silently match nothing — the defect both callers of this helper previously had.
     */
    private Set<String> questionIdsForJobPosting(String jobPostingId) {
        return questionRepository.findByJobPostingId(jobPostingId).stream()
                .map(ScreeningQuestion::getId)
                .collect(Collectors.toSet());
    }

    @Override
    public void deleteByApplicationId(String applicationId) {
        List<ScreeningAnswer> answers = findByApplicationId(applicationId);
        for (ScreeningAnswer answer : answers) {
            deleteById(answer.getId());
        }
    }

    @Override
    public boolean existsByApplicationIdAndScreeningQuestionId(String applicationId, String screeningQuestionId) {
        return findByApplicationIdAndScreeningQuestionId(applicationId, screeningQuestionId).isPresent();
    }

    // -- Conversion: ScreeningAnswerItem <-> ScreeningAnswer ------------------

    @Override
    protected ScreeningAnswer toEntity(ScreeningAnswerItem item) {
        var entity = new ScreeningAnswer();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        if (item.getApplicationId() != null) {
            entity.setApplicationId(item.getApplicationId());
        }
        // FK: ScreeningQuestion is stored as ID only; set a stub with the ID
        if (item.getScreeningQuestionId() != null) {
            var question = new ScreeningQuestion();
            question.setId(item.getScreeningQuestionId());
            entity.setScreeningQuestion(question);
        }
        entity.setAnswerValue(item.getAnswerValue());
        entity.setAnswerFileUrl(item.getAnswerFileUrl());
        entity.setAnswerFileName(item.getAnswerFileName());
        entity.setIsValid(item.getIsValid());
        entity.setValidationMessage(item.getValidationMessage());
        if (item.getAnsweredAt() != null) {
            entity.setAnsweredAt(TimestampUtils.parseTimestamp(item.getAnsweredAt()));
        }
        return entity;
    }

    @Override
    protected ScreeningAnswerItem toItem(ScreeningAnswer entity) {
        var item = new ScreeningAnswerItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();
        String applicationId = entity.getApplicationId() != null ? entity.getApplicationId() : "";
        String questionId = entity.getScreeningQuestion() != null && entity.getScreeningQuestion().getId() != null
                ? entity.getScreeningQuestion().getId() : "";

        // Table keys
        item.setPk("TENANT#" + tenantId);
        item.setSk("SCREENING_ANSWER#" + id);

        // GSI2: Application FK lookup
        item.setGsi2pk("SA_APP#" + applicationId);
        item.setGsi2sk("SCREENING_ANSWER#" + questionId);

        // GSI4: Unique constraint on application + question
        item.setGsi4pk("SA_APPQ#" + tenantId + "#" + applicationId + "#" + questionId);
        item.setGsi4sk("SCREENING_ANSWER#" + id);

        // Entity fields
        item.setId(id);
        item.setTenantId(tenantId);
        item.setApplicationId(applicationId);
        item.setScreeningQuestionId(questionId);
        item.setAnswerValue(entity.getAnswerValue());
        item.setAnswerFileUrl(entity.getAnswerFileUrl());
        item.setAnswerFileName(entity.getAnswerFileName());
        item.setIsValid(entity.getIsValid());
        item.setValidationMessage(entity.getValidationMessage());
        if (entity.getAnsweredAt() != null) {
            item.setAnsweredAt(entity.getAnsweredAt().format(ISO_FMT));
        }

        return item;
    }
}
