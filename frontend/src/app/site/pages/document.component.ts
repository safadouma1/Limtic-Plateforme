import { Component, effect, inject, input, signal, untracked } from '@angular/core';
import { DatePipe, UpperCasePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { RechercheService } from '../../core/services/recherche.service';
import { FicheDocument, LANGUES, TYPES_DOCUMENT } from '../../core/models/recherche.model';
import { SeoService } from '../../shared/seo.service';
import { messageErreur } from '../../shared/erreur';

/** Fiche publique d'un document du fonds (§27.2) : métadonnées, résumé, PDF, citation, documents similaires. */
@Component({
  selector: 'app-site-document',
  imports: [RouterLink, DatePipe, UpperCasePipe],
  template: `
    @if (d(); as d) {
      <div class="site-hero-mini"><div class="site-wrap">
        <div class="crumbs"><a routerLink="/recherche">Recherche</a> › <span>{{ types[d.type] }}</span></div>
        <h1 class="titre">{{ d.titre }}</h1>
        @if (d.auteurs) { <p class="auteurs">{{ d.auteurs }}</p> }
        <div class="chips">
          <span class="chip chip-blue">{{ types[d.type] }}</span>
          @if (d.annee) { <span class="chip">{{ d.annee }}</span> }
          @if (d.langue) { <span class="chip">{{ langues[d.langue] ?? (d.langue | uppercase) }}</span> }
          @for (a of d.axes; track a.id) { <a class="chip chip-green" [routerLink]="['/axes', a.id]">{{ a.nom }}</a> }
        </div>
      </div></div>
      <div class="site-wrap site-page grid2">
        <article>
          @if (d.resume) {
            <h2 class="h2">Résumé</h2>
            <p class="texte">{{ d.resume }}</p>
            @if (d.origineResume === 'EXTRACTIF') { <p class="small muted"><span class="mi sm">info</span> Résumé extrait automatiquement du document, validé par le laboratoire.</p> }
          }
          @if (d.resumeAutreLangue) {
            <details class="autre"><summary>Résumé en {{ langues[d.langueResumeAutre ?? ''] ?? 'autre langue' }}</summary><p class="texte">{{ d.resumeAutreLangue }}</p></details>
          }
          @if (d.motsCles.length) {
            <h2 class="h2">Mots-clés</h2>
            <div class="chips">@for (k of d.motsCles; track k) { <a class="chip" [routerLink]="['/recherche']" [queryParams]="{ q: k }">{{ k }}</a> }</div>
          }
          @if (d.tableMatieres) { <h2 class="h2">Table des matières</h2><pre class="tdm">{{ d.tableMatieres }}</pre> }
          <h2 class="h2" id="similaires">Documents similaires</h2>
          <div class="card card-body">
            @for (s of d.similaires; track s.id) {
              <div class="pub-item"><div class="pi-title"><a [routerLink]="['/documents', s.id]">{{ s.titre }}</a></div>
                <div class="pi-venue">{{ types[s.type] }}@if (s.annee) { · {{ s.annee }} }@if (s.auteurs) { · {{ s.auteurs }} }</div></div>
            } @empty { <p class="muted small">Aucun document proche dans le fonds.</p> }
          </div>
        </article>
        <aside class="card card-body infos">
          <a class="vignette" [class.verrou]="!d.pdfDisponible" [attr.href]="d.pdfDisponible ? pdf(d.id) : null" target="_blank" rel="noopener" aria-label="Ouvrir le PDF">
            <span class="badge-pdf">PDF</span>
            <span class="v-type">{{ types[d.type] }}@if (d.annee) { · {{ d.annee }} }</span>
            <span class="v-titre">{{ d.titre }}</span>
            <span class="v-lignes"><i></i><i></i><i></i><i></i><i></i><i></i></span>
            @if (d.nbPages) { <span class="v-pages">{{ d.nbPages }} p.</span> }
            @if (!d.pdfDisponible) { <span class="v-lock"><span class="mi">lock</span></span> }
          </a>
          @if (d.pdfDisponible) {
            <a class="btn btn-primary" [href]="pdf(d.id)" target="_blank" rel="noopener"><span class="mi sm">picture_as_pdf</span> Consulter le PDF</a>
            <a class="btn btn-ghost btn-sm" [href]="pdf(d.id, true)"><span class="mi sm">download</span> Télécharger</a>
          } @else {
            <div class="alert alert-info small"><span class="mi sm">lock</span> {{ d.motifPdfIndisponible || 'Texte intégral non diffusé.' }}
              @if (d.embargoJusquau) { <br />Disponible à partir du {{ d.embargoJusquau | date:'d MMMM y' }}. }</div>
          }
          <dl>
            @if (d.venue) { <dt>Publié dans</dt><dd>{{ d.venue }}</dd> }
            @if (d.doi) { <dt>DOI</dt><dd><a [href]="'https://doi.org/' + d.doi" target="_blank" rel="noopener">{{ d.doi }}</a></dd> }
            @if (d.nbPages) { <dt>Pages</dt><dd>{{ d.nbPages }}</dd> }
            @if (d.chercheurs.length) {
              <dt>Chercheurs du laboratoire</dt>
              <dd>@for (c of d.chercheurs; track c.id; let last = $last) { <a [routerLink]="['/chercheurs', c.id]">{{ c.prenom }} {{ c.nom }}</a>@if (!last) {, } }</dd>
            }
            @if (d.publicationId) { <dt>Notice bibliographique</dt><dd><a [routerLink]="['/publications', d.publicationId]">Voir la publication</a></dd> }
            <dt>Consultations</dt><dd>{{ d.consultations }}</dd>
          </dl>
          <div>
            <div class="row" style="justify-content:space-between"><strong class="small">Citer ce document</strong>
              <button class="btn btn-ghost btn-sm" (click)="copier(d.citation)"><span class="mi sm">content_copy</span> {{ copie() ? 'Copié' : 'Copier' }}</button></div>
            <p class="citation">{{ d.citation }}</p>
            <details><summary class="small">BibTeX</summary><pre class="bib">{{ d.bibtex }}</pre></details>
          </div>
          @if (d.themes.length) {
            <div><strong class="small">Thèmes</strong>
              <div class="chips">@for (t of d.themes; track t) { <a class="chip" [routerLink]="['/recherche']" [queryParams]="{ q: t }">{{ t }}</a> }</div></div>
          }
        </aside>
      </div>
    } @else if (erreur()) {
      <div class="site-wrap site-page"><div class="alert alert-error">{{ erreur() }}</div><a routerLink="/recherche">← Retour à la recherche</a></div>
    }
  `,
  styles: [`
    .vignette { position:relative; display:flex; flex-direction:column; gap:8px; aspect-ratio:1/1.3; max-height:300px; padding:22px 20px; border-radius:6px;
      background:#fff; border:1px solid var(--border); box-shadow:0 18px 34px -20px rgba(15,43,46,.5), 6px 6px 0 -1px var(--surface2), 6px 6px 0 0 var(--border);
      transition:transform .3s var(--ease-out), box-shadow .3s; overflow:hidden; margin-bottom:6px; }
    .vignette:not(.verrou):hover { transform:translateY(-4px) rotate(-.6deg); }
    .badge-pdf { position:absolute; top:0; right:14px; background:#c0392b; color:#fff; font-size:10.5px; font-weight:700; padding:12px 7px 5px; border-radius:0 0 5px 5px; }
    .v-type { font-size:10px; text-transform:uppercase; letter-spacing:.6px; color:var(--accent-strong); font-weight:700; }
    .v-titre { font-family:var(--font-display); font-size:15px; line-height:1.25; color:var(--brand-navy); display:-webkit-box; -webkit-line-clamp:4; -webkit-box-orient:vertical; overflow:hidden; }
    .v-lignes { display:flex; flex-direction:column; gap:7px; margin-top:6px; }
    .v-lignes i { height:5px; border-radius:3px; background:var(--surface3); } .v-lignes i:nth-child(3n) { width:70%; } .v-lignes i:nth-child(4) { width:85%; }
    .v-pages { position:absolute; bottom:10px; right:12px; font-size:11px; color:var(--muted); }
    .v-lock { position:absolute; inset:0; display:grid; place-items:center; background:rgba(255,255,255,.55); color:var(--muted); }

    .titre { font-size:clamp(22px, 3vw, 30px); line-height:1.25; }
    .auteurs { margin:6px 0 10px; }
    .grid2 { display:grid; grid-template-columns:1fr 330px; gap:28px; align-items:start; }
    article .h2 { margin-top:24px; } article .h2:first-child { margin-top:0; }
    .texte { line-height:1.75; white-space:pre-line; text-align:justify; }
    .autre { margin-top:10px; } .autre summary { cursor:pointer; color:var(--accent-strong); font-size:13px; }
    .tdm { white-space:pre-wrap; font-family:var(--font-body); font-size:13px; background:var(--surface2); padding:12px 14px; border-radius:10px; }
    .infos { display:flex; flex-direction:column; gap:12px; position:sticky; top:90px; }
    dl { display:grid; gap:2px; } dt { font-size:11.5px; text-transform:uppercase; letter-spacing:.04em; color:var(--muted); margin-top:8px; } dd { margin:0; font-size:14px; word-break:break-word; }
    .citation { font-size:13px; background:var(--surface2); padding:10px 12px; border-radius:8px; margin-top:6px; }
    .bib { font-size:11.5px; white-space:pre-wrap; background:var(--surface2); padding:10px; border-radius:8px; }
    @media (max-width: 900px) { .grid2 { grid-template-columns:1fr; } .infos { position:static; } }
  `],
})
export class SiteDocumentComponent {
  private svc = inject(RechercheService);
  private seo = inject(SeoService);
  id = input.required<string>();
  types: Record<string, string | undefined> = TYPES_DOCUMENT;
  langues: Record<string, string | undefined> = LANGUES;
  d = signal<FicheDocument | null>(null);
  erreur = signal('');
  copie = signal(false);
  constructor() {
    effect(() => {
      const id = +this.id();
      untracked(() => {
        this.d.set(null);
        this.svc.fiche(id).subscribe({
          next: d => { this.d.set(d); this.seo.definir(d.titre, d.resume); },
          error: e => this.erreur.set(messageErreur(e, 'Document introuvable ou non accessible.')),
        });
      });
    });
  }
  pdf(id: number, telecharger = false) { return this.svc.urlPdf(id, telecharger); }
  copier(t: string) { navigator.clipboard?.writeText(t).then(() => { this.copie.set(true); setTimeout(() => this.copie.set(false), 2000); }); }
}
