import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { environment } from '../../../environments/environment';
import {
  Couverture, DetailDocument, DocResume, DocumentRecherche, EtatMoteur, FicheDocument, FiltresRecherche, LigneDocument, ParametresMoteur,
  RapportEval, ReponseRecherche, StatsRecherche, TermeLexique, Thematiques, Visibilite,
} from '../models/recherche.model';

/** Moteur de recherche documentaire local (Partie 3) : pages publiques et back-office. */
@Injectable({ providedIn: 'root' })
export class RechercheService {
  private http = inject(HttpClient);
  private P = `${environment.apiUrl}/public`;
  private D = `${environment.apiUrl}/documents`;
  private M = `${environment.apiUrl}/admin/moteur`;

  rechercher(f: FiltresRecherche) {
    let p = new HttpParams();
    for (const [k, v] of Object.entries(f)) {
      if (v === null || v === undefined || v === '') continue;
      if (Array.isArray(v)) v.forEach(x => p = p.append(k, x)); else p = p.set(k, String(v));
    }
    return this.http.get<ReponseRecherche>(`${this.P}/recherche`, { params: p });
  }
  clic(journalId: number) { return this.http.post<void>(`${this.P}/recherche/clic`, null, { params: { journal: journalId } }); }
  suggestions(prefixe: string) { return this.http.get<string[]>(`${this.P}/recherche/suggestions`, { params: { prefixe } }); }
  exemple(texte: string) { return this.http.post<{ document: DocResume; similarite: number }[]>(`${this.P}/recherche/exemple`, { texte }); }
  fiche(id: number) { return this.http.get<FicheDocument>(`${this.P}/documents/${id}`); }
  urlPdf(id: number, telecharger = false) { return `${this.P}/documents/${id}/pdf${telecharger ? '?telecharger=true' : ''}`; }
  thematiques() { return this.http.get<Thematiques>(`${this.P}/thematiques`); }

  // ── Back-office : documents ──
  documents(f: { statut?: string; type?: string; annee?: number | null; q?: string } = {}) {
    let p = new HttpParams();
    for (const [k, v] of Object.entries(f)) if (v !== null && v !== undefined && v !== '') p = p.set(k, String(v));
    return this.http.get<LigneDocument[]>(this.D, { params: p });
  }
  deposer(fichiers: File[], options: { type?: string; publicationId?: number | null; theseId?: number | null; masterId?: number | null }) {
    const fd = new FormData();
    fichiers.forEach(f => fd.append('fichiers', f));
    for (const [k, v] of Object.entries(options)) if (v !== null && v !== undefined && v !== '') fd.append(k, String(v));
    return this.http.post<{ deposes: { id: number; nom: string; statut: string }[]; erreurs: string[] }>(this.D, fd, { reportProgress: true, observe: 'events' });
  }
  detail(id: number) { return this.http.get<DetailDocument>(`${this.D}/${id}`); }
  modifier(id: number, m: Partial<DocumentRecherche>) { return this.http.put<DocumentRecherche>(`${this.D}/${id}`, m); }
  publier(id: number) { return this.http.post<DocumentRecherche>(`${this.D}/${id}/publier`, null); }
  retirer(id: number) { return this.http.post<DocumentRecherche>(`${this.D}/${id}/retirer`, null); }
  retraiter(id: number) { return this.http.post<{ message: string }>(`${this.D}/${id}/retraiter`, null); }
  resumeAutomatique(id: number) { return this.http.post<{ resume: string; origine: string }>(`${this.D}/${id}/resume-automatique`, null); }
  nouvelleVersion(id: number, f: File) { const fd = new FormData(); fd.append('fichier', f); return this.http.post<DocumentRecherche>(`${this.D}/${id}/version`, fd); }
  fichier(id: number, version?: number) { return this.http.get(`${this.D}/${id}/fichier${version ? '?version=' + version : ''}`, { responseType: 'blob' }); }
  lot(ids: number[], action: string, visibilite?: Visibilite) { return this.http.post<{ traites: number; erreurs: string[] }>(`${this.D}/lot`, { ids, action, visibilite }); }
  exporter() { return this.http.get(`${this.D}/export`, { responseType: 'blob' }); }

  // ── Back-office : moteur ──
  lexique() { return this.http.get<TermeLexique[]>(`${this.M}/lexique`); }
  ajouterTerme(t: Partial<TermeLexique>) { return this.http.post<TermeLexique>(`${this.M}/lexique`, t); }
  modifierTerme(id: number, t: Partial<TermeLexique>) { return this.http.put<TermeLexique>(`${this.M}/lexique/${id}`, t); }
  supprimerTerme(id: number) { return this.http.delete<void>(`${this.M}/lexique/${id}`); }
  importerLexique(f: File) { const fd = new FormData(); fd.append('fichier', f); return this.http.post<{ ajoutes: number; modifies: number; erreurs: string[] }>(`${this.M}/lexique/import`, fd); }
  parametres() { return this.http.get<ParametresMoteur>(`${this.M}/parametres`); }
  enregistrerParametres(p: ParametresMoteur) { return this.http.put<ParametresMoteur>(`${this.M}/parametres`, p); }
  etat() { return this.http.get<EtatMoteur>(`${this.M}/etat`); }
  reindexer() { return this.http.post<EtatMoteur>(`${this.M}/reindexer`, null); }
  statistiques(jours = 90) { return this.http.get<StatsRecherche>(`${this.M}/statistiques`, { params: { jours } }); }
  couverture() { return this.http.get<Couverture>(`${this.M}/couverture`); }
  evaluation() { return this.http.get<RapportEval>(`${this.M}/evaluation`); }
}
