import { defineCollection } from 'astro:content';
import { glob } from 'astro/loaders';
import { z } from 'astro/zod';

const legal = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/legal' }),
  schema: z.object({
    title: z.string(),
    description: z.string().optional(),
    updated: z.coerce.string().optional(),
    status: z.enum(['brouillon', 'valide']).default('brouillon'),
  }),
});

export const collections = { legal };
