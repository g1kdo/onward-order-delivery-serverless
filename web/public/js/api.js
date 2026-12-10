// Calls the Onward API with the signed-in user's access token and turns errors into readable messages.

let apiUrl;

export function initApi(appConfig) {
    apiUrl = appConfig.apiUrl;
}

export async function call(user, method, path, body) {
    const response = await fetch(`${apiUrl}${path}`, {
        method,
        headers: {
            Authorization: `Bearer ${user.accessToken}`,
            ...(body ? { 'Content-Type': 'application/json' } : {}),
        },
        body: body ? JSON.stringify(body) : undefined,
    });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
        const fields = data.fieldErrors ? Object.entries(data.fieldErrors).map(([f, m]) => `${f} ${m}`).join('; ') : '';
        throw new Error(`${data.message || `Request failed (${response.status})`}${fields ? `: ${fields}` : ''}`);
    }
    return data;
}

/**
 * Uploads a photo straight to S3: the API returns one presigned URL per part, the browser PUTs each slice,
 * and the API completes the upload with the parts' ETags. The photo never passes through our functions.
 */
export async function uploadPhoto(user, orderId, file, onProgress) {
    const start = await call(user, 'POST', `/deliveries/${orderId}/photo-upload`,
        { contentType: file.type, sizeBytes: file.size });
    const parts = [];
    for (const part of start.parts) {
        const from = (part.partNumber - 1) * start.partSize;
        const response = await fetch(part.url, { method: 'PUT', body: file.slice(from, from + start.partSize) });
        if (!response.ok) throw new Error(`Photo upload failed on part ${part.partNumber}`);
        parts.push({ partNumber: part.partNumber, eTag: response.headers.get('ETag') });
        onProgress(part.partNumber, start.parts.length);
    }
    return call(user, 'POST', `/deliveries/${orderId}/complete`, { uploadId: start.uploadId, key: start.key, parts });
}
