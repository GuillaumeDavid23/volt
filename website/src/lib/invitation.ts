/** The invitation page's rules, the same as TesterCode in the app and codes.py on the server. */
const ALPHABET = /^[0-9A-HJKMNP-TV-Z]{12}$/;

export function normalize(typed: string): string | null {
  const raw = typed.slice(typed.lastIndexOf('#') + 1).replace(/\..*/s, '').toUpperCase().replace(/[\s-]/g, '');
  const code = raw.replace(/O/g, '0').replace(/[IL]/g, '1');
  return ALPHABET.test(code) ? code : null;
}

/** The departments whose maps the inviter proposes, as they follow the code (« .80.62 »): for the app, never sent. */
export function maps(typed: string): string {
  const [, ...parts] = typed.trim().slice(typed.trim().lastIndexOf('#') + 1).toUpperCase().split('.');
  return parts.filter((d) => /^(\d\d|2[AB])$/.test(d)).slice(0, 5).map((d) => '.' + d).join('');
}

export const show = (code: string) => code.replace(/(.{4})(?=.)/g, '$1-');

export const size = (bytes: number) => `${Math.round(bytes / 1_000_000)} Mo`;

/** An intent link cannot carry a fragment of its own: the code goes to the app as an extra, never to a server. */
export const openLink = (code: string, play: boolean, proposed = '') =>
  `intent://volt.hexoria.fr/invitation#Intent;scheme=https;package=${play ? 'fr.hexoria.volt' : 'fr.hexoria.volt.debug'};S.code=${code}${proposed};end`;

/** What the reader holds. An iPad says it is a Mac, with a touch screen. */
export function device(userAgent: string, touchPoints = 0): 'android' | 'ios' | 'computer' {
  if (/Android/i.test(userAgent)) return 'android';
  if (/iPhone|iPad|iPod/i.test(userAgent) || (/Macintosh/i.test(userAgent) && touchPoints > 1)) return 'ios';
  return 'computer';
}

export function refusal(error: unknown): string {
  switch (error) {
    case 'expired':
      return 'Cette invitation a expiré. Demandez-en une nouvelle à la personne qui vous a invité.';
    case 'used_up':
    case 'revoked':
      return 'Cette invitation n’est plus utilisable. Demandez-en une nouvelle à la personne qui vous a invité.';
    case 'too_many':
      return 'Trop d’essais. Réessayez dans quelques minutes.';
    case 'unknown_code':
      return 'Ce code n’est pas reconnu. Vérifiez-le, ou demandez un nouveau lien.';
    default:
      return 'Le serveur ne répond pas. Vérifiez votre connexion, puis réessayez.';
  }
}
