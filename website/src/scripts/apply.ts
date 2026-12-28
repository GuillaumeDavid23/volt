// /devenir-testeur: asks the tester server whether applications are open, then sends one. Nothing is kept in the browser.
import { FIELDS, mailto, refusal, validate, type Errors, type Field } from '../lib/apply';
import { maps, normalize } from '../lib/invitation';

const API = '/testeurs/api/v1/apply';
const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
const form = $<HTMLFormElement>('candidature');
const state = $('etat');
const closed = $('ferme');
const done = $('recu');
const summary = $('bilan');
const send = $<HTMLButtonElement>('envoyer');
let token = '';
let asked = 0;

const read = (): Record<string, unknown> => {
  const d = new FormData(form);
  return { ...Object.fromEntries(FIELDS.map((k) => [k, d.get(k) ?? ''])), consent: d.get('consent') === 'on' };
};

function close(message: string) {
  state.textContent = message;
  form.hidden = true;
  closed.removeAttribute('data-wait');
  // What was already typed goes with the e-mail instead of being lost.
  $<HTMLAnchorElement>('ecrire').href = mailto(read());
}

async function ask(): Promise<boolean> {
  try {
    const r = await fetch(API, { credentials: 'omit', cache: 'no-store' });
    const body = await r.json();
    if (!r.ok || body.open !== true) return false;
    token = String(body.token ?? '');
    asked = Date.now();
    return true;
  } catch {
    return false;
  }
}

function mark(errors: Errors) {
  let first: HTMLElement | null = null;
  for (const k of FIELDS) {
    const note = $(`${k}-err`);
    note.textContent = errors[k] ?? '';
    const controls = form.querySelectorAll<HTMLElement>(`[name="${k}"]`);
    controls.forEach((c) => (errors[k] ? c.setAttribute('aria-invalid', 'true') : c.removeAttribute('aria-invalid')));
    if (errors[k] && !first) first = controls[0] ?? null;
  }
  const n = Object.keys(errors).length;
  summary.textContent = n ? (n === 1 ? 'Un champ est à corriger.' : `${n} champs sont à corriger.`) : '';
  first?.focus();
}

const wait = (ms: number) => new Promise((r) => setTimeout(r, ms));

async function post(values: object, again = true): Promise<void> {
  let r: Response;
  let body: { status?: string; error?: string } = {};
  try {
    r = await fetch(API, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...values, website: $<HTMLInputElement>('website').value, token }),
      credentials: 'omit',
      cache: 'no-store',
    });
    body = await r.json();
  } catch {
    summary.textContent = refusal(undefined).message;
    return;
  }
  if (r.ok && body.status === 'received') {
    form.hidden = true;
    state.textContent = '';
    done.hidden = false;
    done.focus();
    return;
  }
  if (body.error === 'stale' && again) {
    // The page stayed open too long, or the server restarted: a new token, which the server accepts after three seconds.
    if (!(await ask())) return close('Les candidatures ne sont pas ouvertes pour le moment.');
    await wait(3200);
    return post(values, false);
  }
  const why = refusal(body.error);
  if (why.closed) return close(why.message);
  if (why.field) mark({ [why.field as Field]: why.message });
  else summary.textContent = why.message;
}

form.addEventListener('submit', async (e) => {
  e.preventDefault();
  const { values, errors } = validate(read());
  mark(errors);
  if (!values) return;
  send.disabled = true;
  send.textContent = 'Envoi en cours…';
  summary.textContent = '';
  // The server drops what arrives less than three seconds after the page asked: a form nobody had time to fill.
  await wait(Math.max(0, 3200 - (Date.now() - asked)));
  await post(values);
  send.disabled = false;
  send.textContent = 'Envoyer ma candidature';
});

// A corrected field loses its error at once.
form.addEventListener('input', (e) => {
  const name = (e.target as HTMLInputElement).name as Field;
  if (!FIELDS.includes(name) || !$(`${name}-err`).textContent) return;
  $(`${name}-err`).textContent = '';
  form.querySelectorAll(`[name="${name}"]`).forEach((c) => c.removeAttribute('aria-invalid'));
});

const invitation = $<HTMLFormElement>('invitation');
invitation.addEventListener('submit', (e) => {
  e.preventDefault();
  const typed = $<HTMLInputElement>('code').value;
  const code = normalize(typed);
  const note = $('code-err');
  if (!code) {
    note.textContent = 'Ce code n’est pas complet : il compte 12 lettres et chiffres.';
    $('code').setAttribute('aria-invalid', 'true');
    $('code').focus();
    return;
  }
  location.href = `/invitation#${code}${maps(typed)}`;
});

state.textContent = 'Vérification de l’ouverture des candidatures…';
ask().then((open) => {
  if (!open) return close('Les candidatures ne sont pas encore ouvertes.');
  state.textContent = '';
  form.hidden = false;
});
