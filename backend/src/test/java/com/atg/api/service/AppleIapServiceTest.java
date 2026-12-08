package com.atg.api.service;

import com.atg.api.model.Course;
import com.atg.api.model.PurchaseRequest;
import com.atg.api.model.User;
import com.atg.api.repo.AppleIapTransactionRepository;
import com.atg.api.repo.CourseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppleIapServiceTest {

    private final AppleTransactionVerifier verifier = mock(AppleTransactionVerifier.class);
    private final AppleIapTransactionRepository transactions = mock(AppleIapTransactionRepository.class);
    private final CourseRepository courses = mock(CourseRepository.class);
    private final WalletService wallet = mock(WalletService.class);
    private final AppleIapService service =
            new AppleIapService(verifier, transactions, courses, wallet);

    @Test
    void verifiesAndRecordsCourseProductFromItsCourseId() {
        User user = new User();
        user.setId(7L);
        user.setAppAccountToken("c64e4007-b4b2-44e1-ae47-c3b2a1c9dd88");
        Course course = new Course();
        course.setId(12L);
        course.setPrice(new BigDecimal("19.99"));
        PurchaseRequest purchase = new PurchaseRequest();
        purchase.setUserId(7L);
        purchase.setType(PurchaseRequest.Type.COURSE);
        when(courses.findById(12L)).thenReturn(Optional.of(course));
        when(verifier.verify("signed")).thenReturn(new AppleTransactionVerifier.VerifiedTransaction(
                "123456", "com.atg.atgmobile.course.12", "com.atg.atgmobile", "Sandbox",
                Instant.parse("2026-12-07T10:00:00Z"), null, 19990L, "USD",
                "c64e4007-b4b2-44e1-ae47-c3b2a1c9dd88"));
        when(wallet.recordAppleIapPurchase(user, PurchaseRequest.Type.COURSE, 12L,
                new BigDecimal("19.990"), "USD", "123456",
                java.time.LocalDateTime.ofInstant(Instant.parse("2026-12-07T10:00:00Z"),
                        java.time.ZoneOffset.UTC))).thenReturn(purchase);

        var result = service.verifyPurchase(
                user, "com.atg.atgmobile.course.12", "signed");

        assertThat(result.get("purchase")).isSameAs(purchase);
        verify(transactions).claim("123456", 7L, "com.atg.atgmobile.course.12");
    }

    @Test
    void rejectsTransactionForDifferentProductBeforeClaimingIt() {
        User user = new User();
        user.setId(7L);
        user.setAppAccountToken("c64e4007-b4b2-44e1-ae47-c3b2a1c9dd88");
        when(verifier.verify("signed")).thenReturn(new AppleTransactionVerifier.VerifiedTransaction(
                "123456", AppleIapService.DERIV_VIP_PRODUCT_ID, "com.atg.atgmobile", "Sandbox",
                Instant.now(), null, 29990L, "USD", "c64e4007-b4b2-44e1-ae47-c3b2a1c9dd88"));

        assertThatThrownBy(() -> service.verifyPurchase(
                user, AppleIapService.WELTRADE_VIP_PRODUCT_ID, "signed"))
                .isInstanceOf(ResponseStatusException.class);
        verify(transactions, never()).claim(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsRevokedTransactions() {
        User user = new User();
        user.setId(7L);
        user.setAppAccountToken("c64e4007-b4b2-44e1-ae47-c3b2a1c9dd88");
        when(verifier.verify("signed")).thenReturn(new AppleTransactionVerifier.VerifiedTransaction(
                "123456", AppleIapService.DERIV_VIP_PRODUCT_ID, "com.atg.atgmobile", "Sandbox",
                Instant.now(), Instant.now(), 29990L, "USD",
                "c64e4007-b4b2-44e1-ae47-c3b2a1c9dd88"));

        assertThatThrownBy(() -> service.verifyPurchase(
                user, AppleIapService.DERIV_VIP_PRODUCT_ID, "signed"))
                .isInstanceOf(ResponseStatusException.class);
        verify(wallet, never()).recordAppleIapPurchase(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsTransactionLinkedToAnotherAtgAccount() {
        User user = new User();
        user.setId(7L);
        user.setAppAccountToken("c64e4007-b4b2-44e1-ae47-c3b2a1c9dd88");
        when(verifier.verify("signed")).thenReturn(new AppleTransactionVerifier.VerifiedTransaction(
                "123456", AppleIapService.DERIV_VIP_PRODUCT_ID, "com.atg.atgmobile", "Sandbox",
                Instant.now(), null, 29990L, "USD", "7ee19fe2-6543-4ea6-96a2-9605ebfb91d7"));

        assertThatThrownBy(() -> service.verifyPurchase(
                user, AppleIapService.DERIV_VIP_PRODUCT_ID, "signed"))
                .isInstanceOf(ResponseStatusException.class);
        verify(transactions, never()).claim(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyString());
        verify(wallet, never()).recordAppleIapPurchase(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any());
    }
}
