package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.entity.OfferType;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Submitting an offer prompts the HR Managers who can approve it, not the person who submitted it. */
class OfferApprovalPromptTest {

    private final NotificationService notifications = mock(NotificationService.class);
    private OfferService service;
    private Offer offer;

    @BeforeEach
    void setUp() {
        offer = new Offer();
        offer.setId("o1");
        offer.setOfferNumber("OFF-1");
        offer.setJobTitle("Head of Risk");
        offer.setStatus(OfferStatus.DRAFT);
        offer.setOfferType(OfferType.values()[0]);
        offer.setBaseSalary(new BigDecimal("1500000"));
        offer.setStartDate(LocalDate.now().plusMonths(1));
        offer.setContractEndDate(LocalDate.now().plusYears(1));

        OfferDataRepository offers = mock(OfferDataRepository.class);
        when(offers.findById("o1")).thenReturn(Optional.of(offer));
        when(offers.save(any(Offer.class))).thenAnswer(i -> i.getArgument(0));
        UserDataRepository users = mock(UserDataRepository.class);
        List<User> hrManagers = List.of(hr("hr-1", null), hr("hr-2", 2), hr("hr-limited", 1));
        when(users.findByRole(User.Role.HR_MANAGER)).thenReturn(hrManagers);

        service = new OfferService();
        ReflectionTestUtils.setField(service, "offerRepository", offers);
        ReflectionTestUtils.setField(service, "userRepository", users);
        ReflectionTestUtils.setField(service, "auditLogService", mock(AuditLogService.class));
        ReflectionTestUtils.setField(service, "notificationService", notifications);
    }

    private static User hr(String id, Integer level) {
        User user = new User();
        user.setId(id);
        user.setRole(User.Role.HR_MANAGER);
        user.setApprovalLevel(level);
        return user;
    }

    @Test
    @DisplayName("A high-value offer prompts HR Managers, except one an administrator limited to level 1")
    void highValue() {
        offer.setApprovalLevelRequired(2);

        service.submitForApproval("o1", "recruiter-1");

        verify(notifications).notifyApprovalRequired("hr-1", "Offer", "Head of Risk (OFF-1)");
        verify(notifications).notifyApprovalRequired("hr-2", "Offer", "Head of Risk (OFF-1)");
        verifyNoMoreInteractions(notifications);
    }

    @Test
    @DisplayName("A standard offer prompts every HR Manager")
    void standard() {
        offer.setApprovalLevelRequired(1);

        service.submitForApproval("o1", "recruiter-1");

        for (String id : List.of("hr-1", "hr-2", "hr-limited")) {
            verify(notifications).notifyApprovalRequired(id, "Offer", "Head of Risk (OFF-1)");
        }
        verifyNoMoreInteractions(notifications);
    }
}
