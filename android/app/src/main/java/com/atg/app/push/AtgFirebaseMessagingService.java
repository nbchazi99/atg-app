package com.atg.app.push;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

public class AtgFirebaseMessagingService extends FirebaseMessagingService {

    @Override
    public void onNewToken(String token) {
        PushNotifications.registerToken(this, token);
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        // FCM displays notification payloads automatically while the app is backgrounded.
        // In the foreground, show one local notification so chat messages still make a sound.
        PushNotifications.show(this, message);
    }
}
