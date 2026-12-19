import type { APIRoute } from 'astro';
import { demo } from '../../lib/content';

// The demonstrator's data, fetched by the browser only when the section approaches.
export const GET: APIRoute = () => {
  const d = demo();
  return new Response(JSON.stringify(d ?? { schema: 1, missing: true }), { headers: { 'Content-Type': 'application/json; charset=utf-8' } });
};
