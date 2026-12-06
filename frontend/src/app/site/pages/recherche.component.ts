import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subject, debounceTime, distinctUntilChanged, switchMap, of } from 'rxjs';
import { RechercheService } from '../../core/services/recherche.service';
import { UpperCasePipe } from '@angular/common';
import { SiteService } from '../../core/services/site.service';
import { ChercheurService } from '../../core/services/chercheur.service';
import {
  FiltresRecherche, LANGUES, MODES, ModeRecherche, ReponseRecherche, ResultatRecherche, TYPES_DOCUMENT,
} from '../../core/models/recherche.model';
import { SeoService } from '../../shared/seo.service';
import { messageErreur } from '../../shared/erreur';
import { SurlignageComponent } from '../../shared/surlignage.component';

/**
 * Page de recherche publique du fonds documentaire (Partie 3, §27.1) : autocomplétion, sélecteur de mode,
 * facettes avec effectifs, extraits surlignés avec page, « Pourquoi ce résultat ? », URL partageable.
 * Moteur local intégré au site : aucune requête ne part vers un service externe.
 */
@Component({
  selector: 'app-site-recherche',
  imports: [FormsModule, RouterLink, SurlignageComponent, UpperCasePipe],
  template: `
    <div class="site-hero-mini"><div class="site-wrap">
      <h1>Rechercher dans les travaux du laboratoire</h1>
      <p>Articles, thèses et mémoires du LIMTIC, par mots-clés ou par une question en langage naturel, en français ou en anglais.</p>
      <form class="barre" role="search" (ngSubmit)="lancer()" (keydown)="clavier($event)">
        <div class="champ">
          <span class="mi" aria-hidden="true">search</span>
          <input #champ type="search" name="q" [(ngModel)]="saisie" (ngModelChange)="frappe$.next($event)" autocomplete="off"
                 placeholder="Ex. : segmentation de gliomes, comment protéger les images des objets connectés…"
                 aria-label="Requête" role="combobox" aria-autocomplete="list" [attr.aria-expanded]="propositions().length > 0"
                 aria-controls="propositions" [attr.aria-activedescendant]="choix() >= 0 ? 'prop-' + choix() : null" />
          @if (propositions().length) {
            <ul id="propositions" class="props" role="listbox" aria-label="Suggestions">
              @for (p of propositions(); track p; let i = $index) {
                <li [id]="'prop-' + i" role="option" [attr.aria-selected]="i === choix()" [class.on]="i === choix()"
                    (mousedown)="$event.preventDefault(); prendre(p)">{{ p }}</li>
              }
            </ul>
          }
        </div>
        <div class="modes" role="radiogroup" aria-label="Mode de recherche">
          @for (m of modes; track m[0]) {
            <label class="mode" [class.on]="f().mode === m[0]">
              <input type="radio" name="mode" [value]="m[0]" [ngModel]="f().mode" (ngModelChange)="maj({ mode: $event })" /> {{ m[1] }}
            </label>
          }
        </div>
        <button class="btn btn-primary" type="submit"><span class="mi sm">search</span> Rechercher</button>
      </form>
    </div></div>

    <div class="site-wrap site-page">
      <div class="layout">
        <button class="btn btn-ghost btn-sm ouvrir-filtres" (click)="filtresOuverts.set(!filtresOuverts())" [attr.aria-expanded]="filtresOuverts()" aria-controls="facettes">
          <span class="mi sm">tune</span> Filtres @if (nbFiltres()) { ({{ nbFiltres() }}) }
        </button>
        <aside id="facettes" class="facettes" [class.ouvert]="filtresOuverts()" aria-label="Filtres">
          <div class="fh"><strong>Affiner</strong>
            @if (nbFiltres()) { <button class="lien" (click)="effacer()">Tout effacer</button> }
          </div>
          @if (rep(); as r) {
            <details open><summary>Type de document</summary>
              @for (x of r.facettes.type; track x.valeur) {
                <label class="fc"><input type="checkbox" [checked]="(f().type ?? []).includes(x.valeur)" (change)="basculerType(x.valeur)" />
                  <span>{{ types[$any(x.valeur)] ?? x.valeur }}</span><span class="n">{{ x.nombre }}</span></label>
              }
            </details>
            <details open><summary>Axe de recherche</summary>
              @for (x of r.facettes.axe; track x.valeur) {
                <label class="fc"><input type="radio" name="axe" [checked]="f().axe === +x.valeur" (change)="maj({ axe: +x.valeur })" />
                  <span>{{ nomAxe(+x.valeur) }}</span><span class="n">{{ x.nombre }}</span></label>
              }
              @if (f().axe) { <button class="lien" (click)="maj({ axe: null })">Tous les axes</button> }
            </details>
            <details open><summary>Année</summary>
              @for (x of r.facettes.annee; track x.valeur) {
                <label class="fc"><input type="radio" name="annee" [checked]="f().anneeMin === +x.valeur && f().anneeMax === +x.valeur"
                       (change)="maj({ anneeMin: +x.valeur, anneeMax: +x.valeur })" /><span>{{ x.valeur }}</span><span class="n">{{ x.nombre }}</span></label>
              }
              @if (f().anneeMin) { <button class="lien" (click)="maj({ anneeMin: null, anneeMax: null })">Toutes les années</button> }
            </details>
            <details open><summary>Langue</summary>
              @for (x of r.facettes.langue; track x.valeur) {
                <label class="fc"><input type="radio" name="langue" [checked]="f().langue === x.valeur" (change)="maj({ langue: x.valeur })" />
                  <span>{{ langues[x.valeur] ?? x.valeur }}</span><span class="n">{{ x.nombre }}</span></label>
              }
              @if (f().langue) { <button class="lien" (click)="maj({ langue: '' })">Toutes les langues</button> }
            </details>
          }
          <a routerLink="/thematiques" class="btn btn-ghost btn-sm" style="margin-top:12px"><span class="mi sm">hub</span> Explorer par thématique</a>
        </aside>

        <section aria-live="polite" [attr.aria-busy]="charge()">
          @if (f().chercheur) {
            <div class="chips" style="margin-bottom:10px"><span class="chip chip-green">Documents de {{ nomChercheur() || 'ce chercheur' }}
              <button class="lien" (click)="maj({ chercheur: null })" aria-label="Retirer le filtre chercheur">✕</button></span></div>
          }
          @if (erreur()) { <div class="alert alert-error"><span class="mi sm">error</span> {{ erreur() }}</div> }
          @if (rep(); as r) {
            <div class="tete">
              <span class="small muted">
                {{ r.total }} résultat{{ r.total > 1 ? 's' : '' }}@if (r.q) { pour « {{ r.q }} »} · {{ r.dureeMs }} ms · mode {{ modesLib[r.mode] }}
              </span>
              <select class="form-control tri" aria-label="Trier" [ngModel]="f().tri ?? ''" (ngModelChange)="maj({ tri: $event })">
                <option value="">Pertinence</option><option value="annee">Année</option><option value="titre">Titre</option>
              </select>
            </div>
            @for (x of r.resultats; track x.id) {
              <article class="res">
                <h2><a [routerLink]="['/documents', x.id]" (click)="clic()">{{ x.titre }}</a></h2>
                <div class="meta">
                  @if (x.auteurs) { <span>{{ x.auteurs }}</span> }
                  @if (x.annee) { <span>@if (x.auteurs) { · }{{ x.annee }}</span> }
                </div>
                <div class="chips">
                  <span class="chip chip-blue">{{ types[x.type] }}</span>
                  @for (a of x.axeIds; track a) { <a class="chip chip-green" (click)="maj({ axe: a })" role="button" tabindex="0">{{ nomAxe(a) }}</a> }
                  @if (x.langue) { <span class="chip">{{ x.langue | uppercase }}</span> }
                  @if (x.visibilite === 'INTERNE' || x.visibilite === 'PRIVE') { <span class="chip chip-gold">{{ x.visibilite === 'INTERNE' ? 'Interne' : 'Privé' }}</span> }
                </div>
                <p class="extrait"><app-surlignage [segments]="x.extrait" />
                  @if (x.pageDebut) { <span class="page">p. {{ x.pageDebut }}@if (x.pageFin && x.pageFin !== x.pageDebut) {–{{ x.pageFin }}}</span> }
                </p>
                <div class="actions-res">
                  <a [routerLink]="['/documents', x.id]" class="btn btn-ghost btn-sm" (click)="clic()"><span class="mi sm">description</span> Fiche</a>
                  @if (x.pdfDisponible) { <a [href]="pdf(x)" target="_blank" rel="noopener" class="btn btn-ghost btn-sm" (click)="clic()"><span class="mi sm">picture_as_pdf</span> PDF</a> }
                  <a [routerLink]="['/documents', x.id]" fragment="similaires" class="btn btn-ghost btn-sm"><span class="mi sm">hub</span> Similaires</a>
                  <button class="btn btn-ghost btn-sm" (click)="basculer(x.id)" [attr.aria-expanded]="ouvert() === x.id" [attr.aria-controls]="'pq-' + x.id">
                    <span class="mi sm">help_outline</span> Pourquoi ce résultat ?</button>
                </div>
                @if (ouvert() === x.id) {
                  <div class="pourquoi" [id]="'pq-' + x.id">
                    <div><strong>Termes trouvés :</strong> {{ x.pourquoi.termesTrouves.join(', ') || 'aucun mot exact (correspondance par le sens)' }}</div>
                    @if (x.pourquoi.conceptsTrouves.length) { <div><strong>Termes du lexique (synonymes, autre langue) :</strong> {{ x.pourquoi.conceptsTrouves.join(', ') }}</div> }
                    @if (x.pourquoi.passageSemantique) {
                      <div><strong>Passage proche par le sens</strong> @if (x.pourquoi.pagePassageSemantique) { (p. {{ x.pourquoi.pagePassageSemantique }}) } :
                        <em><app-surlignage [segments]="x.pourquoi.passageSemantique" /></em></div>
                    }
                    <div class="contrib">
                      <span>Lexical : {{ x.pourquoi.contribution.rangLexical ? 'rang ' + x.pourquoi.contribution.rangLexical + ' (BM25 ' + x.pourquoi.contribution.scoreLexical + ')' : '—' }}</span>
                      <span>Sémantique : {{ x.pourquoi.contribution.rangSemantique ? 'rang ' + x.pourquoi.contribution.rangSemantique + ' (cosinus ' + x.pourquoi.contribution.scoreSemantique + ')' : '—' }}</span>
                      <span>Score final : {{ x.pourquoi.contribution.scoreFinal }} · {{ x.pourquoi.contribution.methode }}</span>
                    </div>
                    @if (x.pourquoi.themes.length) {
                      <div><strong>Thèmes associés :</strong>
                        @for (t of x.pourquoi.themes; track t) { <a class="chip" [routerLink]="['/recherche']" [queryParams]="{ q: t }">{{ t }}</a> }
                      </div>
                    }
                  </div>
                }
              </article>
            } @empty {
              @if (!charge()) {
                <div class="card card-body vide">
                  <p><strong>Aucun document ne correspond à cette recherche.</strong></p>
                  @if (r.suggestions; as s) {
                    @if (s.reformulations.length) {
                      <p>Essayez : @for (q of s.reformulations; track q) { <a class="chip chip-blue" [routerLink]="['/recherche']" [queryParams]="{ q, mode: f().mode }">{{ q }}</a> }</p>
                    }
                    @if (s.themesProches.length) {
                      <p>Thèmes proches : @for (t of s.themesProches; track t) { <a class="chip" [routerLink]="['/recherche']" [queryParams]="{ q: t }">{{ t }}</a> }</p>
                    }
                    @if (s.essayerSemantique) {
                      <p><button class="btn btn-primary btn-sm" (click)="maj({ mode: 'semantique' })"><span class="mi sm">psychology</span> Chercher par le sens (mode sémantique)</button></p>
                    }
                  }
                </div>
              }
            }
            @if (r.pages > 1) {
              <nav class="pager" aria-label="Pagination">
                <button class="btn btn-ghost btn-sm" [disabled]="r.page === 0" (click)="aller(r.page - 1)" aria-label="Page précédente"><span class="mi sm">chevron_left</span></button>
                @for (n of numeros(); track n) {
                  <button class="btn btn-ghost btn-sm" [class.on]="n === r.page" [attr.aria-current]="n === r.page ? 'page' : null" (click)="aller(n)">{{ n + 1 }}</button>
                }
                <button class="btn btn-ghost btn-sm" [disabled]="r.page >= r.pages - 1" (click)="aller(r.page + 1)" aria-label="Page suivante"><span class="mi sm">chevron_right</span></button>
              </nav>
            }
          } @else if (charge()) { <p class="muted">Recherche…</p> }
        </section>
      </div>
    </div>
  `,
  styles: [`
    .barre { display:flex; flex-wrap:wrap; gap:10px; align-items:center; margin-top:18px; }
    .champ { position:relative; flex:1 1 420px; display:flex; align-items:center; gap:8px; background:var(--surface); border:1px solid var(--border-strong);
             border-radius:12px; padding:0 14px; box-shadow:var(--shadow); }
    .champ input { flex:1; border:none; outline:none; background:transparent; padding:13px 0; font-size:15px; }
    .props { position:absolute; left:0; right:0; top:100%; margin-top:4px; list-style:none; background:var(--surface); border:1px solid var(--border-strong);
             border-radius:10px; box-shadow:var(--shadow); z-index:20; overflow:hidden; }
    .props li { padding:9px 14px; cursor:pointer; }
    .props li.on, .props li:hover { background:var(--surface2); }
    .modes { display:flex; gap:4px; background:var(--surface2); border-radius:10px; padding:3px; }
    .mode { padding:7px 11px; border-radius:8px; cursor:pointer; font-size:13px; color:var(--text-soft); }
    .mode input { position:absolute; opacity:0; width:1px; height:1px; }
    .mode.on { background:var(--surface); color:var(--accent-strong); font-weight:600; box-shadow:0 1px 2px rgba(0,0,0,.08); }
    .mode:focus-within { box-shadow:var(--ring); }
    .layout { display:grid; grid-template-columns:250px 1fr; gap:28px; align-items:start; }
    .facettes { position:sticky; top:90px; }
    .fh { display:flex; justify-content:space-between; align-items:center; margin-bottom:8px; }
    details { border-bottom:1px solid var(--border); padding:10px 0; }
    summary { cursor:pointer; font-weight:600; font-size:13px; margin-bottom:6px; }
    .fc { display:grid; grid-template-columns:auto 1fr auto; gap:8px; align-items:center; font-size:13px; padding:3px 0; cursor:pointer; }
    .fc .n { color:var(--muted); font-size:12px; }
    .lien { background:none; border:none; color:var(--accent-strong); cursor:pointer; font-size:12.5px; padding:2px 0; }
    .ouvrir-filtres { display:none; }
    .tete { display:flex; justify-content:space-between; align-items:center; margin-bottom:14px; gap:12px; }
    .tri { width:auto; }
    .res { padding:18px 0; border-bottom:1px solid var(--border); }
    .res h2 { font-size:17px; font-family:var(--font-body); font-weight:650; line-height:1.35; margin-bottom:4px; }
    .res h2 a { color:var(--accent-strong); }
    .res h2 a:hover { text-decoration:underline; }
    .meta { color:var(--text-soft); font-size:13px; margin-bottom:6px; }
    .chips { margin-bottom:8px; }
    .chips a.chip { cursor:pointer; }
    .extrait { font-size:14px; color:var(--text-soft); line-height:1.6; }
    .page { margin-left:8px; font-size:12px; color:var(--muted); white-space:nowrap; }
    .actions-res { display:flex; flex-wrap:wrap; gap:4px; margin-top:8px; }
    .pourquoi { margin-top:10px; padding:12px 14px; background:var(--surface2); border-radius:10px; font-size:13px; display:flex; flex-direction:column; gap:6px; }
    .contrib { display:flex; flex-wrap:wrap; gap:6px 18px; color:var(--text-soft); }
    .vide p { margin-bottom:8px; }
    @media (max-width: 900px) {
      .layout { grid-template-columns:1fr; }
      .ouvrir-filtres { display:inline-flex; }
      .facettes { display:none; position:static; }
      .facettes.ouvert { display:block; }
    }
  `],
})
export class SiteRechercheComponent {
  private svc = inject(RechercheService);
  private router = inject(Router);
  private route = inject(ActivatedRoute);
  private seo = inject(SeoService);
  private chercheurs = inject(ChercheurService);
  types: Record<string, string | undefined> = TYPES_DOCUMENT;
  langues: Record<string, string | undefined> = LANGUES;
  modes = Object.entries(MODES) as [ModeRecherche, string][];
  modesLib = MODES;
  f = signal<FiltresRecherche>({ mode: 'hybride', page: 0, taille: 10 });
  rep = signal<ReponseRecherche | null>(null);
  axes = signal<{ id: number; nom: string }[]>([]);
  charge = signal(false);
  erreur = signal('');
  ouvert = signal<number | null>(null);
  propositions = signal<string[]>([]);
  choix = signal(-1);
  filtresOuverts = signal(false);
  saisie = '';
  frappe$ = new Subject<string>();
  numeros = computed(() => Array.from({ length: this.rep()?.pages ?? 0 }, (_, i) => i));
  nbFiltres = computed(() => { const f = this.f(); return (f.type?.length ?? 0) + (f.axe ? 1 : 0) + (f.anneeMin ? 1 : 0) + (f.langue ? 1 : 0); });

  constructor() {
    inject(SiteService).axes().subscribe(d => this.axes.set(d));
    this.frappe$.pipe(debounceTime(150), distinctUntilChanged(),
      switchMap(q => q.trim().length >= 2 ? this.svc.suggestions(q.trim()) : of([]))).subscribe(p => { this.propositions.set(p); this.choix.set(-1); });
    // L'URL est la source de vérité : requête, mode et filtres sont partageables (§27.1)
    this.route.queryParamMap.subscribe(qp => {
      const n = (k: string) => qp.get(k) ? Number(qp.get(k)) : null;
      const f: FiltresRecherche = {
        q: qp.get('q') ?? '', mode: (qp.get('mode') as ModeRecherche) ?? 'hybride', type: qp.getAll('type'), axe: n('axe'),
        anneeMin: n('anneeMin'), anneeMax: n('anneeMax'), langue: qp.get('langue') ?? '', tri: qp.get('tri') ?? '', page: n('page') ?? 0, taille: 10, chercheur: n('chercheur'),
      };
      this.saisie = f.q ?? '';
      this.f.set(f);
    });
    effect(() => { const f = this.f(); untracked(() => this.charger(f)); });
  }

  private charger(f: FiltresRecherche) {
    this.charge.set(true);
    this.ouvert.set(null);
    this.seo.definir(f.q ? `Recherche : ${f.q}` : 'Recherche dans les travaux', 'Moteur de recherche documentaire du laboratoire LIMTIC : articles, thèses et mémoires.');
    if (f.chercheur && !this.nomChercheur()) this.chercheurs.getById(f.chercheur).subscribe({ next: c => this.nomChercheur.set(c.prenom + ' ' + c.nom), error: () => {} });
    this.svc.rechercher(f).subscribe({
      next: r => { this.rep.set(r); this.charge.set(false); this.erreur.set(''); },
      error: e => { this.charge.set(false); this.erreur.set(messageErreur(e)); },
    });
  }

  private naviguer(f: FiltresRecherche) {
    const { taille, ...reste } = f;
    const qp: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(reste)) qp[k] = v === '' || v === null || (Array.isArray(v) && !v.length) || (k === 'page' && v === 0) || (k === 'mode' && v === 'hybride') ? null : v;
    this.router.navigate(['/recherche'], { queryParams: qp });
  }

  lancer() { this.propositions.set([]); this.naviguer({ ...this.f(), q: this.saisie.trim(), page: 0 }); }
  prendre(p: string) { this.saisie = p; this.lancer(); }
  maj(m: Partial<FiltresRecherche>) { this.naviguer({ ...this.f(), q: this.saisie.trim() || this.f().q, ...m, page: 0 }); }
  aller(p: number) { this.naviguer({ ...this.f(), page: p }); window.scrollTo({ top: 0, behavior: 'smooth' }); }
  effacer() { this.naviguer({ q: this.f().q, mode: this.f().mode, page: 0 }); }
  nomChercheur = signal('');
  basculerType(t: string) {
    const l = this.f().type ?? [];
    this.maj({ type: l.includes(t) ? l.filter(x => x !== t) : [...l, t] });
  }
  basculer(id: number) { this.ouvert.set(this.ouvert() === id ? null : id); }
  nomAxe(id: number) { return this.axes().find(a => a.id === id)?.nom ?? 'Axe ' + id; }
  pdf(x: ResultatRecherche) { return this.svc.urlPdf(x.id); }
  clic() { const j = this.rep()?.journalId; if (j) this.svc.clic(j).subscribe({ error: () => {} }); }

  clavier(e: KeyboardEvent) {
    const n = this.propositions().length;
    if (!n) return;
    if (e.key === 'ArrowDown') { e.preventDefault(); this.choix.set((this.choix() + 1) % n); }
    else if (e.key === 'ArrowUp') { e.preventDefault(); this.choix.set((this.choix() - 1 + n) % n); }
    else if (e.key === 'Enter' && this.choix() >= 0) { e.preventDefault(); this.prendre(this.propositions()[this.choix()]); }
    else if (e.key === 'Escape') this.propositions.set([]);
  }
}
