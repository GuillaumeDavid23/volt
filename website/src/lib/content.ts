// Build-time access to the optional data files. A missing file is not an error: the page says
// "contenu en préparation" instead of inventing anything.
import { isDemoData } from './demo-core.ts';
import type { DemoData } from './demo-types.ts';

export type Status = 'teste-reel' | 'test-prive' | 'experimental' | 'developpement' | 'envisage';

export const STATUS_LABEL: Record<Status, string> = {
  'teste-reel': 'Essayé sur téléphone ou en voiture',
  'test-prive': 'Vérifié par les tests automatiques',
  experimental: 'Expérimental',
  developpement: 'En développement',
  envisage: 'Envisagé',
};
export const STATUS_ORDER: Status[] = ['teste-reel', 'test-prive', 'experimental', 'developpement', 'envisage'];

// The three tiers shown to visitors. Nothing is on Google Play yet: « disponible » means in the private test build.
export type Tier = 'disponible' | 'experimental' | 'prevu';
export const TIER_OF: Record<Status, Tier> = {
  'teste-reel': 'disponible',
  'test-prive': 'disponible',
  experimental: 'experimental',
  developpement: 'prevu',
  envisage: 'prevu',
};
export const TIER_ORDER: Tier[] = ['disponible', 'experimental', 'prevu'];
export const TIER_TEXT: Record<Tier, { title: string; lede: string }> = {
  disponible: {
    title: 'Disponible',
    lede: "Présent et actif dans la version de test privée. Pas encore sur Google Play. Chaque fonction dit si elle a déjà été essayée sur téléphone ou en voiture.",
  },
  experimental: {
    title: 'Expérimental',
    lede: "Présent dans l'application, mais éteint par défaut ou encore incertain. À activer en connaissance de cause.",
  },
  prevu: {
    title: 'Prévu',
    lede: "En cours d'écriture ou à l'étude. Rien de ce qui suit n'est utilisable aujourd'hui, et aucune date n'est promise.",
  },
};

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
  thermique: 'Essence, diesel et hybrides',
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
  application: "L'application",
  vehicule: "Votre voiture et l'OBD2",
  energie: 'Batterie et estimations',
  recharge: 'Recharge et coûts',
  'hors-ligne': 'Sans connexion',
  'android-auto': 'Android Auto',
  confidentialite: 'Vie privée',
  securite: 'Sécurité',
  support: 'Nous contacter',
};

export type CompatLevel = 'tested' | 'simulated' | 'theoretical' | 'unsupported';
/** OBD2 reading of a vehicle, in drivers' words (ObdSupportLevel in the app). */
export const LEVEL_LABEL: Record<CompatLevel, string> = {
  tested: 'Validé sur une voiture',
  simulated: 'Vérifié sur simulateur',
  theoretical: 'Supposé, jamais essayé',
  unsupported: 'Pas de lecture OBD2',
};
export const ADAPTER_LABEL: Record<CompatLevel, string> = {
  tested: 'Utilisé en voiture',
  simulated: 'Vérifié sur simulateur',
  theoretical: 'Jamais essayé',
  unsupported: 'Non pris en charge',
};
/** What VoltNav knows of a vehicle's battery (VehicleProfile / catalogue, EnergyParamsCatalog origin). */
export type EnergyLevel = 'detailed' | 'partly' | 'catalogue' | 'manual';
export const ENERGY_LABEL: Record<EnergyLevel, string> = {
  detailed: 'Profil détaillé',
  partly: 'Profil détaillé, en partie estimé',
  catalogue: 'Fiche du catalogue',
  manual: 'À saisir vous-même',
};
export interface CompatObdProfile {
  id: string; name: string; alsoFor?: string | null; level: CompatLevel; realCar?: string | null; reads?: string[]; evidence?: string;
}
export interface CompatAdapter { name: string; level: CompatLevel; detail?: string; evidence?: string }
export interface CompatFile {
  updated?: string;
  reference?: string;
  obdProfiles?: CompatObdProfile[];
  adapters?: CompatAdapter[];
  notes?: string[];
}
export interface VehicleObdHit { profile: string; level: CompatLevel; platform: boolean }
export interface VehicleVersion {
  label: string; years: number[]; open: boolean; source: 'catalogue' | 'voltnav' | 'manual'; energy: EnergyLevel;
  facts: { usableKwh?: number | null; dcKw?: number | null; acKw?: number | null; wltpKm?: number | null } | null;
  note?: string; obd: VehicleObdHit[];
}
export interface VehicleRow {
  id: string; make: string; model: string; aliases: string[]; years: number[]; open: boolean;
  energy: EnergyLevel; obd: CompatLevel; obdPlatform: boolean; versions: VehicleVersion[];
}
export interface VehiclesFile {
  meta: { generatedFrom: string; catalogEntries: number; electricEntries: number; nonElectricEntries: number; sources: { name: string; licence: string }[] };
  rows: VehicleRow[];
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
export function vehicles(): VehiclesFile | undefined {
  const f = file('vehicles');
  return isObj(f) && Array.isArray(f['rows']) ? (f as unknown as VehiclesFile) : undefined;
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
