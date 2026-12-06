import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { filter } from 'rxjs/operators';
import { AuthService } from '../core/services/auth.service';
import { IaService } from '../core/services/ia.service';
import { SiteService } from '../core/services/site.service';
import { Alertes } from '../core/models/site.model';
import { ROLE_LABELS } from '../core/models/user.model';
import { BatimentComponent } from '../shared/batiment.component';

interface Lien { url: string; t: string; icone?: string; exact?: boolean; externe?: boolean; pastille?: string; }
interface Groupe { id: string; t: string; icone: string; liens: Lien[]; }

/** Gabarit de l'espace connecté : barre latérale sombre, en-tête avec recherche, navigation basse sur mobile. */
@Component({
  selector: 'app-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, FormsModule, BatimentComponent],
  templateUrl: './layout.component.html',
  styleUrl: './layout.component.scss',
  host: { '(document:keydown.escape)': 'pop.set(null); menuOuvert.set(false)' },
})
export class LayoutComponent implements OnInit {
  auth = inject(AuthService);
  ia = inject(IaService);
  private site = inject(SiteService);
  private router = inject(Router);

  menuOuvert = signal(false);
  pop = signal<'alertes' | 'compte' | null>(null);
  alertes = signal<Alertes | null>(null);
  nbAlertes = computed(() => (this.alertes()?.enAttente ?? []).reduce((s, a) => s + a.nombre, 0) + (this.alertes()?.messagesNonLus ?? 0));
  private url = signal(this.router.url);
  private ouverts = signal<Record<string, boolean>>({});
  recherche = '';
  roleLabels = ROLE_LABELS;

  /** Entrées principales, comme sur la maquette ; filtrées selon le rôle. */
  principaux = computed<Lien[]>(() => {
    const a = this.auth, l: Lien[] = [
      { url: '/dashboard', t: 'Tableau de bord', icone: 'space_dashboard' },
      { url: '/utilisateur/chercheurs', t: 'Chercheurs', icone: 'groups' },
      { url: '/utilisateur/publications', t: 'Publications', icone: 'article' },
    ];
    l.push(a.accesRapport() ? { url: '/rapport/projets', t: 'Projets', icone: 'rocket_launch' } : { url: '/projets', t: 'Projets', icone: 'rocket_launch', externe: true });
    if (a.estAdmin()) l.push({ url: '/admin/evenements', t: 'Événements', icone: 'event' });
    if (a.accesRapport()) {
      l.push({ url: '/fonds', t: 'Fonds documentaire', icone: 'folder_open', exact: true });
      l.push({ url: '/rapport', t: 'Rapport annuel', icone: 'assignment', exact: true });
    }
    return l;
  });

  groupes = computed<Groupe[]>(() => {
    const a = this.auth, g: Groupe[] = [];
    if (a.accesRapport()) {
      const r: Lien[] = [{ url: '/rapport/mon-activite', t: 'Mon activité' }, { url: '/rapport/saisie/publications', t: 'Saisie des formulaires' }];
      if (a.estAdmin()) r.push({ url: '/rapport/controles', t: 'Contrôles' }, { url: '/rapport/apercu', t: 'Aperçu' }, { url: '/rapport/rapports', t: 'Générer & télécharger' },
        { url: '/rapport/parametres', t: 'Paramètres du rapport' }, { url: '/rapport/journal', t: "Journal d'audit" });
      g.push({ id: 'rapport', t: "Rapport d'activité", icone: 'fact_check', liens: r });
      const f: Lien[] = [{ url: '/recherche', t: 'Moteur de recherche', externe: true }];
      if (a.estAdmin()) f.push({ url: '/fonds/lexique', t: 'Lexique thématique' }, { url: '/fonds/moteur', t: 'Pilotage du moteur' });
      g.push({ id: 'fonds', t: 'Recherche documentaire', icone: 'travel_explore', liens: f });
    }
    const e: Lien[] = [{ url: '/utilisateur/domaines', t: 'Axes de recherche' }, { url: '/collaborations', t: 'Réseau de collaborations', externe: true }];
    if (a.currentUser()?.chercheurId) e.push({ url: '/utilisateur/ma-fiche', t: 'Ma page chercheur' });
    e.push({ url: '/', t: 'Site public', externe: true, exact: true });
    g.push({ id: 'explorer', t: 'Explorer', icone: 'explore', liens: e });
    g.push({ id: 'ia', t: 'Intelligence artificielle', icone: 'auto_awesome', liens: [
      { url: '/ia/chat', t: 'Assistant IA', pastille: 'Gemini' }, { url: '/ia/recherche', t: 'Recherche sémantique' },
      { url: '/ia/recommandations', t: 'Recommandations' }, { url: '/ia/outils', t: 'Résumé & mots-clés' }, { url: '/ia/analytics', t: 'Analytics & tendances' }] });
    if (a.hasRole(['ADMIN', 'MODERATEUR'])) {
      const ad: Lien[] = [];
      if (a.hasRole(['ADMIN'])) ad.push({ url: '/admin/chercheurs', t: 'Gestion chercheurs' }, { url: '/admin/publications', t: 'Gestion publications' },
        { url: '/admin/domaines', t: 'Gestion des axes' }, { url: '/admin/messages', t: 'Messages de contact' }, { url: '/admin/comptes', t: 'Comptes & rôles' });
      ad.push({ url: '/moderateur/contenu', t: 'Contenu accueil' });
      g.push({ id: 'admin', t: 'Administration', icone: 'admin_panel_settings', liens: ad });
    }
    return g;
  });

  /** Navigation basse mobile : 4 raccourcis + « Plus » (ouvre le menu complet). */
  basNav = computed<Lien[]>(() => [
    { url: '/dashboard', t: 'Accueil', icone: 'home' },
    { url: '/utilisateur/publications', t: 'Publications', icone: 'article' },
    this.auth.accesRapport() ? { url: '/rapport/projets', t: 'Projets', icone: 'rocket_launch' } : { url: '/utilisateur/chercheurs', t: 'Chercheurs', icone: 'groups' },
    this.auth.accesRapport() ? { url: '/fonds', t: 'Fonds doc', icone: 'folder_open', exact: true } : { url: '/utilisateur/domaines', t: 'Axes', icone: 'category' },
  ]);

  ngOnInit() {
    this.ia.chargerStatus().subscribe({ error: () => {} });
    if (this.auth.estAdmin()) this.site.alertes().subscribe({ next: a => this.alertes.set(a), error: () => {} });
    this.router.events.pipe(filter(e => e instanceof NavigationEnd)).subscribe(e => {
      this.menuOuvert.set(false); this.pop.set(null); this.url.set((e as NavigationEnd).urlAfterRedirects);
    });
  }

  /** Un groupe est ouvert si l'utilisateur l'a ouvert, ou s'il contient la page courante. */
  ouvert(id: string) {
    const o = this.ouverts()[id];
    if (o !== undefined) return o;
    const g = this.groupes().find(x => x.id === id);
    return !!g?.liens.some(l => !l.externe && this.url().startsWith(l.url));
  }
  basculer(id: string) { this.ouverts.update(o => ({ ...o, [id]: !this.ouvert(id) })); }
  basculerPop(p: 'alertes' | 'compte') { this.pop.set(this.pop() === p ? null : p); }

  rechercher() {
    const q = this.recherche.trim();
    if (!q) return;
    this.router.navigate(['/recherche'], { queryParams: { q } });
    this.recherche = '';
  }

  logout() {
    this.pop.set(null);
    this.auth.logout();
    this.router.navigate(['/auth/login']);
  }
}
