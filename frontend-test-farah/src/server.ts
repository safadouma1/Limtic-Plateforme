import {
  AngularNodeAppEngine,
  createNodeRequestHandler,
  isMainModule,
  writeResponseToNodeResponse,
} from '@angular/ssr/node';
import express from 'express';
import { join } from 'node:path';
import { request as httpRequest } from 'node:http';

const browserDistFolder = join(import.meta.dirname, '../browser');

const app = express();
const angularApp = new AngularNodeAppEngine();

/**
 * Example Express Rest API endpoints can be defined here.
 * Uncomment and define endpoints as necessary.
 *
 * Example:
 * ```ts
 * app.get('/api/{*splat}', (req, res) => {
 *   // Handle API request
 * });
 * ```
 */

/**
 * Relais de l'API : en hébergement, le navigateur appelle /api/… sur le même domaine que le site,
 * et ce serveur transmet la requête au backend Spring Boot (API_INTERNE, par défaut http://localhost:8080).
 * Un reverse proxy (nginx, Apache) peut le faire à la place : voir README.
 */
const apiInterne = new URL(process.env['API_INTERNE'] ?? 'http://localhost:8080');
app.use('/api', (req, res) => {
  const amont = httpRequest({
    hostname: apiInterne.hostname, port: apiInterne.port || 80, method: req.method,
    path: '/api' + req.url, headers: { ...req.headers, host: apiInterne.host },
  }, r => { res.writeHead(r.statusCode ?? 502, r.headers); r.pipe(res); });
  amont.on('error', () => { if (!res.headersSent) res.status(502).json({ message: 'API indisponible' }); });
  req.pipe(amont);
});

/**
 * Serve static files from /browser
 */
app.use(
  express.static(browserDistFolder, {
    maxAge: '1y',
    index: false,
    redirect: false,
  }),
);

/**
 * Handle all other requests by rendering the Angular application.
 */
app.use((req, res, next) => {
  angularApp
    .handle(req)
    .then((response) =>
      response ? writeResponseToNodeResponse(response, res) : next(),
    )
    .catch(next);
});

/**
 * Start the server if this module is the main entry point, or it is ran via PM2.
 * The server listens on the port defined by the `PORT` environment variable, or defaults to 4000.
 */
if (isMainModule(import.meta.url) || process.env['pm_id']) {
  const port = process.env['PORT'] || 4000;
  app.listen(port, (error) => {
    if (error) {
      throw error;
    }

    console.log(`Node Express server listening on http://localhost:${port}`);
  });
}

/**
 * Request handler used by the Angular CLI (for dev-server and during build) or Firebase Cloud Functions.
 */
export const reqHandler = createNodeRequestHandler(app);
