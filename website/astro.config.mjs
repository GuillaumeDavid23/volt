// @ts-check
import { defineConfig } from 'astro/config';
import sitemap from '@astrojs/sitemap';

// Pages are emitted as /route.html and linked without a trailing slash ("/fonctionnalites").
// The static server must try "{path}.html" (see deploy/nginx.conf and README).
export default defineConfig({
  site: 'https://volt.hexoria.fr',
  trailingSlash: 'never',
  build: { format: 'file', inlineStylesheets: 'auto', assets: '_assets' },
  compressHTML: true,
  i18n: {
    defaultLocale: 'fr',
    locales: ['fr', 'en'],
    routing: { prefixDefaultLocale: false },
  },
  integrations: [
    sitemap({
      // Out of the sitemap: error pages, noindex pages, and the pages reached by a personal link or an invitation.
      filter: (page) => !/\/(404|500|l|inscription-mises-a-jour|invitation|testeurs|testeurs-confidentialite|apercu-[^/]*)\/?$/.test(page),
      i18n: { defaultLocale: 'fr', locales: { fr: 'fr-FR' } },
    }),
  ],
  prefetch: false,
  devToolbar: { enabled: false },
});
