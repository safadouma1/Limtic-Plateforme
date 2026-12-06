import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { SiteService } from '../../core/services/site.service';
import { ProjetPublic, TYPES_PROJET } from '../../core/models/site.model';
import { SeoService } from '../../shared/seo.service';
import { messageErreur } from '../../shared/erreur';

/** Projets de recherche du laboratoire (saisis dans le back-office, Partie 1 §3). */
@Component({
  selector: 'app-site-projets',
  imports: [RouterLink, DatePipe],
  template: `
    <div class="site-hero-mini"><div class="site-wrap">
      <h1>Projets de recherche</h1>
      <p>Projets nationaux et internationaux, contrats et conventions auxquels participent les chercheurs du laboratoire.</p>
    </div></div>
    <div class="site-wrap site-page">
      <div class="filtres" role="tablist" aria-label="Filtrer par état">
        @for (e of etats; track e) {
          <button class="btn btn-sm" [class.btn-primary]="filtre() === e" [class.btn-ghost]="filtre() !== e" (click)="filtre.set(e)" role="tab" [attr.aria-selected]="filtre() === e">{{ e }}</button>
        }
      </div>
      <div class="grille">
        @for (p of visibles(); track p.id) {
          <a class="card card-body card-link projet" [routerLink]="['/projets', p.id]">
            <div class="haut">
              @if (p.acronyme) { <span class="acro">{{ p.acronyme }}</span> }
              <span class="chip" [class.chip-green]="p.etat === 'En cours'">{{ p.etat }}</span>
            </div>
            <h2>{{ p.intitule }}</h2>
            @if (p.description) { <p class="muted small desc">{{ p.description }}</p> }
            <div class="chips">
              <span class="chip chip-blue">{{ types[p.type] }}</span>
              @if (p.axeNom) { <span class="chip">{{ p.axeNom }}</span> }
            </div>
            <div class="small muted pied">
              @if (p.financeur) { <span><span class="mi sm">account_balance</span> {{ p.financeur }}</span> }
              <span><span class="mi sm">event</span> {{ p.dateDebut | date:'MMM y' }} – {{ p.dateFin ? (p.dateFin | date:'MMM y') : '…' }}</span>
            </div>
          </a>
        } @empty { @if (!charge()) { <p class="muted">Aucun projet à afficher.</p> } }
      </div>
    </div>
  `,
  styles: [`
    .filtres { display:flex; gap:6px; margin-bottom:18px; flex-wrap:wrap; }
    .grille { display:grid; grid-template-columns:repeat(auto-fill, minmax(320px, 1fr)); gap:16px; }
    .projet { display:flex; flex-direction:column; gap:8px; }
    .haut { display:flex; justify-content:space-between; align-items:center; }
    .acro { font-family:var(--font-display); font-weight:700; font-size:20px; color:var(--brand-green-strong, #4ea72e); letter-spacing:.02em; }
    .projet h2 { font-size:16px; line-height:1.35; }
    .desc { display:-webkit-box; -webkit-line-clamp:3; -webkit-box-orient:vertical; overflow:hidden; }
    .pied { display:flex; flex-direction:column; gap:3px; margin-top:auto; }
  `],
})
export class SiteProjetsComponent {
  types = TYPES_PROJET;
  etats = ['Tous', 'En cours', 'Terminé', 'À venir'];
  filtre = signal('Tous');
  projets = signal<ProjetPublic[]>([]);
  charge = signal(true);
  visibles = computed(() => this.filtre() === 'Tous' ? this.projets() : this.projets().filter(p => p.etat === this.filtre()));
  constructor() {
    inject(SeoService).definir('Projets de recherche', 'Projets de recherche nationaux et internationaux du laboratoire LIMTIC.');
    inject(SiteService).projets().subscribe({ next: p => { this.projets.set(p); this.charge.set(false); }, error: () => this.charge.set(false) });
  }
}

@Component({
  selector: 'app-site-projet',
  imports: [RouterLink, DatePipe],
  template: `
    @if (p(); as p) {
      <div class="site-hero-mini"><div class="site-wrap">
        <div class="crumbs"><a routerLink="/projets">Projets</a> › <span>{{ p.acronyme || p.intitule }}</span></div>
        @if (p.acronyme) { <div class="acro">{{ p.acronyme }}</div> }
        <h1>{{ p.intitule }}</h1>
        <div class="chips"><span class="chip chip-blue">{{ types[p.type] }}</span><span class="chip" [class.chip-green]="p.etat === 'En cours'">{{ p.etat }}</span>
          @if (p.axeNom) { <a class="chip" [routerLink]="['/axes', p.axeId]">{{ p.axeNom }}</a> }</div>
      </div></div>
      <div class="site-wrap site-page grid2">
        <div>
          @if (p.description) { <h2 class="h2">Présentation</h2><p class="texte">{{ p.description }}</p> }
          @if (p.publicationsAxe.length) {
            <h2 class="h2" style="margin-top:28px">Publications récentes de l'axe</h2>
            <div class="card card-body">
              @for (x of p.publicationsAxe; track x.id) {
                <div class="pub-item"><div class="pi-title"><a [routerLink]="['/publications', x.id]">{{ x.titre }}</a></div>
                  <div class="pi-venue">{{ x.venue }} · {{ x.annee }}</div></div>
              }
            </div>
          }
        </div>
        <aside class="card card-body infos">
          <dl>
            @if (p.financeur) { <dt>Financement</dt><dd>{{ p.financeur }}</dd> }
            <dt>Période</dt><dd>{{ p.dateDebut | date:'d MMMM y' }} – {{ p.dateFin ? (p.dateFin | date:'d MMMM y') : 'en cours' }}</dd>
            <dt>Coordination</dt>
            <dd>@if (p.coordinateur) { <a [routerLink]="['/chercheurs', p.coordinateur.id]">{{ p.coordinateur.prenom }} {{ p.coordinateur.nom }}</a> }
                @else { {{ p.coordinateurExterne || '—' }} }</dd>
            @if (p.membres.length) {
              <dt>Membres du LIMTIC</dt>
              <dd>@for (m of p.membres; track m.id; let last = $last) { <a [routerLink]="['/chercheurs', m.id]">{{ m.prenom }} {{ m.nom }}</a>@if (!last) {, } }</dd>
            }
            @if (p.partenaires) { <dt>Partenaires</dt><dd>{{ p.partenaires }}</dd> }
          </dl>
          @if (p.siteUrl) { <a class="btn btn-ghost btn-sm" [href]="p.siteUrl" target="_blank" rel="noopener"><span class="mi sm">open_in_new</span> Site du projet</a> }
          <a class="btn btn-ghost btn-sm" routerLink="/recherche" [queryParams]="{ q: p.acronyme || p.intitule }"><span class="mi sm">search</span> Documents liés</a>
        </aside>
      </div>
    } @else if (erreur()) {
      <div class="site-wrap site-page"><div class="alert alert-error">{{ erreur() }}</div><a routerLink="/projets">← Tous les projets</a></div>
    }
  `,
  styles: [`
    .acro { font-family:var(--font-display); font-weight:700; font-size:22px; color:var(--brand-green-strong, #4ea72e); }
    .grid2 { display:grid; grid-template-columns:1fr 320px; gap:28px; align-items:start; }
    .texte { line-height:1.7; white-space:pre-line; }
    .infos { display:flex; flex-direction:column; gap:10px; }
    dl { display:grid; gap:4px; } dt { font-size:12px; text-transform:uppercase; letter-spacing:.04em; color:var(--muted); margin-top:8px; } dd { margin:0; }
    @media (max-width: 900px) { .grid2 { grid-template-columns:1fr; } }
  `],
})
export class SiteProjetComponent {
  private svc = inject(SiteService);
  private seo = inject(SeoService);
  id = input.required<string>();
  types = TYPES_PROJET;
  p = signal<ProjetPublic | null>(null);
  erreur = signal('');
  constructor() {
    effect(() => {
      const id = +this.id();
      untracked(() => this.svc.projet(id).subscribe({
        next: p => { this.p.set(p); this.seo.definir(p.acronyme ? `${p.acronyme} — ${p.intitule}` : p.intitule, p.description); },
        error: e => this.erreur.set(messageErreur(e, 'Projet introuvable.')),
      }));
    });
  }
}
