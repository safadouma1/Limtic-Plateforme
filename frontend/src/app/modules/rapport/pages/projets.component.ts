import { Component, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { RapportService } from '../../../core/services/rapport.service';
import { AuthService } from '../../../core/services/auth.service';
import { Fiche, Referentiels } from '../../../core/models/rapport.model';
import { messageErreur } from '../../../shared/erreur';

type Etat = 'En cours' | 'Terminé' | 'À venir';

/** Projets de recherche (maquette « Projets de recherche ») : onglets par état, recherche, actions. Saisie via le formulaire F17. */
@Component({
  selector: 'app-projets-bo',
  imports: [RouterLink, FormsModule, DatePipe],
  template: `
    <div class="page-head">
      <div><h1 class="page-title">Projets de recherche</h1>
        <p class="page-subtitle">Saisis une seule fois : ils alimentent le site public et le rapport d'activité (F17).</p></div>
      @if (auth.estAdmin() || auth.hasRole(['CHERCHEUR'])) {
        <a class="btn btn-primary" routerLink="/rapport/saisie/projets" [queryParams]="{ nouveau: 1 }"><span class="mi sm">add</span> Nouveau projet</a>
      }
    </div>
    @if (erreur()) { <div class="alert alert-error">{{ erreur() }}</div> }

    <div class="barre-outils">
      <div class="onglets" role="tablist">
        @for (o of onglets; track o) {
          <button role="tab" [class.on]="onglet() === o" [attr.aria-selected]="onglet() === o" (click)="onglet.set(o)">
            {{ o }} <span class="nb">{{ compte(o) }}</span></button>
        }
      </div>
      <div class="search-mini"><span class="mi sm">search</span><input type="search" placeholder="Rechercher un projet…" [(ngModel)]="q" (ngModelChange)="qs.set($event)" aria-label="Rechercher un projet" /></div>
    </div>

    <div class="card liste">
      <div class="table-wrap"><table class="data-table">
        <thead><tr><th>Projet</th><th>Coordination</th><th>Période</th><th>Type</th><th>Statut</th><th class="r">Actions</th></tr></thead>
        <tbody class="stagger">
          @for (p of visibles(); track p.id) {
            <tr>
              <td><div class="titre">@if (p['acronyme']) { <span class="acro">{{ p['acronyme'] }}</span> }{{ p['intitule'] }}</div>
                @if (p['financeur']) { <div class="small muted">{{ p['financeur'] }}</div> }</td>
              <td class="small">{{ coordination(p) }}</td>
              <td class="small nowrap">{{ p['dateDebut'] | date:'y' }} – {{ p['dateFin'] ? (p['dateFin'] | date:'y') : '…' }}</td>
              <td><span class="chip">{{ types[p['type']] ?? p['type'] }}</span></td>
              <td><span class="chip" [class.chip-green]="etat(p) === 'En cours'" [class.chip-blue]="etat(p) === 'À venir'">{{ etat(p) }}</span></td>
              <td class="r nowrap">
                <a class="act" [routerLink]="['/projets', p.id]" target="_blank" title="Voir la page publique" aria-label="Voir"><span class="mi sm">visibility</span></a>
                <a class="act" routerLink="/rapport/saisie/projets" [queryParams]="{ edit: p.id }" title="Modifier" aria-label="Modifier"><span class="mi sm">edit</span></a>
                @if (auth.estAdmin()) { <button class="act danger" (click)="supprimer(p)" title="Supprimer" aria-label="Supprimer"><span class="mi sm">delete</span></button> }
              </td>
            </tr>
          } @empty { <tr><td colspan="6" class="muted vide">{{ charge() ? 'Chargement…' : 'Aucun projet.' }}</td></tr> }
        </tbody>
      </table></div>

      <!-- Cartes (mobile) -->
      <div class="cartes stagger">
        @for (p of visibles(); track p.id) {
          <a class="carte" routerLink="/rapport/saisie/projets" [queryParams]="{ edit: p.id }">
            <div class="vignette"><span class="mi">rocket_launch</span></div>
            <div class="corps">
              <span class="chip" [class.chip-green]="etat(p) === 'En cours'" [class.chip-blue]="etat(p) === 'À venir'">{{ etat(p) }}</span>
              <strong>@if (p['acronyme']) { {{ p['acronyme'] }} · }{{ p['intitule'] }}</strong>
              <span class="small muted">{{ coordination(p) }} · {{ p['dateDebut'] | date:'y' }}</span>
              <span class="voir">Voir plus <span class="mi sm">arrow_forward</span></span>
            </div>
          </a>
        }
      </div>
    </div>
  `,
  styles: [`
    .chip { white-space:nowrap; }
    .barre-outils { display:flex; justify-content:space-between; align-items:center; gap:12px; flex-wrap:wrap; margin-bottom:14px; }
    .onglets { display:flex; gap:4px; border-bottom:1px solid var(--border); }
    .onglets button { background:none; border:0; padding:10px 14px; cursor:pointer; color:var(--muted); font-weight:600; font-size:13px; position:relative; }
    .onglets button::after { content:''; position:absolute; left:10px; right:10px; bottom:-1px; height:2px; background:var(--accent); transform:scaleX(0); transition:transform .3s var(--ease-out); }
    .onglets button.on { color:var(--accent-strong); } .onglets button.on::after { transform:scaleX(1); }
    .nb { font-size:11px; background:var(--surface3); border-radius:10px; padding:1px 7px; margin-left:4px; }
    .search-mini { display:flex; align-items:center; gap:6px; background:#fff; border:1px solid var(--border); border-radius:999px; padding:6px 12px; min-width:240px; }
    .search-mini input { border:0; outline:0; flex:1; font-size:13px; background:transparent; }
    .titre { font-weight:600; } .acro { color:var(--accent-strong); margin-right:6px; font-weight:800; }
    .r { text-align:right; } .nowrap { white-space:nowrap; } .vide { text-align:center; padding:30px; }
    .act { display:inline-flex; width:32px; height:32px; align-items:center; justify-content:center; border-radius:8px; border:0; background:none; cursor:pointer; color:var(--text-soft); transition:background .15s, color .15s; }
    .act:hover { background:var(--highlight); color:var(--accent-strong); } .act.danger:hover { background:rgba(198,60,60,.1); color:var(--red); }
    .cartes { display:none; }
    @media (max-width: 760px) {
      .table-wrap { display:none; } .liste { background:none; border:0; box-shadow:none; }
      .cartes { display:grid; gap:12px; }
      .carte { display:flex; gap:12px; background:#fff; border:1px solid var(--border); border-radius:16px; padding:12px; box-shadow:var(--shadow); }
      .vignette { width:76px; min-height:76px; border-radius:12px; flex:none; display:flex; align-items:center; justify-content:center; color:#fff;
        background:radial-gradient(circle at 30% 30%, #3f9b2c, #0f2b2e); }
      .vignette .mi { font-size:30px; }
      .corps { display:flex; flex-direction:column; gap:4px; align-items:flex-start; min-width:0; }
      .voir { color:var(--accent-strong); font-weight:600; font-size:13px; display:inline-flex; align-items:center; gap:2px; }
      .search-mini { min-width:0; flex:1; }
    }
  `],
})
export class ProjetsBoComponent {
  private svc = inject(RapportService);
  auth = inject(AuthService);
  onglets: ('Tous' | Etat)[] = ['Tous', 'En cours', 'Terminé', 'À venir'];
  types: Record<string, string | undefined> = { NATIONAL: 'National', INTERNATIONAL: 'International', CONTRAT: 'Contrat' };
  onglet = signal<'Tous' | Etat>('Tous');
  projets = signal<Fiche[]>([]);
  ref = signal<Referentiels | null>(null);
  charge = signal(true);
  erreur = signal('');
  q = ''; qs = signal('');
  visibles = computed(() => {
    const q = this.qs().toLowerCase();
    return this.projets().filter(p => (this.onglet() === 'Tous' || this.etat(p) === this.onglet())
      && (!q || `${p['intitule']} ${p['acronyme'] ?? ''} ${p['financeur'] ?? ''}`.toLowerCase().includes(q)));
  });

  constructor() {
    this.svc.referentiels().subscribe({ next: r => this.ref.set(r), error: () => {} });
    this.charger();
  }
  charger() {
    this.svc.lister('projets').subscribe({
      next: l => { this.projets.set(l); this.charge.set(false); },
      error: e => { this.charge.set(false); this.erreur.set(messageErreur(e)); },
    });
  }
  etat(p: Fiche): Etat {
    const auj = new Date().toISOString().slice(0, 10);
    if (p['dateDebut'] && p['dateDebut'] > auj) return 'À venir';
    if (p['dateFin'] && p['dateFin'] < auj) return 'Terminé';
    return 'En cours';
  }
  compte(o: string) { return o === 'Tous' ? this.projets().length : this.projets().filter(p => this.etat(p) === o).length; }
  coordination(p: Fiche) {
    const m = this.ref()?.membres.find(x => x.id === p['coordinateurId']);
    return m ? `${m.prenom ?? ''} ${m.nom}`.trim() : (p['coordinateurExterne'] ?? '—');
  }
  supprimer(p: Fiche) {
    if (!confirm(`Supprimer le projet « ${p['intitule']} » ?`)) return;
    this.svc.supprimer('projets', p.id).subscribe({ next: () => this.charger(), error: e => this.erreur.set(messageErreur(e)) });
  }
}
