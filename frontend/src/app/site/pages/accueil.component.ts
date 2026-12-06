import { Component, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { SiteService } from '../../core/services/site.service';
import { AuthService } from '../../core/services/auth.service';
import { Accueil, ETATS_EVENEMENT, TYPES_EVENEMENT } from '../../core/models/site.model';
import { TYPES_PUBLICATION } from '../../core/models/chercheur.model';
import { ClassementBadgeComponent } from '../../shared/classement-badge.component';
import { SeoService } from '../../shared/seo.service';

/** Page d'accueil (§3.1) : présentation, accès rapides, statistiques, fil d'actualités et agenda. */
@Component({
  selector: 'app-site-accueil',
  imports: [RouterLink, DatePipe, ClassementBadgeComponent],
  template: `
    <section class="hero">
      <div class="site-wrap hero-in">
        <div>
          <div class="hero-badge"><span class="mi sm">school</span> ISI · Université de Tunis El Manar</div>
          <h1 class="hero-title">Laboratoire <span>LIMTIC</span></h1>
          <p class="hero-sub">{{ a()?.site?.nomComplet ?? site.site()?.nomComplet }}</p>
          <p class="hero-desc">{{ a()?.site?.presentation }}</p>
          <form class="hero-search" role="search" (submit)="$event.preventDefault(); chercher(hq.value)">
            <span class="mi" aria-hidden="true">search</span>
            <input #hq type="search" placeholder="Chercher un travail du laboratoire : « imagerie médicale », « speech recognition »…" aria-label="Rechercher dans les travaux du laboratoire" />
            <button class="btn btn-primary btn-sm" type="submit">Rechercher</button>
          </form>
          <div class="row hero-cta">
            <a routerLink="/publications" class="btn btn-primary btn-lg"><span class="mi sm">explore</span> Explorer la plateforme</a>
            <a routerLink="/collaborations" class="btn btn-outline btn-lg"><span class="mi sm">hub</span> Réseau de collaborations</a>
            <a routerLink="/laboratoire" class="btn btn-ghost btn-lg">Le mot du directeur</a>
          </div>
        </div>
        <div class="hero-visuel" aria-hidden="true">
          <div class="orbite o1"></div><div class="orbite o2"></div>
          <div class="hero-logo"><img src="logos/limtic.png" alt="" /></div>
          <span class="bulle b1"><span class="mi sm">article</span> Publications</span>
          <span class="bulle b2"><span class="mi sm">travel_explore</span> Moteur local</span>
          <span class="bulle b3"><span class="mi sm">groups</span> Chercheurs</span>
        </div>
      </div>
    </section>

    <div class="site-wrap">
      @if (erreur()) { <div class="alert alert-warn" style="margin-top:24px"><span class="mi sm">cloud_off</span> {{ erreur() }}</div> }

      @if (a(); as a) {
        <section class="kpi-row stats" aria-label="Le laboratoire en chiffres">
          @for (k of [
            { v: a.stats.chercheurs, l: 'Chercheurs permanents', u: '/chercheurs' },
            { v: a.stats.publications, l: 'Publications', u: '/publications' },
            { v: a.stats.doctorants, l: 'Doctorants en cours', u: '/doctorants' },
            { v: a.stats.projetsEnCours, l: 'Projets en cours', u: '/axes' }
          ]; track k.l) {
            <a class="kpi card-link" [routerLink]="k.u"><div class="v">{{ k.v }}</div><div class="l">{{ k.l }}</div></a>
          }
        </section>

        <section class="quick" aria-label="Accès rapide">
          @for (q of acces; track q.u) {
            <a class="q card-link" [routerLink]="q.u"><span class="mi">{{ q.i }}</span><div><strong>{{ q.t }}</strong><div class="small muted">{{ q.d }}</div></div></a>
          }
        </section>

        <div class="two">
          <section>
            <div class="sec-head"><h2>Dernières publications</h2><a routerLink="/publications" class="btn btn-ghost btn-sm">Tout voir</a></div>
            <div class="card card-body">
              @for (p of a.dernieresPublications; track p.id) {
                <div class="pub-item">
                  <div class="pi-title"><a [routerLink]="['/publications', p.id]">{{ p.titre }}</a></div>
                  <div class="pi-authors">{{ p.auteursTexte || noms(p) }}</div>
                  @if (p.venue) { <div class="pi-venue">{{ p.venue }}</div> }
                  <div class="pi-meta"><span class="chip chip-blue">{{ p.annee }}</span>
                    @if (p.type) { <span class="chip">{{ types[p.type] }}</span> }
                    <app-classement [classement]="p.classement" [source]="p.sourceClassement" [facteurImpact]="p.facteurImpact" /></div>
                </div>
              } @empty { <p class="muted">Aucune publication.</p> }
            </div>
          </section>
          <aside>
            <div class="sec-head"><h2>Agenda</h2><a routerLink="/evenements" class="btn btn-ghost btn-sm">Tous les événements</a></div>
            <div class="card card-body agenda">
              @for (e of a.prochainsEvenements; track e.id) {
                <a class="ag" [routerLink]="['/evenements', e.id]">
                  <div class="date-block">
                    @if (e.dateDebut) { <span class="d">{{ e.dateDebut | date:'d' }}</span><span class="m">{{ e.dateDebut | date:'MMM y' }}</span> }
                    @else { <span class="d">{{ e.annee }}</span> }
                  </div>
                  <div><div style="font-weight:600;line-height:1.35">{{ e.titre }}</div>
                    <div class="small muted">{{ typesEv[e.type] }} · {{ e.lieu }}</div>
                    <span class="chip" [class]="'chip ' + etats[e.etat].chip" style="margin-top:4px">{{ etats[e.etat].l }}</span></div>
                </a>
              } @empty { <p class="muted small">Aucun événement programmé.</p> }
            </div>
            <div class="sec-head" style="margin-top:22px"><h2>Axes de recherche</h2></div>
            <div class="stack">
              @for (x of a.axes; track x.id) {
                <a class="card card-body card-link axe" [routerLink]="['/axes', x.id]">
                  <div style="font-weight:600">{{ x.nom }}</div>
                  <div class="small muted">{{ x.nbChercheurs }} chercheurs · {{ x.nbPublications }} publications</div>
                </a>
              }
            </div>
          </aside>
        </div>
      } @else if (!erreur()) {
        <div class="skeleton" style="height:320px;border-radius:14px;margin-top:24px"></div>
      }
    </div>
  `,
  styles: [`
    .hero { padding:clamp(40px,7vw,76px) 0 40px; border-bottom:1px solid var(--border); overflow:hidden;
      background: radial-gradient(ellipse 60% 70% at 15% 0%, rgba(23,128,58,.14), transparent 65%),
                  radial-gradient(ellipse 40% 50% at 90% 20%, rgba(124,190,60,.16), transparent 60%); }
    .hero-in > div:first-child { animation: fadeInUp .6s var(--ease-out) both; }
    .hero-visuel { position:relative; display:flex; align-items:center; justify-content:center; min-height:320px; animation: popIn .7s .15s var(--ease-out) both; }
    .orbite { position:absolute; border:1.5px dashed rgba(23,128,58,.28); border-radius:50%; animation: tourne 40s linear infinite; }
    .o1 { width:340px; height:340px; } .o2 { width:250px; height:250px; animation-direction:reverse; animation-duration:28s; }
    @keyframes tourne { to { transform: rotate(360deg); } }
    .bulle { position:absolute; display:inline-flex; gap:6px; align-items:center; background:#fff; border:1px solid var(--border); border-radius:20px;
      padding:6px 12px; font-size:12.5px; font-weight:600; color:var(--brand-navy); box-shadow:0 10px 24px -12px rgba(15,43,46,.35); animation: floaty 5s ease-in-out infinite; }
    .bulle .mi { color:var(--accent); }
    .b1 { top:6%; left:2%; } .b2 { bottom:10%; right:0; animation-delay:-1.6s; } .b3 { bottom:2%; left:10%; animation-delay:-3.2s; }
    .hero-in { display:grid; grid-template-columns:1.5fr 1fr; gap:36px; align-items:center; }
    .hero-badge { display:inline-flex; gap:6px; align-items:center; font-size:12.5px; color:var(--accent-strong); background:rgba(23,128,58,.1);
      border:1px solid rgba(23,128,58,.25); border-radius:20px; padding:4px 12px; margin-bottom:16px; }
    .hero-title { font-family:var(--font-display); font-weight:400; font-size:clamp(36px,5.5vw,60px); line-height:1.05; }
    .hero-title span { color:var(--brand-green-strong); }
    .hero-search { display:flex; align-items:center; gap:8px; background:var(--surface); border:1px solid var(--border-strong); border-radius:12px;
      padding:6px 6px 6px 14px; margin:4px 0 18px; box-shadow:var(--shadow); max-width:640px; }
    .hero-search input { flex:1; border:0; outline:0; background:transparent; padding:8px 0; font-size:14.5px; min-width:0; }
    .hero-search:focus-within { box-shadow:var(--ring); }
    .hero-sub { color:var(--text-soft); font-size:16px; margin:10px 0 14px; max-width:620px; }
    .hero-desc { color:var(--muted); line-height:1.75; margin-bottom:24px; max-width:660px; }
    .btn-lg { padding:11px 18px; font-size:14px; }
    .hero-logo { position:relative; background:#fff; border-radius:22px; padding:26px; width:min(300px,80%); box-shadow:0 24px 60px -24px rgba(15,43,46,.55); animation: floaty 6s ease-in-out infinite; }
    .hero-logo img { width:100%; height:auto; display:block; }
    .stats { margin:28px 0 18px; }
    .quick { display:grid; grid-template-columns:repeat(auto-fit,minmax(210px,1fr)); gap:12px; margin-bottom:34px; }
    .q { display:flex; gap:12px; align-items:center; background:var(--surface); border:1px solid var(--border); border-radius:var(--radius); padding:14px 16px; }
    .q .mi { color:var(--accent); font-size:26px; }
    .two { display:grid; grid-template-columns:1.6fr 1fr; gap:24px; padding-bottom:56px; }
    .sec-head { display:flex; align-items:center; justify-content:space-between; margin-bottom:10px; }
    .sec-head h2 { font-family:var(--font-display); font-weight:400; font-size:24px; }
    .agenda { display:flex; flex-direction:column; gap:14px; }
    .ag { display:flex; gap:12px; align-items:flex-start; }
    .ag:hover div > div:first-child { color:var(--accent); }
    @media (max-width: 900px) {
      .hero-in, .two { grid-template-columns:1fr; }
      .hero-in { text-align:center; }
      .hero-in > div:first-child { order:2; } .hero-visuel { order:1; min-height:230px; }
      .o1 { width:240px; height:240px; } .o2 { width:180px; height:180px; } .hero-logo { width:200px; padding:18px; }
      .hero-sub, .hero-desc, .hero-search { margin-left:auto; margin-right:auto; }
      .hero-desc { display:-webkit-box; -webkit-line-clamp:3; -webkit-box-orient:vertical; overflow:hidden; }
      .hero-cta { justify-content:center; } .hero-cta .btn { flex:1 1 100%; justify-content:center; }
      .hero-cta .btn-ghost { display:none; }
    }
  `],
})
export class SiteAccueilComponent {
  site = inject(SiteService);
  auth = inject(AuthService);
  private seo = inject(SeoService);
  a = signal<Accueil | null>(null);
  erreur = signal('');
  types = TYPES_PUBLICATION;
  typesEv = TYPES_EVENEMENT;
  etats = ETATS_EVENEMENT;
  acces = [
    { u: '/chercheurs', i: 'groups', t: 'Chercheurs', d: 'Membres permanents et leurs travaux' },
    { u: '/publications', i: 'article', t: 'Publications', d: 'Journaux et conférences classés' },
    { u: '/evenements', i: 'event', t: 'Événements', d: 'Journées, séminaires, conférences' },
    { u: '/axes', i: 'hub', t: 'Axes de recherche', d: 'Thématiques et projets' },
  ];

  private router = inject(Router);
  chercher(q: string) { this.router.navigate(['/recherche'], { queryParams: q.trim() ? { q: q.trim() } : {} }); }

  constructor() {
    this.site.accueil().subscribe({
      next: a => { this.a.set(a); this.seo.definir(null, a.site.seoDescription ?? a.site.presentation); },
      error: () => this.erreur.set('Le serveur ne répond pas : les données du laboratoire ne peuvent pas être affichées.'),
    });
  }
  noms(p: { chercheurs: { nom: string; prenom: string }[] }) { return p.chercheurs.map(c => `${c.prenom} ${c.nom}`).join(', '); }
}
