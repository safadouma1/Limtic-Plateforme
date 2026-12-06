import { Routes } from '@angular/router';
import { roleGuard } from '../../core/guards/role.guard';

const admin = { canActivate: [roleGuard], data: { roles: ['ADMIN'] } };

/** Back-office du fonds documentaire et du moteur de recherche (Partie 3). */
export const documentsRoutes: Routes = [
  { path: '', title: 'Fonds documentaire · LIMTIC', loadComponent: () => import('./pages/documents-liste.component').then(c => c.DocumentsListeComponent) },
  { path: 'document/:id', title: 'Vérification du document · LIMTIC', loadComponent: () => import('./pages/document-verification.component').then(c => c.DocumentVerificationComponent) },
  { path: 'lexique', title: 'Lexique thématique · LIMTIC', ...admin, loadComponent: () => import('./pages/lexique.component').then(c => c.LexiqueComponent) },
  { path: 'moteur', title: 'Moteur de recherche · LIMTIC', ...admin, loadComponent: () => import('./pages/moteur.component').then(c => c.MoteurComponent) },
];
