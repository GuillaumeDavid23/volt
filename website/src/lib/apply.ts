/** The application form's rules, the same as Store.application in tools/volt/testers/store.py. */
export const NOTICE = 1; // version of the information text under the form: raise it with the text, and APPLICATION_NOTICE
export const CONTACT = 'contact@hexoria.fr';

export const POWERTRAINS = [
  ['electric', 'Électrique'],
  ['plug_in_hybrid', 'Hybride rechargeable'],
  ['hybrid', 'Hybride'],
  ['petrol', 'Essence'],
  ['diesel', 'Diesel'],
  ['other', 'Autre'],
] as const;
export const YES_NO = [
  ['yes', 'Oui'],
  ['no', 'Non'],
  ['unknown', 'Je ne sais pas'],
] as const;

export const FIELDS = ['email', 'phone_model', 'vehicle', 'powertrain', 'android_auto', 'obd', 'consent'] as const;
export type Field = (typeof FIELDS)[number];
export type Errors = Partial<Record<Field, string>>;
export interface Application {
  email: string;
  phone_model: string;
  vehicle: string;
  powertrain: string;
  android_auto: string;
  obd: string;
  consent: true;
  notice: number;
}

const EMAIL = /^[^@\s]{1,64}@[^@\s.]+(\.[^@\s.]+)+$/;
const LIMITS = { phone_model: 60, vehicle: 80 } as const;
const MESSAGES: Record<Field, string> = {
  email: 'Écrivez une adresse e-mail complète, comme prenom@exemple.fr.',
  phone_model: 'Indiquez le modèle de votre téléphone, en 2 à 60 caractères.',
  vehicle: 'Indiquez votre véhicule, en 2 à 80 caractères.',
  powertrain: 'Choisissez une motorisation.',
  android_auto: 'Choisissez une réponse pour Android Auto.',
  obd: 'Choisissez une réponse pour le boîtier OBD2.',
  consent: 'Cochez la case pour envoyer votre candidature.',
};

/** As the server reads a short text: control characters out, ends trimmed. */
const clean = (v: unknown) => (typeof v === 'string' ? [...v].filter((c) => c >= ' ' || c === '\n').join('').trim() : '');
const among = (v: unknown, list: readonly (readonly [string, string])[]) => typeof v === 'string' && list.some(([k]) => k === v);

export function validate(raw: Record<string, unknown>): { values: Application | null; errors: Errors } {
  const errors: Errors = {};
  const email = typeof raw.email === 'string' ? raw.email.trim().toLowerCase() : '';
  if (email.length > 254 || !EMAIL.test(email)) errors.email = MESSAGES.email;
  const texts = { phone_model: clean(raw.phone_model), vehicle: clean(raw.vehicle) };
  for (const k of ['phone_model', 'vehicle'] as const) {
    const n = [...texts[k]].length;
    if (n < 2 || n > LIMITS[k]) errors[k] = MESSAGES[k];
  }
  if (!among(raw.powertrain, POWERTRAINS)) errors.powertrain = MESSAGES.powertrain;
  if (!among(raw.android_auto, YES_NO)) errors.android_auto = MESSAGES.android_auto;
  if (!among(raw.obd, YES_NO)) errors.obd = MESSAGES.obd;
  if (raw.consent !== true) errors.consent = MESSAGES.consent;
  if (Object.keys(errors).length) return { values: null, errors };
  return {
    values: { email, ...texts, powertrain: raw.powertrain as string, android_auto: raw.android_auto as string, obd: raw.obd as string, consent: true, notice: NOTICE },
    errors,
  };
}

/** What the server refused: the field to correct, or a sentence for the whole form. */
export function refusal(error: unknown): { field?: Field; message: string; closed?: boolean } {
  const field = typeof error === 'string' && error.startsWith('bad_') ? (error.slice(4) as Field) : error === 'consent_required' ? 'consent' : null;
  if (field && FIELDS.includes(field)) return { field, message: MESSAGES[field] };
  switch (error) {
    case 'closed':
      return { closed: true, message: 'Les candidatures viennent de fermer.' };
    case 'too_many':
      return { message: 'Trop d’envois depuis votre connexion. Réessayez dans quelques minutes.' };
    case 'daily_limit':
      return { message: `Trop de candidatures reçues aujourd’hui. Réessayez demain, ou écrivez à ${CONTACT}.` };
    case 'bad_notice':
      return { message: 'Le texte d’information a changé. Rechargez la page, relisez-le, puis renvoyez votre candidature.' };
    default:
      return { message: 'Le serveur ne répond pas. Vérifiez votre connexion, puis réessayez.' };
  }
}

const label = (list: readonly (readonly [string, string])[], v: unknown) => list.find(([k]) => k === v)?.[1] ?? '';

/** The same request by e-mail, for when the form is closed or the page has no script. Empty answers stay to fill in. */
export function mailto(raw: Record<string, unknown> = {}): string {
  const body = [
    'Bonjour,',
    '',
    'Je souhaite devenir testeur de VoltNav.',
    '',
    `Modèle de téléphone Android : ${clean(raw.phone_model)}`,
    `Véhicule : ${clean(raw.vehicle)}`,
    `Motorisation (électrique, hybride rechargeable, hybride, essence, diesel, autre) : ${label(POWERTRAINS, raw.powertrain)}`,
    `J’utilise Android Auto (oui, non, je ne sais pas) : ${label(YES_NO, raw.android_auto)}`,
    `J’ai un boîtier OBD2 (oui, non, je ne sais pas) : ${label(YES_NO, raw.obd)}`,
    '',
    'J’accepte qu’Hexoria utilise ces réponses et mon adresse e-mail pour étudier ma candidature.',
  ].join('\r\n');
  return `mailto:${CONTACT}?subject=${encodeURIComponent('Candidature testeur VoltNav')}&body=${encodeURIComponent(body)}`;
}
