# Onward Logistics – From order to doorstep (serverless)

Customers place orders, riders are emailed, a rider uploads a delivery photo straight to S3, and the customer
gets an email when the order is delivered. One SAM application (root `template.yaml` with nested stacks),
deployed only by GitHub Actions to two Regions: **test** in eu-west-1 (deployed) and **prod** in eu-central-1
(defined, switched off with the `PROD_ENABLED` variable).

## Layout

| Path | Nested stack | What it owns |
|---|---|---|
| `web/` | Web | Amplify app (no Git connection, no token) and the static site in `web/public` |
| `platform/identity` | Identity | Cognito user pool (email + optional Google), role groups, role triggers |
| `platform/identity/riders.yaml` | Riders | Custom resource that keeps rider accounts and alert subscriptions in step with `RiderEmails` |
| `platform/events` | Events | EventBridge bus `onward-<env>-events` (30-day archive), ops alarm topic |
| `platform/api` | Api | HTTP API with a JWT authorizer; `route.yaml` adds one route |
| `services/orders` | Orders | `onward-<env>-orders` table, place/list orders, marks orders delivered |
| `services/deliveries` | Deliveries | `onward-<env>-deliveries` table, photo bucket, presigned multipart upload |
| `services/rider-notifications` | RiderNotifications | SNS email to every rider per new order |
| `services/customer-notifications` | CustomerNotifications | SES email to the customer on delivery |
| `libs/common` | – | Shared Java: input validation, roles, event envelope, queue/stream helpers |
| `bootstrap/` | – | Pipeline resources, deployed once per Region by hand (see below) |

Each service has its own data store and talks to others only through events
(`onward.orders/OrderPlaced`, `onward.deliveries/OrderDelivered`). Every consumer has its own queue and DLQ.

## How a change ships

Two workflows, so no code reaches AWS until it has been checked:

1. **ci** (`.github/workflows/ci.yaml`, every push and pull request, no AWS access): Java unit tests
   (`mvn verify`), `sam validate --lint` on every template, JavaScript syntax and no-HTML-rendering checks,
   `shellcheck`, and a gitleaks scan for committed secrets.
2. **pipeline** (`.github/workflows/pipeline.yaml`): starts only when ci has passed on a push to `main`, then
   **build** (`sam build`) → **deploy-test** → **deploy-prod**, always for the exact commit ci tested.
   Each deploy job assumes an AWS role through GitHub OIDC (no stored keys), runs `sam deploy`, and publishes
   the site to Amplify with `scripts/publish-web.sh`. Every function is published as a version behind the `live`
   alias and shifted by **CodeDeploy** (`AllAtOnce` in test, `Canary10Percent5Minutes` in prod), rolling back if
   the service's error alarm fires.

## One-time setup (done by the account owner)

1. **GitHub OIDC provider** (once per account, if not already there): IAM → Identity providers →
   `token.actions.githubusercontent.com`, audience `sts.amazonaws.com`.
2. **Pipeline resources per Region**, from CloudShell in that Region, after uploading `bootstrap/pipeline-resources.yaml`:

   ```bash
   aws cloudformation deploy --stack-name onward-test-pipeline-resources \
     --template-file pipeline-resources.yaml --capabilities CAPABILITY_NAMED_IAM \
     --parameter-overrides Environment=test \
       "RepoSubject=repo:<owner>@<owner-id>/<repo>@<repo-id>" \
     --tags Project=onward "Owner=Katy Great Adonaï" Environment=test
   ```

   GitHub issues immutable OIDC subjects; the exact prefix is shown in the failed-assume error of a first run,
   or built from `gh api repos/<owner>/<repo> --jq '"\(.owner.id) \(.id)"'`.
3. **GitHub environments** `test` (and later `prod`), each with:

   | Kind | Name | Value |
   |---|---|---|
   | secret | `PIPELINE_ROLE_ARN` | `PipelineRoleArn` output |
   | secret | `RIDER_EMAILS` | comma-separated rider emails |
   | secret | `SENDER_EMAIL` | SES From address |
   | secret | `OPS_EMAIL` | optional, alarm emails |
   | variable | `AWS_REGION` | `eu-west-1` / `eu-central-1` |
   | variable | `ARTIFACTS_BUCKET` | `ArtifactsBucketName` output |
   | variable | `CFN_EXECUTION_ROLE_ARN` | `ExecutionRoleArn` output |
   | variable | `GOOGLE_CLIENT_ID` | optional; empty = email sign-in only |
   | variable | `GOOGLE_SECRET_NAME` | optional, e.g. `onward/test/google-oauth` |

   Repository variable `PROD_ENABLED=true` turns on the prod stage (add a required reviewer on `prod`).
4. **Google sign-in (optional)**: create a Secrets Manager secret `onward/test/google-oauth` with
   `{"client_secret": "..."}`; add `https://<login domain>/oauth2/idpresponse` as an authorised redirect URI.
5. **After the first deploy**: confirm the SES verification email for the sender, and each rider confirms the
   SNS subscription email. In the SES sandbox, customers are verified automatically when they sign up.

## Local checks

```bash
mvn install                      # unit tests + shared library into ~/.m2 (sam build needs it)
sam validate --lint -t template.yaml
sam build
```

## Security notes

- No credentials in the repo: OIDC for AWS, Secrets Manager for Google, GitHub secrets for emails.
- Every IAM permission is a managed policy scoped to `onward-<env>-*` resources; no inline policies.
- The API checks the token's scope, then the function re-checks the user's group; IDs come from the token only.
- Request bodies: 16 KB max, unknown fields rejected, every field length/range/character checked (400 with details).
- Photos: JPEG/PNG only, 25 MB max, key chosen by the server, URLs valid 10 minutes, size and type checked after upload.
- The site renders all data as text and sends a strict Content-Security-Policy.
