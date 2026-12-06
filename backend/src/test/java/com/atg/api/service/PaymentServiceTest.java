package com.atg.api.service;

import com.atg.api.model.PaymentTransaction;
import com.atg.api.model.PurchaseRequest;
import com.atg.api.model.AppSettings;
import com.atg.api.model.Course;
import com.atg.api.model.DepositRequest;
import com.atg.api.model.User;
import com.atg.api.repo.CourseRepository;
import com.atg.api.repo.EnrollmentRepository;
import com.atg.api.repo.PaymentTransactionRepository;
import com.atg.api.repo.PushTokenRepository;
import com.atg.api.repo.UserRepository;
import com.atg.api.realtime.RealtimeHub;
import com.atg.api.web.Dtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentServiceTest {

    @Test
    void createsVipCheckoutAtTheAdminConfiguredPrice() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        User user = new User();
        user.setId(7L);
        AppSettings settings = new AppSettings();
        settings.setDerivVipPrice(new BigDecimal("24.50"));

        when(wallet.settings()).thenReturn(settings);
        when(payments.findByUserId(7L)).thenReturn(List.of());
        when(payments.save(any(PaymentTransaction.class))).thenAnswer(invocation -> {
            PaymentTransaction saved = invocation.getArgument(0);
            saved.setId(7L);
            return saved;
        });
        when(gateway.createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("24.50")), eq("+263771234567")))
                .thenReturn(new DischubClient.OrderCreated(true, "ok", "pending"));

        PaymentService.Checkout checkout = service(payments, users, pushTokens, wallet, gateway)
                .createIntent(user, new Dtos.PaymentIntentReq(
                        "VIP_DERIV", null, "+263771234567"));

        assertEquals(new BigDecimal("24.50"), checkout.order().getAmount());
        ArgumentCaptor<String> orderId = ArgumentCaptor.forClass(String.class);
        verify(gateway).createOrder(orderId.capture(), eq("+263771234567"),
                eq(new BigDecimal("24.50")), eq("+263771234567"));
        assertEquals(orderId.getValue(), checkout.order().getOrderId());
        assertTrue(orderId.getValue().matches("PMT[A-F0-9]{27}"));
    }

    @Test
    void allowsCheckoutForTheOtherVipMembership() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        User user = new User();
        user.setId(7L);
        user.setMembership(User.Membership.DERIV_VIP);
        AppSettings settings = new AppSettings();
        settings.setWeltradeVipPrice(new BigDecimal("24.50"));

        when(wallet.settings()).thenReturn(settings);
        when(payments.findByUserId(7L)).thenReturn(List.of());
        when(payments.save(any(PaymentTransaction.class))).thenAnswer(invocation -> {
            PaymentTransaction saved = invocation.getArgument(0);
            saved.setId(8L);
            return saved;
        });
        when(gateway.createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("24.50")), eq("+263771234567")))
                .thenReturn(new DischubClient.OrderCreated(true, "ok", "pending"));

        PaymentService.Checkout checkout = service(payments, users, pushTokens, wallet, gateway)
                .createIntent(user, new Dtos.PaymentIntentReq(
                        "VIP_WELTRADE", null, "+263771234567"));

        assertEquals(PaymentTransaction.Status.PROCESSING, checkout.order().getStatus());
        assertEquals(User.Membership.DERIV_VIP, user.getMembership());
        verify(gateway).createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("24.50")), eq("+263771234567"));
    }

    @Test
    void createsDepositPromptForServerCalculatedDepositAndFee() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        User user = new User();
        user.setId(7L);
        Dtos.DepositIntentReq deposit = new Dtos.DepositIntentReq(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash");

        when(wallet.quoteDeposit(deposit)).thenReturn(new WalletService.DepositQuote(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash",
                new BigDecimal("10"), new BigDecimal("10.00"), new BigDecimal("110.00")));
        when(payments.findByUserId(7L)).thenReturn(List.of());
        when(payments.save(any(PaymentTransaction.class))).thenAnswer(invocation -> {
            PaymentTransaction saved = invocation.getArgument(0);
            saved.setId(7L);
            return saved;
        });
        when(gateway.createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("110.00")), eq("+263771234567")))
                .thenReturn(new DischubClient.OrderCreated(true, "ok", "pending"));

        PaymentTransaction order = service(payments, users, pushTokens, wallet, gateway)
                .createIntent(user, new Dtos.PaymentIntentReq(
                        "DEPOSIT", null, "+263771234567", deposit))
                .order();

        assertEquals(new BigDecimal("110.00"), order.getAmount());
        assertEquals(new BigDecimal("100.00"), order.getDepositAmount());
        assertEquals(new BigDecimal("10.00"), order.getDepositFee());
        assertEquals("client-123", order.getDepositClientId());
        verify(gateway).createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("110.00")), eq("+263771234567"));
    }

    @Test
    void resumesMatchingDepositPromptInsteadOfCreatingAnotherCharge() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction olderDifferentPrompt = openDepositOrder();
        olderDifferentPrompt.setSender("+263700000000");
        PaymentTransaction order = openDepositOrder();
        order.setSender("+263771234567");
        order.setEcocashStatus("pending");
        User user = new User();
        user.setId(7L);
        Dtos.DepositIntentReq deposit = new Dtos.DepositIntentReq(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash");

        when(wallet.quoteDeposit(deposit)).thenReturn(new WalletService.DepositQuote(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash",
                new BigDecimal("10"), new BigDecimal("10.00"), new BigDecimal("110.00")));
        when(payments.findByUserId(7L)).thenReturn(List.of(olderDifferentPrompt, order));

        PaymentService.Checkout checkout = service(payments, users, pushTokens, wallet, gateway)
                .createIntent(user, new Dtos.PaymentIntentReq(
                        "DEPOSIT", null, "+263771234567", deposit));

        assertEquals("PMT7", checkout.order().getOrderId());
        assertEquals("pending", checkout.ecocashStatus());
        verify(gateway, never()).createOrder(anyString(), anyString(),
                any(BigDecimal.class), anyString());
        verify(payments, never()).save(any(PaymentTransaction.class));
    }

    @Test
    void startsNewDepositWhenAnUnmatchedPromptWasCancelledAtTheGateway() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction cancelledPrompt = openDepositOrder();
        cancelledPrompt.setSender("+263771234567");
        cancelledPrompt.setDepositClientId("old-client");
        User user = new User();
        user.setId(7L);
        user.setEmail("trader@example.com");
        Dtos.DepositIntentReq deposit = new Dtos.DepositIntentReq(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash");

        when(wallet.quoteDeposit(deposit)).thenReturn(new WalletService.DepositQuote(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash",
                new BigDecimal("10"), new BigDecimal("10.00"), new BigDecimal("110.00")));
        when(payments.findByUserId(7L)).thenReturn(List.of(cancelledPrompt));
        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(cancelledPrompt));
        when(payments.save(any(PaymentTransaction.class))).thenAnswer(invocation -> {
            PaymentTransaction saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId(8L);
            return saved;
        });
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(pushTokens.findByUserId(7L)).thenReturn(List.of());
        when(gateway.fetchStatus("PMT7")).thenReturn(new DischubClient.ProviderStatus(
                true, "cancelled", "Cancelled by subscriber", null, null,
                null, null, null, "{}", null));
        when(gateway.createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("110.00")), eq("+263771234567")))
                .thenReturn(new DischubClient.OrderCreated(true, "ok", "pending"));

        PaymentService.Checkout checkout = service(payments, users, pushTokens, wallet, gateway)
                .createIntent(user, new Dtos.PaymentIntentReq(
                        "DEPOSIT", null, "+263771234567", deposit));

        assertEquals(PaymentTransaction.Status.FAILED, cancelledPrompt.getStatus());
        assertEquals(PaymentTransaction.Status.PROCESSING, checkout.order().getStatus());
        assertNotEquals("PMT7", checkout.order().getOrderId());
        verify(gateway).fetchStatus("PMT7");
        verify(gateway).createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("110.00")), eq("+263771234567"));
    }

    @Test
    void keepsBlockingNewDepositWhileAnUnmatchedPromptIsStillPending() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction pendingPrompt = openDepositOrder();
        pendingPrompt.setSender("+263771234567");
        pendingPrompt.setDepositClientId("old-client");
        User user = new User();
        user.setId(7L);
        Dtos.DepositIntentReq deposit = new Dtos.DepositIntentReq(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash");

        when(wallet.quoteDeposit(deposit)).thenReturn(new WalletService.DepositQuote(
                "Weltrade", "client-123", new BigDecimal("100.00"), "EcoCash",
                new BigDecimal("10"), new BigDecimal("10.00"), new BigDecimal("110.00")));
        when(payments.findByUserId(7L)).thenReturn(List.of(pendingPrompt));
        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(pendingPrompt));
        when(payments.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.fetchStatus("PMT7")).thenReturn(new DischubClient.ProviderStatus(
                true, "pending", null, null, null, null, null, null, "{}", null));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service(payments, users, pushTokens, wallet, gateway).createIntent(
                        user, new Dtos.PaymentIntentReq(
                                "DEPOSIT", null, "+263771234567", deposit)));
        assertTrue(error.getReason().contains("prompt is already in progress"));
        verify(gateway, never()).createOrder(anyString(), anyString(),
                any(BigDecimal.class), anyString());
    }

    @Test
    void gatewayConfirmationDoesNotCreateOrApproveDeposit() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction order = openDepositOrder();
        User user = new User();
        user.setId(7L);
        user.setEmail("trader@example.com");

        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(order));
        when(payments.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(pushTokens.findByUserId(7L)).thenReturn(List.of());
        when(gateway.fetchStatus("PMT7")).thenReturn(new DischubClient.ProviderStatus(
                true, "success", null, "USD", new BigDecimal("110.00"),
                "+263771234567", "ecocash", "2026-12-05T12:00:00Z", "{}", null));

        PaymentTransaction confirmed = service(payments, users, pushTokens, wallet, gateway).verify(order);

        assertEquals(PaymentTransaction.Status.SUCCESS, confirmed.getStatus());
        assertTrue(confirmed.getDepositRequestId() == null);
        verify(wallet, never()).recordGatewayDeposit(
                any(User.class), any(PaymentTransaction.class), anyString());
        verify(wallet, never()).recordSettledGatewayPurchase(
                any(User.class), any(PurchaseRequest.Type.class), any(), any(BigDecimal.class), any());
    }

    @Test
    void submitsDepositProofOnlyForConfirmedPaymentAndLinksPendingRequest() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        PaymentTransaction order = openDepositOrder();
        order.setStatus(PaymentTransaction.Status.SUCCESS);
        User user = new User();
        user.setId(7L);
        DepositRequest request = new DepositRequest();
        request.setId(55L);
        request.setStatus(DepositRequest.Status.PENDING);

        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(order));
        when(payments.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(pushTokens.findByUserId(7L)).thenReturn(List.of());
        when(wallet.recordGatewayDeposit(eq(user), eq(order), eq("https://api.example/uploads/proof.png")))
                .thenReturn(request);

        DepositRequest submitted = service(payments, users, pushTokens, wallet, mock(DischubClient.class))
                .submitDepositProof(user, "PMT7", "https://api.example/uploads/proof.png");

        assertEquals(55L, submitted.getId());
        assertEquals(DepositRequest.Status.PENDING, submitted.getStatus());
        assertEquals(55L, order.getDepositRequestId());
    }

    @Test
    void rejectsBlankProofBeforeSavingDeposit() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        User user = new User();
        user.setId(7L);
        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(openDepositOrder()));
        WalletService wallet = mock(WalletService.class);

        assertThrows(ResponseStatusException.class,
                () -> service(payments, mock(UserRepository.class), mock(PushTokenRepository.class),
                        wallet, mock(DischubClient.class))
                        .submitDepositProof(user, "PMT7", " "));
        verify(wallet, never()).recordGatewayDeposit(
                any(User.class), any(PaymentTransaction.class), anyString());
    }

    @Test
    void adminCanStartPaidCourseCheckout() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        CourseRepository courses = mock(CourseRepository.class);
        EnrollmentRepository enrollments = mock(EnrollmentRepository.class);
        User admin = new User();
        admin.setId(7L);
        admin.setRole(User.Role.ADMIN);
        Course course = new Course();
        course.setId(3L);
        course.setPrice(new BigDecimal("25.00"));
        when(courses.findById(3L)).thenReturn(Optional.of(course));
        when(enrollments.findByUserIdAndCourseId(7L, 3L)).thenReturn(Optional.empty());
        when(payments.findByUserId(7L)).thenReturn(List.of());
        when(payments.save(any(PaymentTransaction.class))).thenAnswer(invocation -> {
            PaymentTransaction saved = invocation.getArgument(0);
            saved.setId(7L);
            return saved;
        });
        when(gateway.createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("25.00")), eq("+263771234567")))
                .thenReturn(new DischubClient.OrderCreated(true, "ok", "pending"));
        PaymentService service = new PaymentService(
                payments, users, courses, enrollments,
                pushTokens, wallet, gateway, mock(RealtimeHub.class), mock(PushService.class),
                new ObjectMapper());

        PaymentService.Checkout checkout = service.createIntent(admin,
                new Dtos.PaymentIntentReq("COURSE", 3L, "+263771234567"));

        assertEquals(new BigDecimal("25.00"), checkout.order().getAmount());
        assertEquals(PaymentTransaction.Type.COURSE, checkout.order().getType());
    }

    @Test
    void adminCanStartVipCheckout() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        User admin = new User();
        admin.setId(7L);
        admin.setRole(User.Role.ADMIN);
        AppSettings settings = new AppSettings();
        settings.setDerivVipPrice(new BigDecimal("24.50"));
        when(wallet.settings()).thenReturn(settings);
        when(payments.findByUserId(7L)).thenReturn(List.of());
        when(payments.save(any(PaymentTransaction.class))).thenAnswer(invocation -> {
            PaymentTransaction saved = invocation.getArgument(0);
            saved.setId(7L);
            return saved;
        });
        when(gateway.createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("24.50")), eq("+263771234567")))
                .thenReturn(new DischubClient.OrderCreated(true, "ok", "pending"));
        PaymentService service = service(payments, users, pushTokens, wallet, gateway);

        PaymentService.Checkout checkout = service.createIntent(admin,
                new Dtos.PaymentIntentReq("VIP_DERIV", null, "+263771234567"));

        assertEquals(new BigDecimal("24.50"), checkout.order().getAmount());
        assertEquals(PaymentTransaction.Type.VIP_DERIV, checkout.order().getType());
        verify(gateway).createOrder(anyString(), eq("+263771234567"),
                eq(new BigDecimal("24.50")), eq("+263771234567"));
    }

    @Test
    void settlesOnlyAfterProviderConfirmsAndOnlyOnce() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction order = openVipOrder();
        User user = new User();
        user.setId(7L);
        user.setEmail("trader@example.com");
        PurchaseRequest purchase = new PurchaseRequest();

        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(order));
        when(payments.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(pushTokens.findByUserId(7L)).thenReturn(List.of());
        when(gateway.fetchStatus("PMT7")).thenReturn(new DischubClient.ProviderStatus(
                true, "success", null, "USD", new BigDecimal("30.00"),
                "+263771234567", "ecocash", "2026-12-05T12:00:00Z", "{}", null));
        when(wallet.recordSettledGatewayPurchase(
                eq(user), eq(PurchaseRequest.Type.VIP_DERIV), isNull(),
                eq(new BigDecimal("30.00")), eq("PMT7"))).thenReturn(purchase);

        PaymentService service = service(payments, users, pushTokens, wallet, gateway);

        assertEquals(PaymentTransaction.Status.SUCCESS, service.verify(order).getStatus());
        assertEquals(PaymentTransaction.Status.SUCCESS, service.verify(order).getStatus());
        verify(wallet, times(1)).recordSettledGatewayPurchase(
                eq(user), eq(PurchaseRequest.Type.VIP_DERIV), isNull(),
                eq(new BigDecimal("30.00")), eq("PMT7"));
    }

    @Test
    void rejectsUnderpaymentWithoutApplyingPurchase() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction order = openVipOrder();

        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(order));
        when(payments.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.fetchStatus("PMT7")).thenReturn(new DischubClient.ProviderStatus(
                true, "success", null, "USD", new BigDecimal("29.99"),
                "+263771234567", "ecocash", "2026-12-05T12:00:00Z", "{}", null));

        PaymentTransaction result = service(payments, users, pushTokens, wallet, gateway).verify(order);

        assertEquals(PaymentTransaction.Status.FAILED, result.getStatus());
        verify(wallet, never()).recordSettledGatewayPurchase(
                any(User.class), any(PurchaseRequest.Type.class), any(), any(BigDecimal.class), any());
    }

    @Test
    void callbackSuccessClaimDoesNotSettleWhenProviderStillReportsPending() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction order = openVipOrder();

        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(order));
        when(payments.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.fetchStatus("PMT7")).thenReturn(new DischubClient.ProviderStatus(
                true, "pending", null, "USD", null,
                "+263771234567", "ecocash", null, "{}", null));

        service(payments, users, pushTokens, wallet, gateway)
                .handleCallback("{\"order_id\":\"PMT7\",\"status\":\"success\"}");

        assertEquals(PaymentTransaction.Status.PROCESSING, order.getStatus());
        verify(wallet, never()).recordSettledGatewayPurchase(
                any(User.class), any(PurchaseRequest.Type.class), any(), any(BigDecimal.class), any());
    }

    @Test
    void unknownProviderStatusDoesNotSettleOrder() {
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        UserRepository users = mock(UserRepository.class);
        PushTokenRepository pushTokens = mock(PushTokenRepository.class);
        WalletService wallet = mock(WalletService.class);
        DischubClient gateway = mock(DischubClient.class);
        PaymentTransaction order = openVipOrder();

        when(payments.findByOrderId("PMT7")).thenReturn(Optional.of(order));
        when(payments.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.fetchStatus("PMT7")).thenReturn(new DischubClient.ProviderStatus(
                true, "completed", null, "USD", new BigDecimal("30.00"),
                "+263771234567", "ecocash", null, "{}", null));

        PaymentTransaction result = service(payments, users, pushTokens, wallet, gateway).verify(order);

        assertEquals(PaymentTransaction.Status.PROCESSING, result.getStatus());
        verify(wallet, never()).recordSettledGatewayPurchase(
                any(User.class), any(PurchaseRequest.Type.class), any(), any(BigDecimal.class), any());
    }

    private static PaymentService service(PaymentTransactionRepository payments, UserRepository users,
                                          PushTokenRepository pushTokens, WalletService wallet,
                                          DischubClient gateway) {
        return new PaymentService(
                payments, users, mock(CourseRepository.class), mock(EnrollmentRepository.class),
                pushTokens, wallet, gateway, mock(RealtimeHub.class), mock(PushService.class),
                new ObjectMapper());
    }

    private static PaymentTransaction openVipOrder() {
        PaymentTransaction order = new PaymentTransaction();
        order.setId(7L);
        order.setOrderId("PMT7");
        order.setUserId(7L);
        order.setType(PaymentTransaction.Type.VIP_DERIV);
        order.setServiceName("Deriv VIP membership");
        order.setAmount(new BigDecimal("30.00"));
        order.setCurrency("USD");
        order.setStatus(PaymentTransaction.Status.PROCESSING);
        return order;
    }

    private static PaymentTransaction openDepositOrder() {
        PaymentTransaction order = openVipOrder();
        order.setType(PaymentTransaction.Type.DEPOSIT);
        order.setServiceName("Weltrade deposit");
        order.setAmount(new BigDecimal("110.00"));
        order.setDepositBroker("Weltrade");
        order.setDepositClientId("client-123");
        order.setDepositAmount(new BigDecimal("100.00"));
        order.setDepositFeePct(new BigDecimal("10"));
        order.setDepositFee(new BigDecimal("10.00"));
        order.setDepositWallet("EcoCash");
        return order;
    }
}
