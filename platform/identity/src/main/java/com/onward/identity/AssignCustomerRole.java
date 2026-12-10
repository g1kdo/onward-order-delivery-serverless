package com.onward.identity;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.CognitoUserPoolPostConfirmationEvent;
import com.onward.common.Api;
import com.onward.common.Aws;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.AlreadyExistsException;
import software.amazon.lambda.powertools.logging.PowertoolsLogging;

/**
 * Post-confirmation trigger: everyone who signs themselves up (email or Google) becomes a customer.
 * Riders are created by the template and are never confirmed through sign-up, so this cannot make a rider.
 * While SES is in its sandbox, it also asks SES to verify the customer's address so the delivery email can reach them.
 */
public class AssignCustomerRole implements RequestHandler<CognitoUserPoolPostConfirmationEvent, CognitoUserPoolPostConfirmationEvent> {

    private static final Logger LOG = LoggerFactory.getLogger(AssignCustomerRole.class);

    private final CognitoIdentityProviderClient cognito = CognitoIdentityProviderClient.builder().httpClient(Aws.HTTP).build();
    private final SesV2Client ses = SesV2Client.builder().httpClient(Aws.HTTP).build();
    private final boolean sesSandbox = Boolean.parseBoolean(System.getenv("SES_SANDBOX"));

    @Override
    public CognitoUserPoolPostConfirmationEvent handleRequest(CognitoUserPoolPostConfirmationEvent event, Context context) {
        return PowertoolsLogging.withLogging(context, () -> {
            if (!"PostConfirmation_ConfirmSignUp".equals(event.getTriggerSource())) {
                return event; // password resets also confirm; nothing to do
            }
            cognito.adminAddUserToGroup(b -> b.userPoolId(event.getUserPoolId())
                    .username(event.getUserName())
                    .groupName(Api.CUSTOMERS));
            LOG.info("Added new user to {}", Api.CUSTOMERS);

            String email = event.getRequest().getUserAttributes().get("email");
            if (sesSandbox && email != null) {
                try {
                    ses.createEmailIdentity(b -> b.emailIdentity(email));
                    LOG.info("Asked SES to verify the new customer's address");
                } catch (AlreadyExistsException e) {
                    LOG.info("Customer address already known to SES");
                } catch (RuntimeException e) {
                    LOG.warn("Could not start SES verification; sign-up continues", e); // never block sign-up
                }
            }
            return event;
        });
    }
}
