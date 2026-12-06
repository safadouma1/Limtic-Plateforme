/** Partie 3 : moteur de recherche documentaire local. */
export type ModeRecherche = 'lexicale' | 'semantique' | 'hybride';
export type TypeDocument = 'ARTICLE_JOURNAL' | 'CONFERENCE' | 'CHAPITRE' | 'THESE' | 'MEMOIRE_MASTERE' | 'RAPPORT' | 'AUTRE';
export type Visibilite = 'PRIVE' | 'INTERNE' | 'PUBLIC_RESUME' | 'PUBLIC';
export type StatutDocument = 'DEPOSE' | 'EN_TRAITEMENT' | 'A_VERIFIER' | 'PUBLIE' | 'ECHEC' | 'RETIRE';

export const TYPES_DOCUMENT: Record<TypeDocument, string> = {
  ARTICLE_JOURNAL: 'Article de revue', CONFERENCE: 'Conférence', CHAPITRE: "Chapitre d'ouvrage", THESE: 'Thèse',
  MEMOIRE_MASTERE: 'Mémoire de mastère', RAPPORT: 'Rapport', AUTRE: 'Autre',
};
export const VISIBILITES: Record<Visibilite, string> = {
  PRIVE: 'Privé', INTERNE: 'Interne (membres)', PUBLIC_RESUME: 'Public – résumé seul', PUBLIC: 'Public',
};
export const STATUTS_DOCUMENT: Record<StatutDocument, string> = {
  DEPOSE: 'Déposé', EN_TRAITEMENT: 'En traitement', A_VERIFIER: 'À vérifier', PUBLIE: 'Publié', ECHEC: 'Échec', RETIRE: 'Retiré',
};
export const LANGUES: Record<string, string> = { fr: 'Français', en: 'Anglais' };
export const MODES: Record<ModeRecherche, string> = { hybride: 'Hybride', lexicale: 'Lexicale (mots exacts)', semantique: 'Sémantique (sens)' };

export interface Segment { t: string; m: boolean; }
export interface Contribution { rangLexical: number | null; scoreLexical: number | null; rangSemantique: number | null; scoreSemantique: number | null; scoreFinal: number; methode: string; }
export interface Explication { termesTrouves: string[]; conceptsTrouves: string[]; passageSemantique: Segment[] | null; pagePassageSemantique: number | null; contribution: Contribution; themes: string[]; }
export interface ResultatRecherche {
  id: number; titre: string; auteurs: string | null; annee: number | null; type: TypeDocument; langue: string | null; axeIds: number[];
  motsCles: string[]; extrait: Segment[]; pageDebut: number | null; pageFin: number | null; pdfDisponible: boolean; visibilite: Visibilite;
  score: number; pourquoi: Explication;
}
export interface Facette { valeur: string; libelle: string; nombre: number; }
export interface ReponseRecherche {
  q: string; mode: ModeRecherche; resultats: ResultatRecherche[]; total: number; dureeMs: number; page: number; pages: number;
  facettes: Record<'type' | 'annee' | 'axe' | 'langue', Facette[]>;
  suggestions: { reformulations: string[]; themesProches: string[]; essayerSemantique: boolean } | null; journalId: number | null;
}
export interface FiltresRecherche { q?: string; mode?: ModeRecherche; type?: string[]; anneeMin?: number | null; anneeMax?: number | null; axe?: number | null; langue?: string; tri?: string; page?: number; taille?: number; chercheur?: number | null; }
export interface DocResume { id: number; titre: string; auteurs: string | null; annee: number | null; type: TypeDocument; langue: string | null; }
export interface FicheDocument {
  id: number; titre: string; auteurs: string | null; chercheurs: { id: number; nom: string; prenom: string }[]; type: TypeDocument;
  annee: number | null; langue: string | null; doi: string | null; venue: string | null; resume: string | null; origineResume: string | null;
  resumeAutreLangue: string | null; langueResumeAutre: string | null; motsCles: string[]; axes: { id: number; nom: string }[];
  tableMatieres: string | null; nbPages: number; pdfDisponible: boolean; motifPdfIndisponible: string | null; visibilite: Visibilite;
  embargoJusquau: string | null; citation: string; bibtex: string; publicationId: number | null; theseId: number | null; masterId: number | null;
  similaires: DocResume[]; themes: string[]; consultations: number;
}
export interface Theme { id: number; nom: string; type: 'AXE' | 'THEME'; nombre: number; motsCles: string[]; recents: DocResume[]; requete: string | null; }
export interface Thematiques { axes: Theme[]; themes: Theme[]; totalDocuments: number; }

// ── Back-office ──
export interface LigneDocument {
  id: number; titre: string; auteurs: string | null; annee: number | null; type: TypeDocument; statut: StatutDocument; visibilite: Visibilite;
  langue: string | null; nbPages: number; nbPassages: number; deposePar: string; deposeLe: string; messageErreur: string | null;
  resumeValide: boolean; nbMotsCles: number; nbAxes: number; version: number;
}
export interface DocumentRecherche {
  id: number; titre: string; auteursTexte: string | null; annee: number | null; type: TypeDocument; langue: string | null; doi: string | null;
  venue: string | null; resume: string | null; origineResume: 'AUTEUR' | 'EXTRACTIF' | 'SAISI' | null; resumeAutreLangue: string | null;
  langueResumeAutre: string | null; motsCles: string[]; motsClesAuteur: string[]; axeIds: number[]; chercheurIds: number[];
  visibilite: Visibilite; embargoJusquau: string | null; attestationDroits: boolean; attestationLe: string | null; statut: StatutDocument;
  messageErreur: string | null; publicationId: number | null; theseId: number | null; masterId: number | null; nomFichier: string;
  contentType: string; taille: number; sha256: string; version: number; nbPages: number; nbPassages: number; caracteresParPage: number;
  ocrNecessaire: boolean; versionPipeline: string | null; tableMatieres: string | null; deposePar: string; deposeLe: string;
  traiteLe: string | null; publieLe: string | null; consultations: number; telechargements: number;
}
export interface EtapeTraitement { id: number; etape: string; statut: string; dureeMs: number; message: string | null; tentative: number; date: string; }
export interface VersionDocument { id: number; numero: number; nomFichier: string; sha256: string; taille: number; deposePar: string; date: string; }
export interface PassageDoc { id: number; ordre: number; pageDebut: number; pageFin: number; section: string; texte: string; bibliographie: boolean; langue: string; }
export interface DetailDocument {
  document: DocumentRecherche; axesProposes: { id: number; score: number }[]; confiances: Record<string, 'VERT' | 'ORANGE' | 'ROUGE'>;
  extrait: Record<string, string>; fiche: Record<string, string | number>; versions: VersionDocument[]; journal: EtapeTraitement[];
  apercuPassages: PassageDoc[]; nbPassagesBibliographie: number;
}
export interface TermeLexique { id: number; canonique: string; variantes: string | null; axeId: number | null; }
export interface ParametresMoteur {
  id: number; poidsTitre: number; poidsResume: number; poidsMotsCles: number; poidsAuteurs: number; poidsTexte: number; poidsBibliographie: number;
  poidsLexique: number; semantiqueActive: boolean; seuilSemantique: number; dimensions: number; fusion: 'RRF' | 'PONDEREE'; kRrf: number;
  poidsLexical: number; bonusRecence: number; taillePassage: number; chevauchement: number; tailleMaxMo: number; seuilAxe: number;
  seuilOcrCaracteresParPage: number;
}
export interface EtatMoteur { documentsIndexes: number; entreesLexicales: number; unitesSemantiques: number; dimensions: number; vocabulaire: number; derniereReconstruction: string | null; version: string; }
export interface Compte { valeur: string; nombre: number; }
export interface StatsRecherche { requetes: number; requetesSansResultat: number; tauxClics: number; tempsMoyenMs: number; tempsP95Ms: number; frequentes: Compte[]; sansResultat: Compte[]; modes: Compte[]; plusConsultes: Compte[]; plusTelecharges: Compte[]; }
export interface Couverture { total: number; publies: number; aVerifier: number; enEchec: number; enTraitement: number; retires: number; partResumeValide: number; partMotsCles: number; partAxes: number; echecs: Compte[]; }
export interface MesuresEval { mode: string; requetes: number; p5: number; r10: number; mrr: number; ndcg10: number; ndcgParLangue: Record<string, number>; ndcgParCategorie: Record<string, number>; detail: { requete: string; categorie: string; langue: string; p5: number; r10: number; rr: number; ndcg10: number; top5: string[] }[]; }
export interface RapportEval { corpus: number; modes: MesuresEval[]; seuils: Record<string, number>; note: string; }
