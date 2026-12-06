import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SiteService } from '../../core/services/site.service';
import { Alertes, EvenementResume, ProjetPublic } from '../../core/models/site.model';
import { AuthService } from '../../core/services/auth.service';
import { StatsService } from '../../core/services/stats.service';
import { ChercheurService } from '../../core/services/chercheur.service';
import { PublicationService } from '../../core/services/publication.service';
import { IaService } from '../../core/services/ia.service';
import { RechercheService } from '../../core/services/recherche.service';
import { Chercheur, Publication, Stats } from '../../core/models/chercheur.model';
import { ResultatRecherche, TYPES_DOCUMENT } from '../../core/models/recherche.model';
import { messageErreur } from '../../shared/erreur';
import { CompteurDirective, RevealDirective } from '../../shared/animations';

interface Actu { icone: string; titre: string; detail: string; lien: any[]; externe?: boolean; }

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, CompteurDirective, RevealDirective],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss',
})
export class DashboardComponent implements OnInit {
  auth = inject(AuthService);
  ia = inject(IaService);
  private statsSvc = inject(StatsService);
  private chSvc = inject(ChercheurService);
  private pubSvc = inject(PublicationService);
  private site = inject(SiteService);
  private rech = inject(RechercheService);

  stats = signal<Stats | null>(null);
  chercheurs = signal<Chercheur[]>([]);
  publications = signal<Publication[]>([]);
  projets = signal<ProjetPublic[]>([]);
  evenements = signal<EvenementResume[]>([]);
  docs = signal<{ total: number; recents: ResultatRecherche[]; theses: number; memoires: number } | null>(null);
  alertes = signal<Alertes | null>(null);
  error = signal('');
  types = TYPES_DOCUMENT as Record<string, string>;
  heure = new Date().getHours();

  totalAttente = computed(() => (this.alertes()?.enAttente ?? []).reduce((s, a) => s + a.nombre, 0));
  projetsActifs = computed(() => this.projets().filter(p => p.etat === 'En cours').length);
  derniereAnnee = computed(() => {
    const l = [...(this.stats()?.publicationsParAnnee ?? [])].sort((a, b) => +b.nom - +a.nom);
    return l[0] ? { annee: l[0].nom, n: l[0].count } : null;
  });
  axes = computed(() => [...(this.stats()?.publicationsParDomaine ?? [])].sort((a, b) => b.count - a.count));
  maxAxe = computed(() => Math.max(1, ...this.axes().map(a => a.count)));
  motsCles = computed(() => (this.stats()?.motsClesFrequents ?? []).slice(0, 12));
  /** Fil d'actualité : événements à venir, projets en cours, derniers documents du fonds (données réelles). */
  actus = computed<Actu[]>(() => [
    ...this.evenements().slice(0, 2).map(e => ({ icone: 'event', titre: e.titre, detail: e.dateDebut ? new Date(e.dateDebut).toLocaleDateString('fr-FR', { day: 'numeric', month: 'short', year: 'numeric' }) : (e.lieu ?? ''), lien: ['/evenements', e.id], externe: true })),
    ...this.projets().filter(p => p.etat === 'En cours').slice(0, 2).map(p => ({ icone: 'rocket_launch', titre: `Projet ${p.acronyme ?? p.intitule}`, detail: p.financeur ?? 'Projet en cours', lien: ['/projets', p.id], externe: true })),
    ...(this.docs()?.recents ?? []).slice(0, 2).map(d => ({ icone: 'description', titre: d.titre, detail: `${this.types[d.type]} · ${d.annee ?? ''}`, lien: ['/documents', d.id], externe: true })),
  ]);
  salutation = computed(() => this.heure < 18 ? 'Bonjour' : 'Bonsoir');

  ngOnInit() {
    this.statsSvc.get().subscribe({ next: s => this.stats.set(s), error: e => this.error.set(messageErreur(e)) });
    this.chSvc.getAll().subscribe({ next: c => this.chercheurs.set([...c].sort((a, b) => b.nbPublications - a.nbPublications).slice(0, 5)), error: () => {} });
    if (this.auth.estAdmin()) this.site.alertes().subscribe({ next: a => this.alertes.set(a), error: () => {} });
    this.pubSvc.getAll().subscribe({ next: p => this.publications.set(p.slice(0, 5)), error: () => {} });
    this.site.projets().subscribe({ next: p => this.projets.set(p), error: () => {} });
    this.site.evenements().subscribe({ next: e => this.evenements.set([...e].sort((a, b) => (b.dateDebut ?? '').localeCompare(a.dateDebut ?? ''))), error: () => {} });
    this.rech.rechercher({ q: '', taille: 3, tri: 'annee' }).subscribe({
      next: r => {
        const n = (t: string) => r.facettes.type.find(f => f.valeur === t)?.nombre ?? 0;
        this.docs.set({ total: r.total, recents: r.resultats, theses: n('THESE'), memoires: n('MEMOIRE_MASTERE') });
      }, error: () => {},
    });
  }

  auteurs(p: Publication) { return p.chercheurs.map(c => `${c.prenom} ${c.nom}`).join(', '); }
}
