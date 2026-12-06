import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { HttpEventType } from '@angular/common/http';
import { RechercheService } from '../../../core/services/recherche.service';
import { AuthService } from '../../../core/services/auth.service';
import { LigneDocument, STATUTS_DOCUMENT, StatutDocument, TYPES_DOCUMENT, VISIBILITES, Visibilite } from '../../../core/models/recherche.model';
import { messageErreur } from '../../../shared/erreur';

/** Liste du fonds documentaire, dépôt par glisser-déposer avec progression, actions par lot, export (§26.1, §26.5). */
@Component({
  selector: 'app-documents-liste',
  imports: [FormsModule, RouterLink, DatePipe],
  template: `
    <div class="page-header">
      <div><h1 class="page-title">Fonds documentaire</h1>
        <p class="page-subtitle">Articles, thèses et mémoires déposés en PDF ou DOCX, analysés puis indexés par le moteur de recherche local.</p></div>
      <div class="row">
        @if (auth.estAdmin()) {
          <a routerLink="/fonds/lexique" class="btn btn-ghost btn-sm"><span class="mi sm">menu_book</span> Lexique</a>
          <a routerLink="/fonds/moteur" class="btn btn-ghost btn-sm"><span class="mi sm">tune</span> Moteur</a>
        }
        <button class="btn btn-ghost btn-sm" (click)="exporter()"><span class="mi sm">download</span> Export CSV</button>
      </div>
    </div>

    <div class="card card-body mb-24">
      <div class="zone" [class.survol]="survol()" (dragover)="$event.preventDefault(); survol.set(true)" (dragleave)="survol.set(false)"
           (drop)="deposerEv($event)" role="region" aria-label="Zone de dépôt de fichiers">
        <span class="mi xl" aria-hidden="true">cloud_upload</span>
        <p><strong>Glissez-déposez vos fichiers ici</strong> ou
          <label class="lien">parcourez<input type="file" multiple accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" (change)="choisir($event)" /></label></p>
        <p class="small muted">PDF ou DOCX (sans macros), 20 fichiers au plus par envoi. Les doublons exacts sont refusés.</p>
        <div class="row" style="gap:8px; justify-content:center">
          <label class="small">Type <select class="form-control form-sm" [(ngModel)]="typeDepot">
            <option value="">Détection automatique</option>
            @for (t of typesListe; track t[0]) { <option [value]="t[0]">{{ t[1] }}</option> }
          </select></label>
        </div>
      </div>
      @if (progression() !== null) {
        <div class="barre" role="progressbar" [attr.aria-valuenow]="progression()" aria-valuemin="0" aria-valuemax="100"><div [style.width.%]="progression()"></div></div>
        <p class="small muted">Envoi : {{ progression() }} %</p>
      }
      @for (m of messages(); track $index) { <div class="alert small" [class.alert-success]="m.ok" [class.alert-error]="!m.ok" style="margin-top:8px">{{ m.t }}</div> }
    </div>

    <div class="filters">
      <input class="form-control search-input" placeholder="Titre, auteur, nom de fichier…" [(ngModel)]="q" (keyup.enter)="charger()" aria-label="Filtrer" />
      <select class="form-control" [(ngModel)]="statut" (ngModelChange)="charger()" aria-label="Statut">
        <option value="">Tous les statuts</option>
        @for (s of statutsListe; track s[0]) { <option [value]="s[0]">{{ s[1] }}</option> }
      </select>
      <select class="form-control" [(ngModel)]="type" (ngModelChange)="charger()" aria-label="Type">
        <option value="">Tous les types</option>
        @for (t of typesListe; track t[0]) { <option [value]="t[0]">{{ t[1] }}</option> }
      </select>
      <button class="btn btn-ghost btn-sm" (click)="charger()"><span class="mi sm">refresh</span> Actualiser</button>
    </div>

    @if (selection().size) {
      <div class="card card-body lot">
        <strong>{{ selection().size }} sélectionné(s)</strong>
        <button class="btn btn-primary btn-sm" (click)="lot('PUBLIER')"><span class="mi sm">publish</span> Publier</button>
        <button class="btn btn-ghost btn-sm" (click)="lot('RETIRER')"><span class="mi sm">unpublished</span> Retirer</button>
        <button class="btn btn-ghost btn-sm" (click)="lot('RETRAITER')"><span class="mi sm">autorenew</span> Retraiter</button>
        <select class="form-control form-sm" [(ngModel)]="visLot" aria-label="Visibilité à appliquer">
          @for (v of visListe; track v[0]) { <option [value]="v[0]">{{ v[1] }}</option> }
        </select>
        <button class="btn btn-ghost btn-sm" (click)="lot('VISIBILITE')">Appliquer la visibilité</button>
        <button class="btn btn-ghost btn-sm" (click)="vider()">Annuler</button>
      </div>
    }

    <div class="card"><div class="table-wrap"><table class="data-table">
      <thead><tr>
        <th><input type="checkbox" [checked]="toutCoche()" (change)="toutCocher()" aria-label="Tout sélectionner" /></th>
        <th>Document</th><th>Type</th><th>Statut</th><th>Visibilité</th><th>Qualité</th><th>Déposé</th>
      </tr></thead>
      <tbody>
        @for (d of lignes(); track d.id) {
          <tr>
            <td><input type="checkbox" [checked]="selection().has(d.id)" (change)="cocher(d.id)" [attr.aria-label]="'Sélectionner ' + d.titre" /></td>
            <td class="titre"><a [routerLink]="['/fonds/document', d.id]">{{ d.titre }}</a>
              <div class="small muted">{{ d.auteurs }}@if (d.annee) { · {{ d.annee }} } · {{ d.nbPages }} p. · v{{ d.version }}</div>
              @if (d.messageErreur) { <div class="small" style="color:var(--red)">{{ d.messageErreur }}</div> }</td>
            <td class="small">{{ types[d.type] }}</td>
            <td><span class="chip" [class]="'chip ' + couleurStatut(d.statut)">{{ statuts[d.statut] }}</span></td>
            <td class="small">{{ vis[d.visibilite] }}</td>
            <td class="small qual">
              <span [class.ok]="d.resumeValide" title="Résumé">R</span><span [class.ok]="d.nbMotsCles >= 3" title="Mots-clés">M</span><span [class.ok]="d.nbAxes > 0" title="Axes">A</span>
            </td>
            <td class="small muted">{{ d.deposeLe | date:'dd/MM/yy' }}<br />{{ d.deposePar }}</td>
          </tr>
        } @empty { <tr><td colspan="7" class="muted" style="text-align:center;padding:30px">{{ charge() ? 'Chargement…' : 'Aucun document.' }}</td></tr> }
      </tbody>
    </table></div></div>
  `,
  styles: [`
    .zone { border:2px dashed var(--border-strong); border-radius:var(--radius); padding:26px; text-align:center; display:flex; flex-direction:column; gap:6px; align-items:center; transition:background .15s, border-color .15s; }
    .zone .mi { color:var(--brand-green-strong); }
    .zone.survol { background:var(--highlight); border-color:var(--brand-green-strong); }
    .lien { color:var(--accent-strong); cursor:pointer; text-decoration:underline; position:relative; }
    .lien input { position:absolute; inset:0; opacity:0; width:100%; cursor:pointer; }
    .form-sm { width:auto; display:inline-block; padding:5px 8px; }
    .barre { height:8px; background:var(--surface3); border-radius:8px; overflow:hidden; margin-top:12px; }
    .barre div { height:100%; background:var(--brand-green-strong); transition:width .2s; }
    .lot { display:flex; gap:8px; align-items:center; flex-wrap:wrap; margin-bottom:14px; padding:12px 16px; }
    .titre a { font-weight:600; color:var(--accent-strong); } .titre { max-width:520px; }
    .qual { white-space:nowrap; }
    .qual span { display:inline-block; width:20px; text-align:center; border-radius:5px; margin-right:2px; background:var(--surface3); color:var(--muted); font-weight:600; }
    .qual span.ok { background:var(--highlight); color:#2f6f12; }
  `],
})
export class DocumentsListeComponent {
  private svc = inject(RechercheService);
  auth = inject(AuthService);
  types = TYPES_DOCUMENT as Record<string, string>;
  statuts = STATUTS_DOCUMENT as Record<string, string>;
  vis = VISIBILITES as Record<string, string>;
  typesListe = Object.entries(TYPES_DOCUMENT);
  statutsListe = Object.entries(STATUTS_DOCUMENT);
  visListe = Object.entries(VISIBILITES) as [Visibilite, string][];
  lignes = signal<LigneDocument[]>([]);
  charge = signal(false);
  selection = signal(new Set<number>());
  survol = signal(false);
  progression = signal<number | null>(null);
  messages = signal<{ t: string; ok: boolean }[]>([]);
  toutCoche = computed(() => this.lignes().length > 0 && this.lignes().every(l => this.selection().has(l.id)));
  q = ''; statut = ''; type = ''; typeDepot = ''; visLot: Visibilite = 'INTERNE';

  constructor() {
    this.charger();
    // Les documents en traitement sont rafraîchis tant que le pipeline travaille
    const t = setInterval(() => { if (this.lignes().some(l => l.statut === 'DEPOSE' || l.statut === 'EN_TRAITEMENT')) this.charger(); }, 3000);
    inject(DestroyRef).onDestroy(() => clearInterval(t));
  }

  charger() {
    this.charge.set(true);
    this.svc.documents({ statut: this.statut, type: this.type, q: this.q }).subscribe({
      next: l => { this.lignes.set(l); this.charge.set(false); },
      error: e => { this.charge.set(false); this.messages.set([{ t: messageErreur(e), ok: false }]); },
    });
  }

  choisir(ev: Event) { const el = ev.target as HTMLInputElement; this.envoyer(Array.from(el.files ?? [])); el.value = ''; }
  deposerEv(ev: DragEvent) { ev.preventDefault(); this.survol.set(false); this.envoyer(Array.from(ev.dataTransfer?.files ?? [])); }

  private envoyer(fichiers: File[]) {
    if (!fichiers.length) return;
    if (fichiers.length > 20) { this.messages.set([{ t: '20 fichiers au plus par envoi.', ok: false }]); return; }
    this.progression.set(0); this.messages.set([]);
    this.svc.deposer(fichiers, { type: this.typeDepot }).subscribe({
      next: ev => {
        if (ev.type === HttpEventType.UploadProgress && ev.total) this.progression.set(Math.round(100 * ev.loaded / ev.total));
        if (ev.type === HttpEventType.Response && ev.body) {
          this.progression.set(null);
          const m = ev.body.deposes.map(d => ({ t: `« ${d.nom} » déposé : analyse en cours.`, ok: true }));
          this.messages.set([...m, ...ev.body.erreurs.map(t => ({ t, ok: false }))]);
          this.charger();
        }
      },
      error: e => { this.progression.set(null); this.messages.set([{ t: messageErreur(e), ok: false }]); },
    });
  }

  vider() { this.selection.set(new Set()); }
  cocher(id: number) { const s = new Set(this.selection()); s.has(id) ? s.delete(id) : s.add(id); this.selection.set(s); }
  toutCocher() { this.selection.set(this.toutCoche() ? new Set() : new Set(this.lignes().map(l => l.id))); }

  lot(action: string) {
    this.svc.lot([...this.selection()], action, action === 'VISIBILITE' ? this.visLot : undefined).subscribe({
      next: r => {
        this.messages.set([{ t: `${r.traites} document(s) traité(s).`, ok: true }, ...r.erreurs.map(t => ({ t, ok: false }))]);
        this.selection.set(new Set()); this.charger();
      },
      error: e => this.messages.set([{ t: messageErreur(e), ok: false }]),
    });
  }

  exporter() {
    this.svc.exporter().subscribe(b => {
      const a = document.createElement('a'); a.href = URL.createObjectURL(b); a.download = 'fonds-documentaire.csv'; a.click(); URL.revokeObjectURL(a.href);
    });
  }

  couleurStatut(s: StatutDocument) {
    return ({ PUBLIE: 'chip-green', A_VERIFIER: 'chip-gold', ECHEC: 'chip-red', EN_TRAITEMENT: 'chip-blue', DEPOSE: 'chip-blue', RETIRE: '' } as Record<string, string>)[s];
  }
}
