package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;
import com.arthmatic.shumelahire.repository.ContractTemplateDataRepository;
import com.arthmatic.shumelahire.repository.EmployeeDocumentDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Exactly one {@link ESignatureService} must be wired, whatever the configuration.
 * <p>
 * DocuSignService previously carried {@code matchIfMissing = true}, so any provider
 * value other than "docusign" left no implementation at all and the application
 * context failed on the controller's required dependency.
 */
class ESignatureProviderSelectionTest {

    // Registered as component classes, not @Bean methods, so the class-level
    // @ConditionalOnProperty on each implementation is actually evaluated.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(StubDependencies.class, LocalESignatureService.class, DocuSignService.class,
            KofaxSignDocService.class);

    @Test
    void defaultsToTheSimulatedProvider() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(ESignatureService.class)).hasSize(1);
            assertThat(context).hasSingleBean(LocalESignatureService.class);
            assertThat(context).doesNotHaveBean(DocuSignService.class);
            assertThat(context).doesNotHaveBean(KofaxSignDocService.class);
        });
    }

    @Test
    void localProviderSelectsTheSimulatedImplementation() {
        runner.withPropertyValues("esignature.provider=local").run(context -> {
            assertThat(context).hasSingleBean(LocalESignatureService.class);
            assertThat(context).doesNotHaveBean(DocuSignService.class);
            assertThat(context).doesNotHaveBean(KofaxSignDocService.class);
        });
    }

    @Test
    void docusignProviderSelectsTheRealImplementation() {
        runner.withPropertyValues(
            "esignature.provider=docusign",
            "docusign.base-url=https://demo.docusign.net/restapi",
            "docusign.account-id=acct",
            "docusign.integration-key=key",
            "docusign.secret-key=secret",
            "docusign.user-id=user"
        ).run(context -> {
            assertThat(context.getBeansOfType(ESignatureService.class)).hasSize(1);
            assertThat(context).hasSingleBean(DocuSignService.class);
            assertThat(context).doesNotHaveBean(LocalESignatureService.class);
            assertThat(context).doesNotHaveBean(KofaxSignDocService.class);
        });
    }

    @Test
    void kofaxProviderSelectsTheRealImplementation() {
        runner.withPropertyValues(
            "esignature.provider=kofax",
            "kofax.base-url=https://signdoc.idc.example/signdoc",
            "kofax.username=svc-shumelahire",
            "kofax.password=secret"
        ).run(context -> {
            assertThat(context.getBeansOfType(ESignatureService.class)).hasSize(1);
            assertThat(context).hasSingleBean(KofaxSignDocService.class);
            assertThat(context).doesNotHaveBean(LocalESignatureService.class);
            assertThat(context).doesNotHaveBean(DocuSignService.class);
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class StubDependencies {
        @Bean
        OfferDataRepository offerDataRepository() {
            return mock(OfferDataRepository.class);
        }

        @Bean
        EmployeeDocumentDataRepository employeeDocumentDataRepository() {
            return mock(EmployeeDocumentDataRepository.class);
        }

        @Bean
        ConsentRequestDataRepository consentRequestDataRepository() {
            return mock(ConsentRequestDataRepository.class);
        }

        @Bean
        FileStorageService fileStorageService() {
            return mock(FileStorageService.class);
        }

        // FileStorageService field-injects this even when the bean itself is a mock.
        @Bean
        StorageService storageService() {
            return mock(StorageService.class);
        }

        @Bean
        ESignatureEventApplier eSignatureEventApplier() {
            return new ESignatureEventApplier();
        }

        // ContractDocumentService's own @Autowired fields still get Spring's post-processing
        // treatment even though the bean instance below is a Mockito mock — field injection
        // metadata comes from the class, not from how the instance was constructed — so each of
        // these needs a stub too.
        @Bean
        ContractDocumentService contractDocumentService() {
            return mock(ContractDocumentService.class);
        }

        @Bean
        ContractTemplateDataRepository contractTemplateDataRepository() {
            return mock(ContractTemplateDataRepository.class);
        }

        @Bean
        ApplicantDataRepository applicantDataRepository() {
            return mock(ApplicantDataRepository.class);
        }

        @Bean
        ApplicationDataRepository applicationDataRepository() {
            return mock(ApplicationDataRepository.class);
        }

        @Bean
        JobPostingDataRepository jobPostingDataRepository() {
            return mock(JobPostingDataRepository.class);
        }

        @Bean
        RequisitionDataRepository requisitionDataRepository() {
            return mock(RequisitionDataRepository.class);
        }

        @Bean
        JobProfileVersionDataRepository jobProfileVersionDataRepository() {
            return mock(JobProfileVersionDataRepository.class);
        }

        @Bean
        TenantDataRepository tenantDataRepository() {
            return mock(TenantDataRepository.class);
        }
    }
}
