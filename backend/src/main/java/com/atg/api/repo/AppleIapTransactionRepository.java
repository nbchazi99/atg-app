package com.atg.api.repo;

import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.concurrent.ExecutionException;

@Repository
public class AppleIapTransactionRepository {

    private final Firestore db;

    public AppleIapTransactionRepository(Firestore db) {
        this.db = db;
    }

    public void claim(String transactionId, Long userId, String productId) {
        DocumentReference document = db.collection("apple_iap_transactions").document(transactionId);
        try {
            db.runTransaction(transaction -> {
                DocumentSnapshot existing = transaction.get(document).get();
                if (existing.exists()) {
                    if (!userId.equals(existing.getLong("userId"))
                            || !productId.equals(existing.getString("productId"))) {
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT, "This App Store transaction is already linked to another purchase");
                    }
                    return null;
                }
                transaction.create(document, Map.of(
                        "userId", userId,
                        "productId", productId));
                return null;
            }).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("App Store transaction claim was interrupted", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ResponseStatusException responseStatus) {
                throw responseStatus;
            }
            throw new IllegalStateException("Could not claim App Store transaction", e.getCause());
        }
    }
}
