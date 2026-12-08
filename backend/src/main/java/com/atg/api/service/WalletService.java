package com.atg.api.service;

import com.atg.api.model.*;
import com.atg.api.repo.*;
import com.atg.api.web.Dtos;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class WalletService {

    private static final long VIP_ACCESS_DAYS = 30;
    private static final List<String> SUPPORTED_PAYMENT_METHODS = List.of("EcoCash");
    private static final BigDecimal MAX_VIP_PRICE = BigDecimal.valueOf(100000);

    private final AppSettingsRepository settingsRepo;
    private final DepositRequestRepository deposits;
    private final WithdrawalRequestRepository withdrawals;
    private final PurchaseRequestRepository purchases;
    private final WalletTransactionRepository transactions;
    private final CourseRepository courses;
    private final EnrollmentRepository enrollments;
    private final UserRepository users;

    public WalletService(AppSettingsRepository settingsRepo, DepositRequestRepository deposits,
                         WithdrawalRequestRepository withdrawals, PurchaseRequestRepository purchases,
                         WalletTransactionRepository transactions, CourseRepository courses,
                         EnrollmentRepository enrollments, UserRepository users) {
        this.settingsRepo = settingsRepo;
        this.deposits = deposits;
        this.withdrawals = withdrawals;
        this.purchases = purchases;
        this.transactions = transactions;
        this.courses = courses;
        this.enrollments = enrollments;
        this.users = users;
    }

    public AppSettings settings() {
        AppSettings settings = settingsRepo.findById(1L).orElseGet(() -> settingsRepo.save(new AppSettings()));
        boolean changed = false;
        if (!List.of("EcoCash").equals(settings.getDepositMethods())) {
            settings.setDepositMethods(List.of("EcoCash"));
            changed = true;
        }
        if (!List.of("EcoCash").equals(settings.getWithdrawalMethods())) {
            settings.setWithdrawalMethods(List.of("EcoCash"));
            changed = true;
        }
        if (settings.getDerivVipPrice() == null) {
            settings.setDerivVipPrice(AppSettings.DEFAULT_VIP_PRICE);
            changed = true;
        }
        if (settings.getWeltradeVipPrice() == null) {
            settings.setWeltradeVipPrice(AppSettings.DEFAULT_VIP_PRICE);
            changed = true;
        }
        return changed ? settingsRepo.save(settings) : settings;
    }

    public AppSettings updateSettings(Dtos.SettingsReq req) {
        AppSettings s = settings();
        if (req.adminFeePct() != null) s.setAdminFeePct(req.adminFeePct());
        if (req.withdrawFeePct() != null) s.setWithdrawFeePct(req.withdrawFeePct());
        if (req.minDeposit() != null) {
            if (req.minDeposit().compareTo(BigDecimal.valueOf(5)) < 0) {
                throw bad("Minimum deposit cannot be below $5");
            }
            s.setMinDeposit(req.minDeposit());
        }
        if (req.maxDeposit() != null) s.setMaxDeposit(req.maxDeposit());
        if (s.getMaxDeposit().compareTo(s.getMinDeposit()) < 0) {
            throw bad("Maximum deposit cannot be lower than minimum deposit");
        }
        if (req.minWithdraw() != null) {
            if (req.minWithdraw().compareTo(BigDecimal.valueOf(5)) < 0) {
                throw bad("Minimum withdrawal cannot be below $5");
            }
            s.setMinWithdraw(req.minWithdraw());
        }
        if (req.maxWithdraw() != null) s.setMaxWithdraw(req.maxWithdraw());
        if (s.getMaxWithdraw().compareTo(s.getMinWithdraw()) < 0) {
            throw bad("Maximum withdrawal cannot be lower than minimum withdrawal");
        }
        if (req.derivVipPrice() != null) s.setDerivVipPrice(validateVipPrice(req.derivVipPrice()));
        if (req.weltradeVipPrice() != null) s.setWeltradeVipPrice(validateVipPrice(req.weltradeVipPrice()));
        if (req.fact() != null) s.setFact(req.fact());
        if (req.promotionTitle() != null) s.setPromotionTitle(req.promotionTitle());
        if (req.promotionBody() != null) s.setPromotionBody(req.promotionBody());
        if (req.depositMethods() != null) {
            s.setDepositMethods(normalizePaymentMethods(req.depositMethods(), "deposit"));
        }
        if (req.withdrawalMethods() != null) {
            s.setWithdrawalMethods(normalizePaymentMethods(req.withdrawalMethods(), "withdrawal"));
        }
        return settingsRepo.save(s);
    }

    public record DepositQuote(String broker, String clientId, BigDecimal amount, String wallet,
                               BigDecimal feePct, BigDecimal fee, BigDecimal totalPaid) {}

    public DepositQuote quoteDeposit(Dtos.DepositIntentReq req) {
        if (req == null) throw bad("Deposit details are required");
        if (req.broker() == null || !"Weltrade".equalsIgnoreCase(req.broker().trim())) {
            throw bad("Only Weltrade deposits are supported");
        }
        if (req.clientId() == null || req.clientId().isBlank()) {
            throw bad("Weltrade account ID is required");
        }
        if (req.amount() == null || req.amount().signum() <= 0) {
            throw bad("Deposit amount must be greater than $0");
        }
        AppSettings s = settings();
        String wallet = requireEnabledPaymentMethod(req.wallet(), s.getDepositMethods(), "deposit");
        BigDecimal amount = scale(req.amount());
        BigDecimal minimum = s.getMinDeposit().compareTo(BigDecimal.valueOf(5)) < 0
                ? BigDecimal.valueOf(5)
                : s.getMinDeposit();
        if (amount.compareTo(minimum) < 0) {
            throw bad("Minimum deposit is $" + minimum);
        }
        if (amount.compareTo(s.getMaxDeposit()) > 0) {
            throw bad("Maximum deposit is $" + s.getMaxDeposit());
        }
        BigDecimal fee = scale(amount.multiply(s.getAdminFeePct())
                .divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
        return new DepositQuote("Weltrade", req.clientId().trim(), amount, wallet,
                s.getAdminFeePct(), fee, amount.add(fee));
    }

    public DepositRequest recordGatewayDeposit(User user, PaymentTransaction order, String proofUrl) {
        if (proofUrl == null || proofUrl.isBlank() || proofUrl.length() > 2048) {
            throw bad("A valid screenshot of the EcoCash payment confirmation is required");
        }
        if (order.getType() != PaymentTransaction.Type.DEPOSIT
                || order.getStatus() != PaymentTransaction.Status.SUCCESS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Confirmed deposit payment is required");
        }
        if (!user.getId().equals(order.getUserId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        }
        var existing = deposits.findByPaymentOrderId(order.getOrderId());
        if (existing.isPresent()) return existing.get();
        if (order.getDepositAmount() == null || order.getDepositFee() == null
                || order.getDepositFeePct() == null || order.getDepositWallet() == null
                || order.getDepositClientId() == null || order.getDepositBroker() == null
                || order.getAmount() == null
                || order.getAmount().compareTo(order.getDepositAmount().add(order.getDepositFee())) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Deposit details are unavailable");
        }

        DepositRequest d = new DepositRequest();
        d.setUserId(user.getId());
        d.setBroker(order.getDepositBroker());
        d.setClientId(order.getDepositClientId());
        d.setWallet(order.getDepositWallet());
        d.setMobile(order.getSender());
        d.setAmount(order.getDepositAmount());
        d.setFeePct(order.getDepositFeePct());
        d.setFee(order.getDepositFee());
        d.setTotalPaid(order.getAmount());
        d.setPaymentOrderId(order.getOrderId());
        d.setProofUrl(proofUrl.trim());

        WalletTransaction tx = new WalletTransaction();
        tx.setUserId(user.getId());
        tx.setType(WalletTransaction.Type.DEPOSIT);
        tx.setDescription("Deposit to Weltrade");
        tx.setAmount(order.getAmount());
        tx.setStatus(WalletTransaction.Status.PENDING);
        transactions.save(tx);

        d.setTransactionId(tx.getId());
        return deposits.save(d);
    }

    public WithdrawalRequest createWithdrawal(User user, Dtos.WithdrawReq req) {
        AppSettings s = settings();
        BigDecimal amount = scale(req.amount());
        String payout = requireEnabledPaymentMethod(req.payout(), s.getWithdrawalMethods(), "withdrawal");
        if (amount.compareTo(s.getMinWithdraw()) < 0) {
            throw bad("Minimum withdrawal is $" + s.getMinWithdraw());
        }
        if (amount.compareTo(s.getMaxWithdraw()) > 0) {
            throw bad("Maximum withdrawal is $" + s.getMaxWithdraw());
        }
        if (req.proofUrl() == null || req.proofUrl().isBlank()) {
            throw bad("A screenshot of the withdrawal confirmation is required");
        }
        WithdrawalRequest w = new WithdrawalRequest();
        w.setUserId(user.getId());
        w.setPayout(payout);
        w.setMobile(req.mobile());
        w.setAmount(amount);
        w.setFeePct(s.getWithdrawFeePct());
        w.setFee(scale(amount.multiply(s.getWithdrawFeePct()).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)));
        w.setReceive(amount.subtract(w.getFee()));
        w.setSourceType(req.sourceType());
        w.setSourceDetail(req.sourceDetail());
        w.setProofUrl(req.proofUrl());

        WalletTransaction tx = new WalletTransaction();
        tx.setUserId(user.getId());
        tx.setType(WalletTransaction.Type.WITHDRAWAL);
        tx.setDescription("Withdrawal to " + payout);
        tx.setAmount(w.getReceive());
        tx.setStatus(WalletTransaction.Status.PENDING);
        transactions.save(tx);

        w.setTransactionId(tx.getId());
        return withdrawals.save(w);
    }

    public PurchaseRequest createPurchase(User user, Dtos.PurchaseReq req) {
        PurchaseRequest.Type type;
        try {
            type = PurchaseRequest.Type.valueOf(req.type().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw bad("Unknown purchase type");
        }
        BigDecimal amount;
        Long courseId = null;
        String description;
        if (type == PurchaseRequest.Type.COURSE) {
            if (req.courseId() == null) throw bad("Course is required");
            Course course = courses.findById(req.courseId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found"));
            if (course.getPrice().signum() == 0) {
                throw bad("This course is free. Enroll directly from its course page.");
            }
            amount = course.getPrice();
            courseId = course.getId();
            description = "Course: " + course.getTitle();
        } else {
            AppSettings s = settings();
            amount = type == PurchaseRequest.Type.VIP_DERIV
                    ? s.getDerivVipPrice()
                    : s.getWeltradeVipPrice();
            description = type == PurchaseRequest.Type.VIP_DERIV ? "Deriv VIP membership" : "Weltrade VIP membership";
        }
        if (amount == null || amount.signum() <= 0) {
            throw bad("This item has no price configured");
        }
        if (req.proofUrl() == null || req.proofUrl().isBlank()) {
            throw bad("A proof of payment screenshot is required");
        }
        PurchaseRequest p = new PurchaseRequest();
        p.setUserId(user.getId());
        p.setType(type);
        p.setCourseId(courseId);
        p.setAmount(amount);
        p.setProofUrl(req.proofUrl());

        WalletTransaction tx = new WalletTransaction();
        tx.setUserId(user.getId());
        tx.setType(WalletTransaction.Type.PURCHASE);
        tx.setDescription(description);
        tx.setAmount(amount);
        tx.setStatus(WalletTransaction.Status.PENDING);
        transactions.save(tx);

        p.setTransactionId(tx.getId());
        return purchases.save(p);
    }

    public DepositRequest decideDeposit(Long id, boolean approve, String note) {
        DepositRequest d = deposits.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Deposit not found"));
        if (d.getStatus() != DepositRequest.Status.PENDING) throw bad("This request was already reviewed");
        d.setStatus(approve ? DepositRequest.Status.APPROVED : DepositRequest.Status.REJECTED);
        d.setAdminNote(note);
        d.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        deposits.save(d);
        settle(d.getTransactionId(), approve);
        return d;
    }

    public WithdrawalRequest decideWithdrawal(Long id, boolean approve, String note) {
        WithdrawalRequest w = withdrawals.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Withdrawal not found"));
        if (w.getStatus() != WithdrawalRequest.Status.PENDING) throw bad("This request was already reviewed");
        w.setStatus(approve ? WithdrawalRequest.Status.APPROVED : WithdrawalRequest.Status.REJECTED);
        w.setAdminNote(note);
        w.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        withdrawals.save(w);
        settle(w.getTransactionId(), approve);
        return w;
    }

    public PurchaseRequest decidePurchase(Long id, boolean approve, String note) {
        PurchaseRequest p = purchases.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase not found"));
        if (p.getStatus() != PurchaseRequest.Status.PENDING) throw bad("This request was already reviewed");
        p.setStatus(approve ? PurchaseRequest.Status.APPROVED : PurchaseRequest.Status.REJECTED);
        p.setAdminNote(note);
        p.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        purchases.save(p);

        if (approve) {
            applyApprovedPurchase(p);
        }
        settle(p.getTransactionId(), approve);
        return p;
    }

    public void applyApprovedPurchase(PurchaseRequest purchase) {
        User user = users.findById(purchase.getUserId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (purchase.getType() == PurchaseRequest.Type.COURSE) {
            Enrollment enrollment = enrollments
                    .findByUserIdAndCourseId(user.getId(), purchase.getCourseId())
                    .orElseGet(Enrollment::new);
            if (enrollment.getId() == null) {
                enrollment.setUserId(user.getId());
                enrollment.setCourseId(purchase.getCourseId());
                enrollments.save(enrollment);
            }
        } else if (purchase.getType() == PurchaseRequest.Type.VIP_DERIV) {
            user.grantMembershipUntil(
                    User.Membership.DERIV_VIP,
                    vipExpiryForPurchase(user, purchase, User.Membership.DERIV_VIP));
            users.save(user);
        } else {
            user.grantMembershipUntil(
                    User.Membership.WELTRADE_VIP,
                    vipExpiryForPurchase(user, purchase, User.Membership.WELTRADE_VIP));
            users.save(user);
        }
    }

    private LocalDateTime vipExpiryForPurchase(
            User user, PurchaseRequest purchase, User.Membership membership) {
        LocalDateTime expiresAt = purchase.getMembershipExpiresAt();
        if (expiresAt != null) return expiresAt;
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime currentExpiry = user.membershipExpiresAt(membership);
        LocalDateTime start = currentExpiry != null && currentExpiry.isAfter(now)
                ? currentExpiry : now;
        purchase.setMembershipExpiresAt(start.plusDays(VIP_ACCESS_DAYS));
        purchases.save(purchase);
        return purchase.getMembershipExpiresAt();
    }

    public PurchaseRequest recordSettledGatewayPurchase(User user, PurchaseRequest.Type type,
                                                        Long courseId, BigDecimal amount, String orderId) {
        var existing = purchases.findByPaymentOrderId(orderId);
        if (existing.isPresent()) {
            PurchaseRequest purchase = existing.get();
            if (purchase.getStatus() == PurchaseRequest.Status.APPROVED) {
                applyApprovedPurchase(purchase);
            }
            return purchase;
        }

        WalletTransaction transaction = new WalletTransaction();
        transaction.setUserId(user.getId());
        transaction.setType(WalletTransaction.Type.PURCHASE);
        transaction.setDescription(type == PurchaseRequest.Type.COURSE
                ? "Course purchase"
                : (type == PurchaseRequest.Type.VIP_DERIV ? "Deriv VIP membership" : "Weltrade VIP membership"));
        transaction.setAmount(amount);
        transaction.setStatus(WalletTransaction.Status.COMPLETED);
        transactions.save(transaction);

        PurchaseRequest purchase = new PurchaseRequest();
        purchase.setUserId(user.getId());
        purchase.setType(type);
        purchase.setCourseId(courseId);
        purchase.setAmount(amount);
        purchase.setProofUrl("dischub:" + orderId);
        purchase.setPaymentOrderId(orderId);
        purchase.setStatus(PurchaseRequest.Status.APPROVED);
        purchase.setTransactionId(transaction.getId());
        purchase.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        purchase.setAdminNote("Paid via Dischub order " + orderId);
        purchase = purchases.save(purchase);

        applyApprovedPurchase(purchase);
        return purchase;
    }

    public PurchaseRequest recordAppleIapPurchase(
            User user,
            PurchaseRequest.Type type,
            Long courseId,
            BigDecimal amount,
            String currency,
            String transactionId,
            LocalDateTime purchasedAt) {
        String purchaseOrderId = "apple:" + transactionId;
        var existing = purchases.findByPaymentOrderId(purchaseOrderId);
        if (existing.isPresent()) {
            PurchaseRequest purchase = existing.get();
            if (!user.getId().equals(purchase.getUserId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "This App Store transaction is already linked to another account");
            }
            if (purchase.getStatus() == PurchaseRequest.Status.APPROVED) applyApprovedPurchase(purchase);
            return purchase;
        }

        WalletTransaction transaction = new WalletTransaction();
        transaction.setUserId(user.getId());
        transaction.setType(WalletTransaction.Type.PURCHASE);
        transaction.setDescription(type == PurchaseRequest.Type.COURSE
                ? "Course purchase" : (type == PurchaseRequest.Type.VIP_DERIV
                ? "Deriv VIP membership" : "Weltrade VIP membership"));
        transaction.setAmount(amount);
        transaction.setCurrency(currency);
        transaction.setStatus(WalletTransaction.Status.COMPLETED);
        transactions.save(transaction);

        PurchaseRequest purchase = new PurchaseRequest();
        purchase.setUserId(user.getId());
        purchase.setType(type);
        purchase.setCourseId(courseId);
        purchase.setAmount(amount);
        purchase.setCurrency(currency);
        purchase.setProofUrl("app-store:" + transactionId);
        purchase.setPaymentOrderId(purchaseOrderId);
        purchase.setStatus(PurchaseRequest.Status.APPROVED);
        purchase.setTransactionId(transaction.getId());
        purchase.setCreatedAt(purchasedAt);
        purchase.setReviewedAt(purchasedAt);
        purchase.setAdminNote("Verified App Store transaction " + transactionId);
        if (type != PurchaseRequest.Type.COURSE) {
            purchase.setMembershipExpiresAt(purchasedAt.plusDays(VIP_ACCESS_DAYS));
        }
        purchases.save(purchase);
        applyApprovedPurchase(purchase);
        return purchase;
    }

    private void settle(Long transactionId, boolean approve) {
        if (transactionId == null) return;
        transactions.findById(transactionId).ifPresent(tx -> {
            tx.setStatus(approve ? WalletTransaction.Status.COMPLETED : WalletTransaction.Status.REJECTED);
            transactions.save(tx);
        });
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal validateVipPrice(BigDecimal price) {
        BigDecimal normalized = scale(price);
        if (normalized.signum() <= 0 || normalized.compareTo(MAX_VIP_PRICE) >= 0) {
            throw bad("VIP membership prices must be greater than $0 and less than $100,000");
        }
        return normalized;
    }

    private List<String> normalizePaymentMethods(List<String> methods, String operation) {
        if (methods.isEmpty()) {
            throw bad("At least one " + operation + " payment method must remain enabled");
        }
        List<String> normalized = new ArrayList<>();
        for (String method : methods) {
            String canonical = supportedPaymentMethod(method);
            if (!normalized.contains(canonical)) normalized.add(canonical);
        }
        return List.copyOf(normalized);
    }

    private String requireEnabledPaymentMethod(String requested, List<String> enabled, String operation) {
        String method = supportedPaymentMethod(requested);
        if (!enabled.contains(method)) {
            throw bad(method + " is not currently enabled for " + operation);
        }
        return method;
    }

    private String supportedPaymentMethod(String requested) {
        if (requested == null || requested.isBlank()) {
            throw bad("Choose a supported payment method");
        }
        return SUPPORTED_PAYMENT_METHODS.stream()
                .filter(method -> method.equalsIgnoreCase(requested.trim()))
                .findFirst()
                .orElseThrow(() -> bad("Choose a supported payment method"));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
