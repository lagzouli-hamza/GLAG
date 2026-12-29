import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Check, ChevronLeft, ChevronRight, Copy, Globe, GripVertical, Mail, MailPlus, Minus, OctagonAlert, RefreshCw, Search, Server, X } from 'lucide-react';
import { getRecentMessages } from './api';
import { formatDate, senderAddress, senderDomain, senderName, timeAgo } from './format';

export const COUNTS = [15, 30, 50];
const POLL_MS = 10_000;
const RETRY_MS = [3_000, 10_000, 30_000, 60_000];
const EXPIRED = 409;
const EDGE = 90;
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
  // Sorted, so that moving a mailbox does not restart the polling.
  const ids = accounts.map((account) => account.id).sort((a, b) => a - b).join(',');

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

/** Drag by the handle (mouse or finger), or use the up and down arrow keys on it. */
function useRowSort(accounts, onReorder) {
  const [drag, setDrag] = useState(null); // { id, order } while a row is held.
  const rows = useRef(new Map());
  const stop = useRef(() => {});
  useEffect(() => () => stop.current(), []);

  const byId = new Map(accounts.map((account) => [account.id, account]));
  const ordered = drag ? drag.order.map((id) => byId.get(id)).filter(Boolean) : accounts;

  function start(event, id) {
    if (event.button !== 0) return;
    event.preventDefault();
    const original = accounts.map((account) => account.id);
    let order = original;
    let y = event.clientY;
    let frame;

    function place() {
      const others = order.filter((each) => each !== id);
      const index = others.filter((each) => {
        const box = rows.current.get(each)?.getBoundingClientRect();
        return box && box.top + box.height / 2 < y;
      }).length;
      const next = [...others.slice(0, index), id, ...others.slice(index)];
      if (next.join() !== order.join()) {
        order = next;
        setDrag({ id, order });
      }
    }
    function tick() {
      // Near the edges of the window, scroll so that a far away place can be reached.
      if (y < EDGE) window.scrollBy(0, -14);
      else if (y > window.innerHeight - EDGE) window.scrollBy(0, 14);
      place();
      frame = requestAnimationFrame(tick);
    }
    const move = (e) => { y = e.clientY; };
    const finish = (save) => {
      stop.current();
      setDrag(null);
      if (save && order.join() !== original.join()) onReorder(order);
    };
    const drop = () => finish(true);
    const cancel = () => finish(false);
    const key = (e) => { if (e.key === 'Escape') cancel(); };

    stop.current();
    stop.current = () => {
      cancelAnimationFrame(frame);
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', drop);
      window.removeEventListener('pointercancel', cancel);
      window.removeEventListener('keydown', key);
    };
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', drop);
    window.addEventListener('pointercancel', cancel);
    window.addEventListener('keydown', key);
    setDrag({ id, order });
    frame = requestAnimationFrame(tick);
  }

  function step(event, id) {
    const change = { ArrowUp: -1, ArrowDown: 1 }[event.key];
    if (!change) return;
    event.preventDefault();
    const order = accounts.map((account) => account.id);
    const from = order.indexOf(id);
    const to = from + change;
    if (to < 0 || to >= order.length) return;
    [order[from], order[to]] = [order[to], order[from]];
    onReorder(order);
  }

  return {
    ordered,
    draggedId: drag?.id,
    handle: (id) => ({ onPointerDown: (event) => start(event, id), onKeyDown: (event) => step(event, id) }),
    row: (id) => (node) => (node ? rows.current.set(id, node) : rows.current.delete(id)),
  };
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

export function Monitor({ accounts, count, onCount, onConnect, onReconnectGoogle, onReorder }) {
  const sort = useRowSort(accounts, onReorder);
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
    <section className={`monitor ${sort.draggedId ? 'sorting' : ''}`}>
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
      {sort.ordered.map((account) => (
        <MailboxRow
          key={account.id}
          rowRef={sort.row(account.id)}
          dragged={sort.draggedId === account.id}
          handle={accounts.length > 1 ? sort.handle(account.id) : null}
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

function MailboxRow({ rowRef, dragged, handle, account, box, messages, now, onCopy, onSearch, onReconnect, onReconnectGoogle }) {
  const track = useRef(null);
  const all = box?.messages || [];
  const spam = all.filter((message) => message.label === 'SPAM').length;
  const state = box?.state || 'loading';
  const [tone, label] = STATES[state];
  const loaded = Boolean(box?.seenAt);

  function scroll(direction) {
    track.current?.scrollBy({ left: direction * track.current.clientWidth * 0.8, behavior: 'smooth' });
  }

  // Only what is on screen: a filter or a search also applies to the copy.
  const subjects = messages.map((message) => (message.subject || '').replace(/\s+/g, ' ').trim()).filter(Boolean);

  function copySubjects() {
    const many = subjects.length > 1 ? 's' : '';
    onCopy(subjects.join(';'), `${subjects.length} sujet${many} copié${many}`);
  }

  return (
    <article className={`box-row ${dragged ? 'dragged' : ''}`} ref={rowRef}>
      <header>
        {handle && (
          <button type="button" className="grip" aria-label={`Déplacer ${account.email}`} title="Glisser pour déplacer" {...handle}>
            <GripVertical size={18} />
          </button>
        )}
        <span className="avatar" style={{ '--hue': hue(account.email) }}>{account.email[0].toUpperCase()}</span>
        <strong>{account.email}</strong>
        <span className={`chip ${tone}`}>{label}</span>
        {loaded && <span className="chip">Inbox {all.length - spam}</span>}
        {spam > 0 && <span className="chip spam">Spam {spam}</span>}
        <div className="box-scroll">
          <button type="button" className="secondary-button small" title="Copier les sujets affichés, séparés par ;" onClick={copySubjects} disabled={subjects.length === 0}>
            <Copy size={14} /> Sujets
          </button>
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
