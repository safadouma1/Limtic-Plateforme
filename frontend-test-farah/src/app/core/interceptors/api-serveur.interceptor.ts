import { PLATFORM_ID, inject } from '@angular/core';
import { isPlatformServer } from '@angular/common';
import { HttpInterceptorFn } from '@angular/common/http';

/**
 * Rendu côté serveur (SSR) : une URL relative (/api/…) n'a pas d'origine sur le serveur Node.
 * On la préfixe par l'adresse interne du backend (variable d'environnement API_INTERNE, par défaut http://localhost:8080).
 * Dans le navigateur, l'URL reste relative : front et API partagent le même nom de domaine une fois hébergés.
 */
export const apiServeurInterceptor: HttpInterceptorFn = (req, next) => {
  if (!req.url.startsWith('/') || !isPlatformServer(inject(PLATFORM_ID))) return next(req);
  const env = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env ?? {};
  const base = env['API_INTERNE'] ?? 'http://localhost:8080';
  return next(req.clone({ url: base.replace(/\/$/, '') + req.url }));
};
