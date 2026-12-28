// Build-time context of the vehicle pages: what VoltNav does for each powertrain, the OBD2 profile names, the cars the
// simulator has, and the models with a page of their own. Read from the content files, never written here.
import { compat, demo, features, vehicles } from '../../../lib/content';
import type { Pt, SheetContext, VehicleModel } from '../../../scripts/vehicles-core.ts';

interface PowertrainsFile {
  powertrains?: { code?: string; stateLabel?: string; validation?: string; functions?: { text?: string; feature?: string }[] }[];
}
// Written for the home page (components/v5/Powertrains.astro). When it is absent, the feature titles are used.
const ptFiles = import.meta.glob<PowertrainsFile>('../../../content/data/powertrains.json', { eager: true, import: 'default' });
const CODE: Record<string, Pt> = { ELECTRIC: 'E', PLUG_IN_HYBRID: 'R', HYBRID: 'H', PETROL: 'P', DIESEL: 'D' };
const FALLBACK: Record<Pt, string[]> = {
  E: ['niveau-depart', 'estimation-arrivee', 'planificateur-recharge', 'obd2-lecture'],
  R: ['thermique-hybrides', 'thermique-stations'],
  H: ['thermique-carburant', 'thermique-stations'],
  P: ['thermique-carburant', 'thermique-stations'],
  D: ['thermique-carburant', 'thermique-stations'],
};

export interface PtFunctions { items: { text: string; feature: string }[]; state?: string; validation?: string }

/** Only functions that name a feature of features.json: nothing is promised that /fonctionnalites does not describe. */
export function functionsByPowertrain(): Record<Pt, PtFunctions> {
  const known = new Map((features()?.features ?? []).map((f) => [f.id, f.title]));
  const out = Object.fromEntries(Object.entries(FALLBACK).map(([pt, ids]) => [pt, { items: ids.filter((id) => known.has(id)).map((id) => ({ text: known.get(id)!, feature: id })) }])) as Record<Pt, PtFunctions>;
  for (const p of Object.values(ptFiles)[0]?.powertrains ?? []) {
    const pt = CODE[p.code ?? ''];
    const items = (p.functions ?? []).flatMap((f) => (f.text && f.feature && known.has(f.feature) ? [{ text: f.text, feature: f.feature }] : []));
    if (pt && items.length) out[pt] = { items, ...(p.stateLabel ? { state: p.stateLabel } : {}), ...(p.validation ? { validation: p.validation } : {}) };
  }
  return out;
}

export function sheetContext(): SheetContext {
  return {
    obdNames: Object.fromEntries((compat()?.obdProfiles ?? []).map((p) => [p.id, p.name])),
    sim: (demo()?.vehicles ?? []).map((v) => v.id),
  };
}

/** Models with a page under /vehicules/. `notes` are facts of docs/volt/VEHICLE_CATALOG.md or of the data itself. */
export const MODEL_PAGES: { slug: string; id: string; notes: string[] }[] = [
  {
    slug: 'peugeot-e-208', id: 'peugeot-e-208',
    notes: ["Le catalogue ouvert donne 46 kWh à la version 2023 et 50 kWh aux versions 2024 et 2025. Ce dernier chiffre ressemble à la capacité totale de la batterie, pas à sa part utilisable. Dans Mes véhicules, les deux profils VoltNav sont proposés en tête de liste : ce sont eux qu'il faut choisir."],
  },
  {
    slug: 'hyundai-kona', id: 'hyundai-kona-electric',
    notes: [
      "Le catalogue ouvert décrivait mal la 2e génération, vendue depuis 2023. Ses fiches ont été corrigées d'après ev-database.org : 48,4 et 65,4 kWh utilisables.",
      "Les fiches de 2018 et 2020 sont celles de la 1re génération, que le jeu de données de 2020 appelle simplement « Kona ».",
    ],
  },
  {
    slug: 'renault-zoe', id: 'renault-zoe',
    notes: [
      "Les Zoe d'avant 2019 n'ont pas de prise de recharge rapide. VoltNav planifie alors leurs arrêts à la puissance de la borne en courant alternatif.",
      "Toutes ces fiches viennent d'un jeu de données arrêté en 2020 : aucune version plus récente n'y figure. Pour une Zoe d'après 2019, VoltNav propose la fiche la plus proche, à corriger dans Mes véhicules.",
    ],
  },
  {
    slug: 'tesla-model-3', id: 'tesla-model-3',
    notes: ["Les fiches « SR+ » et « LR » viennent du jeu de données de 2020 et ne portent pas d'année. Ce sont les seules avec une courbe de recharge publiée."],
  },
];

/** A page needs figures to be worth reading: several versions, and a known battery or consumption. */
export const worthAPage = (m: VehicleModel | undefined): m is VehicleModel => !!m && m.nv >= 2 && !!(m.kwh ?? m.l100);

export function modelPages(): { slug: string; model: VehicleModel; notes: string[] }[] {
  const models = vehicles()?.models ?? [];
  return MODEL_PAGES.flatMap((p) => {
    const model = models.find((m) => m.id === p.id);
    return worthAPage(model) ? [{ slug: p.slug, model, notes: p.notes }] : [];
  });
}
