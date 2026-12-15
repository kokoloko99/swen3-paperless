// Die relative API-Adresse wird von NGINX an das Backend weitergeleitet.
const API = '/api/v1/documents';
const STORAGE_KEY = 'paperless-document-ids';

// Legt die Adresse und die Browser-Anwendung für den Keycloak-Login fest.
const AUTH = 'http://localhost:8082/realms/paperless/protocol/openid-connect';
const CLIENT_ID = 'paperless-ui';
const REDIRECT_URI = window.location.origin + '/';
const TOKEN_KEY = 'paperless-token';

// Wandelt Bytes in eine Zeichenfolge um, die sicher in eine URL passt.
function base64Url(bytes) {
    return btoa(String.fromCharCode(...new Uint8Array(bytes)))
        .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

// Erzeugt einen zufälligen Wert für die Absicherung des Logins.
function randomString() {
    return base64Url(crypto.getRandomValues(new Uint8Array(32)));
}

// Liest den gespeicherten Token nur dann aus, wenn er noch gültig ist.
function getToken() {
    const stored = JSON.parse(localStorage.getItem(TOKEN_KEY) || 'null');
    return stored && stored.expiresAt > Date.now() ? stored : null;
}

// Bereitet den geschützten Login mit PKCE vor und öffnet die Keycloak-Anmeldeseite.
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

// Prüft die Login-Rückkehr und tauscht den Anmeldecode gegen Tokens aus.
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

// Entfernt den lokalen Token und meldet den Benutzer bei Keycloak ab.
function logout() {
    const token = JSON.parse(localStorage.getItem(TOKEN_KEY) || 'null');
    localStorage.removeItem(TOKEN_KEY);
    const params = new URLSearchParams({ client_id: CLIENT_ID, post_logout_redirect_uri: REDIRECT_URI });
    if (token && token.idToken) {
        params.set('id_token_hint', token.idToken);
    }
    window.location.assign(`${AUTH.replace('/protocol/openid-connect', '')}/protocol/openid-connect/logout?${params}`);
}
// Sucht ein HTML-Element über seine ID.
const $ = (id) => document.getElementById(id);
let currentId = null;
let documentRequestVersion = 0;
let pollTimer = null;

const PROCESSING_LABELS = {
    UNKNOWN: 'Für dieses ältere Dokument liegt kein Verarbeitungsstatus vor.',
    OCR_PENDING: 'Dokument hochgeladen. Die Texterkennung wartet auf Verarbeitung.',
    OCR_PROCESSING: 'Der Dokumenttext wird erkannt …',
    SUMMARY_PENDING: 'Der Text ist erkannt. Die Zusammenfassung wartet auf Verarbeitung.',
    SUMMARIZING: 'Der Text ist erkannt. Die Zusammenfassung wird erstellt …',
    COMPLETED: 'Die Zusammenfassung ist fertig.',
    OCR_FAILED: 'Die Texterkennung ist fehlgeschlagen. Bitte Dateiformat und Dateiinhalt prüfen.',
    SUMMARY_FAILED: 'Die Zusammenfassung konnte nicht erstellt werden. Bitte das Dokument später erneut hochladen.',
};
const ACTIVE_STATUSES = new Set(['OCR_PENDING', 'OCR_PROCESSING', 'SUMMARY_PENDING', 'SUMMARIZING']);
const SUPPORTED_FILES = new Map([
    ['pdf', 'application/pdf'], ['png', 'image/png'], ['jpg', 'image/jpeg'],
    ['jpeg', 'image/jpeg'], ['tif', 'image/tiff'], ['tiff', 'image/tiff'],
]);

// Zeigt eine Erfolgs- oder Fehlermeldung auf der Oberfläche an.
function showMessage(text, isError) {
    const el = $('message');
    el.textContent = text;
    el.className = isError ? 'error' : 'ok';
}

// Ruft die API mit dem Bearer-Token auf und meldet fehlgeschlagene Anfragen.
async function request(url, options = {}) {
    const token = getToken();
    if (!token) {
        await login();
        throw new Error('Bitte anmelden.');
    }
    const headers = { ...options.headers, Authorization: 'Bearer ' + token.accessToken };
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 25000);
    let response;
    try {
        response = await fetch(url, { ...options, headers, signal: controller.signal });
    } catch (error) {
        throw new Error(error.name === 'AbortError'
            ? 'Die Anfrage dauert zu lange. Bitte später erneut versuchen.'
            : 'Der Server ist nicht erreichbar. Bitte Verbindung prüfen und erneut versuchen.');
    } finally {
        clearTimeout(timeout);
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
    return response;
}

// Liest die gemerkten Dokumente aus dem Speicher dieses Browsers.
function loadIds() {
    return JSON.parse(localStorage.getItem(STORAGE_KEY) || '[]')
        .map((entry) => typeof entry === 'string' ? { id: entry, filename: '' } : entry)
        .filter((document) => document && typeof document.id === 'string');
}

// Merkt sich ID und Dateiname eines Dokuments und aktualisiert die Liste.
function rememberId(id, filename) {
    const ids = loadIds().filter((document) => document.id !== id);
    ids.unshift({ id, filename });
    localStorage.setItem(STORAGE_KEY, JSON.stringify(ids));
    renderList();
}

// Erstellt die sichtbare Dokumentliste mit anklickbaren Einträgen.
function renderList() {
    const list = $('document-list');
    list.replaceChildren();
    for (const { id, filename } of loadIds()) {
        const li = document.createElement('li');
        const link = document.createElement('a');
        link.textContent = filename || `Dokument ${id.slice(0, 8)}…`;
        link.title = `ID: ${id}`;
        link.addEventListener('click', () => openDocument(id));
        li.append(link);
        list.append(li);
    }
}

// Lädt fehlende Dateinamen für bereits gemerkte Dokumente nach.
async function loadDocumentNames() {
    for (const { id } of loadIds().filter((document) => !document.filename)) {
        try {
            const doc = await (await request(`${API}/${encodeURIComponent(id)}`)).json();
            rememberId(doc.id, doc.filename);
        } catch (e) {
            console.warn(`Could not load document ${id}`, e);
        }
    }
}

// Lädt Dokumentdaten und Kommentare und zeigt sie oder eine Fehlermeldung an.
async function openDocument(id) {
    const version = ++documentRequestVersion;
    clearTimeout(pollTimer);
    currentId = null;
    $('detail').hidden = true;
    showMessage('Dokument wird geladen …', false);
    try {
        const doc = await (await request(`${API}/${encodeURIComponent(id)}`)).json();
        if (version !== documentRequestVersion) return false;
        currentId = doc.id;
        rememberId(doc.id, doc.filename);
        renderMeta(doc);
        renderProcessing(doc);
        $('detail').hidden = false;
        await loadComments();
        if (version !== documentRequestVersion) return false;
        showMessage('', false);
        scheduleStatusRefresh(doc, version);
        return true;
    } catch (e) {
        if (version !== documentRequestVersion) return false;
        $('detail').hidden = true;
        showMessage(e.message, true);
        return false;
    }
}

function renderProcessing(doc) {
    const status = doc.processingStatus || (doc.summary ? 'COMPLETED' : 'UNKNOWN');
    $('processing-status').textContent = PROCESSING_LABELS[status] || PROCESSING_LABELS.UNKNOWN;
    $('processing-status').className = 'processing-state'
        + (status.endsWith('_FAILED') ? ' error' : status === 'COMPLETED' ? ' ok' : '');
    $('summary').textContent = doc.summary || (status.endsWith('_FAILED')
        ? 'Keine Zusammenfassung verfügbar.'
        : 'Noch keine Zusammenfassung verfügbar.');
}

function scheduleStatusRefresh(doc, version, delay = 2000) {
    if (!ACTIVE_STATUSES.has(doc.processingStatus) || currentId !== doc.id || version !== documentRequestVersion) return;
    clearTimeout(pollTimer);
    pollTimer = setTimeout(async () => {
        try {
            const latest = await (await request(`${API}/${encodeURIComponent(doc.id)}`)).json();
            if (currentId !== doc.id || version !== documentRequestVersion) return;
            renderProcessing(latest);
            scheduleStatusRefresh(latest, version);
        } catch (error) {
            if (currentId !== doc.id || version !== documentRequestVersion) return;
            $('processing-status').textContent = error.message + ' Der Status wird erneut abgefragt.';
            $('processing-status').className = 'processing-state error';
            scheduleStatusRefresh(doc, version, 10000);
        }
    }, delay);
}

$('refresh-document').addEventListener('click', () => {
    if (currentId) openDocument(currentId);
});

// Schreibt die Metadaten des Dokuments in den Detailbereich.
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

// Lädt die Kommentare und zeigt sie mit ihren Löschbuttons an.
async function loadComments() {
    const id = currentId;
    const comments = await (await request(`${API}/${id}/comments`)).json();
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

// Löscht den Kommentar über die API und lädt danach die Liste neu.
async function deleteComment(commentId) {
    try {
        await request(`${API}/${currentId}/comments/${commentId}`, { method: 'DELETE' });
        await loadComments();
    } catch (e) {
        showMessage(e.message, true);
    }
}

// Löscht das Dokument samt Kommentaren und entfernt es aus der gemerkten Liste.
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
            clearTimeout(pollTimer);
            documentRequestVersion++;
            currentId = null;
            $('detail').hidden = true;
            $('comments').replaceChildren();
            $('meta').replaceChildren();
        }
        renderList();
        showMessage('Dokument und zugehörige Kommentare gelöscht.', false);
    } catch (e) {
        showMessage(e.message, true);
    } finally {
        button.disabled = false;
    }
});

// Sendet die ausgewählte Datei als FormData an die Upload-API.
$('upload-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const file = $('file').files[0];
    if (!file) return;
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
        const doc = await (await request(API, { method: 'POST', body: formData })).json();
        event.target.reset();
        if (await openDocument(doc.id)) showMessage('Dokument hochgeladen. Der Verarbeitungsstatus wird automatisch aktualisiert.', false);
    } catch (e) {
        showMessage(e.message, true);
    } finally {
        button.disabled = false;
    }
});

// Öffnet das Dokument mit der eingegebenen ID.
$('lookup-form').addEventListener('submit', (event) => {
    event.preventDefault();
    openDocument($('lookup-id').value.trim());
});

// Sendet Autor und Kommentartext als JSON an die API.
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

// Verbindet den Abmeldebutton mit der Logout-Funktion.
$('logout').addEventListener('click', logout);

// Verarbeitet beim Start den Login und lädt danach die Oberfläche.
(async () => {
    await handleLoginCallback();
    if (!getToken()) {
        await login();
        return;
    }
    $('app').hidden = false;
    renderList();
    await loadDocumentNames();
})();
