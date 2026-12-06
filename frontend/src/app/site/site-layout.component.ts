import { Component, inject, signal } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs/operators';
import { AuthService } from '../core/services/auth.service';
import { SiteService } from '../core/services/site.service';

/** Gabarit du site public : en-tête institutionnel (logos LIMTIC et ISI), menu, pied de page. */
@Component({
  selector: 'app-site-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    <a class="skip" href="#contenu">Aller au contenu</a>
    <header class="sh">
      <div class="site-wrap sh-in">
        <a routerLink="/" class="brand" aria-label="Accueil du LIMTIC">
          <span class="plate"><img src="logos/limtic.png" alt="LIMTIC" height="34" /></span>
          <span class="plate hide-sm"><img src="logos/isi.png" alt="Institut Supérieur d'Informatique" height="34" /></span>
        </a>
        <button class="btn btn-ghost btn-icon burger" (click)="menu.set(!menu())" [attr.aria-expanded]="menu()" aria-controls="menu-site" aria-label="Menu">
          <span class="mi">{{ menu() ? 'close' : 'menu' }}</span>
        </button>
        @if (menu()) { <div class="voile" (click)="menu.set(false)"></div> }
        <nav id="menu-site" class="nav" [class.open]="menu()" aria-label="Navigation principale">
          <div class="nav-top"><img src="logos/limtic-blanc.png" alt="LIMTIC" height="34" />
            <button class="btn btn-icon fermer" (click)="menu.set(false)" aria-label="Fermer le menu"><span class="mi">close</span></button></div>
          @for (l of liens; track l.url) {
            <a [routerLink]="l.url" routerLinkActive="on" [routerLinkActiveOptions]="{ exact: l.url === '/' }">{{ l.t }}</a>
          }
          <form class="sh-search" role="search" (submit)="$event.preventDefault(); chercher(q.value); q.value = ''">
            <span class="mi sm" aria-hidden="true">search</span>
            <input #q type="search" placeholder="Rechercher…" aria-label="Rechercher dans les travaux du laboratoire" />
          </form>
          <a routerLink="/recherche" class="btn btn-ghost btn-icon sh-loupe" aria-label="Rechercher dans les travaux"><span class="mi">search</span></a>
          @if (auth.isLoggedIn()) {
            <a routerLink="/dashboard" class="btn btn-primary btn-sm cta"><span class="mi sm">space_dashboard</span> Mon espace</a>
          } @else {
            <a routerLink="/auth/login" class="btn btn-primary btn-sm cta"><span class="mi sm">login</span> Connexion</a>
          }
        </nav>
      </div>
    </header>

    <main id="contenu" tabindex="-1"><router-outlet /></main>

    <footer class="sf">
      <div class="site-wrap sf-grid">
        <div>
          <div class="row" style="gap:10px;margin-bottom:12px">
            <span class="plate"><img src="logos/limtic.png" alt="LIMTIC" height="30" /></span>
            <span class="plate"><img src="logos/utm.jpg" alt="Université de Tunis El Manar" height="30" /></span>
          </div>
          <p class="small muted">{{ site.site()?.nomComplet }}</p>
          @if (site.site()?.code) { <p class="small muted">Code {{ site.site()?.code }} · {{ site.site()?.etablissement }}</p> }
        </div>
        <div>
          <div class="ft">Nous trouver</div>
          @if (site.site(); as s) {
            @if (s.adresse) { <p class="small"><span class="mi sm">place</span> {{ s.adresse }}</p> }
            @if (s.telephone) { <p class="small"><span class="mi sm">call</span> {{ s.telephone }}</p> }
            @if (s.email) { <p class="small"><span class="mi sm">mail</span> <a [href]="'mailto:' + s.email">{{ s.email }}</a></p> }
            <div class="ext-links" style="margin-top:10px">
              @if (s.facebookUrl) { <a [href]="s.facebookUrl" target="_blank" rel="noopener">Facebook</a> }
              @if (s.linkedinUrl) { <a [href]="s.linkedinUrl" target="_blank" rel="noopener">LinkedIn</a> }
              @if (s.youtubeUrl) { <a [href]="s.youtubeUrl" target="_blank" rel="noopener">YouTube</a> }
              @if (s.siteIsiUrl) { <a [href]="s.siteIsiUrl" target="_blank" rel="noopener">Site de l'ISI</a> }
            </div>
          }
        </div>
        <div>
          <div class="ft">Accès rapide</div>
          <ul class="ql">
            <li><a routerLink="/recherche">Recherche documentaire</a></li>
            <li><a routerLink="/thematiques">Thématiques</a></li>
            <li><a routerLink="/publications">Publications</a></li>
            <li><a routerLink="/doctorants">Doctorants</a></li>
            <li><a routerLink="/masteriens">Mastériens</a></li>
            <li><a routerLink="/chercheurs">Chercheurs</a></li>
            <li><a routerLink="/collaborations">Réseau de collaborations</a></li>
            <li><a routerLink="/evenements">Événements</a></li>
            <li><a routerLink="/contact">Contact</a></li>
          </ul>
        </div>
      </div>
      <div class="site-wrap small muted sf-bas">© {{ annee }} LIMTIC · Institut Supérieur d'Informatique · Université de Tunis El Manar</div>
    </footer>
  `,
  styles: [`
    :host { display:flex; flex-direction:column; min-height:100vh; }
    main { flex:1; outline:none; }
    .skip { position:absolute; left:-9999px; top:8px; z-index:100; background:var(--accent); color:#fff; padding:8px 14px; border-radius:8px; }
    .skip:focus { left:8px; }
    .sh { position:sticky; top:0; z-index:30; background:rgba(255,255,255,.94); backdrop-filter:blur(12px); border-bottom:1px solid var(--border); border-top:4px solid var(--brand-green); }
    .sh-in { display:flex; align-items:center; gap:16px; height:68px; }
    .brand { display:flex; gap:8px; align-items:center; flex:none; }
    .plate { background:#fff; border-radius:9px; padding:4px 8px; display:inline-flex; align-items:center; }
    .plate img { height:34px; width:auto; }
    .sf .plate img { height:30px; }
    .nav { display:flex; align-items:center; gap:2px; margin-left:auto; flex-wrap:nowrap; }
    .nav a:not(.cta) { padding:8px 10px; border-radius:8px; color:var(--text-soft); font-size:13.5px; font-weight:500; white-space:nowrap; }
    .nav a:not(.cta):hover { color:var(--text); background:var(--surface2); }
    .nav a.on { color:var(--brand-navy); background:var(--surface2); box-shadow:inset 0 -2px 0 var(--brand-green); }
    .sh-search { display:flex; align-items:center; gap:6px; margin-left:8px; background:var(--surface2); border:1px solid var(--border); border-radius:999px; padding:0 10px; }
    .sh-search input { border:0; outline:0; background:transparent; width:120px; padding:7px 0; font-size:13px; }
    .sh-search:focus-within { box-shadow:var(--ring); }
    .plate { box-shadow:none; }
    .sh-loupe { display:none; }
    @media (max-width: 1440px) and (min-width: 1081px) { .sh-search { display:none; } .sh-loupe { display:inline-flex; } }
    @media (max-width: 1360px) and (min-width: 1081px) { .nav a:not(.cta) { padding:8px 7px; font-size:13px; } .cta { margin-left:4px; } .sh-in { gap:10px; } }
    .cta { margin-left:8px; }
    .burger { display:none; margin-left:auto; }
    .nav-top { display:none; }
    .sf { border-top:4px solid var(--brand-green); background:var(--brand-navy); color:#e6ecf4; margin-top:auto; } .sf .muted { color:#b6c2d3; } .sf a:hover { color:var(--brand-green); }
    .sf-grid { display:grid; grid-template-columns:1.4fr 1.2fr .8fr; gap:28px; padding-top:36px; padding-bottom:24px; }
    .sf p { margin-bottom:6px; display:flex; gap:6px; align-items:flex-start; }
    .ft { font-weight:600; margin-bottom:10px; }
    .ql { list-style:none; display:flex; flex-direction:column; gap:6px; font-size:13px; color:#cfd8e4; }
    .ql a:hover { color:var(--brand-green); }
    .sf-bas { border-top:1px solid rgba(255,255,255,.12); padding-top:14px; padding-bottom:18px; }
    @media (max-width: 1080px) {
      .sh { backdrop-filter:none; background:#fff; }
      .burger { display:inline-flex; }
      .nav { display:flex; position:fixed; top:0; bottom:0; left:0; width:min(320px,86vw); z-index:50; flex-direction:column; align-items:stretch; gap:2px;
             background:linear-gradient(180deg,var(--sidebar-bg),var(--sidebar-bg2)); padding:14px 14px 20px; overflow-y:auto;
             transform:translateX(-102%); transition:transform .32s var(--ease-out); border-radius:0 18px 18px 0; visibility:hidden; }
      .nav.open { transform:none; visibility:visible; box-shadow:20px 0 60px -20px rgba(0,0,0,.5); }
      .nav-top { display:flex !important; align-items:center; justify-content:space-between; padding:4px 4px 14px; margin-bottom:6px; border-bottom:1px solid rgba(255,255,255,.1); }
      .fermer { color:#fff; background:rgba(255,255,255,.08); }
      .nav a:not(.cta) { color:var(--sidebar-text); font-size:15px; padding:11px 12px; border-radius:10px; }
      .nav a:not(.cta):hover { background:rgba(255,255,255,.06); color:#fff; }
      .nav a.on { background:var(--sidebar-active); color:#fff; box-shadow:none; }
      .nav.open a { animation: slideInLeft .35s var(--ease-out) both; }
      .voile { position:fixed; inset:0; background:rgba(8,20,22,.45); backdrop-filter:blur(3px); z-index:40; animation: fadeIn .2s; }
      .sh-search { background:rgba(255,255,255,.08); border-color:rgba(255,255,255,.12); } .sh-search input { color:#fff; } .sh-search .mi { color:var(--sidebar-text); }
      .cta { margin:8px 0 0; justify-content:center; }
      .sh-search { margin:6px 0 0; } .sh-search input { width:100%; }
    }
    @media (max-width: 760px) { .sf-grid { grid-template-columns:1fr; } .hide-sm { display:none; } }
  `],
})
export class SiteLayoutComponent {
  auth = inject(AuthService);
  site = inject(SiteService);
  menu = signal(false);
  annee = new Date().getFullYear();
  liens = [
    { url: '/', t: 'Accueil' }, { url: '/laboratoire', t: 'Le laboratoire' }, { url: '/axes', t: 'Axes de recherche' },
    { url: '/chercheurs', t: 'Chercheurs' }, { url: '/projets', t: 'Projets' }, { url: '/publications', t: 'Publications' },
    { url: '/recherche', t: 'Recherche' }, { url: '/evenements', t: 'Événements' }, { url: '/contact', t: 'Contact' },
  ];

  private router = inject(Router);
  chercher(q: string) { if (q.trim()) this.router.navigate(['/recherche'], { queryParams: { q: q.trim() } }); }

  constructor() {
    this.site.chargerSite().subscribe({ error: () => {} });
    inject(Router).events.pipe(filter(e => e instanceof NavigationEnd)).subscribe(() => this.menu.set(false));
  }
}
