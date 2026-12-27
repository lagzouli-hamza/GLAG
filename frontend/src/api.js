const API_BASE_URL = import.meta.env.VITE_API_URL ?? import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080';

async function request(path, options = {}) {
  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), options.timeoutMs || 20000);

  const response = await fetch(`${API_BASE_URL}${path}`, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    signal: controller.signal,
    ...options,
  }).finally(() => clearTimeout(timeoutId));

  if (!response.ok) {
    let message = `Erreur API ${response.status}`;
    try {
      const payload = await response.json();
      message = payload.message || message;
    } catch {
      // Keep the HTTP fallback message.
    }
    throw new Error(message);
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

export function deleteAccount(id) {
  return request(`/api/accounts/${id}`, { method: 'DELETE' });
}

export function getAccountMessages(accountId, label, query, max) {
  const params = new URLSearchParams({ label });
  if (query) params.set('q', query);
  if (max) params.set('max', String(max));
  return request(`/api/gmail/${accountId}/messages?${params.toString()}`);
}

export function getRecentMessages(accountId, max) {
  return request(`/api/gmail/${accountId}/recent?max=${max}`);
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
