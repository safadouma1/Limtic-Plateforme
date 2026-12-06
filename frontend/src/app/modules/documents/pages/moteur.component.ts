import { Component, inject, signal } from '@angular/core';
import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RechercheService } from '../../../core/services/recherche.service';
import { AuthService } from '../../../core/services/auth.service';
import { Couverture, EtatMoteur, ParametresMoteur, RapportEval, StatsRecherche } from '../../../core/models/recherche.model';
import { messageErreur } from '../../../shared/erreur';

/** Pilotage du moteur de recherche local (§28) : état de l'index, paramètres, statistiques d'usage, couverture, évaluation. */
@Component({
  selector: 'app-moteur',
  imports: [FormsModule, DatePipe, DecimalPipe, PercentPipe],
  template: `
    <div class="page-header">
      <div><h1 class="page-title">Moteur de recherche</h1>
        <p class="page-subtitle">Moteur local intégré : index Lucene (BM25, français et anglais), espace sémantique LSA calculé sur le fonds, lexique thématique. Aucun service externe.</p></div>
    </div>
    @if (message()) { <div class="alert" [class.alert-success]="message()!.ok" [class.alert-error]="!message()!.ok">{{ message()!.t }}</div> }

    <div class="tabs" role="tablist">
      @for (o of onglets; track o[0]) { <button role="tab" [class.on]="onglet() === o[0]" [attr.aria-selected]="onglet() === o[0]" (click)="ouvrir(o[0])">{{ o[1] }}</button> }
    </div>

    @switch (onglet()) {
      @case ('etat') {
        @if (etat(); as e) {
          <div class="kpis">
            <div class="card card-body kpi"><div class="v">{{ e.documentsIndexes }}</div><div class="l">documents indexés</div></div>
            <div class="card card-body kpi"><div class="v">{{ e.unitesSemantiques }}</div><div class="l">unités sémantiques</div></div>
            <div class="card card-body kpi"><div class="v">{{ e.dimensions }}</div><div class="l">dimensions LSA</div></div>
            <div class="card card-body kpi"><div class="v">{{ e.vocabulaire }}</div><div class="l">termes du vocabulaire</div></div>
            <div class="card card-body kpi"><div class="v">{{ e.entreesLexicales }}</div><div class="l">entrées du lexique</div></div>
          </div>
          <div class="card card-body">
            <p class="small">Version : <strong>{{ e.version }}</strong> · dernière reconstruction : {{ e.derniereReconstruction | date:'dd/MM/yyyy HH:mm:ss' }}</p>
            <button class="btn btn-primary btn-sm" style="margin-top:10px" [disabled]="occupe()" (click)="reindexer()"><span class="mi sm">autorenew</span> {{ occupe() ? 'Réindexation…' : 'Reconstruire l\\'index' }}</button>
            <p class="small muted" style="margin-top:6px">À faire après une modification du lexique ou des paramètres sémantiques. La recherche reste disponible pendant la reconstruction.</p>
          </div>
        }
      }
      @case ('parametres') {
        @if (p(); as p) {
          <form class="card card-body" (ngSubmit)="enregistrer()">
            @if (!auth.estDirecteur()) { <div class="alert alert-info small">Lecture seule : seul le directeur du laboratoire peut modifier ces paramètres.</div> }
            <fieldset [disabled]="!auth.estDirecteur()">
              <h2 class="h2">Pondération des champs (recherche lexicale)</h2>
              <div class="g4">
                @for (c of poids; track c[0]) {
                  <div class="form-group"><label [for]="c[0]">{{ c[1] }}</label><input [id]="c[0]" [name]="c[0]" type="number" step="0.1" min="0" max="10" class="form-control" [(ngModel)]="$any(p)[c[0]]" /></div>
                }
              </div>
              <h2 class="h2">Recherche sémantique et fusion</h2>
              <div class="g4">
                <label class="check"><input type="checkbox" name="sem" [(ngModel)]="p.semantiqueActive" /> Recherche sémantique active</label>
                <div class="form-group"><label for="seuil">Seuil de similarité</label><input id="seuil" name="seuil" type="number" step="0.01" min="0" max="1" class="form-control" [(ngModel)]="p.seuilSemantique" /></div>
                <div class="form-group"><label for="dim">Dimensions LSA</label><input id="dim" name="dim" type="number" min="10" max="400" class="form-control" [(ngModel)]="p.dimensions" /></div>
                <div class="form-group"><label for="fus">Fusion</label><select id="fus" name="fus" class="form-control" [(ngModel)]="p.fusion"><option value="RRF">Reciprocal Rank Fusion</option><option value="PONDEREE">Combinaison pondérée</option></select></div>
                <div class="form-group"><label for="k">k (RRF)</label><input id="k" name="k" type="number" min="1" class="form-control" [(ngModel)]="p.kRrf" /></div>
                <div class="form-group"><label for="pl">Poids lexical (pondérée)</label><input id="pl" name="pl" type="number" step="0.05" min="0" max="1" class="form-control" [(ngModel)]="p.poidsLexical" /></div>
                <div class="form-group"><label for="rec">Bonus de récence</label><input id="rec" name="rec" type="number" step="0.01" min="0" class="form-control" [(ngModel)]="p.bonusRecence" /></div>
              </div>
              <h2 class="h2">Traitement des documents</h2>
              <div class="g4">
                <div class="form-group"><label for="tp">Taille des passages (mots)</label><input id="tp" name="tp" type="number" min="100" max="600" class="form-control" [(ngModel)]="p.taillePassage" /></div>
                <div class="form-group"><label for="ch">Chevauchement (%)</label><input id="ch" name="ch" type="number" min="0" max="50" class="form-control" [(ngModel)]="p.chevauchement" /></div>
                <div class="form-group"><label for="tm">Taille max. (Mo)</label><input id="tm" name="tm" type="number" min="1" class="form-control" [(ngModel)]="p.tailleMaxMo" /></div>
                <div class="form-group"><label for="sa">Seuil de proposition d'axe</label><input id="sa" name="sa" type="number" step="0.01" class="form-control" [(ngModel)]="p.seuilAxe" /></div>
                <div class="form-group"><label for="ocr">Seuil OCR (car./page)</label><input id="ocr" name="ocr" type="number" class="form-control" [(ngModel)]="p.seuilOcrCaracteresParPage" /></div>
              </div>
              <button class="btn btn-primary" type="submit"><span class="mi sm">save</span> Enregistrer</button>
            </fieldset>
          </form>
        }
      }
      @case ('stats') {
        @if (stats(); as s) {
          <div class="kpis">
            <div class="card card-body kpi"><div class="v">{{ s.requetes }}</div><div class="l">requêtes (90 j)</div></div>
            <div class="card card-body kpi"><div class="v">{{ s.requetesSansResultat }}</div><div class="l">sans résultat</div></div>
            <div class="card card-body kpi"><div class="v">{{ s.tauxClics | percent:'1.0-0' }}</div><div class="l">taux de clic</div></div>
            <div class="card card-body kpi"><div class="v">{{ s.tempsMoyenMs | number:'1.0-0' }} ms</div><div class="l">temps moyen (p95 : {{ s.tempsP95Ms }} ms)</div></div>
          </div>
          <div class="g3">
            <div class="card card-body"><h2 class="h2">Requêtes fréquentes</h2><ol class="liste">@for (c of s.frequentes; track c.valeur) { <li>{{ c.valeur }} <span class="muted">({{ c.nombre }})</span></li> }</ol></div>
            <div class="card card-body"><h2 class="h2">Requêtes sans résultat</h2><p class="small muted">Candidates pour enrichir le lexique.</p>
              <ol class="liste">@for (c of s.sansResultat; track c.valeur) { <li>{{ c.valeur }} <span class="muted">({{ c.nombre }})</span></li> } @empty { <li class="muted">Aucune.</li> }</ol></div>
            <div class="card card-body"><h2 class="h2">Documents les plus consultés</h2><ol class="liste">@for (c of s.plusConsultes; track c.valeur) { <li>{{ c.valeur }} <span class="muted">({{ c.nombre }})</span></li> }</ol>
              <h2 class="h2" style="margin-top:14px">Modes utilisés</h2>@for (c of s.modes; track c.valeur) { <span class="chip">{{ c.valeur }} : {{ c.nombre }}</span> }</div>
          </div>
          <p class="small muted" style="margin-top:10px">Les requêtes sont journalisées sans identité ni adresse IP.</p>
        }
      }
      @case ('couverture') {
        @if (couv(); as c) {
          <div class="kpis">
            <div class="card card-body kpi"><div class="v">{{ c.publies }} / {{ c.total }}</div><div class="l">publiés</div></div>
            <div class="card card-body kpi"><div class="v">{{ c.aVerifier }}</div><div class="l">à vérifier</div></div>
            <div class="card card-body kpi"><div class="v">{{ c.enEchec }}</div><div class="l">en échec</div></div>
            <div class="card card-body kpi"><div class="v">{{ c.retires }}</div><div class="l">retirés</div></div>
          </div>
          <div class="card card-body">
            @for (b of [['Résumé validé', c.partResumeValide], ['Au moins 3 mots-clés', c.partMotsCles], ['Axe attribué', c.partAxes]]; track b[0]) {
              <div class="jauge"><span>{{ b[0] }}</span><div class="barre"><div [style.width.%]="+b[1] * 100"></div></div><strong>{{ +b[1] | percent:'1.0-0' }}</strong></div>
            }
            @if (c.echecs.length) { <h2 class="h2" style="margin-top:14px">Causes d'échec</h2>@for (x of c.echecs; track x.valeur) { <div class="small">{{ x.valeur }} ({{ x.nombre }})</div> } }
          </div>
        }
      }
      @case ('evaluation') {
        @if (evalu(); as r) {
          <div class="alert alert-info small">{{ r.note }}</div>
          <div class="card"><div class="table-wrap"><table class="data-table">
            <thead><tr><th>Mode</th><th>Requêtes</th><th>P@5</th><th>R@10</th><th>MRR</th><th>nDCG@10</th><th>nDCG FR</th><th>nDCG EN</th></tr></thead>
            <tbody>@for (m of r.modes; track m.mode) {
              <tr><td><strong>{{ m.mode }}</strong></td><td>{{ m.requetes }}</td><td>{{ m.p5 | number:'1.2-2' }}</td><td>{{ m.r10 | number:'1.2-2' }}</td>
                <td>{{ m.mrr | number:'1.2-2' }}</td><td><strong>{{ m.ndcg10 | number:'1.3-3' }}</strong></td>
                <td>{{ m.ndcgParLangue['fr'] | number:'1.2-2' }}</td><td>{{ m.ndcgParLangue['en'] | number:'1.2-2' }}</td></tr>
            }</tbody>
          </table></div></div>
          @if (r.modes.length) {
            <h2 class="h2" style="margin-top:18px">Détail par requête (mode {{ r.modes[r.modes.length - 1].mode }})</h2>
            <div class="card"><div class="table-wrap"><table class="data-table">
              <thead><tr><th>Requête</th><th>Catégorie</th><th>Langue</th><th>P@5</th><th>RR</th><th>nDCG@10</th></tr></thead>
              <tbody>@for (d of r.modes[r.modes.length - 1].detail; track d.requete) {
                <tr><td>{{ d.requete }}</td><td class="small">{{ d.categorie }}</td><td>{{ d.langue }}</td><td>{{ d.p5 | number:'1.2-2' }}</td><td>{{ d.rr | number:'1.2-2' }}</td>
                  <td [style.color]="d.ndcg10 < 0.5 ? 'var(--red)' : null">{{ d.ndcg10 | number:'1.2-2' }}</td></tr>
              }</tbody>
            </table></div></div>
          }
        } @else { <p class="muted">Calcul de l'évaluation…</p> }
      }
    }
  `,
  styles: [`
    .kpis { display:grid; grid-template-columns:repeat(auto-fit, minmax(170px, 1fr)); gap:12px; margin-bottom:16px; }
    .kpi .v { font-size:26px; font-weight:700; color:var(--brand-navy); } .kpi .l { font-size:12.5px; color:var(--muted); }
    .g4 { display:grid; grid-template-columns:repeat(4, 1fr); gap:12px; margin-bottom:12px; } .g3 { display:grid; grid-template-columns:repeat(3, 1fr); gap:14px; }
    .h2 { font-size:15px; margin:6px 0 10px; }
    fieldset { border:0; }
    .check { display:flex; gap:8px; align-items:center; font-size:13.5px; }
    .liste { padding-left:20px; font-size:13px; display:grid; gap:3px; }
    .jauge { display:grid; grid-template-columns:180px 1fr 50px; gap:12px; align-items:center; margin:6px 0; font-size:13px; }
    .barre { height:10px; background:var(--surface3); border-radius:6px; overflow:hidden; } .barre div { height:100%; background:var(--brand-green-strong); }
    @media (max-width: 1000px) { .g4, .g3 { grid-template-columns:1fr 1fr; } }
  `],
})
export class MoteurComponent {
  private svc = inject(RechercheService);
  auth = inject(AuthService);
  onglets = [['etat', 'Index'], ['parametres', 'Paramètres'], ['stats', 'Statistiques'], ['couverture', 'Couverture'], ['evaluation', 'Évaluation']];
  poids = [['poidsTitre', 'Titre'], ['poidsResume', 'Résumé'], ['poidsMotsCles', 'Mots-clés'], ['poidsAuteurs', 'Auteurs'],
    ['poidsTexte', 'Texte intégral'], ['poidsBibliographie', 'Bibliographie'], ['poidsLexique', 'Concepts du lexique']];
  onglet = signal('etat');
  etat = signal<EtatMoteur | null>(null);
  p = signal<ParametresMoteur | null>(null);
  stats = signal<StatsRecherche | null>(null);
  couv = signal<Couverture | null>(null);
  evalu = signal<RapportEval | null>(null);
  occupe = signal(false);
  message = signal<{ t: string; ok: boolean } | null>(null);

  constructor() { this.ouvrir('etat'); }

  ouvrir(o: string) {
    this.onglet.set(o);
    const err = (e: unknown) => this.message.set({ t: messageErreur(e), ok: false });
    if (o === 'etat') this.svc.etat().subscribe({ next: e => this.etat.set(e), error: err });
    if (o === 'parametres') this.svc.parametres().subscribe({ next: p => this.p.set(p), error: err });
    if (o === 'stats') this.svc.statistiques().subscribe({ next: s => this.stats.set(s), error: err });
    if (o === 'couverture') this.svc.couverture().subscribe({ next: c => this.couv.set(c), error: err });
    if (o === 'evaluation' && !this.evalu()) this.svc.evaluation().subscribe({ next: r => this.evalu.set(r), error: err });
  }
  reindexer() {
    this.occupe.set(true);
    this.svc.reindexer().subscribe({
      next: e => { this.etat.set(e); this.occupe.set(false); this.evalu.set(null); this.message.set({ t: 'Index reconstruit.', ok: true }); },
      error: e => { this.occupe.set(false); this.message.set({ t: messageErreur(e), ok: false }); },
    });
  }
  enregistrer() {
    this.svc.enregistrerParametres(this.p()!).subscribe({
      next: p => { this.p.set(p); this.message.set({ t: 'Paramètres enregistrés. Reconstruisez l\'index pour appliquer les paramètres sémantiques.', ok: true }); },
      error: e => this.message.set({ t: messageErreur(e), ok: false }),
    });
  }
}
