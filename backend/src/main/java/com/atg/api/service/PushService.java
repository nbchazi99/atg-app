package com.atg.api.service;

import com.atg.api.model.PushToken;
import com.atg.api.model.Room;
import com.atg.api.model.RoomMessage;
import com.atg.api.model.Signal;
import com.atg.api.model.User;
import com.atg.api.repo.PushTokenRepository;
import com.atg.api.repo.UserRepository;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);
    private static final String OPEN_FLOOR = "OPEN FLOOR";
    private static final String DERIV_VIP = "DERIV VIP";
    private static final String WELTRADE_VIP = "WELTRADE VIP";
    private static final int MAX_MESSAGE_PREVIEW_LENGTH = 120;

    private final PushTokenRepository tokens;
    private final UserRepository users;
    private final FirebaseMessaging messaging;

    public PushService(FirebaseApp firebaseApp, PushTokenRepository tokens, UserRepository users) {
        this.tokens = tokens;
        this.users = users;
        this.messaging = FirebaseMessaging.getInstance(firebaseApp);
    }

    public boolean isEnabled() {
        return messaging != null;
    }

    /** Notify the users allowed to access a newly published signal. Push is best-effort. */
    public void notifyNewSignal(Signal signal) {
        try {
            List<String> recipientTokens = users.findAll().stream()
                    .filter(user -> canReceiveSignal(user, signal.getRoomLabel()))
                    .flatMap(user -> tokens.findByUserId(user.getId()).stream())
                    .map(PushToken::getToken)
                    .filter(token -> token != null && !token.isBlank())
                    .distinct()
                    .toList();
            String symbol = signal.getSymbol() == null || signal.getSymbol().isBlank()
                    ? signal.getTitle() : signal.getSymbol();
            String title = "New trading signal";
            String body = symbol + " · " + signal.getSide().name() + " · " + signal.getRoomLabel();
            int sent = sendToTokens(recipientTokens, title, body);
            log.info("Signal push dispatch completed: signalId={}, recipients={}, sent={}",
                    signal.getId(), recipientTokens.size(), sent);
        } catch (RuntimeException error) {
            // Signal creation is authoritative; push delivery must not fail the publish request.
            log.warn("Could not dispatch push for signal {}", signal.getId(), error);
        }
    }

    /** Notify accessible room members about each newly stored message, excluding its author. */
    public void notifyRoomMessage(Room room, User author, RoomMessage message) {
        try {
            String requiredMembership = MembershipAccess.requiredForRoom(room);
            List<String> recipientTokens = users.findAll().stream()
                    .filter(user -> !Objects.equals(user.getId(), author.getId()))
                    .filter(user -> MembershipAccess.canAccess(user, requiredMembership))
                    .flatMap(user -> tokens.findByUserId(user.getId()).stream())
                    .map(PushToken::getToken)
                    .filter(token -> token != null && !token.isBlank())
                    .distinct()
                    .toList();
            String title = room.getName() + " · " + author.getName();
            String text = message.getText() == null ? "" : message.getText().trim();
            String body = text.isEmpty() ? "Sent an attachment" : truncate(text);
            int sent = sendToTokens(recipientTokens, title, body);
            log.info("Room message push dispatch completed: roomId={}, messageId={}, recipients={}, sent={}",
                    room.getId(), message.getId(), recipientTokens.size(), sent);
        } catch (RuntimeException error) {
            // Message persistence is authoritative; push delivery is best-effort.
            log.warn("Could not dispatch push for room {} message {}", room.getId(), message.getId(), error);
        }
    }

    private static String truncate(String text) {
        return text.length() <= MAX_MESSAGE_PREVIEW_LENGTH
                ? text : text.substring(0, MAX_MESSAGE_PREVIEW_LENGTH - 1) + "…";
    }

    private static boolean canReceiveSignal(User user, String audience) {
        if (user.getRole() == User.Role.ADMIN || OPEN_FLOOR.equalsIgnoreCase(audience)) return true;
        if (DERIV_VIP.equalsIgnoreCase(audience)) {
            return user.getMembership() == User.Membership.DERIV_VIP;
        }
        if (WELTRADE_VIP.equalsIgnoreCase(audience)) {
            return user.getMembership() == User.Membership.WELTRADE_VIP;
        }
        return false;
    }

    public int sendToTokens(List<String> tokenList, String title, String body) {
        if (!isEnabled() || tokenList.isEmpty()) return 0;
        int sent = 0;
        for (String token : tokenList) {
            try {
                messaging.send(Message.builder()
                        .setToken(token)
                        .setNotification(Notification.builder()
                                .setTitle(title)
                                .setBody(body)
                                .build())
                        .setAndroidConfig(AndroidConfig.builder()
                                .setPriority(AndroidConfig.Priority.HIGH)
                                .setNotification(AndroidNotification.builder()
                                        .setChannelId("signal_alerts_v1")
                                        .setSound("default")
                                        .build())
                                .build())
                        .build());
                sent++;
            } catch (FirebaseMessagingException e) {
                if (MessagingErrorCode.INVALID_ARGUMENT.equals(e.getMessagingErrorCode())
                        || MessagingErrorCode.UNREGISTERED.equals(e.getMessagingErrorCode())) {
                    tokens.deleteByToken(token);
                }
                log.warn("Push send failed for a token: {} ({})", e.getMessage(), e.getMessagingErrorCode());
            } catch (Exception e) {
                log.warn("Push send failed for a token", e);
            }
        }
        return sent;
    }
}
