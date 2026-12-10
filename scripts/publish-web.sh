#!/usr/bin/env bash
# Publishes web/public to the Amplify app created by the stack, with a config.json built from the stack outputs.
# Amplify has no Git connection, so no GitHub token exists anywhere: this script uploads a zip instead.
# Usage: scripts/publish-web.sh <stack-name> <region>
set -euo pipefail

STACK="$1"
REGION="$2"

output() {
  aws cloudformation describe-stacks --region "$REGION" --stack-name "$STACK" \
    --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text
}

APP_ID="$(output AppId)"
BRANCH="$(output BranchName)"
SITE="$(mktemp -d)"
cp -R web/public/. "$SITE/"

# Public values only: the browser needs them to sign in and call the API
cat > "$SITE/config.json" <<EOF
{
  "region": "$REGION",
  "apiUrl": "$(output ApiUrl)",
  "loginDomain": "$(output LoginDomain)",
  "appClientId": "$(output AppClientId)"
}
EOF

ZIP="$(mktemp -d)/site.zip"
(cd "$SITE" && zip -qr "$ZIP" .)

DEPLOYMENT="$(aws amplify create-deployment --region "$REGION" --app-id "$APP_ID" --branch-name "$BRANCH" --output json)"
JOB_ID="$(echo "$DEPLOYMENT" | jq -r .jobId)"
UPLOAD_URL="$(echo "$DEPLOYMENT" | jq -r .zipUploadUrl)"

curl --fail --silent --show-error -X PUT -H "Content-Type: application/zip" --upload-file "$ZIP" "$UPLOAD_URL"
aws amplify start-deployment --region "$REGION" --app-id "$APP_ID" --branch-name "$BRANCH" --job-id "$JOB_ID" > /dev/null

for _ in $(seq 1 60); do
  STATUS="$(aws amplify get-job --region "$REGION" --app-id "$APP_ID" --branch-name "$BRANCH" --job-id "$JOB_ID" \
    --query 'job.summary.status' --output text)"
  case "$STATUS" in
    SUCCEED) echo "Web app published: $(output AppUrl)"; exit 0 ;;
    FAILED|CANCELLED) echo "Amplify deployment $JOB_ID ended with $STATUS" >&2; exit 1 ;;
  esac
  sleep 5
done
echo "Amplify deployment $JOB_ID did not finish in 5 minutes" >&2
exit 1
