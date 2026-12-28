import type { APIRoute, GetStaticPaths } from 'astro';
import { vehicleVersions } from '../../../lib/content';

// Every version of a make's models, fetched by the catalogue when a line is opened.
export const getStaticPaths = (() => Object.keys(vehicleVersions()).map((make) => ({ params: { make } }))) satisfies GetStaticPaths;

export const GET: APIRoute = ({ params }) =>
  new Response(JSON.stringify(vehicleVersions()[params['make'] ?? ''] ?? {}), { headers: { 'Content-Type': 'application/json; charset=utf-8' } });
