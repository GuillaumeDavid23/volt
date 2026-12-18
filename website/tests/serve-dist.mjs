// Minimal static server for tests, with the same rules as deploy/nginx.conf:
// "/x" -> x.html, "/x/" and "/x.html" -> 301 "/x", unknown, /404 and /500 -> 404.html with status 404.
import { createServer } from 'node:http';
import { readFile, stat } from 'node:fs/promises';
import { extname, join, normalize } from 'node:path';

const TYPES = { '.html': 'text/html; charset=utf-8', '.css': 'text/css', '.js': 'text/javascript', '.json': 'application/json',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.woff2': 'font/woff2', '.xml': 'application/xml', '.txt': 'text/plain; charset=utf-8',
  '.webmanifest': 'application/manifest+json', '.avif': 'image/avif', '.webp': 'image/webp' };

export function serve(root, port = 0) {
  const srv = createServer(async (req, res) => {
    const url = new URL(req.url ?? '/', 'http://x');
    let p = decodeURIComponent(url.pathname);
    if (p.length > 1 && p.endsWith('/') && !p.includes('\\')) { res.writeHead(301, { Location: p.slice(0, -1) + url.search }); res.end(); return; }
    if (p.endsWith('.html') && p !== '/404.html' && p !== '/500.html') {
      res.writeHead(301, { Location: (p === '/index.html' ? '/' : p.slice(0, -5)) + url.search }); res.end(); return;
    }
    const hidden = ['/404', '/500', '/404.html', '/500.html'].includes(p);
    const tryFiles = hidden ? [] : p === '/' ? ['/index.html'] : [p, `${p}.html`];
    for (const t of tryFiles) {
      const f = normalize(join(root, t));
      if (!f.startsWith(normalize(root))) break;
      try {
        if ((await stat(f)).isFile()) {
          res.writeHead(200, { 'Content-Type': TYPES[extname(f)] ?? 'application/octet-stream' });
          res.end(await readFile(f));
          return;
        }
      } catch { /* next */ }
    }
    res.writeHead(404, { 'Content-Type': TYPES['.html'] });
    res.end(await readFile(join(root, '404.html')).catch(() => 'Not found'));
  });
  return new Promise((resolve) => srv.listen(port, '127.0.0.1', () => resolve(srv)));
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const srv = await serve(new URL('../dist', import.meta.url).pathname, Number(process.env.PORT ?? 4322));
  console.log(`dist served on http://127.0.0.1:${srv.address().port}`);
}
