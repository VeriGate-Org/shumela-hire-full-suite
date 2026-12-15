package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.JobAdTemplateCreateRequest;
import com.arthmatic.shumelahire.dto.JobAdTemplateResponse;
import com.arthmatic.shumelahire.dto.JobAdTemplateUpdateRequest;
import com.arthmatic.shumelahire.entity.JobAdTemplate;
import com.arthmatic.shumelahire.repository.JobAdTemplateDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * JobAdTemplate's intro/responsibilities/requirements/benefits are rich-text HTML now, authored
 * through the same Tiptap toolbar as everywhere else — this is the server-side defense against a
 * direct API call bypassing it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobAdTemplateSanitizationTest {

    @Mock
    private JobAdTemplateDataRepository templateRepository;

    private JobAdTemplateService service;

    @BeforeEach
    void setUp() {
        service = new JobAdTemplateService();
        ReflectionTestUtils.setField(service, "templateRepository", templateRepository);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());

        when(templateRepository.save(any(JobAdTemplate.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void createStripsScriptTagsFromEveryContentField() {
        JobAdTemplateCreateRequest request = new JobAdTemplateCreateRequest();
        request.setName("Standard ad");
        request.setIntro("<p>Intro</p><script>alert(1)</script>");
        request.setResponsibilities("<ul><li>Resp</li></ul><script>alert(2)</script>");
        request.setRequirements("<p>Req</p><img src=x onerror=alert(3)>");
        request.setBenefits("<p>Benefit</p><script>alert(4)</script>");

        JobAdTemplateResponse response = service.createTemplate(request);

        assertEquals("<p>Intro</p>", response.getIntro());
        assertEquals("<ul><li>Resp</li></ul>", response.getResponsibilities());
        assertEquals("<p>Req</p>", response.getRequirements());
        assertEquals("<p>Benefit</p>", response.getBenefits());
    }

    @Test
    void updateStripsScriptTagsFromEveryContentField() {
        JobAdTemplate existing = new JobAdTemplate();
        existing.setId("template-1");
        when(templateRepository.findById("template-1")).thenReturn(Optional.of(existing));

        JobAdTemplateUpdateRequest request = new JobAdTemplateUpdateRequest();
        request.setIntro("<p>New intro</p><script>alert(1)</script>");

        JobAdTemplateResponse response = service.updateTemplate("template-1", request);

        assertEquals("<p>New intro</p>", response.getIntro());
    }
}
