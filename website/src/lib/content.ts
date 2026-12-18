// Build-time access to the optional data files. A missing file is not an error: the page says
// "contenu en préparation" instead of inventing anything.
import { isDemoData } from './demo-core.ts';
import type { DemoData } from './demo-types.ts';

export type Status = 'teste-reel' | 'test-prive' | 'experimental' | 'developpement' | 'envisage';

export const STATUS_LABEL: Record<Status, string> = {
  'teste-reel': 'Essayé en conditions réelles',
  'test-prive': 'Dans la version de test',
  experimental: 'Expérimental',
  developpement: 'En développement',
  envisage: 'Envisagé',
};
export const STATUS_ORDER: Status[] = ['teste-reel', 'test-prive', 'experimental', 'developpement', 'envisage'];

export function statusOf(x: unknown): Status | undefined {
  return typeof x === 'string' && x in STATUS_LABEL ? (x as Status) : undefined;
}

// Formats below are the ones written by the content files' author (see src/content/data/SCHEMA.md).
export type Offline = boolean | 'partiel' | null;
export interface Feature {
  id: string; area: string; title: string; summary: string; detail?: string;
  status: string; default?: 'on' | 'off' | null; offline?: Offline; evidence?: string;
}
export interface FeaturesFile {
  meta?: { reference?: string; statusLegend?: Partial<Record<Status, string>>; offlineLegend?: Record<string, string> };
  features: Feature[];
}

export const AREA_LABEL: Record<string, string> = {
  navigation: 'Navigation',
  recharge: 'Recharge',
  energie: 'Énergie',
  obd2: 'OBD2',
  recherche: 'Recherche',
  vehicule: 'Véhicule',
  trafic: 'Trafic',
  voix: 'Voix',
  'hors-ligne': 'Hors connexion',
  'android-auto': 'Android Auto',
  confidentialite: 'Confidentialité',
};

export interface EnergyFactor { id: string; title: string; taken: boolean | 'partiel'; simple: string; technical?: string; evidence?: string }
export interface EnergyFactorsFile { meta?: { engine?: string; status?: string; source?: string }; factors: EnergyFactor[] }

export interface FaqItem { q: string; a: string; category: string }
export const FAQ_CATEGORY_LABEL: Record<string, string> = {
  installation: 'Installer VoltNav',
  energie: 'Énergie et autonomie',
  recharge: 'Recharge',
  'hors-ligne': 'Hors connexion',
  obd2: 'OBD2',
  'android-auto': 'Android Auto',
  confidentialite: 'Confidentialité',
  securite: 'Sécurité',
  support: 'Assistance',
};

export type CompatLevel = 'tested' | 'simulated' | 'theoretical' | 'unsupported';
export const LEVEL_LABEL: Record<CompatLevel, string> = {
  tested: 'Testé physiquement',
  simulated: 'Simulé',
  theoretical: 'Théorique',
  unsupported: 'Non pris en charge',
};
export interface CompatVehicle {
  profile?: string; name: string; samePlatform?: string[]; level: string; reads?: string[];
  usedForNavigation?: string[]; fieldTest?: string; evidence?: string;
}
export interface CompatAdapter { name: string; connection?: string; level: string; detail?: string; evidence?: string }
export interface CompatFile {
  updated?: string;
  levels?: Partial<Record<CompatLevel, string>>;
  vehicles?: CompatVehicle[];
  adapters?: CompatAdapter[];
  catalogue?: { count?: number; electric?: number; combustionAndHybrid?: number; source?: string; note?: string; evidence?: string };
  notes?: string[];
}

export interface VersionItem { version: string; date?: string; status?: string; highlights?: string[]; limits?: string[] }

const dataFiles = import.meta.glob<unknown>('../content/data/*.json', { eager: true, import: 'default' });
const realDemoFiles = import.meta.glob<unknown>('../data/demo/*.json', { eager: true, import: 'default' });
// DEMO_FIXTURE=1 (layout work and tests only) swaps in the synthetic test data; the pages then show a banner.
const fixtureFiles = import.meta.glob<unknown>('../../tests/fixtures/*.json', { eager: true, import: 'default' });
export const USING_FIXTURE = import.meta.env['DEMO_FIXTURE'] === '1';
const demoFiles: Record<string, unknown> = USING_FIXTURE
  ? Object.fromEntries(Object.entries(fixtureFiles).map(([k, v]) => [k.replace('../../tests/fixtures/', '../data/demo/').replace('demo.fixture.json', 'demo.json'), v]))
  : realDemoFiles;

function file(name: string): unknown {
  return dataFiles[`../content/data/${name}.json`];
}

function isObj(x: unknown): x is Record<string, unknown> {
  return !!x && typeof x === 'object' && !Array.isArray(x);
}

export function features(): FeaturesFile | undefined {
  const f = file('features');
  return isObj(f) && Array.isArray(f['features']) ? (f as unknown as FeaturesFile) : undefined;
}
export function energyFactors(): EnergyFactorsFile | undefined {
  const f = file('energy-factors');
  return isObj(f) && Array.isArray(f['factors']) ? (f as unknown as EnergyFactorsFile) : undefined;
}
/** FAQ grouped by category, in the order categories first appear. */
export function faq(): { category: string; title: string; items: FaqItem[] }[] | undefined {
  const f = file('faq');
  if (!Array.isArray(f)) return undefined;
  const groups = new Map<string, FaqItem[]>();
  for (const it of f as FaqItem[]) groups.set(it.category, [...(groups.get(it.category) ?? []), it]);
  return [...groups].map(([category, items]) => ({ category, title: FAQ_CATEGORY_LABEL[category] ?? category, items }));
}
export function compat(): CompatFile | undefined {
  const f = file('compat');
  return isObj(f) ? (f as CompatFile) : undefined;
}
export function versions(): VersionItem[] | undefined {
  const f = file('versions');
  return Array.isArray(f) ? (f as VersionItem[]) : undefined;
}

export function demo(): DemoData | undefined {
  const d = demoFiles['../data/demo/demo.json'];
  return isDemoData(d) ? d : undefined;
}

export function basemap(name: string | undefined): unknown {
  if (!name) return undefined;
  return demoFiles[`../data/demo/${name.replace(/^.*\//, '')}`];
}

export function basemapNames(): string[] {
  return Object.keys(demoFiles)
    .map((k) => k.replace('../data/demo/', ''))
    .filter((k) => k.startsWith('basemap-'));
}

export function frDate(iso: string | undefined): string {
  if (!iso) return '';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : new Intl.DateTimeFormat('fr-FR', { dateStyle: 'long', timeZone: 'Europe/Paris' }).format(d);
}

/** Splits "a\n\nb" into paragraphs. */
export function paragraphs(s: string | undefined): string[] {
  return (s ?? '').split(/\n{2,}/).map((p) => p.trim()).filter(Boolean);
}
