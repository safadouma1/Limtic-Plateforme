import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-accueil',
  imports: [RouterLink],
  template: `
    <div class="page-head">
      <div>
        <h1 class="page-title">Contenu de la page d'accueil</h1>
        <p class="page-subtitle">Modérateur · gérer le contenu affiché publiquement</p>
      </div>
      <a routerLink="/" class="btn btn-ghost" target="_blank"><span class="mi sm">open_in_new</span> Voir l'accueil</a>
    </div>
    <div class="alert alert-info"><span class="mi sm">info</span>
      La page d'accueil affiche automatiquement les dernières publications, les domaines et les statistiques réelles de la plateforme.
    </div>
    <div class="grid-2">
      <a routerLink="/evenements" target="_blank" class="card card-link card-body">
        <div class="stat-icon si-blue"><span class="mi">campaign</span></div>
        <div class="card-title">Événements & actualités</div>
        <p class="small muted mt-8">Agenda public, saisi par l'administration.</p>
      </a>
      <a routerLink="/projets" target="_blank" class="card card-link card-body">
        <div class="stat-icon si-purple"><span class="mi">rocket_launch</span></div>
        <div class="card-title">Projets de recherche</div>
        <p class="small muted mt-8">Page publique des projets du laboratoire.</p>
      </a>
    </div>
  `,
})
export class AccueilComponent {}
