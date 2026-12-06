package com.atg.api.service;

import com.atg.api.model.AppSettings;
import com.atg.api.model.Course;
import com.atg.api.model.DepositRequest;
import com.atg.api.model.PaymentTransaction;
import com.atg.api.model.PurchaseRequest;
import com.atg.api.model.User;
import com.atg.api.model.WalletTransaction;
import com.atg.api.model.WithdrawalRequest;
import com.atg.api.repo.AppSettingsRepository;
import com.atg.api.repo.CourseRepository;
import com.atg.api.repo.DepositRequestRepository;
import com.atg.api.repo.EnrollmentRepository;
import com.atg.api.repo.PurchaseRequestRepository;
import com.atg.api.repo.UserRepository;
import com.atg.api.repo.WalletTransactionRepository;
import com.atg.api.repo.WithdrawalRequestRepository;
import com.atg.api.web.Dtos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WalletServiceLimitsTest {

    private final AppSettingsRepository settings = mock(AppSettingsRepository.class);
    private final DepositRequestRepository deposits = mock(DepositRequestRepository.class);
    private final WithdrawalRequestRepository withdrawals = mock(WithdrawalRequestRepository.class);
    private final PurchaseRequestRepository purchases = mock(PurchaseRequestRepository.class);
    private final WalletTransactionRepository transactions = mock(WalletTransactionRepository.class);
    private final CourseRepository courses = mock(CourseRepository.class);
    private final EnrollmentRepository enrollments = mock(EnrollmentRepository.class);
    private final UserRepository users = mock(UserRepository.class);

    private final AppSettings current = new AppSettings();
    private final User user = new User();
    private WalletService service;

    @BeforeEach
    void setUp() {
        when(settings.findById(1L)).thenReturn(Optional.of(current));
        when(withdrawals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(deposits.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(transactions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(settings.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        service = new WalletService(
                settings, deposits, withdrawals, purchases, transactions, courses, enrollments, users);
        user.setId(7L);
    }

    @Test
    void quotesDepositAndWithdrawalAtFiveAndFourHundredFiftyFourDollars() {
        assertThat(service.quoteDeposit(deposit("5")).amount())
                .isEqualByComparingTo("5.00");
        assertThat(service.quoteDeposit(deposit("454")).amount())
                .isEqualByComparingTo("454.00");
        assertThat(service.quoteDeposit(deposit("5")).totalPaid())
                .isEqualByComparingTo("5.50");
        assertThat(service.createWithdrawal(user, withdrawal("5")).getAmount())
                .isEqualByComparingTo("5.00");
        assertThat(service.createWithdrawal(user, withdrawal("454")).getAmount())
                .isEqualByComparingTo("454.00");
    }

    @Test
    void rejectsAmountsAboveTheMaximums() {
        assertThatThrownBy(() -> service.quoteDeposit(deposit("454.01")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Maximum deposit is $454");
        assertThatThrownBy(() -> service.createWithdrawal(user, withdrawal("454.01")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Maximum withdrawal is $454");
    }

    @Test
    void createsPendingDepositOnlyFromConfirmedGatewayOrderAndStoresProof() {
        PaymentTransaction order = new PaymentTransaction();
        order.setOrderId("PMT7");
        order.setUserId(user.getId());
        order.setType(PaymentTransaction.Type.DEPOSIT);
        order.setStatus(PaymentTransaction.Status.SUCCESS);
        order.setSender("0712345678");
        order.setAmount(new BigDecimal("110.00"));
        order.setDepositBroker("Weltrade");
        order.setDepositClientId("client-1");
        order.setDepositAmount(new BigDecimal("100.00"));
        order.setDepositFeePct(new BigDecimal("10"));
        order.setDepositFee(new BigDecimal("10.00"));
        order.setDepositWallet("EcoCash");
        when(deposits.findByPaymentOrderId("PMT7")).thenReturn(Optional.empty());
        when(transactions.save(any())).thenAnswer(invocation -> {
            WalletTransaction transaction = invocation.getArgument(0);
            transaction.setId(88L);
            return transaction;
        });
        when(deposits.save(any())).thenAnswer(invocation -> {
            DepositRequest deposit = invocation.getArgument(0);
            deposit.setId(99L);
            return deposit;
        });

        DepositRequest request = service.recordGatewayDeposit(
                user, order, "https://api.example/uploads/proof.png");

        assertThat(request.getStatus()).isEqualTo(DepositRequest.Status.PENDING);
        assertThat(request.getAmount()).isEqualByComparingTo("100.00");
        assertThat(request.getTotalPaid()).isEqualByComparingTo("110.00");
        assertThat(request.getPaymentOrderId()).isEqualTo("PMT7");
        assertThat(request.getProofUrl()).isEqualTo("https://api.example/uploads/proof.png");
        assertThat(request.getTransactionId()).isEqualTo(88L);
        ArgumentCaptor<WalletTransaction> transaction = ArgumentCaptor.forClass(WalletTransaction.class);
        verify(transactions).save(transaction.capture());
        assertThat(transaction.getValue().getStatus()).isEqualTo(WalletTransaction.Status.PENDING);
        assertThat(transaction.getValue().getAmount()).isEqualByComparingTo("110.00");
    }

    @Test
    void rejectsDepositRecordingWithoutGatewayConfirmationOrProof() {
        PaymentTransaction order = new PaymentTransaction();
        order.setOrderId("PMT7");
        order.setUserId(user.getId());
        order.setType(PaymentTransaction.Type.DEPOSIT);
        order.setStatus(PaymentTransaction.Status.PROCESSING);

        assertThatThrownBy(() -> service.recordGatewayDeposit(user, order, "proof.png"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Confirmed deposit payment is required");

        order.setStatus(PaymentTransaction.Status.SUCCESS);
        assertThatThrownBy(() -> service.recordGatewayDeposit(user, order, " "))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("screenshot");
        verify(transactions, never()).save(any());
        verify(deposits, never()).save(any());
    }

    @Test
    void doesNotCreateDuplicateDepositForAlreadySubmittedGatewayOrder() {
        PaymentTransaction order = new PaymentTransaction();
        order.setOrderId("PMT7");
        order.setUserId(user.getId());
        order.setType(PaymentTransaction.Type.DEPOSIT);
        order.setStatus(PaymentTransaction.Status.SUCCESS);
        DepositRequest existing = new DepositRequest();
        existing.setId(99L);
        when(deposits.findByPaymentOrderId("PMT7")).thenReturn(Optional.of(existing));

        assertThat(service.recordGatewayDeposit(user, order, "https://api.example/proof.png"))
                .isSameAs(existing);
        verify(transactions, never()).save(any());
        verify(deposits, never()).save(any());
    }

    @Test
    void acceptsDepositsOnlyForWeltrade() {
        Dtos.DepositIntentReq deriv = new Dtos.DepositIntentReq(
                "Deriv", "client-1", new BigDecimal("5"), "EcoCash");

        assertThatThrownBy(() -> service.quoteDeposit(deriv))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Only Weltrade deposits are supported");
    }

    @Test
    void appliesTenPercentWithdrawalFee() {
        WithdrawalRequest request = service.createWithdrawal(user, withdrawal("100"));

        assertThat(request.getFeePct()).isEqualByComparingTo("10");
        assertThat(request.getFee()).isEqualByComparingTo("10.00");
        assertThat(request.getReceive()).isEqualByComparingTo("90.00");
    }

    @Test
    void acceptsOnlyConfiguredDepositAndWithdrawalMethods() {
        assertThat(service.quoteDeposit(deposit("5", "EcoCash"))).isNotNull();
        assertThat(service.createWithdrawal(user, withdrawal("5", "EcoCash"))).isNotNull();
    }

    @Test
    void rejectsDisabledAndUnknownDepositAndWithdrawalMethods() {
        for (String method : List.of("Cash", "SmileCash", "InnBucks")) {
            assertThatThrownBy(() -> service.quoteDeposit(deposit("5", method)))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("Choose a supported payment method");
            assertThatThrownBy(() -> service.createWithdrawal(user, withdrawal("5", method)))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("Choose a supported payment method");
        }
    }

    @Test
    void adminCanConfigureOnlyEcoCashForDepositsAndWithdrawals() {
        AppSettings updated = service.updateSettings(
                settingsRequest(List.of("EcoCash"), List.of("ecocash")));

        assertThat(updated.getDepositMethods()).containsExactly("EcoCash");
        assertThat(updated.getWithdrawalMethods()).containsExactly("EcoCash");
        assertThat(service.quoteDeposit(deposit("5")).wallet()).isEqualTo("EcoCash");
        assertThat(service.createWithdrawal(user, withdrawal("5")).getPayout())
                .isEqualTo("EcoCash");
        assertThatThrownBy(() -> service.updateSettings(
                settingsRequest(List.of("Cash"), List.of("SmileCash"))))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Choose a supported payment method");
    }

    @Test
    void adminCanSetVIPPricesAndManualPurchaseUsesConfiguredPrice() {
        when(purchases.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AppSettings updated = service.updateSettings(new Dtos.SettingsReq(
                null, null, null, null, null, null, null, null, null,
                null, null, new BigDecimal("24.50"), new BigDecimal("31.25")));
        PurchaseRequest purchase = service.createPurchase(user,
                new Dtos.PurchaseReq("VIP_DERIV", null, "https://example.com/proof.png"));

        assertThat(updated.getDerivVipPrice()).isEqualByComparingTo("24.50");
        assertThat(updated.getWeltradeVipPrice()).isEqualByComparingTo("31.25");
        assertThat(purchase.getAmount()).isEqualByComparingTo("24.50");
    }

    @Test
    void adminCanFilePaidCourseAndVipPurchaseRequests() {
        user.setRole(User.Role.ADMIN);
        Course course = new Course();
        course.setId(3L);
        course.setTitle("Advanced Trading");
        course.setPrice(new BigDecimal("25.00"));
        current.setDerivVipPrice(new BigDecimal("24.50"));
        when(courses.findById(3L)).thenReturn(Optional.of(course));
        when(purchases.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PurchaseRequest coursePurchase = service.createPurchase(user,
                new Dtos.PurchaseReq("COURSE", 3L, "https://example.com/proof.png"));
        PurchaseRequest vipPurchase = service.createPurchase(user,
                new Dtos.PurchaseReq("VIP_DERIV", null, "https://example.com/proof.png"));

        assertThat(coursePurchase.getAmount()).isEqualByComparingTo("25.00");
        assertThat(vipPurchase.getAmount()).isEqualByComparingTo("24.50");
        verify(transactions, times(2)).save(any());
        verify(purchases, times(2)).save(any());
    }

    @Test
    void initializesMissingVIPPricesToTheLegacyDefault() {
        current.setDerivVipPrice(null);
        current.setWeltradeVipPrice(null);

        AppSettings migrated = service.settings();

        assertThat(migrated.getDerivVipPrice()).isEqualByComparingTo("30");
        assertThat(migrated.getWeltradeVipPrice()).isEqualByComparingTo("30");
        verify(settings).save(current);
    }

    @Test
    void rejectsNonPositiveVIPPrices() {
        assertThatThrownBy(() -> service.updateSettings(new Dtos.SettingsReq(
                null, null, null, null, null, null, null, null, null,
                null, null, BigDecimal.ZERO, null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("VIP membership prices must be greater than $0");
    }

    @Test
    void migratesExistingPaymentSettingsToEcoCashOnly() {
        current.setDepositMethods(List.of("Cash", "SmileCash"));
        current.setWithdrawalMethods(List.of("SmileCash"));

        AppSettings migrated = service.settings();

        assertThat(migrated.getDepositMethods()).containsExactly("EcoCash");
        assertThat(migrated.getWithdrawalMethods()).containsExactly("EcoCash");
        verify(settings).save(current);
    }

    @Test
    void rejectsEmptyOrUnsupportedConfiguredMethodLists() {
        assertThatThrownBy(() -> service.updateSettings(settingsRequest(List.of(), null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("At least one deposit payment method");
        assertThatThrownBy(() -> service.updateSettings(settingsRequest(List.of("InnBucks"), null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Choose a supported payment method");
    }

    private static Dtos.SettingsReq settingsRequest(
            List<String> depositMethods, List<String> withdrawalMethods) {
        return new Dtos.SettingsReq(
                null, null, null, null, null, null, null, null, null,
                depositMethods, withdrawalMethods, null, null);
    }

    private static Dtos.DepositIntentReq deposit(String amount) {
        return deposit(amount, "EcoCash");
    }

    private static Dtos.DepositIntentReq deposit(String amount, String wallet) {
        return new Dtos.DepositIntentReq(
                "Weltrade", "client-1", new BigDecimal(amount), wallet);
    }

    private static Dtos.WithdrawReq withdrawal(String amount) {
        return withdrawal(amount, "EcoCash");
    }

    private static Dtos.WithdrawReq withdrawal(String amount, String payout) {
        return new Dtos.WithdrawReq(
                payout, "0712345678", new BigDecimal(amount),
                "Weltrade", "client-1", "https://example.com/proof.png");
    }
}
