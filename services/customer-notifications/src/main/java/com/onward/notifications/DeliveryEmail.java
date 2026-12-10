package com.onward.notifications;

import com.onward.common.Api;
import com.onward.common.Aws;
import com.onward.common.events.MalformedEvent;
import com.onward.common.events.OrderEvents.OrderDelivered;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AttributeType;
import software.amazon.awssdk.services.sesv2.SesV2Client;

/**
 * Looks up the customer's address in Cognito at send time (so no personal data is copied into our tables
 * or onto the bus) and sends one SES email. Customer-typed text is HTML-escaped in the HTML part.
 */
final class DeliveryEmail {

    private final CognitoIdentityProviderClient cognito = CognitoIdentityProviderClient.builder().httpClient(Aws.HTTP).build();
    private final SesV2Client ses = SesV2Client.builder().httpClient(Aws.HTTP).build();
    private final String userPoolId;
    private final String sender;

    DeliveryEmail(String userPoolId, String sender) {
        this.userPoolId = userPoolId;
        this.sender = sender;
    }

    String send(String customerId, OrderDelivered delivered, String summary) {
        String to = emailOf(customerId);
        String subject = "Your Onward order has been delivered";
        String text = "Good news: your order " + delivered.orderId() + " (" + summary + ") was delivered at "
                + delivered.deliveredAt() + ".\n\nThank you for ordering with Onward.";
        String html = "<p>Good news: your order <b>" + escape(delivered.orderId()) + "</b> (" + escape(summary)
                + ") was delivered at " + escape(delivered.deliveredAt()) + ".</p><p>Thank you for ordering with Onward.</p>";
        return ses.sendEmail(b -> b.fromEmailAddress(sender)
                .destination(d -> d.toAddresses(to))
                .content(c -> c.simple(m -> m
                        .subject(s -> s.data(subject).charset("UTF-8"))
                        .body(body -> body.text(t -> t.data(text).charset("UTF-8")).html(h -> h.data(html).charset("UTF-8"))))))
                .messageId();
    }

    private String emailOf(String customerId) {
        if (!Api.isUuid(customerId)) { // it goes into a Cognito filter expression: only a plain UUID is allowed
            throw new MalformedEvent("customerId is not a Cognito user ID");
        }
        return cognito.listUsers(b -> b.userPoolId(userPoolId).filter("sub = \"" + customerId + "\"").limit(1))
                .users().stream()
                .flatMap(u -> u.attributes().stream())
                .filter(a -> "email".equals(a.name()))
                .map(AttributeType::value)
                .findFirst()
                .orElseThrow(() -> new MalformedEvent("Customer has no email address"));
    }

    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '&' -> out.append("&amp;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
