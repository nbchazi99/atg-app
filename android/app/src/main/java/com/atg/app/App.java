package com.atg.app;

import android.app.Application;
import android.util.Log;

import com.atg.app.data.ApiClient;
import com.atg.app.push.PushNotifications;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;

public class App extends Application {

    private static final String TAG = "ATGPush";

    @Override
    public void onCreate() {
        super.onCreate();
        initializeFirebase();
        ApiClient.init(this);
        PushNotifications.createChannel(this);
        if (ApiClient.session().isLoggedIn()) {
            PushNotifications.registerCurrentToken(this);
        }
    }

    private void initializeFirebase() {
        if (FirebaseApp.getApps(this).size() > 0) return;
        FirebaseOptions options = new FirebaseOptions.Builder()
                .setApplicationId("1:517768547113:android:bce29643d35c5d81bb4538")
                .setApiKey("AIzaSyBq0gd9ZS0hlolLz5VCuj6kWA8tVOqhtzU")
                .setProjectId("atg-app-6908e")
                .setGcmSenderId("517768547113")
                .build();
        try {
            FirebaseApp.initializeApp(this, options);
        } catch (RuntimeException error) {
            Log.e(TAG, "Firebase initialization failed; push notifications are unavailable", error);
        }
    }
}
