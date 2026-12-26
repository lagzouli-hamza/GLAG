import React, { useEffect, useMemo, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  AlertCircle,
  Archive,
  ChevronLeft,
  ChevronRight,
  Copy,
  Mail,
  MailPlus,
  RefreshCw,
  Search,
  Trash2,
} from 'lucide-react';
import {
  createMailboxLink,
  deleteAccount,
  getAccountMessages,
  getAccounts,
  getAllMessages,
  getMessageDetail,
  redirectMailboxToken,
} from './api';
import './styles.css';

const RECENT_COUNT = 15;

const VIEWS = {
  DASHBOARD: 'dashboard',
  MAILBOXES: 'mailboxes',
  ALL_INBOX: 'all-inbox',
  ALL_SPAM: 'all-spam',
  ACCOUNT: 'account',
};

function App() {
  const [accounts, setAccounts] = useState([]);
  const [view, setView] = useState(VIEWS.DASHBOARD);
  const [selectedAccountId, setSelectedAccountId] = useState('all');
  const [accountLabel, setAccountLabel] = useState('INBOX');
  const [accountFilter, setAccountFilter] = useState('all');
  const [query, setQuery] = useState('');
  const [messages, setMessages] = useState([]);
  const [selectedMessage, setSelectedMessage] = useState(null);
  const [messageDetail, setMessageDetail] = useState(null);
  const [loading, setLoading] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [error, setError] = useState('');
  const [toast, setToast] = useState('');
  const [mailboxLink, setMailboxLink] = useState(null);
  const [addMailboxOpen, setAddMailboxOpen] = useState(false);

  useEffect(() => {
    const mailboxMatch = window.location.pathname.match(/^\/newmailbox\/([^/]+)$/);
    if (mailboxMatch) {
      redirectMailboxToken(mailboxMatch[1]);
      return;
    }

    loadAccounts();
    const params = new URLSearchParams(window.location.search);
    if (params.get('oauth') === 'connected') {
      setToast(`Compte Gmail connecté : ${params.get('email') || ''}`);
      window.history.replaceState({}, '', window.location.pathname);
    }
    if (params.get('oauth') === 'error') {
      setError('La connexion Google a échoué.');
      window.history.replaceState({}, '', window.location.pathname);
    }
  }, []);

  useEffect(() => {
    if (view === VIEWS.DASHBOARD || view === VIEWS.MAILBOXES) {
      setMessages([]);
      setSelectedMessage(null);
      setMessageDetail(null);
      return;
    }
    loadMessages();
  }, [view, selectedAccountId, accountLabel, accountFilter]);

  const activeAccounts = useMemo(() => accounts.filter((account) => account.active), [accounts]);
  const currentLabel = view === VIEWS.ALL_SPAM ? 'SPAM' : accountLabel;

  async function loadAccounts() {
    try {
      const data = await getAccounts();
      setAccounts(data);
      if (data.length > 0 && selectedAccountId === 'all') {
        setSelectedAccountId(String(data[0].id));
      }
    } catch (err) {
      setError(err.message);
    }
  }

  async function loadMessages() {
    setLoading(true);
    setError('');
    setSelectedMessage(null);
    setMessageDetail(null);
    try {
      let data = [];
      if (view === VIEWS.ALL_INBOX) {
        data = await getAllMessages('INBOX', accountFilter, query);
      } else if (view === VIEWS.ALL_SPAM) {
        data = await getAllMessages('SPAM', accountFilter, query);
      } else if (view === VIEWS.ACCOUNT && selectedAccountId !== 'all') {
        data = await getAccountMessages(selectedAccountId, accountLabel, query);
      }
      setMessages(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  async function selectMessage(message) {
    setSelectedMessage(message);
    setDetailLoading(true);
    setError('');
    try {
      const detail = await getMessageDetail(message.accountId, message.id, message.label || currentLabel);
      setMessageDetail(detail);
    } catch (err) {
      setError(err.message);
    } finally {
      setDetailLoading(false);
    }
  }

  async function handleDeleteAccount(id) {
    await deleteAccount(id);
    await loadAccounts();
    setToast('Compte désactivé.');
  }

  async function handleConnectGmail() {
    setError('');
    setAddMailboxOpen(true);
  }

  async function handleMailboxEmailSubmit(email) {
    setError('');
    try {
      const link = await createMailboxLink(email);
      setAddMailboxOpen(false);
      setMailboxLink(link);
    } catch (err) {
      setError('OAuth Google mazal ma mconfigurach f backend. Khass GOOGLE_CLIENT_ID w GOOGLE_CLIENT_SECRET f environment dyal backend.');
    }
  }

  function openAccount(accountId) {
    setSelectedAccountId(String(accountId));
    setView(VIEWS.ACCOUNT);
  }

  return (
    <div className="app-shell">
      <Sidebar
        accounts={accounts}
        view={view}
        selectedAccountId={selectedAccountId}
        onView={setView}
        onAccount={openAccount}
        onConnect={handleConnectGmail}
        onDeleteAccount={handleDeleteAccount}
      />

      <main className="main-panel">
        {toast && <Toast message={toast} onClose={() => setToast('')} />}
        {error && <Banner message={error} />}
        {mailboxLink && (
          <MailboxLinkModal
            link={mailboxLink}
            onClose={() => setMailboxLink(null)}
          />
        )}
        {addMailboxOpen && (
          <AddMailboxModal
            onClose={() => setAddMailboxOpen(false)}
            onSubmit={handleMailboxEmailSubmit}
          />
        )}

        {view === VIEWS.DASHBOARD ? (
          <Dashboard accounts={accounts} onConnect={handleConnectGmail} onOpenInbox={() => setView(VIEWS.ALL_INBOX)} />
        ) : view === VIEWS.MAILBOXES ? (
          <MailboxManager
            accounts={accounts}
            onConnect={handleConnectGmail}
            onOpenAccount={openAccount}
            onDeleteAccount={handleDeleteAccount}
          />
        ) : (
          <MailWorkspace
            accounts={activeAccounts}
            view={view}
            messages={messages}
            loading={loading}
            selectedMessage={selectedMessage}
            messageDetail={messageDetail}
            detailLoading={detailLoading}
            accountLabel={accountLabel}
            accountFilter={accountFilter}
            query={query}
            onLabel={setAccountLabel}
            onFilter={setAccountFilter}
            onQuery={setQuery}
            onSearch={loadMessages}
            onSelectMessage={selectMessage}
          />
        )}
      </main>
    </div>
  );
}

function AddMailboxModal({ onClose, onSubmit }) {
  const [email, setEmail] = useState('');
  const [saving, setSaving] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setSaving(true);
    try {
      await onSubmit(email);
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="modal-backdrop">
      <form className="imap-modal" onSubmit={submit}>
        <div className="modal-header">
          <h2>Ajouter une boîte Gmail</h2>
          <button type="button" className="icon-button modal-close" onClick={onClose}>x</button>
        </div>
        <p>
          Entre l'adresse Gmail. L'application va générer un lien à ouvrir dans le navigateur pour accepter les permissions.
        </p>
        <label>
          Email Gmail
          <input
            type="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            placeholder="boite@gmail.com"
            required
          />
        </label>
        <div className="modal-actions">
          <button type="submit" className="primary-button" disabled={saving}>
            {saving ? 'Génération...' : 'Générer le lien'}
          </button>
        </div>
      </form>
    </div>
  );
}

function MailboxLinkModal({ link, onClose }) {
  function openLink() {
    window.location.href = link.url;
  }

  async function copyLink() {
    await navigator.clipboard.writeText(link.url);
  }

  return (
    <div className="modal-backdrop">
      <div className="imap-modal">
        <div className="modal-header">
          <h2>Lien boîte Gmail</h2>
          <button type="button" className="icon-button modal-close" onClick={onClose}>x</button>
        </div>
        <p>
          Ouvre ce lien dans le navigateur, choisis la boîte Gmail, puis accepte la permission de lecture.
        </p>
        <div className="generated-link">
          <span>{link.url}</span>
        </div>
        <div className="modal-actions">
          <button type="button" className="secondary-button" onClick={copyLink}>Copier</button>
          <button type="button" className="primary-button" onClick={openLink}>Ouvrir le lien</button>
        </div>
      </div>
    </div>
  );
}

function Sidebar({ accounts, view, selectedAccountId, onView, onAccount, onConnect, onDeleteAccount }) {
  return (
    <aside className="sidebar">
      <div className="brand">
        <div className="brand-mark"><Mail size={20} /></div>
        <div>
          <strong>Gmail Hub</strong>
          <span>Multi-comptes</span>
        </div>
      </div>

      <button className={`nav-item ${view === VIEWS.DASHBOARD ? 'active' : ''}`} onClick={() => onView(VIEWS.DASHBOARD)}>
        <Archive size={18} /> Dashboard
      </button>

      <button className={`nav-item ${view === VIEWS.MAILBOXES ? 'active' : ''}`} onClick={() => onView(VIEWS.MAILBOXES)}>
        <Mail size={18} /> Gestion boîtes
      </button>

      <div className="sidebar-section">
        <div className="section-title">Comptes Gmail</div>
        <div className="account-list">
          {accounts.length === 0 && <div className="empty-small">Aucun compte connecté</div>}
          {accounts.map((account) => (
            <div className={`account-row ${String(account.id) === selectedAccountId ? 'selected' : ''}`} key={account.id}>
              <button onClick={() => onAccount(account.id)}>
                <span className={`status-dot ${account.status?.toLowerCase()}`} />
                <span>{account.email}</span>
              </button>
              <button className="icon-button" title="Désactiver" onClick={() => onDeleteAccount(account.id)}>
                <Trash2 size={15} />
              </button>
            </div>
          ))}
        </div>
      </div>

      <button className="connect-button" onClick={onConnect}>
        <MailPlus size={18} /> Ajouter boîte Gmail
      </button>
    </aside>
  );
}

function MailboxManager({ accounts, onConnect, onOpenAccount, onDeleteAccount }) {
  const activeCount = accounts.filter((account) => account.active).length;

  return (
    <section className="mailbox-manager">
      <div className="dashboard-header mailbox-header">
        <div>
          <p className="eyebrow">Base données Gmail</p>
          <h1>Gestion boîtes</h1>
        </div>
        <button className="primary-button" onClick={onConnect}>
          <MailPlus size={18} /> Ajouter boîte Gmail
        </button>
      </div>

      <div className="manager-summary">
        <div>
          <span>Total boîtes</span>
          <strong>{accounts.length}</strong>
        </div>
        <div>
          <span>Actives</span>
          <strong>{activeCount}</strong>
        </div>
        <div>
          <span>Désactivées</span>
          <strong>{accounts.length - activeCount}</strong>
        </div>
      </div>

      {accounts.length === 0 ? (
        <div className="mailbox-empty">
          <Mail size={36} />
          <strong>Aucune boîte connectée</strong>
          <span>Ajoute une boîte Gmail depuis cette page.</span>
          <button className="primary-button" onClick={onConnect}>
            <MailPlus size={18} /> Ajouter boîte Gmail
          </button>
        </div>
      ) : (
        <div className="manager-list">
          {accounts.map((account) => (
            <div className="manager-row" key={account.id}>
              <div className="manager-account-main">
                <span className={`status-dot ${account.status?.toLowerCase()}`} />
                <div>
                  <strong>{account.email}</strong>
                  <span>{account.googleUserId === 'imap' ? 'Gmail connecté' : 'Gmail OAuth'}</span>
                </div>
              </div>
              <div className="manager-meta">
                <span>Status</span>
                <strong>{account.status}</strong>
              </div>
              <div className="manager-meta">
                <span>Type</span>
                <strong>{account.active ? 'Active' : 'Inactive'}</strong>
              </div>
              <div className="manager-actions">
                <button type="button" className="secondary-button" onClick={() => onOpenAccount(account.id)}>
                  Ouvrir
                </button>
                <button type="button" className="danger-button" onClick={() => onDeleteAccount(account.id)}>
                  <Trash2 size={16} /> Supprimer
                </button>
              </div>
            </div>
          ))}
        </div>
      )}
    </section>
  );
}

function Dashboard({ accounts, onConnect, onOpenInbox }) {
  const [mailboxes, setMailboxes] = useState({});
  const [filters, setFilters] = useState({
    text: '',
    from: '',
    subject: '',
    ip: '',
    domain: '',
    label: 'ALL',
  });
  const [copyStatus, setCopyStatus] = useState('');
  const activeAccounts = accounts.filter((account) => account.active);
  const previewLabels = filters.label === 'ALL'
    ? ['INBOX', 'SPAM']
    : [filters.label];

  function updateFilter(name, value) {
    setFilters((current) => ({ ...current, [name]: value }));
  }

  function applySearchToken(value) {
    setFilters((current) => ({
      ...current,
      text: value,
      from: '',
      subject: '',
      ip: '',
      domain: '',
    }));
  }

  async function copyVisibleIps() {
    const ips = activeAccounts
      .flatMap((account) => mailboxes[account.id]?.messages || [])
      .filter((message) => messageMatchesFilters(message, filters))
      .flatMap((message) => extractIpsFromMessage(message));
    const uniqueIps = [...new Set(ips)];
    if (uniqueIps.length === 0) {
      setCopyStatus('Aucun IP');
      return;
    }
    await navigator.clipboard.writeText(uniqueIps.join('\n'));
    setCopyStatus(`${uniqueIps.length} IP copiés`);
    window.setTimeout(() => setCopyStatus(''), 1800);
  }

  useEffect(() => {
    let cancelled = false;

    async function loadMailboxPreview() {
      if (activeAccounts.length === 0) {
        setMailboxes({});
        return;
      }

      setMailboxes(Object.fromEntries(activeAccounts.map((account) => [
        account.id,
        { status: 'loading', messages: [] },
      ])));

      activeAccounts.forEach(async (account) => {
        try {
          const labelResults = await Promise.all(
            previewLabels.map((label) => getAccountMessages(account.id, label, '', RECENT_COUNT))
          );
          const result = {
            status: 'ready',
            messages: labelResults
              .flat()
              .filter(uniqueMessageFilter())
              .sort((a, b) => new Date(b.receivedAt || 0) - new Date(a.receivedAt || 0))
              .slice(0, RECENT_COUNT),
          };
          if (!cancelled) {
            setMailboxes((current) => ({ ...current, [account.id]: result }));
          }
        } catch (err) {
          if (!cancelled) {
            setMailboxes((current) => ({
              ...current,
              [account.id]: { status: 'error', message: err.name === 'AbortError' ? 'Timeout Gmail. Réessayez.' : err.message, messages: [] },
            }));
          }
        }
      });
    }

    loadMailboxPreview();
    return () => {
      cancelled = true;
    };
  }, [accounts, filters.label]);

  return (
    <section className="dashboard">
      <div className="dashboard-header mailbox-header">
        <div>
          <p className="eyebrow">Gestion Gmail</p>
          <h1>Boîtes connectées</h1>
        </div>
        <button className="primary-button" onClick={onConnect}><MailPlus size={18} /> Ajouter boîte Gmail</button>
      </div>

      <div className="mailbox-tools">
        <div className="mailbox-search">
          <Search size={18} />
          <input
            value={filters.text}
            onChange={(event) => updateFilter('text', event.target.value)}
            placeholder="Search by address, domain, subject or ESP"
          />
        </div>
        <select value={filters.label} onChange={(event) => updateFilter('label', event.target.value)}>
          <option value="ALL">All labels</option>
          <option value="PRIMARY">Primary</option>
          <option value="INBOX">Inbox</option>
          <option value="SPAM">Spam</option>
          <option value="FORUMS">Forums</option>
          <option value="PROMOTIONS">Promotions</option>
          <option value="UPDATES">Updates</option>
        </select>
        <button type="button" className="secondary-button" onClick={copyVisibleIps}>
          <Copy size={16} /> Copy IPs
        </button>
        {copyStatus && <span className="copy-status">{copyStatus}</span>}
      </div>

      {activeAccounts.length === 0 ? (
        <div className="mailbox-empty">
          <Mail size={36} />
          <strong>Aucune boîte connectée</strong>
          <span>Ajoute une boîte Gmail, ouvre le lien généré, puis accepte la permission Google.</span>
          <button className="primary-button" onClick={onConnect}><MailPlus size={18} /> Ajouter boîte Gmail</button>
        </div>
      ) : (
        <div className="mailbox-board">
          {activeAccounts.map((account) => (
            <MailboxRow
              key={account.id}
              account={account}
              mailbox={mailboxes[account.id]}
              filters={filters}
              onSearchToken={applySearchToken}
              onOpenInbox={onOpenInbox}
            />
          ))}
        </div>
      )}
    </section>
  );
}

function MailboxRow({ account, mailbox, filters, onSearchToken, onOpenInbox }) {
  const messages = mailbox?.messages || [];
  const visibleMessages = useMemo(
    () => messages.filter((message) => messageMatchesFilters(message, filters)),
    [messages, filters]
  );
  const loading = mailbox?.status === 'loading' || !mailbox;
  const scrollRef = useRef(null);
  const [scrollState, setScrollState] = useState({ left: false, right: false });

  function updateScrollState() {
    const element = scrollRef.current;
    if (!element) return;
    const maxLeft = element.scrollWidth - element.clientWidth;
    setScrollState({
      left: element.scrollLeft > 4,
      right: element.scrollLeft < maxLeft - 4,
    });
  }

  function scrollMailbox(direction) {
    const element = scrollRef.current;
    if (!element) return;
    element.scrollBy({ left: direction * Math.max(420, element.clientWidth * 0.75), behavior: 'smooth' });
    window.setTimeout(updateScrollState, 280);
  }

  useEffect(() => {
    updateScrollState();
    window.addEventListener('resize', updateScrollState);
    return () => window.removeEventListener('resize', updateScrollState);
  }, [visibleMessages.length, loading]);

  return (
    <div className="mailbox-row">
      <div className="mailbox-account">
        <div className="gmail-badge">
          <Mail size={42} />
        </div>
        <strong>{account.email}</strong>
        <span>{account.googleUserId === 'imap' ? 'Gmail connecté' : 'Gmail OAuth'}</span>
        <small>{account.status}</small>
      </div>

      <div className="mailbox-track">
        <button
          type="button"
          className="row-scroll-button left"
          onClick={() => scrollMailbox(-1)}
          disabled={!scrollState.left}
          aria-label="Scroll left"
        >
          <ChevronLeft size={18} />
        </button>
        <div className="mailbox-scroll" ref={scrollRef} onScroll={updateScrollState}>
          <div className="mailbox-cards">
        {loading && messages.length === 0 && (
          <div className="mailbox-card muted-card">Chargement...</div>
        )}
        {mailbox?.status === 'error' && (
          <div className="mailbox-card error-card">
            <strong>Erreur connexion</strong>
            <span>{mailbox.message}</span>
          </div>
        )}
        {!loading && mailbox?.status !== 'error' && visibleMessages.length === 0 && (
          <button className="mailbox-card muted-card" onClick={onOpenInbox}>
            <strong>Aucun email récent</strong>
            <span>Ouvrir Inbox</span>
          </button>
        )}
            {visibleMessages.map((message, index) => (
              <MailboxMessageCard
                key={`${message.accountId}-${message.label}-${message.id}`}
                message={message}
                tone={index}
                onSearchToken={onSearchToken}
              />
            ))}
          </div>
        </div>
        <button
          type="button"
          className="row-scroll-button right"
          onClick={() => scrollMailbox(1)}
          disabled={!scrollState.right}
          aria-label="Scroll right"
        >
          <ChevronRight size={18} />
        </button>
      </div>
    </div>
  );
}

function MailboxMessageCard({ message, tone, onSearchToken }) {
  const ips = extractIpsFromMessage(message);
  const domain = senderDomain(message);

  return (
    <div className={`mailbox-card tone-${tone % 6} ${message.read ? '' : 'unread'}`}>
      <strong title={message.sender}>{shortSender(message.sender)}</strong>
      <b title={message.accountEmail}>{message.accountEmail}</b>
      <p title={message.subject}>{message.subject || '(Sans sujet)'}</p>
      <div className="mailbox-meta-row">
        <button
          type="button"
          className="mailbox-meta-chip"
          title={ips.join(', ') || 'No IP found'}
          disabled={!ips[0]}
          onClick={() => onSearchToken(ips[0])}
        >
          {ips[0] || 'IP n/a'}
        </button>
        <button
          type="button"
          className="mailbox-meta-chip"
          title={domain || 'No sender domain'}
          disabled={!domain}
          onClick={() => onSearchToken(domain)}
        >
          {domain || 'domain n/a'}
        </button>
      </div>
      <AuthResults auth={message.auth} />
      <div className="mailbox-card-footer">
        <span className={`mailbox-pill ${message.label?.toLowerCase()}`}>{labelName(message.label)}</span>
        <time>{relativeTime(message.receivedAt)}</time>
      </div>
    </div>
  );
}

function AuthResults({ auth }) {
  const rows = [
    ['SPF', auth?.spf, auth?.spfDomain],
    ['DKIM', auth?.dkim, auth?.dkimDomain],
    ['DMARC', auth?.dmarc, ''],
  ];

  return (
    <span className="auth-results">
      {rows.map(([name, result, domain]) => (
        <span className="auth-row" key={name} title={`${name}: ${result || 'n/a'}${domain ? ` (${domain})` : ''}`}>
          <span className="auth-name">{name}</span>
          <span className={`auth-badge ${authTone(result)}`}>{result || 'n/a'}</span>
          {domain && <span className="auth-domain">{domain}</span>}
        </span>
      ))}
    </span>
  );
}

function authTone(result) {
  if (result === 'pass') return 'pass';
  if (['fail', 'softfail', 'permerror', 'temperror', 'policy'].includes(result)) return 'fail';
  return 'neutral';
}

function Stat({ label, value }) {
  return (
    <div className="stat">
      <span>{label}</span>
      <strong>{value}</strong>
    </div>
  );
}

function MailWorkspace(props) {
  const title = props.view === VIEWS.ALL_SPAM ? 'Tous les Spam' : props.view === VIEWS.ALL_INBOX ? 'Tous les Inbox' : 'Compte sélectionné';
  return (
    <section className="mail-workspace">
      <div className="toolbar">
        <div>
          <p className="eyebrow">Messages Gmail</p>
          <h1>{title}</h1>
        </div>
        <div className="toolbar-actions">
          {props.view === VIEWS.ACCOUNT && (
            <div className="segmented">
              <button className={props.accountLabel === 'INBOX' ? 'active' : ''} onClick={() => props.onLabel('INBOX')}>Inbox</button>
              <button className={props.accountLabel === 'SPAM' ? 'active' : ''} onClick={() => props.onLabel('SPAM')}>Spam</button>
            </div>
          )}
          {(props.view === VIEWS.ALL_INBOX || props.view === VIEWS.ALL_SPAM) && (
            <select value={props.accountFilter} onChange={(event) => props.onFilter(event.target.value)}>
              <option value="all">Tous les comptes</option>
              {props.accounts.map((account) => <option key={account.id} value={account.id}>{account.email}</option>)}
            </select>
          )}
          <div className="search-box">
            <Search size={16} />
            <input
              placeholder="Expéditeur ou sujet"
              value={props.query}
              onChange={(event) => props.onQuery(event.target.value)}
              onKeyDown={(event) => event.key === 'Enter' && props.onSearch()}
            />
          </div>
          <button className="icon-button refresh" title="Rafraîchir" onClick={props.onSearch}><RefreshCw size={17} /></button>
        </div>
      </div>

      <div className="mail-layout">
        <MessageList
          loading={props.loading}
          messages={props.messages}
          selectedMessage={props.selectedMessage}
          onSelect={props.onSelectMessage}
        />
        <ReadingPane detail={props.messageDetail} loading={props.detailLoading} />
      </div>
    </section>
  );
}

function MessageList({ loading, messages, selectedMessage, onSelect }) {
  if (loading) {
    return <div className="message-list state">Chargement des messages...</div>;
  }

  if (messages.length === 0) {
    return <div className="message-list state">Aucun message à afficher.</div>;
  }

  return (
    <div className="message-list">
      {messages.map((message) => (
        <button
          key={`${message.accountId}-${message.id}`}
          className={`message-row ${selectedMessage?.id === message.id ? 'active' : ''} ${message.read ? '' : 'unread'}`}
          onClick={() => onSelect(message)}
        >
          <div className="message-meta">
            <span>{message.sender || 'Expéditeur inconnu'}</span>
            <time>{formatDate(message.receivedAt)}</time>
          </div>
          <strong>{message.subject || '(Sans sujet)'}</strong>
          <p>{message.snippet}</p>
          <div className="message-origin">
            {extractIpsFromMessage(message)[0] || 'IP n/a'} · {senderDomain(message) || 'domain n/a'}
          </div>
          <AuthResults auth={message.auth} />
          <div className="message-footer">
            <span>{message.accountEmail}</span>
            <span className={`label ${message.label?.toLowerCase()}`}>{message.label}</span>
          </div>
        </button>
      ))}
    </div>
  );
}

function ReadingPane({ detail, loading }) {
  if (loading) {
    return <aside className="reading-pane state">Chargement du message...</aside>;
  }

  if (!detail) {
    return <aside className="reading-pane state">Sélectionnez un message.</aside>;
  }

  return (
    <aside className="reading-pane">
      <div className="reading-header">
        <span className={`label ${detail.label?.toLowerCase()}`}>{detail.label}</span>
        <h2>{detail.subject}</h2>
        <div className="reading-meta">
          <span>{detail.sender}</span>
          <time>{formatDate(detail.receivedAt)}</time>
        </div>
        <p>{detail.accountEmail}</p>
      </div>
      {detail.htmlBody ? (
        <iframe title="Email HTML" srcDoc={detail.htmlBody} sandbox="" />
      ) : (
        <pre>{detail.plainTextBody || detail.snippet}</pre>
      )}
    </aside>
  );
}

function Banner({ message }) {
  return (
    <div className="banner">
      <AlertCircle size={18} />
      <span>{message}</span>
    </div>
  );
}

function Toast({ message, onClose }) {
  useEffect(() => {
    const id = setTimeout(onClose, 3500);
    return () => clearTimeout(id);
  }, [onClose]);

  return <div className="toast">{message}</div>;
}

function formatDate(value) {
  if (!value) return '';
  return new Intl.DateTimeFormat('fr-FR', {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(new Date(value));
}

function relativeTime(value) {
  if (!value) return '';
  const diffSeconds = Math.max(1, Math.floor((Date.now() - new Date(value).getTime()) / 1000));
  if (diffSeconds < 60) return `${diffSeconds} seconds ago`;
  const minutes = Math.floor(diffSeconds / 60);
  if (minutes < 60) return `${minutes} minutes ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} hours ago`;
  const days = Math.floor(hours / 24);
  return `${days} days ago`;
}

function shortSender(sender) {
  if (!sender) return 'Unknown Sender';
  const clean = sender.replace(/<.*?>/g, '').replaceAll('"', '').trim();
  return clean || sender;
}

function labelName(label) {
  if (label === 'SPAM') return 'Spam';
  if (label === 'INBOX') return 'Inbox';
  if (label === 'PRIMARY') return 'Primary';
  if (label === 'FORUMS') return 'Forums';
  if (label === 'PROMOTIONS') return 'Promotions';
  if (label === 'UPDATES') return 'Updates';
  if (label === 'SOCIAL') return 'Social';
  return label || 'Email';
}

function uniqueMessageFilter() {
  const seen = new Set();
  return (message) => {
    const key = `${message.accountId}-${message.label}-${message.id}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  };
}

function messageMatchesFilters(message, filters) {
  const sender = message.sender || '';
  const subject = message.subject || '';
  const snippet = message.snippet || '';
  const domain = senderDomain(message);
  const ips = extractIpsFromMessage(message).join(' ');
  const haystack = `${sender} ${subject} ${snippet} ${domain} ${ips} ${message.accountEmail || ''}`.toLowerCase();
  return matchesText(haystack, filters.text)
    && matchesText(sender, filters.from)
    && matchesText(subject, filters.subject)
    && matchesText(ips, filters.ip)
    && matchesText(domain, filters.domain);
}

function matchesText(value, query) {
  return !query || String(value || '').toLowerCase().includes(query.trim().toLowerCase());
}

function extractIpsFromMessage(message) {
  return message.sourceIps || [];
}

function senderDomain(messageOrSender) {
  if (typeof messageOrSender === 'object' && messageOrSender?.senderDomain) {
    return messageOrSender.senderDomain;
  }
  const sender = typeof messageOrSender === 'object' ? messageOrSender?.sender : messageOrSender;
  if (!sender) return '';
  const match = sender.match(/@([^>\s]+)/);
  return match ? match[1].replace(/[>,;]$/, '').toLowerCase() : '';
}

createRoot(document.getElementById('root')).render(<App />);
