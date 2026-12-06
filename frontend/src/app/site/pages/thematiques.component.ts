import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { RechercheService } from '../../core/services/recherche.service';
import { DocResume, Thematiques, Theme, TYPES_DOCUMENT } from '../../core/models/recherche.model';
import { SeoService } from '../../shared/seo.service';
import { messageErreur } from '../../shared/erreur';

/** Exploration du fonds par axe et par thème (§27.3), plus la recherche « par l'exemple » (coller un paragraphe). */
@Component({
  selector: 'app-site-thematiques',
  imports: [RouterLink, FormsModule],
  template: `
    <div class="site-hero-mini"><div class="site-wrap">
      <h1>Explorer par thématique</h1>
      <p>Les {{ t()?.totalDocuments ?? '…' }} documents du fonds regroupés par axe de recherche et par thème du lexique du laboratoire.</p>
    </div></div>
    <div class="site-wrap site-page">
      @if (t(); as t) {
        <h2 class="h2">Axes de recherche</h2>
        <div class="grille mb-24">
          @for (a of t.axes; track a.id) {
            <div class="card card-body theme">
              <div class="row" style="justify-content:space-between"><h3>{{ a.nom }}</h3><span class="chip chip-green">{{ a.nombre }} doc.</span></div>
              <div class="chips">@for (k of a.motsCles.slice(0, 8); track k) { <a class="chip" [routerLink]="['/recherche']" [queryParams]="{ q: k }">{{ k }}</a> }</div>
              <ul>@for (r of a.recents; track r.id) { <li><a [routerLink]="['/documents', r.id]">{{ r.titre }}</a> <span class="muted small">· {{ r.annee }}</span></li> }</ul>
              <a class="btn btn-ghost btn-sm" [routerLink]="['/recherche']" [queryParams]="{ axe: a.id }">Tous les documents de l'axe →</a>
            </div>
          }
        </div>
        <h2 class="h2">Thèmes</h2>
        <div class="nuage mb-24">
          @for (th of t.themes; track th.id) {
            <a class="mot" [style.font-size.px]="taille(th)" [routerLink]="['/recherche']" [queryParams]="{ q: th.requete || th.nom }"
               [attr.aria-label]="th.nom + ', ' + th.nombre + ' documents'">{{ th.nom }}<sup>{{ th.nombre }}</sup></a>
          }
        </div>
      } @else if (erreur()) { <div class="alert alert-error">{{ erreur() }}</div> }

      <h2 class="h2">Recherche par l'exemple</h2>
      <div class="card card-body">
        <p class="small muted">Collez un paragraphe (un résumé, un extrait d'article) : le moteur retrouve les documents du laboratoire les plus proches par le sens.</p>
        <textarea class="form-control" rows="5" [(ngModel)]="exemple" maxlength="5000" aria-label="Texte d'exemple"></textarea>
        <div class="row" style="margin-top:8px"><button class="btn btn-primary btn-sm" [disabled]="exemple.trim().length < 30" (click)="chercher()">
          <span class="mi sm">psychology</span> Trouver des documents proches</button>
          @if (exemple.trim().length < 30) { <span class="small muted">30 caractères minimum</span> }</div>
        @if (proches().length) {
          <ol class="proches">
            @for (p of proches(); track p.document.id) {
              <li><a [routerLink]="['/documents', p.document.id]">{{ p.document.titre }}</a>
                <span class="muted small"> · {{ types[p.document.type] }} · similarité {{ (p.similarite * 100).toFixed(0) }} %</span></li>
            }
          </ol>
        }
      </div>
    </div>
  `,
  styles: [`
    .grille { display:grid; grid-template-columns:repeat(auto-fill, minmax(340px, 1fr)); gap:16px; }
    .theme { display:flex; flex-direction:column; gap:10px; } .theme h3 { font-size:16px; }
    .theme ul { padding-left:18px; font-size:13.5px; display:grid; gap:4px; }
    .nuage { display:flex; flex-wrap:wrap; gap:8px 16px; align-items:baseline; }
    .mot { color:var(--accent-strong); line-height:1.3; } .mot:hover { text-decoration:underline; }
    .mot sup { font-size:10px; color:var(--muted); margin-left:2px; }
    .proches { margin-top:14px; padding-left:20px; display:grid; gap:6px; }
  `],
})
export class SiteThematiquesComponent {
  private svc = inject(RechercheService);
  types: Record<string, string | undefined> = TYPES_DOCUMENT;
  t = signal<Thematiques | null>(null);
  erreur = signal('');
  exemple = '';
  proches = signal<{ document: DocResume; similarite: number }[]>([]);
  private max = 1;
  constructor() {
    inject(SeoService).definir('Explorer par thématique', 'Les travaux du laboratoire LIMTIC regroupés par axe et par thème.');
    this.svc.thematiques().subscribe({
      next: t => { this.max = Math.max(1, ...t.themes.map(x => x.nombre)); this.t.set(t); },
      error: e => this.erreur.set(messageErreur(e)),
    });
  }
  taille(th: Theme) { return Math.round(13 + 13 * Math.sqrt(th.nombre / this.max)); }
  chercher() { this.svc.exemple(this.exemple.trim()).subscribe({ next: r => this.proches.set(r), error: e => this.erreur.set(messageErreur(e)) }); }
}
