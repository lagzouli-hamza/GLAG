const API_BASE_URL = import.meta.env.VITE_API_URL ?? import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080';

// The server sleeps when nobody uses it, and can take almost a minute to wake up.
const TIMEOUT_MS = 75_000;

async function request(path, options = {}) {
  const { signal, ...fetchOptions } = options;
  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), TIMEOUT_MS);
  signal?.addEventListener('abort', () => controller.abort());

  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...fetchOptions,
    headers: { 'Content-Type': 'application/json' },
    signal: controller.signal,
  }).finally(() => clearTimeout(timeoutId));

  if (!response.ok) {
    let message = `Erreur API ${response.status}`;
    try {
      const payload = await response.json();
      message = payload.message || message;
    } catch {
      // Keep the HTTP fallback message.
    }
    throw Object.assign(new Error(message), { status: response.status });
  }

  if (response.status === 204) {
    return null;
  }
  return response.json();
}

export function createMailboxLink(email) {
  return request('/api/google/generate-link', {
    method: 'POST',
    body: JSON.stringify({ email }),
  });
}

export function redirectMailboxToken(token) {
  window.location.href = `${API_BASE_URL}/api/google/newmailbox/${encodeURIComponent(token)}`;
}

export function getAccounts() {
  return request('/api/accounts');
}

export function saveAccountOrder(ids) {
  return request('/api/accounts/order', { method: 'POST', body: JSON.stringify(ids) });
}

export function deleteAccount(id) {
  return request(`/api/accounts/${id}`, { method: 'DELETE' });
}

export function getAccountMessages(accountId, label, query, max) {
  const params = new URLSearchParams({ label });
  if (query) params.set('q', query);
  if (max) params.set('max', String(max));
  return request(`/api/gmail/${accountId}/messages?${params.toString()}`);
}

export function getRecentMessages(accountId, max, { reconnect = false, signal } = {}) {
  return request(`/api/gmail/${accountId}/recent?max=${max}${reconnect ? '&reconnect=true' : ''}`, { signal });
}

export function getAllMessages(label, accountId, query) {
  const params = new URLSearchParams();
  if (accountId && accountId !== 'all') params.set('accountId', accountId);
  if (query) params.set('q', query);
  const endpoint = label === 'SPAM' ? '/api/gmail/all/spam' : '/api/gmail/all/inbox';
  const suffix = params.toString() ? `?${params.toString()}` : '';
  return request(`${endpoint}${suffix}`);
}

export function getMessageDetail(accountId, messageId, label) {
  const params = new URLSearchParams({ label });
  return request(`/api/gmail/${accountId}/messages/${messageId}?${params.toString()}`);
}
