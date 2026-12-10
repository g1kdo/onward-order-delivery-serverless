// Sign-in with Cognito managed login: authorization code + PKCE (no client secret in the browser).
// Tokens live in sessionStorage only for this tab and are cleared on sign-out.

const KEY = 'onward.tokens';
let config;

export function initAuth(appConfig) {
    config = appConfig;
}

export async function signIn() {
    const verifier = randomString(64);
    const state = randomString(32);
    sessionStorage.setItem('onward.pkce', JSON.stringify({ verifier, state }));
    const params = new URLSearchParams({
        response_type: 'code',
        client_id: config.appClientId,
        redirect_uri: redirectUri(),
        scope: 'openid email',
        state,
        code_challenge: await challenge(verifier),
        code_challenge_method: 'S256',
    });
    location.assign(`https://${config.loginDomain}/oauth2/authorize?${params}`);
}

export function signOut() {
    sessionStorage.removeItem(KEY);
    const params = new URLSearchParams({ client_id: config.appClientId, logout_uri: redirectUri() });
    location.assign(`https://${config.loginDomain}/logout?${params}`);
}

/** Finishes the redirect back from Cognito, if this page load is one. */
export async function completeSignIn() {
    const query = new URLSearchParams(location.search);
    const code = query.get('code');
    if (!code) return;
    const saved = JSON.parse(sessionStorage.getItem('onward.pkce') || '{}');
    sessionStorage.removeItem('onward.pkce');
    history.replaceState(null, '', location.pathname);
    if (!saved.state || saved.state !== query.get('state')) throw new Error('Sign-in was interrupted. Please try again.');

    const response = await fetch(`https://${config.loginDomain}/oauth2/token`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({
            grant_type: 'authorization_code',
            client_id: config.appClientId,
            code,
            redirect_uri: redirectUri(),
            code_verifier: saved.verifier,
        }),
    });
    if (!response.ok) throw new Error('Sign-in failed. Please try again.');
    const tokens = await response.json();
    sessionStorage.setItem(KEY, JSON.stringify({
        accessToken: tokens.access_token,
        idToken: tokens.id_token,
        expiresAt: Date.now() + tokens.expires_in * 1000,
    }));
}

/** The signed-in user, or null. The role shown here is only for the screen; the API enforces it again. */
export function currentUser() {
    const tokens = JSON.parse(sessionStorage.getItem(KEY) || 'null');
    if (!tokens || tokens.expiresAt < Date.now() + 30_000) return null;
    const access = decode(tokens.accessToken);
    const id = decode(tokens.idToken);
    const scopes = (access.scope || '').split(' ');
    return {
        email: id.email,
        role: scopes.includes('onward/rider') ? 'rider' : 'customer',
        accessToken: tokens.accessToken,
    };
}

function redirectUri() {
    return `${location.origin}/`;
}

function decode(jwt) {
    const payload = jwt.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(decodeURIComponent(escape(atob(payload))));
}

function randomString(length) {
    const bytes = crypto.getRandomValues(new Uint8Array(length));
    return base64Url(bytes).slice(0, length);
}

async function challenge(verifier) {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
    return base64Url(new Uint8Array(digest));
}

function base64Url(bytes) {
    return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
