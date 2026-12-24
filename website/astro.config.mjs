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
      // Legal drafts are public pages (Google Play needs them), the error pages are not.
      filter: (page) => !/\/(404|500|l|inscription-mises-a-jour|invitation|testeurs-confidentialite)$/.test(page),
      i18n: { defaultLocale: 'fr', locales: { fr: 'fr-FR' } },
    }),
  ],
  prefetch: false,
  devToolbar: { enabled: false },
});
