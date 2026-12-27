export function formatDate(value) {
  if (!value) return '';
  return new Intl.DateTimeFormat('fr-FR', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value));
}

export function timeAgo(value, now) {
  if (!value) return '';
  const seconds = Math.max(0, Math.floor((now - new Date(value).getTime()) / 1000));
  if (seconds < 60) return "à l'instant";
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} min`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} h`;
  return `${Math.floor(hours / 24)} j`;
}

export function senderName(sender) {
  const name = (sender || '').replace(/<.*?>/g, '').replaceAll('"', '').trim();
  return name || senderAddress(sender) || 'Expéditeur inconnu';
}

export function senderAddress(sender) {
  return (sender || '').match(/<([^>]+)>/)?.[1] || (sender || '').trim();
}

export function senderDomain(message) {
  return message.senderDomain || senderAddress(message.sender).split('@')[1]?.toLowerCase() || '';
}
