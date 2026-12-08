package com.atg.api.service;

import com.atg.api.model.Course;
import com.atg.api.model.PurchaseRequest;
import com.atg.api.model.User;
import com.atg.api.repo.AppleIapTransactionRepository;
import com.atg.api.repo.CourseRepository;
import com.atg.api.repo.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AppleIapService {

    public static final String DERIV_VIP_PRODUCT_ID = "com.atg.atgmobile.vip.deriv.30d.v2";
    public static final String WELTRADE_VIP_PRODUCT_ID = "com.atg.atgmobile.vip.weltrade.30d";
    public static final String COURSE_PRODUCT_PREFIX = "com.atg.atgmobile.course.";

    private static final Pattern COURSE_PRODUCT =
            Pattern.compile(Pattern.quote(COURSE_PRODUCT_PREFIX) + "([1-9][0-9]*)");

    private final AppleTransactionVerifier verifier;
    private final AppleIapTransactionRepository appleTransactions;
    private final CourseRepository courses;
    private final WalletService wallet;

    public AppleIapService(
            AppleTransactionVerifier verifier,
            AppleIapTransactionRepository appleTransactions,
            CourseRepository courses,
            WalletService wallet) {
        this.verifier = verifier;
        this.appleTransactions = appleTransactions;
        this.courses = courses;
        this.wallet = wallet;
    }

    public Map<String, Object> verifyPurchase(User user, String requestedProductId, String signedTransaction) {
        AppleTransactionVerifier.VerifiedTransaction transaction = verifier.verify(signedTransaction);
        if (!requestedProductId.equals(transaction.productId())) {
            throw bad("The App Store transaction is for a different product");
        }
        if (transaction.appAccountToken() == null
                || !transaction.appAccountToken().equals(user.getAppAccountToken())) {
            throw bad("This App Store purchase is not linked to the signed-in account");
        }
        if (transaction.transactionId() == null
                || !transaction.transactionId().matches("[0-9]{1,64}")) {
            throw bad("The App Store transaction ID is invalid");
        }
        if (transaction.revocationDate() != null) {
            throw bad("This App Store purchase has been revoked");
        }
        if (transaction.purchaseDate() == null) {
            throw bad("The App Store transaction has no purchase date");
        }
        if (transaction.price() == null || transaction.price() <= 0
                || transaction.currency() == null || !transaction.currency().matches("[A-Z]{3}")) {
            throw bad("The App Store transaction has invalid price information");
        }

        LocalDateTime purchasedAt = LocalDateTime.ofInstant(transaction.purchaseDate(), ZoneOffset.UTC);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (purchasedAt.isAfter(now.plusMinutes(5))) {
            throw bad("The App Store transaction date is in the future");
        }

        PurchaseRequest.Type type;
        Long courseId = null;
        if (DERIV_VIP_PRODUCT_ID.equals(requestedProductId)) {
            type = PurchaseRequest.Type.VIP_DERIV;
        } else if (WELTRADE_VIP_PRODUCT_ID.equals(requestedProductId)) {
            type = PurchaseRequest.Type.VIP_WELTRADE;
        } else {
            Matcher courseMatch = COURSE_PRODUCT.matcher(requestedProductId);
            if (!courseMatch.matches()) throw bad("This App Store product is not configured for ATG");
            try {
                courseId = Long.valueOf(courseMatch.group(1));
            } catch (NumberFormatException e) {
                throw bad("The App Store course product ID is invalid");
            }
            Course course = courses.findById(courseId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found"));
            if (course.getPrice() == null || course.getPrice().signum() <= 0) {
                throw bad("This course is not configured as a paid course");
            }
            type = PurchaseRequest.Type.COURSE;
        }

        appleTransactions.claim(transaction.transactionId(), user.getId(), requestedProductId);
        BigDecimal amount = BigDecimal.valueOf(transaction.price(), 3);
        PurchaseRequest purchase = wallet.recordAppleIapPurchase(
                user, type, courseId, amount, transaction.currency(),
                transaction.transactionId(), purchasedAt);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("purchase", purchase);
        response.put("membership", user.getMembership().name());
        response.put("membershipExpiresAt", type == PurchaseRequest.Type.COURSE
                ? null : purchase.getMembershipExpiresAt());
        return response;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
