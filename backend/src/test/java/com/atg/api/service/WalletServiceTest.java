package com.atg.api.service;

import com.atg.api.model.PurchaseRequest;
import com.atg.api.model.User;
import com.atg.api.repo.AppSettingsRepository;
import com.atg.api.repo.CourseRepository;
import com.atg.api.repo.DepositRequestRepository;
import com.atg.api.repo.EnrollmentRepository;
import com.atg.api.repo.PurchaseRequestRepository;
import com.atg.api.repo.UserRepository;
import com.atg.api.repo.WalletTransactionRepository;
import com.atg.api.repo.WithdrawalRequestRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WalletServiceTest {

    @Test
    void retryingExistingGatewayPurchaseReappliesItsEntitlement() {
        PurchaseRequestRepository purchases = mock(PurchaseRequestRepository.class);
        WalletTransactionRepository transactions = mock(WalletTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PurchaseRequest purchase = new PurchaseRequest();
        purchase.setUserId(7L);
        purchase.setType(PurchaseRequest.Type.VIP_DERIV);
        purchase.setAmount(new BigDecimal("30.00"));
        purchase.setPaymentOrderId("PMT7");
        purchase.setStatus(PurchaseRequest.Status.APPROVED);
        User user = new User();
        user.setId(7L);

        when(purchases.findByPaymentOrderId("PMT7")).thenReturn(Optional.of(purchase));
        when(users.findById(7L)).thenReturn(Optional.of(user));

        WalletService service = new WalletService(
                mock(AppSettingsRepository.class), mock(DepositRequestRepository.class),
                mock(WithdrawalRequestRepository.class), purchases, transactions,
                mock(CourseRepository.class), mock(EnrollmentRepository.class), users);

        PurchaseRequest result = service.recordSettledGatewayPurchase(
                user, PurchaseRequest.Type.VIP_DERIV, null, new BigDecimal("30.00"), "PMT7");

        assertSame(purchase, result);
        assertEquals(User.Membership.DERIV_VIP, user.getMembership());
        assertNotNull(purchase.getMembershipExpiresAt());
        assertTrue(purchase.getMembershipExpiresAt()
                .isAfter(LocalDateTime.now(ZoneOffset.UTC).plusDays(29)));
        verify(users).save(user);
        verify(transactions, never()).save(any());
    }

    @Test
    void approvingSecondVipMembershipPreservesTheFirst() {
        PurchaseRequestRepository purchases = mock(PurchaseRequestRepository.class);
        WalletTransactionRepository transactions = mock(WalletTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setId(7L);
        user.setMembership(User.Membership.DERIV_VIP);
        PurchaseRequest purchase = new PurchaseRequest();
        purchase.setUserId(7L);
        purchase.setType(PurchaseRequest.Type.VIP_WELTRADE);
        when(users.findById(7L)).thenReturn(Optional.of(user));

        WalletService service = new WalletService(
                mock(AppSettingsRepository.class), mock(DepositRequestRepository.class),
                mock(WithdrawalRequestRepository.class), purchases, transactions,
                mock(CourseRepository.class), mock(EnrollmentRepository.class), users);

        service.applyApprovedPurchase(purchase);

        assertEquals(User.Membership.BOTH_VIP, user.getMembership());
        assertNotNull(purchase.getMembershipExpiresAt());
        verify(users).save(user);
    }
}
