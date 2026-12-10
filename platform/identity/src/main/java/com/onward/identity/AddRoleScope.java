package com.onward.identity;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.CognitoUserPoolPreTokenGenerationEventV2;
import com.amazonaws.services.lambda.runtime.events.CognitoUserPoolPreTokenGenerationEventV2.AccessTokenGeneration;
import com.amazonaws.services.lambda.runtime.events.CognitoUserPoolPreTokenGenerationEventV2.ClaimsAndScopeOverrideDetails;
import com.onward.common.Api;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.lambda.powertools.logging.PowertoolsLogging;

import java.util.Arrays;
import java.util.List;

/**
 * Pre-token trigger (V2): adds exactly one role scope to the access token, from the user's Cognito group.
 * The API's JWT authorizer checks that scope on every route, so a wrong-role call is refused before any code runs.
 */
public class AddRoleScope implements RequestHandler<CognitoUserPoolPreTokenGenerationEventV2, CognitoUserPoolPreTokenGenerationEventV2> {

    private static final Logger LOG = LoggerFactory.getLogger(AddRoleScope.class);

    @Override
    public CognitoUserPoolPreTokenGenerationEventV2 handleRequest(CognitoUserPoolPreTokenGenerationEventV2 event, Context context) {
        return PowertoolsLogging.withLogging(context, () -> {
            String scope = scopeFor(groupsOf(event));
            event.setResponse(CognitoUserPoolPreTokenGenerationEventV2.Response.builder()
                    .withClaimsAndScopeOverrideDetails(ClaimsAndScopeOverrideDetails.builder()
                            .withAccessTokenGeneration(AccessTokenGeneration.builder()
                                    .withScopesToAdd(new String[]{scope})
                                    .build())
                            .build())
                    .build());
            LOG.info("Issued token with scope {}", scope);
            return event;
        });
    }

    /** Riders get the rider scope; everyone else is a customer. */
    static String scopeFor(List<String> groups) {
        return Api.RIDERS.equals(Api.roleOf(groups)) ? "onward/rider" : "onward/customer";
    }

    private static List<String> groupsOf(CognitoUserPoolPreTokenGenerationEventV2 event) {
        if (event.getRequest() == null || event.getRequest().getGroupConfiguration() == null
                || event.getRequest().getGroupConfiguration().getGroupsToOverride() == null) {
            return List.of();
        }
        return Arrays.asList(event.getRequest().getGroupConfiguration().getGroupsToOverride());
    }
}
