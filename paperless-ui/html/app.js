const API = '/api/v1/documents';
const STORAGE_KEY = 'paperless-document-ids';

const AUTH = 'http://localhost:8082/realms/paperless/protocol/openid-connect';
const CLIENT_ID = 'paperless-ui';
const REDIRECT_URI = window.location.origin + '/';
const TOKEN_KEY = 'paperless-token';

function base64Url(bytes) {
    return btoa(String.fromCharCode(...new Uint8Array(bytes)))
        .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function randomString() {
    return base64Url(crypto.getRandomValues(new Uint8Array(32)));
}

function getToken() {
    const stored = JSON.parse(localStorage.getItem(TOKEN_KEY) || 'null');
    return stored && stored.expiresAt > Date.now() ? stored : null;
}

async function login() {
    const verifier = randomString();
    const state = randomString();
    sessionStorage.setItem('pkce-verifier', verifier);
    sessionStorage.setItem('pkce-state', state);
    const challenge = base64Url(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier)));
    const params = new URLSearchParams({
        client_id: CLIENT_ID,
        response_type: 'code',
        scope: 'openid',
        redirect_uri: REDIRECT_URI,
        code_challenge: challenge,
        code_challenge_method: 'S256',
        state,
    });
    window.location.assign(`${AUTH}/auth?${params}`);
}

async function handleLoginCallback() {
    const params = new URLSearchParams(window.location.search);
    const code = params.get('code');
    if (!code) {
        return;
    }
    const valid = params.get('state') === sessionStorage.getItem('pkce-state');
    const verifier = sessionStorage.getItem('pkce-verifier');
    window.history.replaceState({}, '', REDIRECT_URI);
    if (!valid || !verifier) {
        return;
    }
    const response = await fetch(`${AUTH}/token`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({
            grant_type: 'authorization_code',
            client_id: CLIENT_ID,
            code,
            redirect_uri: REDIRECT_URI,
            code_verifier: verifier,
        }),
    });
    if (response.ok) {
        const data = await response.json();
        localStorage.setItem(TOKEN_KEY, JSON.stringify({
            accessToken: data.access_token,
            idToken: data.id_token,
            expiresAt: Date.now() + (data.expires_in - 10) * 1000,
        }));
    }
}

function logout() {
    const token = JSON.parse(localStorage.getItem(TOKEN_KEY) || 'null');
    localStorage.removeItem(TOKEN_KEY);
    const params = new URLSearchParams({ client_id: CLIENT_ID, post_logout_redirect_uri: REDIRECT_URI });
    if (token && token.idToken) {
        params.set('id_token_hint', token.idToken);
    }
    window.location.assign(`${AUTH}/logout?${params}`);
}
const $ = (id) => document.getElementById(id);
let currentId = null;
let documentRequestVersion = 0;
const SUPPORTED_FILES = new Map([
    ['pdf', 'application/pdf'], ['png', 'image/png'], ['jpg', 'image/jpeg'],
    ['jpeg', 'image/jpeg'], ['tif', 'image/tiff'], ['tiff', 'image/tiff'],
]);

function showMessage(text, isError) {
    const el = $('message');
    el.textContent = text;
    el.className = isError ? 'error' : 'ok';
}

async function request(url, options = {}) {
    const token = getToken();
    if (!token) {
        await login();
        throw new Error('Bitte anmelden.');
    }
    const headers = { ...options.headers, Authorization: 'Bearer ' + token.accessToken };
    let response;
    try {
        response = await fetch(url, { ...options, headers, signal: AbortSignal.timeout(25000) });
    } catch (error) {
        throw new Error(error.name === 'TimeoutError'
            ? 'Die Anfrage dauert zu lange. Bitte später erneut versuchen.'
            : 'Der Server ist nicht erreichbar. Bitte Verbindung prüfen und erneut versuchen.');
    }
    if (response.status === 401) {
        localStorage.removeItem(TOKEN_KEY);
        await login();
        throw new Error('Sitzung abgelaufen.');
    }
    if (!response.ok) {
        const messages = {
            400: 'Die Angaben sind ungültig. Bitte Eingaben und Dateiformat prüfen.',
            403: 'Du hast keine Berechtigung für diese Aktion.',
            404: 'Das Dokument oder der Kommentar wurde nicht gefunden.',
            413: 'Die Datei ist zu groß. Erlaubt sind maximal 1 MB.',
            415: 'Dieses Dateiformat wird nicht unterstützt. Erlaubt sind PDF, PNG, JPEG und TIFF.',
            429: 'Zu viele Anfragen. Bitte kurz warten und erneut versuchen.',
        };
        throw new Error(messages[response.status] || (response.status >= 500
            ? 'Der Dienst ist vorübergehend nicht verfügbar. Bitte später erneut versuchen.'
            : 'Die Anfrage konnte nicht ausgeführt werden. Bitte erneut versuchen.'));
    }
    return response.status === 204 ? null : response.json();
}

function loadIds() {
    return JSON.parse(localStorage.getItem(STORAGE_KEY) || '[]')
        .map((entry) => typeof entry === 'string' ? { id: entry, filename: '' } : entry)
        .filter((document) => document && typeof document.id === 'string');
}

function rememberId(id, filename) {
    const ids = loadIds().filter((document) => document.id !== id);
    ids.unshift({ id, filename });
    localStorage.setItem(STORAGE_KEY, JSON.stringify(ids));
    renderList();
}

function renderList() {
    renderDocuments('document-list', loadIds());
}

function renderDocuments(listId, documents) {
    const list = $(listId);
    list.replaceChildren();
    for (const { id, filename } of documents) {
        const li = document.createElement('li');
        const link = document.createElement('button');
        link.textContent = filename || `Dokument ${id.slice(0, 8)}…`;
        link.className = 'document';
        link.addEventListener('click', () => openDocument(id));
        li.append(link);
        list.append(li);
    }
}

async function openDocument(id, uploaded) {
    const version = ++documentRequestVersion;
    currentId = null;
    $('detail').hidden = true;
    showMessage('Dokument wird geladen …', false);
    try {
        const doc = uploaded ?? await request(`${API}/${encodeURIComponent(id)}`);
        if (version !== documentRequestVersion) return false;
        currentId = doc.id;
        rememberId(doc.id, doc.filename);
        renderMeta(doc);
        watchProcessing(doc, version);
        $('detail').hidden = false;
        await loadComments();
        if (version !== documentRequestVersion) return false;
        showMessage('', false);
        return true;
    } catch (e) {
        if (version !== documentRequestVersion) return false;
        $('detail').hidden = true;
        showMessage(e.message, true);
        return false;
    }
}

async function watchProcessing(doc, version) {
    const status = $('processing-status');
    const active = () => version === documentRequestVersion && currentId === doc.id && !$('detail').hidden;
    status.className = 'processing';
    status.textContent = 'In Bearbeitung';
    $('summary').textContent = 'Die Zusammenfassung erscheint hier automatisch.';

    while (doc.processingStatus === 'PROCESSING' && !doc.summary) {
        await new Promise(resolve => setTimeout(resolve, 2000));
        if (!active()) return;
        try {
            doc = await request(`${API}/${doc.id}`);
        } catch {
            if (active()) $('summary').textContent = 'Status momentan nicht erreichbar. Neuer Versuch folgt.';
        }
        if (!active()) return;
    }
    const failed = doc.processingStatus === 'FAILED';
    status.className = failed ? 'failed' : 'completed';
    status.textContent = failed ? 'Fehlgeschlagen' : 'Fertig';
    $('summary').textContent = doc.summary || 'Die Texterkennung oder Zusammenfassung ist fehlgeschlagen. Bitte später erneut hochladen.';
}

function renderMeta(doc) {
    const meta = $('meta');
    meta.replaceChildren();
    const rows = [
        ['ID', doc.id],
        ['Dateiname', doc.filename],
        ['Typ', doc.contentType],
        ['Größe', `${doc.size} Bytes`],
        ['Hochgeladen', new Date(doc.uploadedAt).toLocaleString()],
    ];
    for (const [label, value] of rows) {
        const dt = document.createElement('dt');
        dt.textContent = label;
        const dd = document.createElement('dd');
        dd.textContent = value;
        meta.append(dt, dd);
    }
}

async function loadComments() {
    const id = currentId;
    const comments = await request(`${API}/${id}/comments`);
    if (currentId !== id) return;
    const list = $('comments');
    list.replaceChildren();
    for (const c of comments) {
        const li = document.createElement('li');
        const span = document.createElement('span');
        span.textContent = `${c.author}: ${c.text}`;
        const del = document.createElement('button');
        del.textContent = 'Löschen';
        del.className = 'danger';
        del.addEventListener('click', () => deleteComment(c.id));
        li.append(span, del);
        list.append(li);
    }
}

async function deleteComment(commentId) {
    try {
        await request(`${API}/${currentId}/comments/${commentId}`, { method: 'DELETE' });
        await loadComments();
    } catch (e) {
        showMessage(e.message, true);
    }
}

$('delete-document').addEventListener('click', async () => {
    const id = currentId;
    if (!id || !window.confirm('Dokument und alle zugehörigen Kommentare wirklich löschen?')) {
        return;
    }
    const button = $('delete-document');
    button.disabled = true;
    try {
        await request(`${API}/${encodeURIComponent(id)}`, { method: 'DELETE' });
        localStorage.setItem(STORAGE_KEY, JSON.stringify(loadIds().filter((doc) => doc.id !== id)));
        if (currentId === id) {
            documentRequestVersion++;
            currentId = null;
            $('detail').hidden = true;
            $('comments').replaceChildren();
            $('meta').replaceChildren();
        }
        renderList();
        $('search-results').replaceChildren();
        showMessage('Dokument und zugehörige Kommentare gelöscht.', false);
    } catch (e) {
        showMessage(e.message, true);
    } finally {
        button.disabled = false;
    }
});

$('upload-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const file = $('file').files[0];
    if (!file) return;
    if (file.name.length > 255) {
        showMessage('Der Dateiname darf maximal 255 Zeichen lang sein.', true);
        return;
    }
    const extension = file.name.split('.').pop().toLowerCase();
    if (!SUPPORTED_FILES.has(extension) || (file.type && file.type !== SUPPORTED_FILES.get(extension))) {
        showMessage('Dieses Dateiformat wird nicht unterstützt. Erlaubt sind PDF, PNG, JPEG und TIFF.', true);
        return;
    }
    if (!file.size) {
        showMessage('Die Datei ist leer. Bitte eine Datei mit Inhalt auswählen.', true);
        return;
    }
    if (file.size > 1024 * 1024) {
        showMessage('Die Datei ist zu groß. Erlaubt sind maximal 1 MB.', true);
        return;
    }
    const formData = new FormData();
    formData.append('file', file);
    const button = event.target.querySelector('button[type="submit"]');
    button.disabled = true;
    showMessage('Dokument wird hochgeladen …', false);
    try {
        const doc = await request(API, { method: 'POST', body: formData });
        event.target.reset();
        await openDocument(doc.id, doc);
    } catch (e) {
        showMessage(e.message, true);
    } finally {
        button.disabled = false;
    }
});

$('search-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const query = $('search-query').value.trim();
    if (!query) return showMessage('Bitte einen Suchbegriff eingeben.', true);
    $('search-results').replaceChildren();
    try {
        const results = await request(`${API}?query=${encodeURIComponent(query)}`);
        renderDocuments('search-results', results);
        showMessage(`${results.length} Treffer (maximal 50).`, false);
    } catch (error) {
        showMessage(error.message, true);
    }
});

$('comment-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (!$('author').value.trim() || !$('text').value.trim()) {
        showMessage('Bitte Autor und Kommentar ausfüllen.', true);
        return;
    }
    try {
        await request(`${API}/${currentId}/comments`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ author: $('author').value, text: $('text').value }),
        });
        $('text').value = '';
        await loadComments();
        showMessage('Kommentar hinzugefügt.', false);
    } catch (e) {
        showMessage(e.message, true);
    }
});

$('logout').addEventListener('click', logout);

(async () => {
    await handleLoginCallback();
    if (!getToken()) {
        await login();
        return;
    }
    $('app').hidden = false;
    renderList();
})();
