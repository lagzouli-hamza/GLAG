import React, { useEffect, useMemo, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { Activity, AlertCircle, Copy, Mail, MailPlus, Moon, Radar, RefreshCw, Search, Sun, Trash2 } from 'lucide-react';
import {
  createMailboxLink,
  saveAccountOrder,
  deleteAccount,
  getAccountMessages,
  getAccounts,
  getAllMessages,
  getMessageDetail,
  redirectMailboxToken,
} from './api';
import { AuthResults, COUNTS, CountSelect, Monitor } from './Monitor';
import { formatDate, senderDomain } from './format';
import '@fontsource-variable/inter';
import './styles.css';

const VIEWS = {
  DASHBOARD: 'dashboard',
  MAILBOXES: 'mailboxes',
  ALL_INBOX: 'all-inbox',
  ALL_SPAM: 'all-spam',
  ACCOUNT: 'account',
};

function initialCount() {
  try {
    const saved = Number(localStorage.getItem('glag-count'));
    if (COUNTS.includes(saved)) return saved;
  } catch {
    // Fall back to the default.
  }
  return COUNTS[0];
}

function initialTheme() {
  try {
    const saved = localStorage.getItem('glag-theme');
    if (saved) return saved;
  } catch {
    // Fall back to the system setting.
  }
  return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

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
  const [accountToDelete, setAccountToDelete] = useState(null);
  const [theme, setTheme] = useState(initialTheme);
  const [count, setCount] = useState(initialCount);

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
  }, [theme]);

  function changeCount(next) {
    setCount(next);
    try {
      localStorage.setItem('glag-count', String(next));
    } catch {
      // The choice just won't be remembered.
    }
  }

  function toggleTheme() {
    const next = theme === 'dark' ? 'light' : 'dark';
    setTheme(next);
    try {
      localStorage.setItem('glag-theme', next);
    } catch {
      // The choice just won't be remembered.
    }
  }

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
  }, [view, selectedAccountId, accountLabel, accountFilter, count]);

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
        data = await getAccountMessages(selectedAccountId, accountLabel, query, count);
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

  async function handleDeleteAccount(account) {
    await deleteAccount(account.id);
    setAccountToDelete(null);
    setToast(`${account.email} supprimée`);
    await loadAccounts();
  }

  async function handleReorder(ids) {
    const previous = accounts;
    const place = new Map(ids.map((id, index) => [id, index]));
    const end = ids.length;
    setAccounts([...accounts].sort((a, b) => (place.get(a.id) ?? end) - (place.get(b.id) ?? end)));
    try {
      await saveAccountOrder(ids);
    } catch {
      setAccounts(previous);
      setToast("L'ordre n'a pas pu être enregistré.");
    }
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
      setError(`Impossible de créer le lien Google : ${err.message}`);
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
        theme={theme}
        onView={setView}
        onConnect={handleConnectGmail}
        onTheme={toggleTheme}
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
        {accountToDelete && (
          <DeleteMailboxModal
            account={accountToDelete}
            onClose={() => setAccountToDelete(null)}
            onConfirm={handleDeleteAccount}
          />
        )}
        {addMailboxOpen && (
          <AddMailboxModal
            onClose={() => setAddMailboxOpen(false)}
            onSubmit={handleMailboxEmailSubmit}
          />
        )}

        {view === VIEWS.DASHBOARD ? (
          <Monitor accounts={activeAccounts} count={count} onCount={changeCount} onConnect={handleConnectGmail} onReconnectGoogle={handleMailboxEmailSubmit} onReorder={handleReorder} />
        ) : view === VIEWS.MAILBOXES ? (
          <MailboxManager
            accounts={accounts}
            onConnect={handleConnectGmail}
            onOpenAccount={openAccount}
            onDeleteAccount={setAccountToDelete}
            onNotify={setToast}
            onReconnectGoogle={handleMailboxEmailSubmit}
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
            accountEmail={accounts.find((account) => String(account.id) === selectedAccountId)?.email}
            count={count}
            onCount={changeCount}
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

function DeleteMailboxModal({ account, onClose, onConfirm }) {
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    const onKey = (event) => {
      if (event.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  async function confirm() {
    setDeleting(true);
    setError('');
    try {
      await onConfirm(account);
    } catch (err) {
      setError(`La boîte n'a pas été supprimée : ${err.message}`);
      setDeleting(false);
    }
  }

  return (
    <div className="modal-backdrop">
      <div className="imap-modal" role="alertdialog" aria-modal="true" aria-labelledby="delete-title" aria-describedby="delete-text">
        <h2 id="delete-title">Supprimer cette boîte ?</h2>
        <strong className="delete-email">{account.email}</strong>
        <p id="delete-text">
          Elle disparaîtra de GLAG et il faudra la reconnecter avec Google pour la revoir. Les emails restent dans Gmail.
        </p>
        {error && <p className="delete-error" role="alert">{error}</p>}
        <div className="modal-actions">
          <button type="button" className="secondary-button" onClick={onClose} autoFocus>Annuler</button>
          <button type="button" className="danger-button solid" onClick={confirm} disabled={deleting}>
            <Trash2 size={16} /> {deleting ? 'Suppression...' : 'Supprimer'}
          </button>
        </div>
      </div>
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

function Sidebar({ accounts, view, theme, onView, onConnect, onTheme }) {
  const isManager = view === VIEWS.MAILBOXES || view === VIEWS.ACCOUNT;
  return (
    <aside className="sidebar">
      <div className="brand">
        <div className="brand-mark"><Radar size={20} /></div>
        <div>
          <strong>GLAG</strong>
          <span>Suivi des boîtes Gmail</span>
        </div>
      </div>

      <nav>
        <button className={`nav-item ${view === VIEWS.DASHBOARD ? 'active' : ''}`} onClick={() => onView(VIEWS.DASHBOARD)}>
          <Activity size={18} /> Monitoring
        </button>
        <button className={`nav-item ${isManager ? 'active' : ''}`} onClick={() => onView(VIEWS.MAILBOXES)}>
          <Mail size={18} /> Boîtes <span className="nav-count">{accounts.length}</span>
        </button>
      </nav>

      <div className="sidebar-end">
        <button className="nav-item" onClick={onTheme}>
          {theme === 'dark' ? <Sun size={18} /> : <Moon size={18} />} {theme === 'dark' ? 'Mode clair' : 'Mode sombre'}
        </button>
        <button className="primary-button" onClick={onConnect}>
          <MailPlus size={18} /> Ajouter une boîte
        </button>
      </div>
    </aside>
  );
}

function MailboxManager({ accounts, onConnect, onOpenAccount, onDeleteAccount, onNotify, onReconnectGoogle }) {
  const activeCount = accounts.filter((account) => account.active).length;
  const connected = accounts.filter((account) => account.active && account.status === 'ACTIVE');

  async function copyMailboxes() {
    try {
      await navigator.clipboard.writeText(connected.map((account) => account.email).join(';'));
      onNotify(`${connected.length} boîte${connected.length > 1 ? 's' : ''} copiée${connected.length > 1 ? 's' : ''}`);
    } catch {
      onNotify('Copie impossible');
    }
  }

  return (
    <section className="mailbox-manager">
      <div className="dashboard-header mailbox-header">
        <h1>Boîtes</h1>
        <div className="toolbar-actions">
          {connected.length > 0 && (
            <button type="button" className="secondary-button" onClick={copyMailboxes}>
              <Copy size={16} /> Copier les boîtes ({connected.length})
            </button>
          )}
          <button className="primary-button" onClick={onConnect}>
            <MailPlus size={18} /> Ajouter boîte Gmail
          </button>
        </div>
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
                {account.status === 'OAUTH_ERROR' && (
                  <button type="button" className="primary-button" onClick={() => onReconnectGoogle(account.email)}>
                    <RefreshCw size={16} /> Reconnecter
                  </button>
                )}
                <button type="button" className="secondary-button" onClick={() => onOpenAccount(account.id)}>
                  Ouvrir
                </button>
                <button type="button" className="danger-button" onClick={() => onDeleteAccount(account)}>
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

function MailWorkspace(props) {
  const title = props.view === VIEWS.ALL_SPAM ? 'Tous les Spam' : props.view === VIEWS.ALL_INBOX ? 'Tous les Inbox' : props.accountEmail || 'Boîte';
  return (
    <section className="mail-workspace">
      <div className="toolbar">
        <div>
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
          {props.view === VIEWS.ACCOUNT && <CountSelect value={props.count} onChange={props.onCount} />}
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
            {message.sourceIps?.[0] || 'IP n/a'} · {senderDomain(message) || 'domain n/a'}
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

createRoot(document.getElementById('root')).render(<App />);
