package com.atg.api.web;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PrivacyPolicyController {

    @GetMapping(value = "/privacy-policy", produces = MediaType.TEXT_HTML_VALUE)
    public String privacyPolicy() {
        return """
                <!doctype html>
                <html lang="en">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <meta name="description" content="Privacy policy for Accurate Trading Group (ATG).">
                  <title>ATG Privacy Policy</title>
                  <style>
                    body { color: #172033; font: 16px/1.6 system-ui, sans-serif; margin: 0; }
                    main { margin: 0 auto; max-width: 760px; padding: 40px 24px; }
                    h1, h2 { color: #14213d; }
                    a { color: #9a7415; }
                  </style>
                </head>
                <body>
                  <main>
                    <h1>ATG Privacy Policy</h1>
                    <p>Last updated: December 9, 2026</p>
                    <p>
                      Accurate Trading Group (ATG) collects and uses information needed to provide
                      the ATG app and its services.
                    </p>
                    <h2>Information we handle</h2>
                    <p>
                      Depending on how you use ATG, this may include your name, email address,
                      phone number, account credentials, profile image, app activity, membership
                      and purchase records, support messages, uploaded files, and device
                      notification token.
                    </p>
                    <h2>How we use information</h2>
                    <p>
                      We use this information to create and secure accounts, provide courses and
                      memberships, process and verify payments, respond to support requests,
                      deliver notifications, and operate and improve the app.
                    </p>
                    <h2>Service providers</h2>
                    <p>
                      ATG uses service providers to operate its services, including Firebase for
                      app data and notifications. Payments may be handled by Apple for iOS
                      purchases or by Dischub for EcoCash checkout. Support messages may be
                      processed by automated support tools when enabled. These providers process
                      information as needed to provide their services.
                    </p>
                    <h2>Storage and security</h2>
                    <p>
                      Account and app data is stored using Firebase services. Files uploaded to
                      ATG are stored on ATG's API server. We use technical safeguards intended to
                      protect information, but no method of storage or transmission is completely
                      secure.
                    </p>
                    <h2>Your choices and questions</h2>
                    <p>
                      For questions or requests about your personal information, contact
                      <a href="mailto:munyaradzi144@gmail.com">munyaradzi144@gmail.com</a>.
                      Never send your password, PIN, or payment card details by email.
                    </p>
                  </main>
                </body>
                </html>
                """;
    }
}
