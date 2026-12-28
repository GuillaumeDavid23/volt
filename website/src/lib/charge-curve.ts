// Charging arithmetic of the home page demonstration (« Cinq minutes de plus à la borne ? »).
// Computed by the SITE, not by the VoltNav engine: no losses, no battery temperature, no plug-in time.
// Curves copied from android/libs/ev/src/main/java/fr/hexoria/volt/ev/VehicleProfile.kt
// (PEUGEOT_E208_2020 lines 34-58, HYUNDAI_KONA_SX2_48 lines 83-99); keep them in step with that file.

/** [state of charge %, power kW], sorted, covering 0..100, linear between points (ChargingCurve.kt). */
export type Curve = readonly (readonly [number, number])[];

export interface ChargeProfile { id: string; name: string; usableKwh: number; curve: Curve; curveNote: string }

export const CHARGE_PROFILES: readonly ChargeProfile[] = [
  {
    id: 'peugeot-e208-2020',
    name: 'Peugeot e-208 (2020)',
    usableKwh: 46.3,
    curve: [[0, 80], [12, 99], [20, 95], [21, 76], [48, 76], [52, 50], [65, 50], [68, 43], [71, 43], [74, 27], [84, 27], [86, 11], [93, 10], [100, 3]],
    curveNote: 'courbe tirée d’un essai Fastned rapporté par InsideEVs',
  },
  {
    id: 'hyundai-kona-sx2-48',
    name: 'Hyundai Kona Electric 48 kWh (2023+)',
    usableKwh: 48.4,
    curve: [[0, 50], [80, 50], [81, 20], [90, 20], [91, 7], [100, 3]],
    curveNote: 'pas de courbe publiée : 50 kW constants jusqu’à 80 %, hypothèse prudente du catalogue',
  },
];

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));

/** Power the car accepts at this level (same interpolation as ChargingCurve.powerKw). */
export function carPowerKw(curve: Curve, socPct: number): number {
  const soc = clamp(socPct, 0, 100);
  const upper = curve.findIndex(([s]) => s >= soc);
  if (upper <= 0) return curve[0]![1];
  const [s0, p0] = curve[upper - 1]!;
  const [s1, p1] = curve[upper]!;
  return p0 + ((p1 - p0) * (soc - s0)) / (s1 - s0);
}

/** Power really delivered: the lower of what the car accepts and what the station gives. */
export function powerKw(curve: Curve, socPct: number, stationKw: number): number {
  return Math.min(carPowerKw(curve, socPct), stationKw);
}

export interface ChargeState { pct: number; kwh: number }

/** Level and energy added after [minutes] at the station, in steps of [stepS] seconds; stops at 100 %. */
export function chargeFor(p: Pick<ChargeProfile, 'curve' | 'usableKwh'>, stationKw: number, fromPct: number, minutes: number, stepS = 10): ChargeState {
  const start = clamp(fromPct, 0, 100);
  let pct = start;
  for (let left = Math.max(0, minutes) * 60; left > 1e-9 && pct < 100; left -= stepS) {
    const dt = Math.min(stepS, left);
    pct = Math.min(100, pct + ((powerKw(p.curve, pct, stationKw) * dt) / 3600 / p.usableKwh) * 100);
  }
  return { pct, kwh: ((pct - start) / 100) * p.usableKwh };
}

/** Minutes needed to go from [fromPct] to [toPct]; 0 when already there, null when not reached within 6 hours. */
export function minutesTo(p: Pick<ChargeProfile, 'curve' | 'usableKwh'>, stationKw: number, fromPct: number, toPct: number, stepS = 10): number | null {
  const target = clamp(toPct, 0, 100);
  let pct = clamp(fromPct, 0, 100);
  if (pct >= target) return 0;
  for (let s = stepS; s <= 6 * 3600; s += stepS) {
    pct += ((powerKw(p.curve, pct, stationKw) * stepS) / 3600 / p.usableKwh) * 100;
    if (pct >= target - 1e-9) return s / 60;
  }
  return null;
}

/** Points of the delivered power along 0..100 %, with the levels where the car's curve crosses the station power. */
export function deliveredPoints(curve: Curve, stationKw: number): [number, number][] {
  const out: [number, number][] = [];
  curve.forEach(([s, p], i) => {
    const prev = curve[i - 1];
    if (prev && (prev[1] - stationKw) * (p - stationKw) < 0) {
      out.push([prev[0] + ((stationKw - prev[1]) * (s - prev[0])) / (p - prev[1]), stationKw]);
    }
    out.push([s, Math.min(p, stationKw)]);
  });
  return out;
}

// ---- the demonstration's view: numbers and chart coordinates only, formatted by the page ----
export const DEMO_MINUTES = [0, 5, 10, 15] as const;
export const CHART = { w: 320, h: 140, maxKw: 110 } as const;
const cx = (soc: number) => (soc / 100) * CHART.w;
const cy = (kw: number) => CHART.h - (kw / CHART.maxKw) * CHART.h;
const path = (pts: readonly (readonly [number, number])[]) => pts.map(([s, p], i) => `${i ? 'L' : 'M'}${cx(s).toFixed(1)} ${cy(p).toFixed(1)}`).join('');

export interface ChargeStep { min: number; pct: number; kwh: number; km: number | null; eur: number | null; x: number; y: number }
export interface ChargeView {
  steps: ChargeStep[];
  /** kWh brought by each five-minute slice after the first row. */
  slices: number[];
  /** True when the last slice brings clearly less than the first: the car has reduced the power. */
  knee: boolean;
  carPath: string;
  deliveredPath: string;
}

/** What each extra slice of time brings, from a level [fromPct] at a station of [stationKw]. */
export function chargeView(p: ChargeProfile, stationKw: number, fromPct: number, kwhPer100: number | null, eurPerKwh: number | null): ChargeView {
  const steps = DEMO_MINUTES.map((min) => {
    const s = chargeFor(p, stationKw, fromPct, min);
    return {
      min, pct: s.pct, kwh: s.kwh, km: kwhPer100 && kwhPer100 > 0 ? (s.kwh / kwhPer100) * 100 : null, eur: eurPerKwh == null ? null : s.kwh * eurPerKwh,
      x: cx(s.pct), y: cy(powerKw(p.curve, s.pct, stationKw)),
    };
  });
  const slices = steps.slice(1).map((s, i) => s.kwh - steps[i]!.kwh);
  return { steps, slices, knee: slices.at(-1)! < 0.9 * slices[0]!, carPath: path(p.curve), deliveredPath: path(deliveredPoints(p.curve, stationKw)) };
}
