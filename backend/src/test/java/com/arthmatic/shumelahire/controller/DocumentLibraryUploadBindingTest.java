package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.DocumentLibraryCategory;
import com.arthmatic.shumelahire.entity.DocumentLibraryItem;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.DocumentLibraryService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.multipart.MultipartFile;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The upload endpoint's multipart binding, exercised through the real argument resolvers.
 *
 * <p>Register #90 follow-up. In production every interview-guide upload answered
 * {@code 400 "Required request parameter 'title' for method parameter type String is not present"}
 * — confirmed in the prod log group, and the browser was verified (via an intercepted request) to
 * be sending a well-formed body with {@code title} present. The non-file fields were
 * {@code @RequestParam}, which resolves through the servlet <em>parameter map</em>;
 * aws-serverless-java-container does not populate that from a multipart body, while plain Tomcat
 * does — so this failed only once deployed. The file part always arrived because
 * {@code MultipartFile} resolves through the parts map instead.
 *
 * <p><b>What this test can and cannot show.</b> It runs under MockMvc, i.e. the Tomcat-shaped
 * behaviour, so it would pass with either annotation and therefore does <em>not</em> reproduce the
 * production failure. What it does pin is the risk the fix itself introduces: that
 * {@code @RequestPart String} must bind a part carrying <em>no</em> {@code Content-Type}, which is
 * exactly how a browser encodes a plain text field (verified against a real intercepted request).
 * Final confirmation of the fix is a deployed one.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DocumentLibraryUploadBindingTest {

    @Mock private DocumentLibraryService documentLibraryService;
    @Mock private ActorResolver actorResolver;

    @InjectMocks private DocumentLibraryController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(actorResolver.userId(any())).thenReturn(Optional.of("actor-1"));
    }

    /** A text field exactly as a browser encodes it: a named part, no Content-Type of its own. */
    private static MockMultipartFile textPart(String name, String value) {
        return new MockMultipartFile(name, null, null, value.getBytes());
    }

    @Test
    @DisplayName("Every field binds from a browser-shaped multipart body, with no content type on the text parts")
    void bindsBrowserShapedMultipartBody() throws Exception {
        when(documentLibraryService.upload(any(), any(), any(), any(), any()))
                .thenReturn(new DocumentLibraryItem());

        mockMvc.perform(multipart("/api/document-library")
                        .file(new MockMultipartFile("file", "guide.doc", "application/msword", "content".getBytes()))
                        .file(textPart("title", "HR Interview Guide"))
                        .file(textPart("category", "INTERVIEW_GUIDE")))
                .andExpect(status().isCreated());

        ArgumentCaptor<String> titleCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<DocumentLibraryCategory> categoryCaptor =
                ArgumentCaptor.forClass(DocumentLibraryCategory.class);
        verify(documentLibraryService).upload(titleCaptor.capture(), eq(null), categoryCaptor.capture(),
                any(MultipartFile.class), eq("actor-1"));

        assertEquals("HR Interview Guide", titleCaptor.getValue());
        assertEquals(DocumentLibraryCategory.INTERVIEW_GUIDE, categoryCaptor.getValue());
    }

    @Test
    @DisplayName("The optional description binds when present")
    void bindsOptionalDescription() throws Exception {
        when(documentLibraryService.upload(any(), any(), any(), any(), any()))
                .thenReturn(new DocumentLibraryItem());

        mockMvc.perform(multipart("/api/document-library")
                        .file(new MockMultipartFile("file", "guide.doc", "application/msword", "content".getBytes()))
                        .file(textPart("title", "HR Interview Guide"))
                        .file(textPart("description", "The panel's standard guide"))
                        .file(textPart("category", "INTERVIEW_GUIDE")))
                .andExpect(status().isCreated());

        verify(documentLibraryService).upload(eq("HR Interview Guide"), eq("The panel's standard guide"),
                eq(DocumentLibraryCategory.INTERVIEW_GUIDE), any(MultipartFile.class), eq("actor-1"));
    }

    @Test
    @DisplayName("An unrecognised category is a 400, not a 500")
    void unknownCategoryIsBadRequest() throws Exception {
        mockMvc.perform(multipart("/api/document-library")
                        .file(new MockMultipartFile("file", "guide.doc", "application/msword", "content".getBytes()))
                        .file(textPart("title", "HR Interview Guide"))
                        .file(textPart("category", "NOT_A_CATEGORY")))
                .andExpect(status().isBadRequest());
    }
}
