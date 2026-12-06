import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RechercheService } from '../../../core/services/recherche.service';
import { SiteService } from '../../../core/services/site.service';
import { TermeLexique } from '../../../core/models/recherche.model';
import { messageErreur } from '../../../shared/erreur';

/** Lexique thématique bilingue (§25.3) : terme canonique, variantes (synonymes, traductions, sigles), axe. */
@Component({
  selector: 'app-lexique',
  imports: [FormsModule],
  template: `
    <div class="page-header">
      <div><h1 class="page-title">Lexique thématique</h1>
        <p class="page-subtitle">Chaque entrée relie un terme à ses synonymes, sa traduction et ses sigles : une requête sur l'un retrouve les documents qui emploient les autres.</p></div>
      <label class="btn btn-ghost btn-sm depot"><span class="mi sm">upload</span> Importer un CSV
        <input type="file" accept=".csv,text/csv" (change)="importer($event)" /></label>
    </div>
    @if (message()) { <div class="alert" [class.alert-success]="message()!.ok" [class.alert-error]="!message()!.ok">{{ message()!.t }}</div> }

    <form class="card card-body mb-24 ajout" (ngSubmit)="enregistrer()">
      <div class="form-group"><label for="can">Terme canonique</label><input id="can" name="can" class="form-control" [(ngModel)]="edition.canonique" required /></div>
      <div class="form-group large"><label for="var">Variantes (séparées par |)</label>
        <input id="var" name="var" class="form-control" [(ngModel)]="edition.variantes" placeholder="ex. : segmentation sémantique|semantic segmentation" /></div>
      <div class="form-group"><label for="axe">Axe</label>
        <select id="axe" name="axe" class="form-control" [(ngModel)]="edition.axeId"><option [ngValue]="null">—</option>
          @for (a of axes(); track a.id) { <option [ngValue]="a.id">{{ a.nom }}</option> }</select></div>
      <div class="row" style="align-self:end; gap:6px">
        <button class="btn btn-primary btn-sm" type="submit" [disabled]="!edition.canonique?.trim()">{{ edition.id ? 'Mettre à jour' : 'Ajouter' }}</button>
        @if (edition.id) { <button class="btn btn-ghost btn-sm" type="button" (click)="nouveau()">Annuler</button> }
      </div>
    </form>
    <p class="small muted mb-24">Format CSV d'import : <code>canonique;variante1|variante2;axe</code>. Les changements prennent effet après une réindexation (page Moteur).</p>

    <div class="filters"><input class="form-control search-input" placeholder="Filtrer…" [(ngModel)]="filtre" aria-label="Filtrer le lexique" />
      <span class="small muted">{{ visibles().length }} / {{ termes().length }} termes</span></div>
    <div class="card"><div class="table-wrap"><table class="data-table">
      <thead><tr><th>Terme</th><th>Variantes</th><th>Axe</th><th></th></tr></thead>
      <tbody>
        @for (t of visibles(); track t.id) {
          <tr><td><strong>{{ t.canonique }}</strong></td>
            <td class="small">@for (v of (t.variantes ?? '').split('|'); track $index) { @if (v) { <span class="chip">{{ v }}</span> } }</td>
            <td class="small">{{ nomAxe(t.axeId) }}</td>
            <td class="nowrap"><button class="btn btn-ghost btn-icon btn-sm" (click)="modifier(t)" aria-label="Modifier"><span class="mi sm">edit</span></button>
              <button class="btn btn-ghost btn-icon btn-sm" (click)="supprimer(t)" aria-label="Supprimer"><span class="mi sm">delete</span></button></td></tr>
        }
      </tbody>
    </table></div></div>
  `,
  styles: [`.ajout { display:grid; grid-template-columns:1fr 2fr 1fr auto; gap:12px; } .depot { position:relative; cursor:pointer; }
    .depot input { position:absolute; inset:0; opacity:0; cursor:pointer; } .nowrap { white-space:nowrap; }
    @media (max-width: 900px) { .ajout { grid-template-columns:1fr; } }`],
})
export class LexiqueComponent {
  private svc = inject(RechercheService);
  termes = signal<TermeLexique[]>([]);
  axes = signal<{ id: number; nom: string }[]>([]);
  message = signal<{ t: string; ok: boolean } | null>(null);
  edition: Partial<TermeLexique> = { axeId: null };
  filtre = '';
  private filtreSig = signal('');
  visibles = computed(() => {
    const f = this.filtreSig().toLowerCase();
    return f ? this.termes().filter(t => (t.canonique + ' ' + (t.variantes ?? '')).toLowerCase().includes(f)) : this.termes();
  });

  constructor() {
    inject(SiteService).axes().subscribe(a => this.axes.set(a));
    this.charger();
  }
  ngDoCheck() { if (this.filtre !== this.filtreSig()) this.filtreSig.set(this.filtre); }

  charger() { this.svc.lexique().subscribe(t => this.termes.set(t)); }
  nomAxe(id: number | null) { return id ? this.axes().find(a => a.id === id)?.nom ?? '' : ''; }
  nouveau() { this.edition = { axeId: null }; }
  modifier(t: TermeLexique) { this.edition = { ...t }; window.scrollTo({ top: 0, behavior: 'smooth' }); }
  enregistrer() {
    const t = this.edition;
    (t.id ? this.svc.modifierTerme(t.id, t) : this.svc.ajouterTerme(t)).subscribe({
      next: () => { this.message.set({ t: 'Lexique mis à jour.', ok: true }); this.nouveau(); this.charger(); },
      error: e => this.message.set({ t: messageErreur(e), ok: false }),
    });
  }
  supprimer(t: TermeLexique) {
    if (!confirm(`Supprimer « ${t.canonique} » du lexique ?`)) return;
    this.svc.supprimerTerme(t.id).subscribe({ next: () => this.charger(), error: e => this.message.set({ t: messageErreur(e), ok: false }) });
  }
  importer(ev: Event) {
    const el = ev.target as HTMLInputElement; const f = el.files?.[0]; el.value = '';
    if (!f) return;
    this.svc.importerLexique(f).subscribe({
      next: r => { this.message.set({ t: `${r.ajoutes} ajouté(s), ${r.modifies} modifié(s)${r.erreurs.length ? ' · ' + r.erreurs.join(' ; ') : ''}`, ok: !r.erreurs.length }); this.charger(); },
      error: e => this.message.set({ t: messageErreur(e), ok: false }),
    });
  }
}
