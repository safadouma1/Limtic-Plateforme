import { Routes } from '@angular/router';

export const moderateurRoutes: Routes = [
  { path: '', redirectTo: 'contenu', pathMatch: 'full' },
  { path: 'contenu', title: "Contenu de l'accueil · LIMTIC",
    loadComponent: () => import('./pages/accueil/accueil.component').then(c => c.AccueilComponent) },
];
