import { Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { RechercheService } from '../../../core/services/recherche.service';
import { SiteService } from '../../../core/services/site.service';
import { ChercheurService } from '../../../core/services/chercheur.service';
import { DetailDocument, DocumentRecherche, STATUTS_DOCUMENT, TYPES_DOCUMENT, VISIBILITES } from '../../../core/models/recherche.model';
import { messageErreur } from '../../../shared/erreur';

/**
 * Écran de vérification d'un document (§26.3) : PDF à gauche, données extraites modifiables à droite,
 * indicateurs de confiance, résumé, mots-clés, axes proposés, visibilité, embargo, attestation de droits.
 */
@Component({
  selector: 'app-document-verification',
  imports: [FormsModule, RouterLink, DatePipe],
  template: `
    @if (d(); as det) {
      <div class="page-header">
        <div>
          <div class="crumbs"><a routerLink="/fonds">Fonds documentaire</a> › <span>Document {{ det.document.id }}</span></div>
          <h1 class="page-title titre-doc">{{ det.document.titre }}</h1>
          <div class="chips">
            <span class="chip" [class.chip-green]="det.document.statut === 'PUBLIE'" [class.chip-gold]="det.document.statut === 'A_VERIFIER'"
                  [class.chip-red]="det.document.statut === 'ECHEC'">{{ statuts[det.document.statut] }}</span>
            <span class="chip">{{ det.document.nomFichier }} · v{{ det.document.version }} · {{ det.document.nbPages }} p. · {{ det.document.nbPassages }} passages</span>
            @if (det.document.ocrNecessaire) { <span class="chip chip-gold">OCR</span> }
          </div>
        </div>
        <div class="row">
          @if (det.document.statut === 'PUBLIE') { <a class="btn btn-ghost btn-sm" [routerLink]="['/documents', det.document.id]" target="_blank"><span class="mi sm">visibility</span> Fiche publique</a> }
        </div>
      </div>

      @if (message()) { <div class="alert" [class.alert-success]="message()!.ok" [class.alert-error]="!message()!.ok">{{ message()!.t }}</div> }
      @if (det.document.messageErreur) { <div class="alert alert-error"><span class="mi sm">error</span> {{ det.document.messageErreur }}</div> }

      <div class="verif">
        <section class="card apercu" aria-label="Aperçu du document">
          @if (urlPdf()) { <iframe [src]="urlPdf()" title="Aperçu du fichier déposé"></iframe> }
          @else if (det.document.contentType.includes('pdf')) { <p class="muted" style="padding:20px">Chargement de l'aperçu…</p> }
          @else {
            <div class="card-body"><p class="muted small">Aperçu indisponible pour un fichier DOCX. Premiers passages extraits :</p>
              @for (p of det.apercuPassages; track p.id) { <div class="passage"><div class="small muted">p. {{ p.pageDebut }} · {{ p.section }}</div><p>{{ p.texte }}</p></div> }</div>
          }
        </section>

        <form class="card card-body formulaire" (ngSubmit)="enregistrer()" #f="ngForm">
          <h2 class="h2">Métadonnées</h2>
          <p class="small muted legende"><span class="pt VERT"></span> extrait avec certitude <span class="pt ORANGE"></span> à vérifier <span class="pt ROUGE"></span> absent ou douteux</p>

          <div class="form-group"><label for="titre">Titre <span class="pt" [class]="'pt ' + conf('titre')" [title]="conf('titre')"></span></label>
            <input id="titre" name="titre" class="form-control" [(ngModel)]="m.titre" required /></div>
          <div class="form-group"><label for="auteurs">Auteurs <span class="pt" [class]="'pt ' + conf('auteurs')"></span></label>
            <input id="auteurs" name="auteurs" class="form-control" [(ngModel)]="m.auteursTexte" /></div>
          <div class="g3">
            <div class="form-group"><label for="annee">Année <span class="pt" [class]="'pt ' + conf('annee')"></span></label>
              <input id="annee" name="annee" type="number" class="form-control" [(ngModel)]="m.annee" /></div>
            <div class="form-group"><label for="type">Type</label>
              <select id="type" name="type" class="form-control" [(ngModel)]="m.type">
                @for (t of typesListe; track t[0]) { <option [value]="t[0]">{{ t[1] }}</option> }</select></div>
            <div class="form-group"><label for="langue">Langue <span class="pt" [class]="'pt ' + conf('langue')"></span></label>
              <select id="langue" name="langue" class="form-control" [(ngModel)]="m.langue"><option value="fr">Français</option><option value="en">Anglais</option></select></div>
          </div>
          <div class="g2">
            <div class="form-group"><label for="doi">DOI <span class="pt" [class]="'pt ' + conf('doi')"></span></label>
              <input id="doi" name="doi" class="form-control" [(ngModel)]="m.doi" /></div>
            <div class="form-group"><label for="venue">Revue / conférence / établissement</label>
              <input id="venue" name="venue" class="form-control" [(ngModel)]="m.venue" /></div>
          </div>
          @if (fiche().length) {
            <div class="alert alert-info small fiche-liee">Fiche rattachée ({{ det.fiche['nature'] }}) : ses données priment sur l'extraction.
              @for (x of fiche(); track x[0]) { <div><strong>{{ x[0] }}</strong> : {{ x[1] }}</div> }</div>
          }

          <h2 class="h2">Résumé
            <span class="small muted">({{ origines[m.origineResume ?? ''] ?? '—' }}) <span class="pt" [class]="'pt ' + conf('resume')"></span></span></h2>
          <textarea name="resume" class="form-control" rows="7" [(ngModel)]="m.resume" aria-label="Résumé"></textarea>
          <div class="row" style="margin-top:6px; gap:6px">
            <button type="button" class="btn btn-ghost btn-sm" (click)="resumeAuto()"><span class="mi sm">auto_awesome</span> Résumé automatique</button>
            @if (det.extrait['resumeAuteur']) { <button type="button" class="btn btn-ghost btn-sm" (click)="m.resume = det.extrait['resumeAuteur']"><span class="mi sm">person</span> Reprendre le résumé de l'auteur</button> }
          </div>
          <details style="margin-top:8px"><summary class="small">Résumé dans l'autre langue</summary>
            <textarea name="resumeAutre" class="form-control" rows="4" [(ngModel)]="m.resumeAutreLangue"></textarea></details>

          <h2 class="h2">Mots-clés</h2>
          <div class="chips">
            @for (k of m.motsCles; track k) { <span class="chip chip-blue">{{ k }} <button type="button" class="x" (click)="retirerMot(k)" [attr.aria-label]="'Retirer ' + k">✕</button></span> }
          </div>
          <input class="form-control" style="margin-top:6px" placeholder="Ajouter un mot-clé puis Entrée" [(ngModel)]="nouveauMot" name="nouveauMot" (keydown.enter)="$event.preventDefault(); ajouterMot()" />
          @if (det.document.motsClesAuteur.length) { <p class="small muted" style="margin-top:4px">Mots-clés de l'auteur : {{ det.document.motsClesAuteur.join(', ') }}</p> }

          <h2 class="h2">Axes de recherche</h2>
          @for (a of axes(); track a.id) {
            <label class="check"><input type="checkbox" [checked]="m.axeIds.includes(a.id)" (change)="basculerAxe(a.id)" /> {{ a.nom }}
              @if (score(a.id); as s) { <span class="chip" [class.chip-green]="s >= 0.15">proposé · {{ (s * 100).toFixed(0) }} %</span> }</label>
          }

          <h2 class="h2">Chercheurs du laboratoire</h2>
          <select class="form-control" multiple size="5" name="chercheurs" [(ngModel)]="m.chercheurIds" aria-label="Chercheurs liés">
            @for (c of chercheurs(); track c.id) { <option [ngValue]="c.id">{{ c.nom }} {{ c.prenom }}</option> }
          </select>
          <p class="form-hint">Ctrl/Cmd + clic pour en choisir plusieurs. Les chercheurs liés voient ce document depuis leur page.</p>

          <h2 class="h2">Diffusion</h2>
          <div class="g2">
            <div class="form-group"><label for="vis">Visibilité</label>
              <select id="vis" name="vis" class="form-control" [(ngModel)]="m.visibilite">
                @for (v of visListe; track v[0]) { <option [value]="v[0]">{{ v[1] }}</option> }</select></div>
            <div class="form-group"><label for="emb">Embargo jusqu'au (facultatif)</label>
              <input id="emb" name="emb" type="date" class="form-control" [(ngModel)]="m.embargoJusquau" /></div>
          </div>
          <label class="check"><input type="checkbox" name="att" [(ngModel)]="m.attestationDroits" />
            J'atteste détenir les droits de diffusion du texte intégral (accord des auteurs et de l'éditeur).</label>
          @if (m.visibilite === 'PUBLIC' && !m.attestationDroits) { <div class="form-error">Sans attestation, choisissez « Public – résumé seul » ou « Interne ».</div> }

          <div class="actions">
            <button type="submit" class="btn btn-ghost" [disabled]="occupe()"><span class="mi sm">save</span> Enregistrer</button>
            @if (det.document.statut !== 'PUBLIE') {
              <button type="button" class="btn btn-primary" [disabled]="occupe()" (click)="enregistrer(true)"><span class="mi sm">publish</span> Enregistrer et publier</button>
            } @else {
              <button type="button" class="btn btn-ghost" [disabled]="occupe()" (click)="retirer()"><span class="mi sm">unpublished</span> Retirer de la publication</button>
            }
            <button type="button" class="btn btn-ghost" [disabled]="occupe()" (click)="retraiter()"><span class="mi sm">autorenew</span> Retraiter</button>
            <label class="btn btn-ghost depot"><span class="mi sm">upload_file</span> Nouvelle version
              <input type="file" accept=".pdf,.docx" (change)="version($event)" /></label>
          </div>
        </form>
      </div>

      <div class="g2 bas">
        <div class="card card-body">
          <h2 class="h2">Journal de traitement</h2>
          <table class="data-table"><thead><tr><th>Étape</th><th>Statut</th><th>Durée</th><th>Message</th></tr></thead><tbody>
            @for (e of det.journal; track e.id) {
              <tr><td class="small">{{ e.etape }}</td><td><span class="chip" [class.chip-green]="e.statut === 'OK'" [class.chip-red]="e.statut === 'ECHEC'">{{ e.statut }}</span></td>
                <td class="small">{{ e.dureeMs }} ms</td><td class="small muted">{{ e.message }}</td></tr>
            }
          </tbody></table>
          <p class="small muted" style="margin-top:8px">{{ det.document.versionPipeline }} · {{ det.document.caracteresParPage }} car./page · {{ det.nbPassagesBibliographie }} passages de bibliographie exclus de la recherche</p>
        </div>
        <div class="card card-body">
          <h2 class="h2">Versions du fichier</h2>
          @for (v of det.versions; track v.id) {
            <div class="small ver"><strong>v{{ v.numero }}</strong> · {{ v.nomFichier }} · {{ (v.taille / 1024).toFixed(0) }} Ko · {{ v.date | date:'dd/MM/yyyy HH:mm' }} · {{ v.deposePar }}
              <code class="muted">{{ v.sha256.slice(0, 12) }}…</code></div>
          }
          <p class="small muted" style="margin-top:8px">Consultations : {{ det.document.consultations }} · téléchargements : {{ det.document.telechargements }}</p>
        </div>
      </div>
    } @else if (erreur()) { <div class="alert alert-error">{{ erreur() }}</div> }
  `,
  styles: [`
    .titre-doc { font-size:22px; max-width:900px; }
    .verif { display:grid; grid-template-columns:minmax(0, 1.1fr) minmax(0, 1fr); gap:18px; align-items:start; }
    .apercu { position:sticky; top:80px; height:calc(100vh - 110px); overflow:auto; }
    .apercu iframe { width:100%; height:100%; border:0; border-radius:var(--radius); }
    .passage { border-bottom:1px solid var(--border); padding:10px 0; font-size:13px; }
    .formulaire .h2 { margin-top:18px; font-size:16px; }
    .formulaire .h2:first-child { margin-top:0; }
    .g2 { display:grid; grid-template-columns:1fr 1fr; gap:12px; } .g3 { display:grid; grid-template-columns:1fr 1fr 1fr; gap:12px; }
    .pt { display:inline-block; width:9px; height:9px; border-radius:50%; background:var(--surface3); vertical-align:1px; margin:0 3px; }
    .pt.VERT { background:#4ea72e; } .pt.ORANGE { background:#e39b1b; } .pt.ROUGE { background:#c63c3c; }
    .legende { margin-bottom:10px; }
    .x { background:none; border:0; cursor:pointer; color:inherit; margin-left:4px; }
    .check { display:flex; gap:8px; align-items:center; padding:4px 0; font-size:13.5px; cursor:pointer; }
    .actions { display:flex; flex-wrap:wrap; gap:8px; margin-top:20px; padding-top:14px; border-top:1px solid var(--border); }
    .depot { position:relative; cursor:pointer; } .depot input { position:absolute; inset:0; opacity:0; cursor:pointer; }
    .bas { margin-top:18px; }
    .fiche-liee { display:block; } .fiche-liee div { margin-top:3px; }
    .ver { padding:6px 0; border-bottom:1px solid var(--border); }
    @media (max-width: 1100px) { .verif, .g2 { grid-template-columns:1fr; } .apercu { position:static; height:70vh; } }
  `],
})
export class DocumentVerificationComponent {
  private svc = inject(RechercheService);
  private san = inject(DomSanitizer);
  private router = inject(Router);
  id = input.required<string>();
  statuts = STATUTS_DOCUMENT as Record<string, string>;
  typesListe = Object.entries(TYPES_DOCUMENT);
  visListe = Object.entries(VISIBILITES);
  origines: Record<string, string | undefined> = { AUTEUR: "résumé de l'auteur", EXTRACTIF: 'résumé automatique extractif, à relire', SAISI: 'relu et saisi par un humain' };
  d = signal<DetailDocument | null>(null);
  axes = signal<{ id: number; nom: string }[]>([]);
  chercheurs = signal<{ id: number; nom: string; prenom: string }[]>([]);
  urlPdf = signal<SafeResourceUrl | null>(null);
  erreur = signal('');
  message = signal<{ t: string; ok: boolean } | null>(null);
  occupe = signal(false);
  m: DocumentRecherche = {} as DocumentRecherche;
  nouveauMot = '';
  private blob: string | null = null;
  fiche = computed(() => Object.entries(this.d()?.fiche ?? {}).filter(([k, v]) => k !== 'nature' && v !== null && v !== ''));

  constructor() {
    inject(SiteService).axes().subscribe(a => this.axes.set(a));
    inject(ChercheurService).getAll().subscribe({ next: c => this.chercheurs.set(c), error: () => {} });
    effect(() => { const id = +this.id(); untracked(() => this.charger(id, true)); });
    inject(DestroyRef).onDestroy(() => { if (this.blob) URL.revokeObjectURL(this.blob); });
  }

  private charger(id: number, apercu = false) {
    this.svc.detail(id).subscribe({
      next: d => {
        this.d.set(d);
        this.m = structuredClone(d.document);
        if (apercu && d.document.contentType.includes('pdf')) this.svc.fichier(id).subscribe(b => {
          if (this.blob) URL.revokeObjectURL(this.blob);
          this.blob = URL.createObjectURL(new Blob([b], { type: 'application/pdf' }));
          this.urlPdf.set(this.san.bypassSecurityTrustResourceUrl(this.blob));
        });
        // Rafraîchit tant que le pipeline travaille
        if (d.document.statut === 'DEPOSE' || d.document.statut === 'EN_TRAITEMENT') setTimeout(() => this.charger(id), 2000);
      },
      error: e => this.erreur.set(messageErreur(e)),
    });
  }

  conf(champ: string) { return this.d()?.confiances[champ] ?? ''; }
  score(axe: number) { return this.d()?.axesProposes.find(a => a.id === axe)?.score ?? null; }
  basculerAxe(id: number) { this.m.axeIds = this.m.axeIds.includes(id) ? this.m.axeIds.filter(x => x !== id) : [...this.m.axeIds, id]; }
  ajouterMot() { const k = this.nouveauMot.trim(); if (k && !this.m.motsCles.includes(k)) this.m.motsCles = [...this.m.motsCles, k]; this.nouveauMot = ''; }
  retirerMot(k: string) { this.m.motsCles = this.m.motsCles.filter(x => x !== k); }

  private ok(t: string) { this.occupe.set(false); this.message.set({ t, ok: true }); this.charger(this.m.id); }
  private ko(e: unknown) { this.occupe.set(false); this.message.set({ t: messageErreur(e), ok: false }); }

  enregistrer(publier = false) {
    this.occupe.set(true);
    this.svc.modifier(this.m.id, this.m).subscribe({
      next: () => publier ? this.svc.publier(this.m.id).subscribe({ next: () => this.ok('Document enregistré et publié : il est maintenant trouvable par le moteur.'), error: e => this.ko(e) })
                          : this.ok('Modifications enregistrées.'),
      error: e => this.ko(e),
    });
  }
  retirer() { this.occupe.set(true); this.svc.retirer(this.m.id).subscribe({ next: () => this.ok('Document retiré de la publication et de l\'index.'), error: e => this.ko(e) }); }
  retraiter() { this.occupe.set(true); this.svc.retraiter(this.m.id).subscribe({ next: r => this.ok(r.message), error: e => this.ko(e) }); }
  resumeAuto() { this.svc.resumeAutomatique(this.m.id).subscribe({ next: r => { this.m.resume = r.resume; this.m.origineResume = 'EXTRACTIF'; }, error: e => this.ko(e) }); }
  version(ev: Event) {
    const el = ev.target as HTMLInputElement; const f = el.files?.[0]; el.value = '';
    if (!f) return;
    this.occupe.set(true);
    this.svc.nouvelleVersion(this.m.id, f).subscribe({ next: () => { this.ok('Nouvelle version déposée : analyse en cours.'); this.charger(this.m.id, true); }, error: e => this.ko(e) });
  }
}
