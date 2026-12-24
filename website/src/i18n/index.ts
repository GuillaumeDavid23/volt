import { en } from './en';
import { fr, type UiKey } from './fr';

export type Locale = 'fr' | 'en';
export const LOCALES: Locale[] = ['fr', 'en'];
/** Locales that have published pages. English is prepared, not published. */
export const PUBLISHED_LOCALES: Locale[] = ['fr'];

export function t(key: UiKey, locale: Locale = 'fr'): string {
  if (locale === 'en') return en[key] ?? fr[key];
  return fr[key];
}
