import type { APIRoute, GetStaticPaths } from 'astro';
import { basemap, basemapNames } from '../../lib/content';

export const getStaticPaths = (() =>
  basemapNames().map((f) => ({ params: { name: f.replace(/\.json$/, '') } }))) satisfies GetStaticPaths;

export const GET: APIRoute = ({ params }) =>
  new Response(JSON.stringify(basemap(`${params['name'] ?? ''}.json`) ?? { type: 'FeatureCollection', features: [] }), {
    headers: { 'Content-Type': 'application/json; charset=utf-8' },
  });
