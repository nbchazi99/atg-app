package com.atg.api.web;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SupportPageController {

    @GetMapping(value = "/support", produces = MediaType.TEXT_HTML_VALUE)
    public String support() {
        return """
                <!doctype html>
                <html lang="en">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <meta name="description" content="Contact Accurate Trading Group app support.">
                  <title>ATG App Support</title>
                  <style>
                    body { color: #172033; font: 16px/1.6 system-ui, sans-serif; margin: 0; }
                    main { margin: 0 auto; max-width: 680px; padding: 48px 24px; }
                    h1 { color: #14213d; }
                    a { color: #9a7415; }
                    .contact { background: #f5f6f8; border-radius: 12px; padding: 20px; }
                  </style>
                </head>
                <body>
                  <main>
                    <h1>ATG App Support</h1>
                    <p>
                      Need help with your Accurate Trading Group account, courses,
                      VIP membership, or the app? Contact our support team.
                    </p>
                    <section class="contact" aria-label="Contact support">
                      <p>Email: <a href="mailto:munyaradzi144@gmail.com">munyaradzi144@gmail.com</a></p>
                      <p>
                        To help us investigate, include a brief description of the issue
                        and your app version. Never email your password or payment card details.
                      </p>
                    </section>
                  </main>
                </body>
                </html>
                """;
    }
}
