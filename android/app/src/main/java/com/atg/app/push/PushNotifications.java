package com.atg.app.push;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.atg.app.R;
import com.atg.app.data.ApiClient;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.RemoteMessage;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

public final class PushNotifications {

    public static final String CHANNEL_ID = "chat_messages_v1";
    private static final String TAG = "ATGPush";

    private PushNotifications() {}

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) return;
        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Chat messages", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("Sound alerts for new messages in chat rooms");
        channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), audioAttributes);
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
    }

    public static void registerCurrentToken(Context context) {
        if (ApiClient.session() == null || !ApiClient.session().isLoggedIn()) return;
        if (FirebaseApp.getApps(context).isEmpty()) return;
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (!task.isSuccessful() || task.getResult() == null || task.getResult().isBlank()) {
                Log.w(TAG, "Could not get Firebase messaging token", task.getException());
                return;
            }
            registerToken(context, task.getResult());
        });
    }

    public static void registerToken(Context context, String token) {
        if (token == null || token.isBlank() || ApiClient.session() == null
                || !ApiClient.session().isLoggedIn() || ApiClient.api() == null) return;
        Map<String, String> body = new HashMap<>();
        body.put("token", token);
        body.put("platform", "android");
        ApiClient.api().registerPushToken(body).enqueue(new retrofit2.Callback<>() {
            @Override
            public void onResponse(retrofit2.Call<Map<String, Object>> call,
                                   retrofit2.Response<Map<String, Object>> response) {
                if (!response.isSuccessful()) {
                    Log.w(TAG, "Push token registration failed with HTTP " + response.code());
                }
            }

            @Override
            public void onFailure(retrofit2.Call<Map<String, Object>> call, Throwable error) {
                Log.w(TAG, "Push token registration request failed", error);
            }
        });
    }

    public static void show(Context context, RemoteMessage message) {
        createChannel(context);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.i(TAG, "Notification permission is not granted; skipping chat alert");
            return;
        }
        String title = message.getNotification() == null ? null : message.getNotification().getTitle();
        String body = message.getNotification() == null ? null : message.getNotification().getBody();
        if (title == null || title.isBlank()) title = message.getData().getOrDefault("title", "New chat message");
        if (body == null || body.isBlank()) body = message.getData().getOrDefault("body", "A new message was posted.");

        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setDefaults(NotificationCompat.DEFAULT_ALL);
        NotificationManagerCompat.from(context).notify(
                ThreadLocalRandom.current().nextInt(Integer.MAX_VALUE), notification.build());
    }
}
