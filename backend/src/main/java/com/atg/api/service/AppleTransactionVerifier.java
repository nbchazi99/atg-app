package com.atg.api.service;

import com.apple.itunes.storekit.model.Environment;
import com.apple.itunes.storekit.model.JWSTransactionDecodedPayload;
import com.apple.itunes.storekit.verification.SignedDataVerifier;
import com.apple.itunes.storekit.verification.VerificationException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;

@Service
public class AppleTransactionVerifier {

    private static final String[] APPLE_ROOTS = {
            "/apple/AppleIncRootCertificate.cer",
            "/apple/AppleRootCA-G2.cer",
            "/apple/AppleRootCA-G3.cer"
    };

    private final String bundleId;
    private final String appAppleId;
    private final ObjectMapper json;

    public AppleTransactionVerifier(
            @Value("${app.store.bundle-id}") String bundleId,
            @Value("${app.store.apple-app-id:}") String appAppleId,
            ObjectMapper json) {
        this.bundleId = bundleId;
        this.appAppleId = appAppleId;
        this.json = json;
    }

    public VerifiedTransaction verify(String signedTransaction) {
        try {
            Environment environment = transactionEnvironment(signedTransaction);
            Long numericAppId = null;
            if (Environment.PRODUCTION.equals(environment)) {
                if (appAppleId.isBlank()) {
                    throw new IllegalStateException("APPLE_APP_ID is required to verify production App Store transactions");
                }
                numericAppId = Long.valueOf(appAppleId);
            }

            try (SetStreams roots = openAppleRoots()) {
                SignedDataVerifier verifier = new SignedDataVerifier(
                        roots.streams(), bundleId, numericAppId, environment, true);
                JWSTransactionDecodedPayload transaction =
                        verifier.verifyAndDecodeTransaction(signedTransaction);
                return new VerifiedTransaction(
                        transaction.getTransactionId(),
                        transaction.getProductId(),
                        transaction.getBundleId(),
                        transaction.getEnvironment().getValue(),
                        transaction.getPurchaseDate() == null
                                ? null : Instant.ofEpochMilli(transaction.getPurchaseDate()),
                        transaction.getRevocationDate() == null
                                ? null : Instant.ofEpochMilli(transaction.getRevocationDate()),
                        transaction.getPrice(),
                        transaction.getCurrency(),
                        transaction.getAppAccountToken() == null
                                ? null : transaction.getAppAccountToken().toString());
            }
        } catch (VerificationException e) {
            throw new IllegalArgumentException("The App Store transaction signature or app details are invalid", e);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not verify the App Store transaction", e);
        }
    }

    private Environment transactionEnvironment(String signedTransaction) throws Exception {
        String[] parts = signedTransaction.split("\\.");
        if (parts.length != 3) throw new IllegalArgumentException("Invalid signed App Store transaction");
        JsonNode payload = json.readTree(Base64.getUrlDecoder().decode(parts[1]));
        Environment environment = Environment.fromValue(payload.path("environment").asText());
        if (environment != Environment.PRODUCTION && environment != Environment.SANDBOX) {
            throw new IllegalArgumentException("Only App Store production and sandbox transactions are accepted");
        }
        return environment;
    }

    private SetStreams openAppleRoots() {
        try {
            var classLoader = AppleTransactionVerifier.class.getResourceAsStream(APPLE_ROOTS[0]);
            if (classLoader == null) throw new IllegalStateException("Apple root certificate is missing");
            InputStream[] streams = new InputStream[APPLE_ROOTS.length];
            streams[0] = classLoader;
            for (int i = 1; i < APPLE_ROOTS.length; i++) {
                streams[i] = AppleTransactionVerifier.class.getResourceAsStream(APPLE_ROOTS[i]);
                if (streams[i] == null) throw new IllegalStateException("Apple root certificate is missing");
            }
            return new SetStreams(Set.of(streams));
        } catch (RuntimeException e) {
            throw e;
        }
    }

    public record VerifiedTransaction(
            String transactionId,
            String productId,
            String bundleId,
            String environment,
            Instant purchaseDate,
            Instant revocationDate,
            Long price,
            String currency,
            String appAccountToken) {}

    private record SetStreams(Set<InputStream> streams) implements AutoCloseable {
        @Override
        public void close() throws Exception {
            for (InputStream stream : streams) stream.close();
        }
    }
}
