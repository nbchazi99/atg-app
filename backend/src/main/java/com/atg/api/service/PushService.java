package com.atg.api.service;

import com.atg.api.model.PushToken;
import com.atg.api.model.Room;
import com.atg.api.model.RoomMessage;
import com.atg.api.model.Signal;
import com.atg.api.model.User;
import com.atg.api.repo.PushTokenRepository;
import com.atg.api.repo.UserRepository;
import com.atg.api.web.MembershipAccess;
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
    private static final String CHAT_CHANNEL_ID = "chat_messages_v1";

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
            int sent = sendToTokens(recipientTokens, title, body, "signal_alerts_v1");
            log.info("Signal push dispatch completed: signalId={}, recipients={}, sent={}",
                    signal.getId(), recipientTokens.size(), sent);
        } catch (RuntimeException error) {
            // Signal creation is authoritative; push delivery must not fail the publish request.
            log.warn("Could not dispatch push for signal {}", signal.getId(), error);
        }
    }

    /** Send a sound-enabled chat alert only to other users allowed to access this room. */
    public void notifyNewRoomMessage(Room room, User author, RoomMessage message) {
        try {
            String requiredMembership = MembershipAccess.requiredForRoom(room);
            List<String> recipientTokens = users.findAll().stream()
                    .filter(user -> !Objects.equals(user.getId(), author.getId()))
                    .filter(user -> canReceiveRoomMessage(user, requiredMembership))
                    .flatMap(user -> tokens.findByUserId(user.getId()).stream())
                    .map(PushToken::getToken)
                    .filter(token -> token != null && !token.isBlank())
                    .distinct()
                    .toList();

            String roomName = room.getName() == null || room.getName().isBlank()
                    ? "chat room" : room.getName();
            String authorName = author.getName() == null || author.getName().isBlank()
                    ? "Someone" : author.getName();
            String body = message.getText() == null || message.getText().isBlank()
                    ? "Sent an attachment" : message.getText().trim();
            if (body.length() > 180) body = body.substring(0, 177) + "…";

            int sent = sendToTokens(recipientTokens, "New message in " + roomName,
                    authorName + ": " + body, CHAT_CHANNEL_ID);
            log.info("Chat push dispatch completed: roomId={}, messageId={}, recipients={}, sent={}",
                    room.getId(), message.getId(), recipientTokens.size(), sent);
        } catch (RuntimeException error) {
            // A push failure must never roll back an already-saved chat message.
            log.warn("Could not dispatch chat push for room {}", room.getId(), error);
        }
    }

    private static boolean canReceiveRoomMessage(User user, String requiredMembership) {
        // Community rooms are open to every user. VIP notifications must go only
        // to members of that exact floor, not admins or members of another VIP floor.
        return requiredMembership == null
                || (user.getMembership() != null
                && requiredMembership.equals(user.getMembership().name()));
    }

    private static boolean canReceiveSignal(User user, String audience) {
        if (OPEN_FLOOR.equalsIgnoreCase(audience)) return true;
        if (DERIV_VIP.equalsIgnoreCase(audience)) {
            return user.getMembership() == User.Membership.DERIV_VIP;
        }
        if (WELTRADE_VIP.equalsIgnoreCase(audience)) {
            return user.getMembership() == User.Membership.WELTRADE_VIP;
        }
        return false;
    }

    public int sendToTokens(List<String> tokenList, String title, String body) {
        return sendToTokens(tokenList, title, body, "signal_alerts_v1");
    }

    private int sendToTokens(List<String> tokenList, String title, String body, String channelId) {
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
                                        .setChannelId(channelId)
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
