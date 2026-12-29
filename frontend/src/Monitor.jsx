import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Check, ChevronLeft, ChevronRight, Copy, Globe, Mail, MailPlus, Minus, OctagonAlert, RefreshCw, Search, Server, X } from 'lucide-react';
import { getRecentMessages } from './api';
import { formatDate, senderAddress, senderDomain, senderName, timeAgo } from './format';

export const COUNTS = [15, 30, 50];
const POLL_MS = 10_000;
const RETRY_MS = [3_000, 10_000, 30_000, 60_000];
const EXPIRED = 409;
const NEW_MS = 30_000;

const PLACES = {
  SPAM: 'Spam',
  PRIMARY: 'Principale',
  PROMOTIONS: 'Promotions',
  UPDATES: 'Notifications',
  SOCIAL: 'Réseaux sociaux',
  FORUMS: 'Forums',
};

const FILTERS = [
  ['all', 'Tout'],
  ['inbox', 'Inbox'],
  ['spam', 'Spam'],
  ['auth', 'Échec SPF/DKIM/DMARC'],
];

/** Polls every mailbox on its own, so a slow or broken one never holds the others back. */
function useLiveMailboxes(accounts, count) {
  const [boxes, setBoxes] = useState({});
  const reconnect = useRef(() => {});
  const ids = accounts.map((account) => account.id).join(',');

  useEffect(() => {
    let stopped = false;
    const timers = new Map();
    const running = new Map();
    const failures = new Map();

    const update = (id, change) => setBoxes((current) => {
      const box = current[id] || { messages: [], seenAt: null };
      return { ...current, [id]: { ...box, ...change(box) } };
    });

    async function poll(id, force = false) {
      if (stopped || (running.has(id) && !force)) return;
      clearTimeout(timers.get(id));
      if (document.hidden) return; // Resumed by onVisible.
      running.get(id)?.abort();
      const controller = new AbortController();
      running.set(id, controller);
      const replaced = () => stopped || running.get(id) !== controller;
      if (force) update(id, () => ({ state: 'reconnecting', error: '' }));

      let delay = POLL_MS;
      try {
        const messages = await getRecentMessages(id, count, { reconnect: force, signal: controller.signal });
        if (replaced()) return;
        failures.delete(id);
        update(id, (box) => ({ ...merge(box, messages), state: 'ok' }));
      } catch (err) {
        if (replaced()) return;
        const expired = err.status === EXPIRED;
        const failed = (failures.get(id) || 0) + 1;
        failures.set(id, failed);
        delay = expired ? RETRY_MS.at(-1) : RETRY_MS[Math.min(failed, RETRY_MS.length) - 1];
        // The first failures are usually the server waking up: keep trying before calling it an error.
        const state = expired ? 'expired' : failed < 3 ? 'reconnecting' : 'error';
        const error = expired
          ? 'Google a coupé la connexion de cette boîte.'
          : failed < 3 ? '' : 'Cette boîte ne répond pas. Nouvel essai automatique.';
        update(id, () => ({ state, error }));
      }
      running.delete(id);
      timers.set(id, setTimeout(() => poll(id), delay));
    }

    const all = ids ? ids.split(',') : [];
    const onVisible = () => {
      if (!document.hidden) all.forEach((id) => poll(id));
    };
    reconnect.current = (id) => (id ? [String(id)] : all).forEach((each) => {
      failures.delete(each);
      poll(each, true);
    });
    all.forEach((id) => poll(id));
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      stopped = true;
      timers.forEach(clearTimeout);
      running.forEach((controller) => controller.abort());
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [ids, count]);

  return [boxes, (id) => reconnect.current(id)];
}

function merge(previous, messages) {
  const now = Date.now();
  const time = (message) => new Date(message.receivedAt || 0).getTime();
  const newest = Math.max(0, ...(previous?.messages || []).map(time));
  const seenAt = {};
  messages.forEach((message) => {
    // Highlight real arrivals only, not the first load nor older emails that enter the list.
    const arrived = previous?.seenAt && time(message) > newest;
    seenAt[message.id] = previous?.seenAt?.[message.id] ?? (arrived ? now : 0);
  });
  return { messages, seenAt, error: '' };
}

export function Monitor({ accounts, count, onCount, onConnect, onReconnectGoogle }) {
  const [boxes, reconnect] = useLiveMailboxes(accounts, count);
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('all');
  const [now, setNow] = useState(Date.now());
  const [copied, setCopied] = useState('');

  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 10_000);
    return () => clearInterval(id);
  }, []);

  useEffect(() => {
    if (!copied) return undefined;
    const id = setTimeout(() => setCopied(''), 1800);
    return () => clearTimeout(id);
  }, [copied]);

  async function copy(text, label) {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(label);
    } catch {
      setCopied('Copie impossible');
    }
  }

  const reconnecting = accounts.length > 0 && accounts.every((account) => boxes[account.id]?.state === 'reconnecting');

  function visible(account) {
    return (boxes[account.id]?.messages || []).filter((message) => matches(message, account, query, filter));
  }

  function copyIps() {
    const ips = [...new Set(accounts.flatMap(visible).flatMap((message) => message.sourceIps || []))];
    if (ips.length === 0) setCopied('Aucune IP à copier');
    else copy(ips.join('\n'), `${ips.length} IP copiée${ips.length > 1 ? 's' : ''}`);
  }

  return (
    <section className="monitor">
      <header className="page-header">
        <h1>Monitoring</h1>
        <span className="live"><i /> En direct</span>
        <div className="monitor-tools">
          <label className="search-box">
            <Search size={16} />
            <input
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="IP, domaine, expéditeur, sujet"
              aria-label="Rechercher"
            />
          </label>
          <CountSelect value={count} onChange={onCount} />
          <button type="button" className="secondary-button" onClick={copyIps}><Copy size={16} /> Copier les IP</button>
          {accounts.length > 0 && (
            <button type="button" className="secondary-button" onClick={() => reconnect()} disabled={reconnecting}>
              <RefreshCw size={16} className={reconnecting ? 'spin' : ''} /> Reconnecter tout
            </button>
          )}
        </div>
      </header>

      <div className="filters">
        {FILTERS.map(([id, label]) => (
          <button type="button" key={id} className={filter === id ? 'active' : ''} aria-pressed={filter === id} onClick={() => setFilter(id)}>
            {label}
          </button>
        ))}
      </div>

      {accounts.length === 0 && (
        <div className="mailbox-empty">
          <Mail size={36} />
          <strong>Aucune boîte connectée</strong>
          <span>Ajoute une boîte Gmail pour voir ses emails arriver ici.</span>
          <button className="primary-button" onClick={onConnect}><MailPlus size={18} /> Ajouter une boîte</button>
        </div>
      )}
      {accounts.map((account) => (
        <MailboxRow
          key={account.id}
          account={account}
          box={boxes[account.id]}
          messages={visible(account)}
          now={now}
          onCopy={copy}
          onSearch={setQuery}
          onReconnect={() => reconnect(account.id)}
          onReconnectGoogle={() => onReconnectGoogle(account.email)}
        />
      ))}
      <div className="copy-toast" role="status">{copied && <span>{copied}</span>}</div>
    </section>
  );
}

export function CountSelect({ value, onChange }) {
  return (
    <select value={value} onChange={(event) => onChange(Number(event.target.value))} aria-label="Nombre d'emails par boîte">
      {COUNTS.map((count) => <option key={count} value={count}>{count} emails</option>)}
    </select>
  );
}

const STATES = {
  loading: ['', 'Chargement'],
  reconnecting: ['', 'Reconnexion...'],
  ok: ['ok', 'Connectée'],
  error: ['error', 'Erreur'],
  expired: ['error', 'Déconnectée'],
};

function MailboxRow({ account, box, messages, now, onCopy, onSearch, onReconnect, onReconnectGoogle }) {
  const track = useRef(null);
  const all = box?.messages || [];
  const spam = all.filter((message) => message.label === 'SPAM').length;
  const state = box?.state || 'loading';
  const [tone, label] = STATES[state];
  const loaded = Boolean(box?.seenAt);

  function scroll(direction) {
    track.current?.scrollBy({ left: direction * track.current.clientWidth * 0.8, behavior: 'smooth' });
  }

  return (
    <article className="box-row">
      <header>
        <span className="avatar" style={{ '--hue': hue(account.email) }}>{account.email[0].toUpperCase()}</span>
        <strong>{account.email}</strong>
        <span className={`chip ${tone}`}>{label}</span>
        {loaded && <span className="chip">Inbox {all.length - spam}</span>}
        {spam > 0 && <span className="chip spam">Spam {spam}</span>}
        <div className="box-scroll">
          <button type="button" className="icon-button" aria-label={`Reconnecter ${account.email}`} title="Reconnecter cette boîte" onClick={onReconnect} disabled={state === 'reconnecting'}>
            <RefreshCw size={16} className={state === 'reconnecting' ? 'spin' : ''} />
          </button>
          <button type="button" className="icon-button" aria-label="Emails plus récents" onClick={() => scroll(-1)}><ChevronLeft size={16} /></button>
          <button type="button" className="icon-button" aria-label="Emails plus anciens" onClick={() => scroll(1)}><ChevronRight size={16} /></button>
        </div>
      </header>
      {box?.error && (
        <div className="box-error">
          <span>{box.error}</span>
          {state === 'expired' && <button type="button" className="primary-button" onClick={onReconnectGoogle}>Reconnecter avec Google</button>}
        </div>
      )}
      <div className="box-track" ref={track}>
        {!loaded && !box?.error && Array.from({ length: 6 }, (_, i) => <div className="mail-card skeleton" key={i} />)}
        {loaded && messages.length === 0 && (
          <p className="box-empty">{all.length === 0 ? 'Aucun email reçu.' : 'Aucun email pour ce filtre.'}</p>
        )}
        {messages.map((message) => (
          <MessageCard
            key={`${message.label === 'SPAM'}-${message.id}`}
            message={message}
            now={now}
            isNew={now - (box.seenAt[message.id] || 0) < NEW_MS}
            onCopy={onCopy}
            onSearch={onSearch}
          />
        ))}
      </div>
    </article>
  );
}

function MessageCard({ message, now, isNew, onCopy, onSearch }) {
  const ip = message.sourceIps?.[0];
  const domain = senderDomain(message);
  const spam = message.label === 'SPAM';

  return (
    <div className={`mail-card ${spam ? 'spam' : ''} ${isNew ? 'is-new' : ''}`}>
      <div className="mail-top">
        <span className={`place ${message.label?.toLowerCase()}`}>{spam && <OctagonAlert size={13} aria-hidden="true" />}{PLACES[message.label] || 'Inbox'}</span>
        {isNew && <span className="new-tag">Nouveau</span>}
        <time title={formatDate(message.receivedAt)}>{timeAgo(message.receivedAt, now)}</time>
      </div>
      <strong title={message.sender}>{senderName(message.sender)}</strong>
      <span className="mail-from" title={senderAddress(message.sender)}>{senderAddress(message.sender)}</span>
      <b title={message.subject}>{message.subject || '(Sans sujet)'}</b>
      <AuthResults auth={message.auth} />
      <Origin icon={Server} value={ip} dot empty="IP inconnue" onCopy={onCopy} onSearch={onSearch} />
      <Origin icon={Globe} value={domain} empty="Domaine inconnu" onCopy={onCopy} onSearch={onSearch} />
    </div>
  );
}

function Origin({ icon: Icon, value, dot, empty, onCopy, onSearch }) {
  return (
    <div className="origin">
      <Icon size={13} />
      {value ? (
        <>
          <button type="button" className="origin-value" title={`Filtrer sur ${value}`} onClick={() => onSearch(value)}>{value}</button>
          {dot && <i className="ip-dot" style={{ '--hue': hue(value) }} />}
          <button type="button" className="origin-copy" aria-label={`Copier ${value}`} onClick={() => onCopy(value, 'Copié')}><Copy size={13} /></button>
        </>
      ) : <span>{empty}</span>}
    </div>
  );
}

export function AuthResults({ auth }) {
  const checks = [
    ['SPF', auth?.spf, auth?.spfDomain],
    ['DKIM', auth?.dkim, auth?.dkimDomain],
    ['DMARC', auth?.dmarc, ''],
  ];
  return (
    <span className="auth">
      {checks.map(([name, result, domain]) => {
        const tone = authTone(result);
        const Icon = tone === 'pass' ? Check : tone === 'fail' ? X : Minus;
        const detail = `${name} : ${result || 'non disponible'}${domain ? ` (${domain})` : ''}`;
        return (
          <span className={`auth-check ${tone}`} key={name} title={detail}>
            {name} <Icon size={12} strokeWidth={3} aria-hidden="true" />
            <span className="sr-only">{result || 'non disponible'}</span>
          </span>
        );
      })}
    </span>
  );
}

function authTone(result) {
  if (result === 'pass') return 'pass';
  if (['fail', 'softfail', 'permerror', 'temperror', 'policy'].includes(result)) return 'fail';
  return 'neutral';
}

function matches(message, account, query, filter) {
  if (filter === 'inbox' && message.label === 'SPAM') return false;
  if (filter === 'spam' && message.label !== 'SPAM') return false;
  if (filter === 'auth' && !['spf', 'dkim', 'dmarc'].some((key) => authTone(message.auth?.[key]) === 'fail')) return false;
  const text = [
    message.sender, message.subject, senderDomain(message), account.email,
    message.auth?.spfDomain, message.auth?.dkimDomain, ...(message.sourceIps || []),
  ].join(' ').toLowerCase();
  return text.includes(query.trim().toLowerCase());
}

/** Same text, same colour, so one IP is easy to follow. Reds are left out: red means spam. */
function hue(text) {
  let hash = 7;
  for (const char of text) hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  hash = Math.imul(hash ^ (hash >>> 15), 2654435761) >>> 0; // Spreads near-identical IPs apart.
  return 45 + (hash % 270);
}
