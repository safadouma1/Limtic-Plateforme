export const environment = {
  production: true,
  // En production, le front et l'API sont servis sous le même nom de domaine : le serveur Node (src/server.ts)
  // relaie /api vers Spring Boot (variable API_INTERNE), ou un reverse proxy (nginx) le fait. Aucun nom d'hôte codé en dur.
  apiUrl: '/api',
};
