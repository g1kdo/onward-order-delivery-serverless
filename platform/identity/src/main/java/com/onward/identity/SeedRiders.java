package com.onward.identity;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.CloudFormationCustomResourceEvent;
import com.onward.common.Aws;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AttributeType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.DeliveryMediumType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.UserNotFoundException;
import software.amazon.awssdk.services.cognitoidentityprovider.model.UsernameExistsException;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.Subscription;
import software.amazon.lambda.powertools.cloudformation.AbstractCustomResourceHandler;
import software.amazon.lambda.powertools.cloudformation.Response;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Custom resource that keeps the seeded riders in step with the RiderEmails parameter:
 * each rider is a Cognito user in the riders group (Cognito emails a temporary password)
 * and an email subscriber of the riders topic. A rider removed from the list is disabled,
 * taken out of the group and unsubscribed. Nothing else can ever put a user in the riders group.
 */
public class SeedRiders extends AbstractCustomResourceHandler {

    static final String RIDERS_GROUP = "riders";
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s<>]{1,64}@[^@\\s<>]{1,190}\\.[A-Za-z]{2,}$");
    private static final Logger LOG = LogManager.getLogger(SeedRiders.class);
    private static final CognitoIdentityProviderClient COGNITO =
            CognitoIdentityProviderClient.builder().httpClient(Aws.HTTP).build();
    private static final SnsClient SNS = SnsClient.builder().httpClient(Aws.HTTP).build();

    @Override
    protected Response create(CloudFormationCustomResourceEvent event, Context context) {
        return apply(event.getResourceProperties(), Set.of());
    }

    @Override
    protected Response update(CloudFormationCustomResourceEvent event, Context context) {
        return apply(event.getResourceProperties(), emails(event.getOldResourceProperties()));
    }

    @Override
    protected Response delete(CloudFormationCustomResourceEvent event, Context context) {
        return Response.success(physicalId(event.getResourceProperties())); // the pool and topic go with the stack
    }

    private Response apply(Map<String, Object> properties, Set<String> previous) {
        String pool = (String) properties.get("UserPoolId");
        String topic = (String) properties.get("RidersTopicArn");
        Set<String> wanted = emails(properties);
        List<Subscription> subscriptions = SNS.listSubscriptionsByTopicPaginator(r -> r.topicArn(topic))
                .subscriptions().stream().toList();

        for (String email : wanted) {
            addRider(pool, email);
            boolean subscribed = subscriptions.stream().anyMatch(s -> email.equalsIgnoreCase(s.endpoint()));
            if (!subscribed) SNS.subscribe(r -> r.topicArn(topic).protocol("email").endpoint(email));
        }
        for (String email : removed(previous, wanted)) {
            removeRider(pool, email);
            subscriptions.stream()
                    .filter(s -> email.equalsIgnoreCase(s.endpoint()) && s.subscriptionArn().startsWith("arn:"))
                    .forEach(s -> SNS.unsubscribe(r -> r.subscriptionArn(s.subscriptionArn())));
        }
        LOG.info("Riders in sync: {} seeded, {} removed", wanted.size(), removed(previous, wanted).size());
        return Response.success(physicalId(properties));
    }

    private static void addRider(String pool, String email) {
        try {
            COGNITO.adminCreateUser(r -> r.userPoolId(pool).username(email)
                    .desiredDeliveryMediums(DeliveryMediumType.EMAIL)
                    .userAttributes(AttributeType.builder().name("email").value(email).build(),
                            AttributeType.builder().name("email_verified").value("true").build()));
        } catch (UsernameExistsException alreadyThere) {
            COGNITO.adminEnableUser(r -> r.userPoolId(pool).username(email));
        }
        COGNITO.adminAddUserToGroup(r -> r.userPoolId(pool).username(email).groupName(RIDERS_GROUP));
    }

    private static void removeRider(String pool, String email) {
        try {
            COGNITO.adminRemoveUserFromGroup(r -> r.userPoolId(pool).username(email).groupName(RIDERS_GROUP));
            COGNITO.adminDisableUser(r -> r.userPoolId(pool).username(email));
        } catch (UserNotFoundException gone) {
            LOG.info("Removed rider no longer exists");
        }
    }

    /** Reads and checks the RiderEmails property; one bad address fails the deployment instead of seeding it. */
    static Set<String> emails(Map<String, Object> properties) {
        Set<String> emails = new LinkedHashSet<>();
        if (properties == null || !(properties.get("RiderEmails") instanceof Collection<?> list)) return emails;
        for (Object value : list) {
            String email = String.valueOf(value).trim().toLowerCase();
            if (email.isEmpty()) continue;
            if (!EMAIL.matcher(email).matches()) throw new IllegalArgumentException("RiderEmails has an invalid address");
            emails.add(email);
        }
        return emails;
    }

    static Set<String> removed(Set<String> previous, Set<String> wanted) {
        Set<String> removed = new LinkedHashSet<>(previous);
        removed.removeAll(wanted);
        return removed;
    }

    private static String physicalId(Map<String, Object> properties) {
        return "onward-riders-" + properties.get("UserPoolId");
    }
}
