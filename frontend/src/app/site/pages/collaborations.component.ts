import { Component, PLATFORM_ID, computed, inject, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { ChercheurService } from '../../core/services/chercheur.service';
import { SiteService } from '../../core/services/site.service';
import { Chercheur, Publication } from '../../core/models/chercheur.model';
import { SeoService } from '../../shared/seo.service';

interface Noeud { id: number; nom: string; equipe: string; pubs: number; x: number; y: number; vx: number; vy: number; r: number; couleur: string; }
interface Lien { a: Noeud; b: Noeud; poids: number; titres: string[]; }

/** Palette catégorielle validée (ordre fixe) ; gris réservé à « non rattaché ». */
const PALETTE = ['#257de0', '#f47230', '#00b894', '#f2a600', '#ee7fac', '#6a4ce2'];
const GRIS = '#9aa6a3';
const L = 900, H = 620;

/**
 * Réseau de co-publications : un nœud par chercheur, un lien quand deux chercheurs du
 * laboratoire signent une même publication. Mise en page par forces calculée localement
 * (aucune bibliothèque externe), rendue en SVG.
 */
@Component({
  selector: 'app-site-collaborations',
  imports: [RouterLink],
  template: `
    <div class="site-hero-mini">
      <div class="site-wrap">
        <div class="crumbs"><a routerLink="/">Accueil</a> / Réseau de collaborations</div>
        <h1>Réseau de collaborations</h1>
        <p>Qui publie avec qui au LIMTIC ? Chaque lien relie deux chercheurs qui cosignent au moins une publication ; son épaisseur suit le nombre de publications communes.</p>
      </div>
    </div>

    <div class="site-wrap body">
      @if (charge()) {
        <div class="grid">
          <div class="card graphe">
            <div class="legende" role="list" aria-label="Équipes">
              @for (e of equipes(); track e.nom) {
                <button type="button" role="listitem" class="leg" [class.off]="equipeActive() && equipeActive() !== e.nom"
                        (click)="equipeActive.set(equipeActive() === e.nom ? null : e.nom)">
                  <span class="pt" [style.background]="e.couleur"></span>{{ e.nom }} <b>{{ e.n }}</b>
                </button>
              }
            </div>
            <svg [attr.viewBox]="'0 0 ' + W + ' ' + Hh" role="img" aria-label="Graphe des co-publications entre chercheurs du laboratoire">
              <g class="liens">
                @for (l of liens(); track $index) {
                  <line [attr.x1]="l.a.x" [attr.y1]="l.a.y" [attr.x2]="l.b.x" [attr.y2]="l.b.y"
                        [attr.stroke-width]="1 + l.poids * 1.2" [class.fort]="estLie(l)" [class.attenue]="attenue(l)"
                        [style.animation-delay.ms]="$index * 12" />
                }
              </g>
              <g class="noeuds">
                @for (n of noeuds(); track n.id) {
                  <g class="n" [attr.transform]="'translate(' + n.x + ',' + n.y + ')'" tabindex="0"
                     [class.attenue]="nAttenue(n)" [class.sel]="survol()?.id === n.id"
                     (mouseenter)="survol.set(n)" (mouseleave)="survol.set(null)" (focus)="survol.set(n)" (blur)="survol.set(null)"
                     (click)="ouvrir(n)" (keydown.enter)="ouvrir(n)" [attr.aria-label]="n.nom + ', ' + n.pubs + ' publications'"
>
                    <g class="apparait" [style.animation-delay.ms]="200 + $index * 15">
                    <circle class="hit" [attr.r]="n.r + 8" />
                    <circle [attr.r]="n.r" [attr.fill]="n.couleur" />
                    @if (n.pubs >= seuilEtiquette() || survol()?.id === n.id) {
                      <text [attr.y]="-n.r - 5" text-anchor="middle">{{ n.nom }}</text>
                    }
                    </g>
                  </g>
                }
              </g>
            </svg>
            @if (survol(); as s) {
              <div class="tip" [style.left.%]="s.x / W * 100" [style.top.%]="s.y / Hh * 100">
                <b>{{ s.nom }}</b><span>{{ s.equipe }}</span>
                <span>{{ s.pubs }} publication(s) · {{ voisins(s).length }} co-auteur(s) interne(s)</span>
              </div>
            }
            <p class="aide"><span class="mi sm">touch_app</span> Survolez un chercheur pour voir ses liens, cliquez pour ouvrir sa page. Cliquez une équipe pour l'isoler.</p>
          </div>

          <aside class="cote">
            <div class="card kpis">
              <div><b>{{ noeuds().length }}</b><span>chercheurs reliés</span></div>
              <div><b>{{ liens().length }}</b><span>paires de co-auteurs</span></div>
              <div><b>{{ pctCollab() }} %</b><span>des publications sont cosignées</span></div>
            </div>
            <div class="card">
              <h2>Collaborations les plus fortes</h2>
              <ol class="top">
                @for (l of topLiens(); track $index) {
                  <li><span>{{ l.a.nom }} <span class="mi sm">sync_alt</span> {{ l.b.nom }}</span><b>{{ l.poids }}</b></li>
                }
              </ol>
            </div>
            <div class="card">
              <h2>Chercheurs les plus connectés</h2>
              <ol class="top">
                @for (n of hubs(); track n.id) {
                  <li><a [routerLink]="['/chercheurs', n.id]">{{ n.nom }}</a><b>{{ voisins(n).length }}</b></li>
                }
              </ol>
            </div>
          </aside>
        </div>

        <details class="card table-vue">
          <summary>Voir les données sous forme de tableau</summary>
          <table class="table">
            <thead><tr><th>Chercheur</th><th>Chercheur</th><th>Publications communes</th></tr></thead>
            <tbody>
              @for (l of trieLiens(); track $index) { <tr><td>{{ l.a.nom }}</td><td>{{ l.b.nom }}</td><td>{{ l.poids }}</td></tr> }
            </tbody>
          </table>
        </details>
      } @else {
        <div class="skeleton" style="height:520px;border-radius:14px"></div>
      }
    </div>
  `,
  styles: [`
    .body { padding:24px 0 56px; }
    .grid { display:grid; grid-template-columns:minmax(0,1fr) 300px; gap:20px; align-items:start; }
    .graphe { position:relative; padding:16px; overflow:hidden; }
    .cote .card { padding:16px 18px; }
    svg { width:100%; height:auto; display:block; }
    .liens line { stroke:#9fb5ae; stroke-linecap:round; opacity:.55; stroke-dasharray:400; stroke-dashoffset:400;
      animation: drawLine .9s var(--ease-out) forwards; transition:opacity .2s, stroke .2s; }
    .liens line.fort { stroke:var(--accent); opacity:.95; }
    .liens line.attenue { opacity:.08; }
    .n { cursor:pointer; outline:none; transition:opacity .2s; }
    .apparait { opacity:0; animation: noeudIn .5s var(--ease-out) forwards; }
    @keyframes noeudIn { from { opacity:0; } to { opacity:1; } }
    .n circle:not(.hit) { stroke:#fff; stroke-width:2; transition: transform .2s var(--ease-out); }
    .n .hit { fill:transparent; }
    .n:hover circle:not(.hit), .n.sel circle:not(.hit), .n:focus-visible circle:not(.hit) { transform:scale(1.25); }
    .n text { font-size:11px; fill:var(--text); paint-order:stroke; stroke:#fff; stroke-width:3px; pointer-events:none; }
    .n.attenue { opacity:.15; }
    .legende { display:flex; flex-wrap:wrap; gap:6px; margin-bottom:6px; }
    .leg { display:inline-flex; align-items:center; gap:6px; font-size:12px; border:1px solid var(--border); background:var(--surface);
      border-radius:20px; padding:4px 10px; cursor:pointer; color:var(--text); transition:opacity .2s; }
    .leg b { color:var(--muted); font-weight:600; }
    .leg.off { opacity:.4; }
    .pt { width:10px; height:10px; border-radius:50%; }
    .tip { position:absolute; transform:translate(-50%, calc(-100% - 22px)); background:#0f2b2e; color:#fff; border-radius:10px;
      padding:8px 11px; font-size:12px; display:flex; flex-direction:column; gap:2px; pointer-events:none; white-space:nowrap;
      box-shadow:0 10px 30px -10px rgba(0,0,0,.5); animation: popIn .15s ease-out; z-index:2; }
    .tip span { color:#c9d8d4; }
    .aide { font-size:12.5px; color:var(--muted); display:flex; gap:6px; align-items:center; margin-top:6px; }
    .cote { display:flex; flex-direction:column; gap:14px; }
    .cote h2 { font-size:14.5px; margin-bottom:8px; }
    .kpis { display:grid; gap:12px; }
    .kpis div { display:flex; align-items:baseline; gap:8px; }
    .kpis b { font-size:24px; color:var(--accent-strong); font-family:var(--font-display); font-weight:400; }
    .kpis span { color:var(--muted); font-size:13px; }
    .top { list-style:none; padding:0; margin:0; display:flex; flex-direction:column; gap:7px; font-size:13px; }
    .top li { display:flex; justify-content:space-between; gap:8px; }
    .top .mi { font-size:14px; color:var(--muted); vertical-align:-2px; }
    .top b { color:var(--accent-strong); }
    .table-vue { margin-top:20px; }
    .table-vue summary { cursor:pointer; font-weight:600; }
    .table-vue table { margin-top:10px; }
    @media (max-width: 960px) { .grid { grid-template-columns:1fr; } .n text { font-size:14px; } }
  `],
})
export class SiteCollaborationsComponent {
  private chercheurs = inject(ChercheurService);
  private site = inject(SiteService);
  private router = inject(Router);
  readonly W = L; readonly Hh = H;

  readonly charge = signal(false);
  readonly noeuds = signal<Noeud[]>([]);
  readonly liens = signal<Lien[]>([]);
  readonly survol = signal<Noeud | null>(null);
  readonly equipeActive = signal<string | null>(null);
  readonly pctCollab = signal(0);
  readonly equipes = signal<{ nom: string; couleur: string; n: number }[]>([]);

  readonly topLiens = computed(() => [...this.liens()].sort((x, y) => y.poids - x.poids).slice(0, 6));
  readonly trieLiens = computed(() => [...this.liens()].sort((x, y) => y.poids - x.poids || x.a.nom.localeCompare(y.a.nom)));
  readonly hubs = computed(() => [...this.noeuds()].sort((x, y) => this.voisins(y).length - this.voisins(x).length).slice(0, 6));
  readonly seuilEtiquette = computed(() => {
    const p = this.noeuds().map(n => n.pubs).sort((a, b) => b - a);
    return p[Math.min(p.length - 1, 9)] ?? 1;
  });

  constructor() {
    inject(SeoService).definir('Réseau de collaborations', 'Graphe des co-publications entre les chercheurs du laboratoire LIMTIC.');
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    forkJoin([this.chercheurs.getAll(), this.site.publications({ taille: 100 })])
      .subscribe(([cs, page]) => this.construire(cs, page.contenu));
  }

  private construire(cs: Chercheur[], pubs: Publication[]): void {
    const parId = new Map(cs.map(c => [c.id, c]));
    const nbPubs = new Map<number, number>();
    const paires = new Map<string, { a: number; b: number; titres: string[] }>();
    let cosignees = 0;
    for (const p of pubs) {
      const ids = [...new Set(p.chercheurs.map(a => a.id))].sort((a, b) => a - b);
      ids.forEach(i => nbPubs.set(i, (nbPubs.get(i) ?? 0) + 1));
      if (ids.length > 1) cosignees++;
      for (let i = 0; i < ids.length; i++) for (let j = i + 1; j < ids.length; j++) {
        const k = ids[i] + '-' + ids[j];
        const e = paires.get(k) ?? { a: ids[i], b: ids[j], titres: [] };
        e.titres.push(p.titre); paires.set(k, e);
      }
    }
    this.pctCollab.set(pubs.length ? Math.round(cosignees / pubs.length * 100) : 0);

    const relies = new Set<number>();
    paires.forEach(e => { relies.add(e.a); relies.add(e.b); });
    const nomsEquipes = [...new Set([...relies].map(i => parId.get(i)?.domaine?.nom ?? 'Non rattaché'))]
      .sort((a, b) => (a === 'Non rattaché' ? 1 : b === 'Non rattaché' ? -1 : a.localeCompare(b)));
    const couleur = new Map(nomsEquipes.map((n, i) => [n, n === 'Non rattaché' ? GRIS : PALETTE[i % PALETTE.length]]));

    // Position initiale déterministe : chaque équipe autour de son propre centre.
    const centres = new Map(nomsEquipes.map((n, i) => {
      const a = (i / nomsEquipes.length) * Math.PI * 2;
      return [n, { x: L / 2 + Math.cos(a) * 200, y: H / 2 + Math.sin(a) * 160 }];
    }));
    const noeuds: Noeud[] = [...relies].map((id, i) => {
      const c = parId.get(id);
      const equipe = c?.domaine?.nom ?? 'Non rattaché';
      const ct = centres.get(equipe)!;
      const pubsN = nbPubs.get(id) ?? 1;
      return {
        id, equipe, pubs: pubsN, couleur: couleur.get(equipe)!,
        nom: c ? `${c.prenom ?? ''} ${c.nom}`.trim() : '#' + id,
        x: ct.x + Math.cos(i * 2.4) * 40, y: ct.y + Math.sin(i * 2.4) * 40, vx: 0, vy: 0,
        r: 5 + Math.sqrt(pubsN) * 3,
      };
    });
    const parNoeud = new Map(noeuds.map(n => [n.id, n]));
    const liens: Lien[] = [...paires.values()].map(e => ({ a: parNoeud.get(e.a)!, b: parNoeud.get(e.b)!, poids: e.titres.length, titres: e.titres }));
    this.simuler(noeuds, liens, centres);

    this.equipes.set(nomsEquipes.map(n => ({ nom: n, couleur: couleur.get(n)!, n: noeuds.filter(x => x.equipe === n).length })));
    this.noeuds.set(noeuds); this.liens.set(liens); this.charge.set(true);
  }

  /** Simulation de forces simple : répulsion entre nœuds, ressorts sur les liens, attraction douce vers le centre d'équipe. */
  private simuler(ns: Noeud[], ls: Lien[], centres: Map<string, { x: number; y: number }>): void {
    for (let it = 0; it < 400; it++) {
      const t = 1 - it / 400;
      for (let i = 0; i < ns.length; i++) for (let j = i + 1; j < ns.length; j++) {
        const a = ns[i], b = ns[j];
        let dx = a.x - b.x, dy = a.y - b.y; const d2 = Math.max(dx * dx + dy * dy, 25);
        const f = 1800 / d2; const d = Math.sqrt(d2); dx /= d; dy /= d;
        a.vx += dx * f; a.vy += dy * f; b.vx -= dx * f; b.vy -= dy * f;
      }
      for (const l of ls) {
        const dx = l.b.x - l.a.x, dy = l.b.y - l.a.y; const d = Math.max(Math.hypot(dx, dy), 1);
        const f = (d - 70) * 0.02 * Math.min(l.poids, 3);
        l.a.vx += dx / d * f; l.a.vy += dy / d * f; l.b.vx -= dx / d * f; l.b.vy -= dy / d * f;
      }
      for (const n of ns) {
        const c = centres.get(n.equipe)!;
        n.vx += (c.x - n.x) * 0.006 + (L / 2 - n.x) * 0.002; n.vy += (c.y - n.y) * 0.006 + (H / 2 - n.y) * 0.002;
        n.x += Math.max(-12, Math.min(12, n.vx * t)); n.y += Math.max(-12, Math.min(12, n.vy * t));
        n.vx *= 0.6; n.vy *= 0.6;
        n.x = Math.max(30, Math.min(L - 30, n.x)); n.y = Math.max(30, Math.min(H - 20, n.y));
      }
    }
  }

  voisins(n: Noeud): Noeud[] { return this.liens().filter(l => l.a === n || l.b === n).map(l => (l.a === n ? l.b : l.a)); }
  estLie(l: Lien): boolean { const s = this.survol(); return !!s && (l.a === s || l.b === s); }
  attenue(l: Lien): boolean {
    const s = this.survol(), e = this.equipeActive();
    if (s) return !(l.a === s || l.b === s);
    return !!e && l.a.equipe !== e && l.b.equipe !== e;
  }
  nAttenue(n: Noeud): boolean {
    const s = this.survol(), e = this.equipeActive();
    if (s) return n !== s && !this.voisins(s).includes(n);
    return !!e && n.equipe !== e;
  }
  ouvrir(n: Noeud): void { this.router.navigate(['/chercheurs', n.id]); }
}
