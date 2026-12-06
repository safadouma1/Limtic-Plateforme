package com.projetweb.webapp.recherche;

import com.projetweb.webapp.recherche.DocumentRecherche.Visibilite;
import jakarta.annotation.PreDestroy;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.core.KeywordAnalyzer;
import org.apache.lucene.analysis.core.WhitespaceAnalyzer;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.search.*;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.BytesRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Year;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/**
 * Moteur de recherche documentaire local (Partie 3, chapitre 26), intégré au backend : aucun service externe.
 * <ul>
 *   <li>Index lexical : Apache Lucene (index inversé, BM25), champs titre / résumé / mots-clés / auteurs / passages /
 *   bibliographie analysés en français et en anglais, plus un champ « concepts » alimenté par le lexique thématique.</li>
 *   <li>Index vectoriel : espace sémantique latent (LSA) des passages et des fiches, recherche par similarité cosinus.</li>
 *   <li>Recherche hybride : Reciprocal Rank Fusion (k = 60) ou combinaison pondérée, bonus de récence facultatif.</li>
 * </ul>
 * Le filtre de visibilité est appliqué dans l'index, avant le classement, les facettes, les suggestions et les
 * documents similaires (§23.3).
 */
@Service
public class Moteur {

    private static final Logger log = LoggerFactory.getLogger(Moteur.class);
    public static final String VERSION_PIPELINE = "limtic-recherche 1.0 (Lucene 9.12 BM25, LSA local, lexique FR/EN)";

    // ── Objets échangés ─────────────────────────────────────────
    public record Requete(String q, String mode, List<String> types, Integer anneeMin, Integer anneeMax, Long axe,
                          String langue, String tri, int page, int taille, Long chercheur) {
        public Requete(String q, String mode, List<String> types, Integer anneeMin, Integer anneeMax, Long axe,
                       String langue, String tri, int page, int taille) {
            this(q, mode, types, anneeMin, anneeMax, axe, langue, tri, page, taille, null);
        }
    }
    public record Segment(String t, boolean m) {}
    public record Contribution(Integer rangLexical, Double scoreLexical, Integer rangSemantique, Double scoreSemantique,
                               double scoreFinal, String methode) {}
    public record Explication(List<String> termesTrouves, List<String> conceptsTrouves, List<Segment> passageSemantique,
                              Integer pagePassageSemantique, Contribution contribution, List<String> themes) {}
    public record Resultat(Long id, String titre, String auteurs, Integer annee, String type, String langue, List<Long> axeIds,
                           List<String> motsCles, List<Segment> extrait, Integer pageDebut, Integer pageFin, boolean pdfDisponible,
                           String visibilite, double score, Explication pourquoi) {}
    public record Facette(String valeur, String libelle, long nombre) {}
    public record Suggestions(List<String> reformulations, List<String> themesProches, boolean essayerSemantique) {}
    public record Reponse(String q, String mode, List<Resultat> resultats, long total, long dureeMs, int page, int pages,
                          Map<String, List<Facette>> facettes, Suggestions suggestions, Long journalId) {}

    /** Unité de l'index vectoriel : la fiche (titre + résumé + mots-clés) ou un passage. */
    record Unite(long docId, Long passageId, int pageDebut, int pageFin, boolean bibliographie, float[] vecteur) {}

    private final DocumentRechercheRepository documents;
    private final PassageDocRepository passages;
    private final ParametresMoteurRepository parametresRepo;
    private final LexiqueService lexique;
    private final Directory dossier;
    private final IndexWriter writer;
    private final SearcherManager searchers;
    private final ReentrantReadWriteLock verrou = new ReentrantReadWriteLock();

    /** Documents publiés, par identifiant (métadonnées pour les résultats et les facettes). */
    private final Map<Long, DocumentRecherche> publies = new ConcurrentHashMap<>();
    /** Concepts du lexique présents dans chaque document (page Thématiques). */
    private final Map<Long, Map<Long, Integer>> conceptsParDoc = new ConcurrentHashMap<>();
    private volatile EspaceSemantique espace;
    private volatile List<Unite> unites = List.of();
    private volatile Set<String> vocabulaireTexte = Set.of();
    private volatile java.time.Instant derniereReconstruction;

    public Moteur(DocumentRechercheRepository documents, PassageDocRepository passages, ParametresMoteurRepository parametresRepo,
                  LexiqueService lexique, @Value("${app.recherche.index-dir:./data/index}") String dossierIndex) throws IOException {
        this.documents = documents; this.passages = passages; this.parametresRepo = parametresRepo; this.lexique = lexique;
        this.dossier = "memoire".equals(dossierIndex) ? new ByteBuffersDirectory() : FSDirectory.open(Path.of(dossierIndex));
        IndexWriterConfig cfg = new IndexWriterConfig(analyseurIndex());
        cfg.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        this.writer = new IndexWriter(dossier, cfg);
        this.searchers = new SearcherManager(writer, null);
    }

    @PreDestroy
    void fermer() throws IOException { searchers.close(); writer.close(); dossier.close(); }

    static Analyzer analyseurIndex() {
        Map<String, Analyzer> champs = new HashMap<>();
        for (String c : List.of("titre", "resume", "motscles", "texte", "biblio")) {
            champs.put(c + "_fr", Analyse.pour(Analyse.FR));
            champs.put(c + "_en", Analyse.pour(Analyse.EN));
        }
        champs.put("concepts", new WhitespaceAnalyzer());
        return new PerFieldAnalyzerWrapper(Analyse.pour(Analyse.EN), champs);
    }

    public ParametresMoteur parametres() { return parametresRepo.findById(1L).orElseGet(ParametresMoteur::new); }

    // ════════════════════════════════════════════════════════════
    //  Indexation
    // ════════════════════════════════════════════════════════════

    /** Reconstruction complète des deux index à partir de la base (démarrage, réindexation globale). */
    public void reconstruire() {
        verrou.writeLock().lock();
        try {
            long t0 = System.currentTimeMillis();
            writer.deleteAll();
            publies.clear(); conceptsParDoc.clear();
            List<DocumentRecherche> docs = documents.findByStatut(DocumentRecherche.Statut.PUBLIE);
            Map<Long, List<PassageDoc>> ps = new HashMap<>();
            for (DocumentRecherche d : docs) {
                List<PassageDoc> l = passages.findByDocumentIdOrderByOrdre(d.getId());
                ps.put(d.getId(), l);
                ecrire(d, l);
            }
            writer.commit();
            searchers.maybeRefreshBlocking();
            construireEspace(docs, ps);
            derniereReconstruction = java.time.Instant.now();
            log.info("Index de recherche reconstruit : {} documents, {} unités sémantiques, {} dimensions ({} ms).",
                    docs.size(), unites.size(), espace == null ? 0 : espace.dimensions(), System.currentTimeMillis() - t0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally { verrou.writeLock().unlock(); }
    }

    /** Publication ou mise à jour d'un document : mise à jour incrémentale des deux index (§26.1). */
    public void indexer(DocumentRecherche d) {
        verrou.writeLock().lock();
        try {
            writer.deleteDocuments(new Term("doc", d.getId().toString()));
            publies.remove(d.getId()); conceptsParDoc.remove(d.getId());
            List<PassageDoc> ps = passages.findByDocumentIdOrderByOrdre(d.getId());
            if (d.getStatut() == DocumentRecherche.Statut.PUBLIE) ecrire(d, ps);
            writer.commit();
            searchers.maybeRefreshBlocking();
            // Repli (fold-in) des nouvelles unités dans l'espace sémantique existant
            List<Unite> l = new ArrayList<>(unites);
            l.removeIf(x -> x.docId() == d.getId());
            if (d.getStatut() == DocumentRecherche.Statut.PUBLIE && espace != null) l.addAll(unitesDe(d, ps, espace));
            unites = List.copyOf(l);
            if (espace == null && d.getStatut() == DocumentRecherche.Statut.PUBLIE) {
                verrou.writeLock().unlock();
                try { reconstruire(); } finally { verrou.writeLock().lock(); }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally { verrou.writeLock().unlock(); }
    }

    /** Retrait : le document disparaît immédiatement des deux index (§24.4). */
    public void retirer(Long id) {
        verrou.writeLock().lock();
        try {
            writer.deleteDocuments(new Term("doc", id.toString()));
            writer.commit();
            searchers.maybeRefreshBlocking();
            publies.remove(id); conceptsParDoc.remove(id);
            unites = unites.stream().filter(x -> x.docId() != id).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally { verrou.writeLock().unlock(); }
    }

    private void ecrire(DocumentRecherche d, List<PassageDoc> ps) throws IOException {
        DocumentRecherche copie = copie(d);
        publies.put(d.getId(), copie);
        String vis = d.visibiliteEffective().name();
        Map<Long, Integer> conceptsDoc = new HashMap<>();

        Document fiche = base(d, vis, "FICHE");
        String resume = String.join(" ", nn(d.getResume()), nn(d.getResumeAutreLangue()));
        String motsCles = String.join(" ; ", d.getMotsCles());
        deuxLangues(fiche, "titre", nn(d.getTitre()));
        deuxLangues(fiche, "resume", resume);
        deuxLangues(fiche, "motscles", motsCles);
        fiche.add(new TextField("auteurs", nn(d.getAuteursTexte()), Field.Store.NO));
        String texteFiche = nn(d.getTitre()) + " . " + resume + " . " + motsCles;
        Map<Long, Integer> cf = lexique.concepts(texteFiche);
        cf.forEach((k, v) -> conceptsDoc.merge(k, v * 3, Integer::sum));
        fiche.add(new TextField("concepts", jetons(cf), Field.Store.NO));
        writer.addDocument(fiche);

        for (PassageDoc p : ps) {
            Document x = base(d, vis, "PASSAGE");
            x.add(new StoredField("passage", p.getId()));
            x.add(new StoredField("pdeb", p.getPageDebut()));
            x.add(new StoredField("pfin", p.getPageFin()));
            deuxLangues(x, p.isBibliographie() ? "biblio" : "texte", p.getTexte());
            Map<Long, Integer> cp = p.isBibliographie() ? Map.of() : lexique.concepts(p.getTexte());
            cp.forEach((k, v) -> conceptsDoc.merge(k, v, Integer::sum));
            x.add(new TextField("concepts", jetons(cp), Field.Store.NO));
            writer.addDocument(x);
        }
        conceptsParDoc.put(d.getId(), conceptsDoc);
    }

    private static Document base(DocumentRecherche d, String vis, String nature) {
        Document x = new Document();
        x.add(new StringField("doc", d.getId().toString(), Field.Store.YES));
        x.add(new StringField("nature", nature, Field.Store.YES));
        x.add(new StringField("visib", vis, Field.Store.NO));
        return x;
    }

    private static void deuxLangues(Document x, String champ, String texte) {
        x.add(new TextField(champ + "_fr", texte, Field.Store.NO));
        x.add(new TextField(champ + "_en", texte, Field.Store.NO));
    }

    private static String jetons(Map<Long, Integer> concepts) {
        StringBuilder sb = new StringBuilder();
        concepts.forEach((k, v) -> { for (int i = 0; i < Math.min(v, 20); i++) sb.append(LexiqueService.jeton(k)).append(' '); });
        return sb.toString();
    }

    // ── Espace sémantique ─────────────────────────────────────────
    /** Sac de mots d'un texte pour la LSA : racines dans la langue du texte + concepts du lexique (poids double). */
    Map<String, Double> sac(String texte, String langue) {
        Map<String, Double> m = new HashMap<>();
        if (texte == null || texte.isBlank()) return m;
        if (langue == null) {
            for (String r : Analyse.racines(texte, Analyse.FR)) if (!Analyse.motVide(r)) m.merge(r, 0.5, Double::sum);
            for (String r : Analyse.racines(texte, Analyse.EN)) if (!Analyse.motVide(r)) m.merge(r, 0.5, Double::sum);
        } else for (String r : Analyse.racines(texte, langue)) m.merge(r, 1.0, Double::sum);
        lexique.concepts(texte).forEach((k, v) -> m.merge(LexiqueService.jeton(k), 2.0 * v, Double::sum));
        m.replaceAll((k, v) -> Math.max(1.0, v));
        return m;
    }

    private String texteFiche(DocumentRecherche d) {
        return nn(d.getTitre()) + ". " + nn(d.getTitre()) + ". " + nn(d.getResume()) + " " + nn(d.getResumeAutreLangue()) + " " + String.join(", ", d.getMotsCles());
    }

    private void construireEspace(List<DocumentRecherche> docs, Map<Long, List<PassageDoc>> ps) {
        ParametresMoteur prm = parametres();
        List<Map<String, Double>> sacs = new ArrayList<>();
        Set<String> voc = new HashSet<>();
        for (DocumentRecherche d : docs) {
            sacs.add(sac(texteFiche(d), null));
            for (PassageDoc p : ps.get(d.getId())) {
                if (p.isBibliographie()) continue;
                sacs.add(sac(p.getTexte(), p.getLangue()));
                for (String w : Analyse.mots(p.getTexte())) if (w.length() > 3 && !Analyse.motVide(w) && !w.matches("\\d+")) voc.add(w);
            }
            for (String w : Analyse.mots(texteFiche(d))) if (w.length() > 3 && !Analyse.motVide(w)) voc.add(w);
        }
        vocabulaireTexte = voc;
        EspaceSemantique e = EspaceSemantique.construire(sacs, prm.getDimensions(), 42L);
        List<Unite> l = new ArrayList<>();
        for (DocumentRecherche d : docs) l.addAll(unitesDe(d, ps.get(d.getId()), e));
        espace = e;
        unites = List.copyOf(l);
    }

    private List<Unite> unitesDe(DocumentRecherche d, List<PassageDoc> ps, EspaceSemantique e) {
        List<Unite> l = new ArrayList<>();
        l.add(new Unite(d.getId(), null, 0, 0, false, e.projeter(sac(texteFiche(d), null))));
        for (PassageDoc p : ps)
            if (!p.isBibliographie()) l.add(new Unite(d.getId(), p.getId(), p.getPageDebut(), p.getPageFin(), false, e.projeter(sac(p.getTexte(), p.getLangue()))));
        return l;
    }

    // ════════════════════════════════════════════════════════════
    //  Recherche
    // ════════════════════════════════════════════════════════════

    private record Classement(LinkedHashMap<Long, Double> scores, Map<Long, Integer> meilleurPassage, Map<Long, int[]> pages) {}

    public Reponse rechercher(Requete r, Set<Visibilite> visibles, boolean membre) {
        long t0 = System.nanoTime();
        ParametresMoteur prm = parametres();
        String q = r.q() == null ? "" : r.q().trim();
        if (q.length() > 300) q = q.substring(0, 300);
        String mode = r.mode() == null || r.mode().isBlank() ? (prm.isSemantiqueActive() ? "hybride" : "lexicale") : r.mode().toLowerCase(Locale.ROOT);
        if (!prm.isSemantiqueActive() && !mode.equals("lexicale")) mode = "lexicale";

        verrou.readLock().lock();
        try {
            Classement lex = null, sem = null;
            if (q.isEmpty()) {
                // Sans requête : tous les documents visibles, du plus récent au plus ancien
                LinkedHashMap<Long, Double> tous = new LinkedHashMap<>();
                publies.values().stream().filter(d -> visibles.contains(d.visibiliteEffective()))
                        .sorted(Comparator.comparing((DocumentRecherche d) -> d.getAnnee() == null ? 0 : d.getAnnee()).reversed()
                                .thenComparing(DocumentRecherche::getTitre, Comparator.nullsLast(Comparator.naturalOrder())))
                        .forEach(d -> tous.put(d.getId(), 0.0));
                lex = new Classement(tous, Map.of(), Map.of());
                mode = "lexicale";
            } else {
                if (!mode.equals("semantique")) lex = lexicale(q, visibles, prm);
                if (!mode.equals("lexicale")) sem = semantique(q, visibles, prm);
            }
            LinkedHashMap<Long, Double> fusion = fusionner(lex, sem, mode, prm);

            // Facettes calculées sur l'ensemble des résultats visibles, avant les filtres de facettes
            // (le filtre « chercheur » délimite le périmètre, il s'applique donc aussi aux facettes)
            Map<String, List<Facette>> facettes = facettes(r.chercheur() == null ? fusion.keySet()
                    : fusion.keySet().stream().filter(id -> publies.get(id) != null && publies.get(id).getChercheurIds().contains(r.chercheur()))
                        .collect(Collectors.toCollection(LinkedHashSet::new)));
            List<Long> ids = fusion.keySet().stream().filter(id -> filtre(publies.get(id), r)).collect(Collectors.toCollection(ArrayList::new));
            if ("annee".equals(r.tri())) ids.sort(Comparator.comparing((Long id) -> anneeDe(id)).reversed());
            else if ("titre".equals(r.tri())) ids.sort(Comparator.comparing((Long id) -> Analyse.plat(publies.get(id).getTitre())));

            int taille = Math.max(1, Math.min(50, r.taille() <= 0 ? 10 : r.taille()));
            int pages = (int) Math.ceil(ids.size() / (double) taille);
            int page = Math.max(0, Math.min(r.page(), Math.max(0, pages - 1)));
            List<Resultat> res = new ArrayList<>();
            Map<Long, Integer> rangsLex = rangs(lex), rangsSem = rangs(sem);
            List<String> motsQ = Analyse.mots(q).stream().filter(w -> !Analyse.motVide(w)).distinct().toList();
            for (Long id : ids.subList(Math.min(ids.size(), page * taille), Math.min(ids.size(), (page + 1) * taille)))
                res.add(resultat(id, q, motsQ, fusion.get(id), lex, sem, rangsLex, rangsSem, mode, membre));

            Suggestions sug = ids.isEmpty() && !q.isEmpty() ? suggestions(q, mode) : null;
            long duree = (System.nanoTime() - t0) / 1_000_000;
            return new Reponse(q, mode, res, ids.size(), duree, page, pages, facettes, sug, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally { verrou.readLock().unlock(); }
    }

    private int anneeDe(Long id) { Integer a = publies.get(id).getAnnee(); return a == null ? 0 : a; }

    private static boolean filtre(DocumentRecherche d, Requete r) {
        if (d == null) return false;
        if (r.types() != null && !r.types().isEmpty() && !r.types().contains(d.getType().name())) return false;
        if (r.anneeMin() != null && (d.getAnnee() == null || d.getAnnee() < r.anneeMin())) return false;
        if (r.anneeMax() != null && (d.getAnnee() == null || d.getAnnee() > r.anneeMax())) return false;
        if (r.axe() != null && !d.getAxeIds().contains(r.axe())) return false;
        if (r.chercheur() != null && !d.getChercheurIds().contains(r.chercheur())) return false;
        return r.langue() == null || r.langue().isBlank() || r.langue().equals(d.getLangue());
    }

    /** Recherche lexicale (niveau 1) : BM25 multi-champs pondéré, deux analyseurs, concepts du lexique. */
    private Classement lexicale(String q, Set<Visibilite> visibles, ParametresMoteur prm) throws IOException {
        Query requete = requeteLexicale(q, prm);
        LinkedHashMap<Long, Double> scores = new LinkedHashMap<>();
        Map<Long, Integer> meilleur = new HashMap<>();
        Map<Long, int[]> pages = new HashMap<>();
        if (requete == null) return new Classement(scores, meilleur, pages);
        BooleanQuery.Builder b = new BooleanQuery.Builder();
        b.add(requete, BooleanClause.Occur.MUST);
        b.add(filtreVisibilite(visibles), BooleanClause.Occur.FILTER);
        IndexSearcher s = searchers.acquire();
        try {
            TopDocs top = s.search(b.build(), 3000);
            StoredFields sf = s.storedFields();
            Map<Long, Double> fiche = new HashMap<>(), passage = new HashMap<>();
            for (ScoreDoc sd : top.scoreDocs) {
                Document x = sf.document(sd.doc);
                long id = Long.parseLong(x.get("doc"));
                if ("FICHE".equals(x.get("nature"))) fiche.merge(id, (double) sd.score, Math::max);
                else if (sd.score > passage.getOrDefault(id, -1.0)) {
                    passage.put(id, (double) sd.score);
                    IndexableField pf = x.getField("passage");
                    if (pf != null) {
                        meilleur.put(id, pf.numericValue().intValue());
                        pages.put(id, new int[]{x.getField("pdeb").numericValue().intValue(), x.getField("pfin").numericValue().intValue()});
                    }
                }
            }
            Set<Long> tous = new HashSet<>(fiche.keySet()); tous.addAll(passage.keySet());
            Map<Long, Double> agr = new HashMap<>();
            for (Long id : tous) {
                double f = fiche.getOrDefault(id, 0.0), p = passage.getOrDefault(id, 0.0);
                agr.put(id, Math.max(f, p) + 0.35 * Math.min(f, p));
            }
            agr.entrySet().stream().sorted(Map.Entry.<Long, Double>comparingByValue().reversed())
                    .forEach(e -> scores.put(e.getKey(), e.getValue()));
        } finally { searchers.release(s); }
        return new Classement(scores, meilleur, pages);
    }

    /** Requête privée des mots vides des deux langues (« de », « des », « the »…), qui ne sont pas des termes de recherche. */
    static String sansMotsVides(String q) {
        StringBuilder sb = new StringBuilder();
        for (String w : q.split("[\\s']+")) if (!Analyse.motVide(Analyse.plat(w))) sb.append(w).append(' ');
        return sb.toString().trim();
    }

    Query requeteLexicale(String qBrute, ParametresMoteur prm) {
        Map<Long, Integer> concepts = lexique.concepts(qBrute);
        String q = sansMotsVides(qBrute);
        List<String> fr = Analyse.racines(q, Analyse.FR), en = Analyse.racines(q, Analyse.EN);
        if (fr.isEmpty() && en.isEmpty() && concepts.isEmpty()) return null;
        BooleanQuery.Builder b = new BooleanQuery.Builder();
        Map<String, Double> poids = Map.of("titre", prm.getPoidsTitre(), "resume", prm.getPoidsResume(), "motscles", prm.getPoidsMotsCles(),
                "texte", prm.getPoidsTexte(), "biblio", prm.getPoidsBibliographie());
        for (var e : poids.entrySet()) {
            List<Query> variantes = new ArrayList<>();
            variantes.add(termes(e.getKey() + "_fr", fr, true));
            variantes.add(termes(e.getKey() + "_en", en, true));
            b.add(new BoostQuery(new DisjunctionMaxQuery(variantes.stream().filter(Objects::nonNull).toList(), 0.1f), e.getValue().floatValue()), BooleanClause.Occur.SHOULD);
        }
        Query aut = termes("auteurs", Analyse.racines(q, Analyse.EN), false);
        if (aut != null) b.add(new BoostQuery(aut, (float) prm.getPoidsAuteurs()), BooleanClause.Occur.SHOULD);
        for (Long c : concepts.keySet())
            b.add(new BoostQuery(new TermQuery(new Term("concepts", LexiqueService.jeton(c))), (float) prm.getPoidsLexique()), BooleanClause.Occur.SHOULD);
        // Proximité : les mots de la requête rapprochés dans le texte comptent davantage
        if (en.size() >= 2 && en.size() <= 8) {
            PhraseQuery.Builder pq = new PhraseQuery.Builder();
            for (int i = 0; i < en.size(); i++) pq.add(new Term("texte_en", en.get(i)), i);
            pq.setSlop(4);
            b.add(new BoostQuery(pq.build(), 1.5f), BooleanClause.Occur.SHOULD);
        }
        return b.build();
    }

    private static Query termes(String champ, List<String> racines, boolean ou) {
        if (racines.isEmpty()) return null;
        BooleanQuery.Builder b = new BooleanQuery.Builder();
        for (String r : new LinkedHashSet<>(racines)) b.add(new TermQuery(new Term(champ, r)), BooleanClause.Occur.SHOULD);
        return b.build();
    }

    private static Query filtreVisibilite(Set<Visibilite> visibles) {
        List<BytesRef> v = visibles.stream().map(x -> new BytesRef(x.name())).toList();
        return new TermInSetQuery("visib", v);
    }

    /** Recherche sémantique (niveau 2) : cosinus dans l'espace latent ; meilleur passage combiné à la fiche. */
    private Classement semantique(String q, Set<Visibilite> visibles, ParametresMoteur prm) {
        LinkedHashMap<Long, Double> scores = new LinkedHashMap<>();
        Map<Long, Integer> meilleur = new HashMap<>();
        Map<Long, int[]> pages = new HashMap<>();
        EspaceSemantique e = espace;
        if (e == null || e.dimensions() == 0) return new Classement(scores, meilleur, pages);
        float[] vq = e.projeter(sac(q, null));
        Map<Long, Double> fiche = new HashMap<>(), passage = new HashMap<>();
        for (Unite u : unites) {
            DocumentRecherche d = publies.get(u.docId());
            if (d == null || !visibles.contains(d.visibiliteEffective())) continue;   // filtre à la source
            double c = EspaceSemantique.cosinus(vq, u.vecteur());
            if (u.passageId() == null) fiche.merge(u.docId(), c, Math::max);
            else if (c > passage.getOrDefault(u.docId(), -1.0)) {
                passage.put(u.docId(), c);
                meilleur.put(u.docId(), u.passageId().intValue());
                pages.put(u.docId(), new int[]{u.pageDebut(), u.pageFin()});
            }
        }
        Map<Long, Double> agr = new HashMap<>();
        for (Long id : fiche.keySet()) {
            double f = fiche.get(id);
            Double p = passage.get(id);
            double s = p == null ? f : Math.max(f, 0.5 * f + 0.5 * p);
            if (s >= prm.getSeuilSemantique()) agr.put(id, s);
        }
        agr.entrySet().stream().sorted(Map.Entry.<Long, Double>comparingByValue().reversed()).limit(200)
                .forEach(x -> scores.put(x.getKey(), x.getValue()));
        return new Classement(scores, meilleur, pages);
    }

    /** Fusion (§26.4) : RRF (k = 60 par défaut) ou combinaison pondérée des scores normalisés ; bonus de récence. */
    private LinkedHashMap<Long, Double> fusionner(Classement lex, Classement sem, String mode, ParametresMoteur prm) {
        Map<Long, Double> f = new HashMap<>();
        if (mode.equals("lexicale") || sem == null) { if (lex != null) f.putAll(lex.scores()); }
        else if (mode.equals("semantique") || lex == null) f.putAll(sem.scores());
        else if ("PONDEREE".equalsIgnoreCase(prm.getFusion())) {
            double maxL = lex.scores().values().stream().mapToDouble(x -> x).max().orElse(1);
            double maxS = sem.scores().values().stream().mapToDouble(x -> x).max().orElse(1);
            lex.scores().forEach((k, v) -> f.merge(k, prm.getPoidsLexical() * v / maxL, Double::sum));
            sem.scores().forEach((k, v) -> f.merge(k, (1 - prm.getPoidsLexical()) * v / maxS, Double::sum));
        } else {
            int k = Math.max(1, prm.getKRrf());
            int i = 1; for (Long id : lex.scores().keySet()) f.merge(id, 1.0 / (k + i++), Double::sum);
            i = 1; for (Long id : sem.scores().keySet()) f.merge(id, 1.0 / (k + i++), Double::sum);
        }
        if (prm.getBonusRecence() > 0) {
            int an = Year.now().getValue();
            f.replaceAll((id, v) -> {
                Integer a = publies.containsKey(id) ? publies.get(id).getAnnee() : null;
                return a == null ? v : v * (1 + prm.getBonusRecence() * Math.max(0, 1 - (an - a) / 10.0));
            });
        }
        LinkedHashMap<Long, Double> r = new LinkedHashMap<>();
        boolean sansScore = lex != null && lex.scores().values().stream().allMatch(x -> x == 0.0) && mode.equals("lexicale");
        if (sansScore) { lex.scores().keySet().forEach(id -> r.put(id, 0.0)); return r; }
        f.entrySet().stream().filter(e -> publies.containsKey(e.getKey()))
                .sorted(Map.Entry.<Long, Double>comparingByValue().reversed()).forEach(e -> r.put(e.getKey(), e.getValue()));
        return r;
    }

    private static Map<Long, Integer> rangs(Classement c) {
        Map<Long, Integer> m = new HashMap<>();
        if (c == null) return m;
        int i = 1; for (Long id : c.scores().keySet()) m.put(id, i++);
        return m;
    }

    private Resultat resultat(Long id, String q, List<String> motsQ, double score, Classement lex, Classement sem,
                              Map<Long, Integer> rl, Map<Long, Integer> rs, String mode, boolean membre) {
        DocumentRecherche d = publies.get(id);
        Set<String> racinesQ = new HashSet<>(Analyse.racines(sansMotsVides(q), Analyse.FR));
        racinesQ.addAll(Analyse.racines(sansMotsVides(q), Analyse.EN));
        Map<Long, Integer> conceptsQ = lexique.concepts(q);

        // Passage le plus pertinent : lexical en priorité, sinon sémantique, sinon le résumé
        PassageDoc pl = lex != null && lex.meilleurPassage().containsKey(id) ? passages.findById(lex.meilleurPassage().get(id).longValue()).orElse(null) : null;
        PassageDoc psem = sem != null && sem.meilleurPassage().containsKey(id) ? passages.findById(sem.meilleurPassage().get(id).longValue()).orElse(null) : null;
        PassageDoc pAff = pl != null ? pl : psem;
        String source = pAff != null ? pAff.getTexte() : nn(d.getResume());
        List<Segment> extrait = surligner(source, racinesQ, conceptsQ.keySet(), 45);

        // « Pourquoi ce résultat ? »
        String tout = texteFiche(d) + " " + (pl != null ? pl.getTexte() : "") + " " + (psem != null ? psem.getTexte() : "");
        Set<String> racinesDoc = new HashSet<>(Analyse.racines(tout, Analyse.FR));
        racinesDoc.addAll(Analyse.racines(tout, Analyse.EN));
        List<String> trouves = motsQ.stream().filter(w -> {
            List<String> r = new ArrayList<>(Analyse.racines(w, Analyse.FR)); r.addAll(Analyse.racines(w, Analyse.EN));
            return r.stream().anyMatch(racinesDoc::contains);
        }).toList();
        Map<Long, Integer> conceptsDoc = conceptsParDoc.getOrDefault(id, Map.of());
        List<String> conceptsTrouves = conceptsQ.keySet().stream().filter(conceptsDoc::containsKey)
                .map(c -> lexique.concept(c)).filter(Objects::nonNull).map(LexiqueService.Concept::canonique).toList();
        List<String> themes = conceptsDoc.entrySet().stream().sorted(Map.Entry.<Long, Integer>comparingByValue().reversed()).limit(4)
                .map(e -> lexique.concept(e.getKey())).filter(Objects::nonNull).map(LexiqueService.Concept::canonique).toList();
        Double sl = lex != null ? lex.scores().get(id) : null, ss = sem != null ? sem.scores().get(id) : null;
        String methode = switch (mode) { case "lexicale" -> "BM25"; case "semantique" -> "Cosinus (LSA)"; default -> "RRF".equalsIgnoreCase(parametres().getFusion()) ? "Reciprocal Rank Fusion (k = " + parametres().getKRrf() + ")" : "Combinaison pondérée"; };
        Contribution contrib = new Contribution(rl.get(id), arrondi(sl), rs.get(id), arrondi(ss), arrondi(score), methode);
        Explication pourquoi = new Explication(trouves, conceptsTrouves,
                psem == null ? null : surligner(psem.getTexte(), racinesQ, conceptsQ.keySet(), 35),
                psem == null ? null : psem.getPageDebut(), contrib, themes);
        int[] pg = pAff == null ? null : new int[]{pAff.getPageDebut(), pAff.getPageFin()};
        return new Resultat(id, d.getTitre(), d.getAuteursTexte(), d.getAnnee(), d.getType().name(), d.getLangue(), d.getAxeIds(),
                d.getMotsCles(), extrait, pg == null ? null : pg[0], pg == null ? null : pg[1], pdfAutorise(d, membre, false),
                d.visibiliteEffective().name(), arrondi(score), pourquoi);
    }

    private static Double arrondi(Double x) { return x == null ? null : Math.round(x * 10000) / 10000.0; }
    private static double arrondi(double x) { return Math.round(x * 10000) / 10000.0; }

    /** Le PDF n'est diffusé que si la visibilité effective le permet (et jamais pendant l'embargo, sauf administrateur). */
    public static boolean pdfAutorise(DocumentRecherche d, boolean membre, boolean admin) {
        if (admin) return true;
        return switch (d.visibiliteEffective()) {
            case PUBLIC -> true;
            case PUBLIC_RESUME, INTERNE -> membre && (d.getEmbargoJusquau() == null || !d.getEmbargoJusquau().isAfter(java.time.LocalDate.now()));
            case PRIVE -> false;
        };
    }

    /** Extrait d'environ `fenetre` mots autour de la plus forte densité de termes trouvés, termes surlignés. */
    List<Segment> surligner(String texte, Set<String> racinesQ, Set<Long> conceptsQ, int fenetre) {
        List<Segment> r = new ArrayList<>();
        if (texte == null || texte.isBlank()) return r;
        String[] mots = texte.split("\\s+");
        boolean[] marque = new boolean[mots.length];
        for (int i = 0; i < mots.length; i++) {
            String w = mots[i];
            List<String> rac = new ArrayList<>(Analyse.racines(w, Analyse.FR)); rac.addAll(Analyse.racines(w, Analyse.EN));
            marque[i] = rac.stream().anyMatch(racinesQ::contains);
        }
        if (!conceptsQ.isEmpty()) {
            // Termes du lexique (variantes, autre langue) : repérés sur la forme plate, puis reportés sur les mots
            List<Integer> carte = new ArrayList<>();
            StringBuilder plat = new StringBuilder();
            for (int i = 0; i < mots.length; i++) {
                String p = Analyse.plat(mots[i]);
                if (p.isEmpty()) continue;
                for (String x : p.split(" ")) { plat.append(x).append(' '); carte.add(i); }
            }
            for (LexiqueService.Occurrence o : lexique.occurrences(plat.toString()))
                if (conceptsQ.contains(o.concept().id())) for (int j = o.debut(); j < o.fin() && j < carte.size(); j++) marque[carte.get(j)] = true;
        }
        int meilleur = 0, maxDensite = -1;
        for (int i = 0; i < Math.max(1, mots.length - fenetre + 1); i += 5) {
            int c = 0; for (int j = i; j < Math.min(mots.length, i + fenetre); j++) if (marque[j]) c++;
            if (c > maxDensite) { maxDensite = c; meilleur = i; }
        }
        int fin = Math.min(mots.length, meilleur + fenetre);
        List<Segment> brut = new ArrayList<>();
        if (meilleur > 0) brut.add(new Segment("… ", false));
        for (int i = meilleur; i < fin; i++) {
            String w = mots[i];
            if (marque[i]) {
                // La ponctuation autour du mot n'est pas surlignée
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([^\\p{L}\\p{N}]*)(.*?)([^\\p{L}\\p{N}]*)$").matcher(w);
                if (m.matches() && !m.group(2).isEmpty()) {
                    if (!m.group(1).isEmpty()) brut.add(new Segment(m.group(1), false));
                    brut.add(new Segment(m.group(2), true));
                    if (!m.group(3).isEmpty()) brut.add(new Segment(m.group(3), false));
                } else brut.add(new Segment(w, false));
            } else brut.add(new Segment(w, false));
            if (i < fin - 1) brut.add(new Segment(" ", marque[i] && marque[i + 1]));
        }
        for (Segment sg : brut) {
            if (!r.isEmpty() && r.get(r.size() - 1).m() == sg.m()) r.set(r.size() - 1, new Segment(r.get(r.size() - 1).t() + sg.t(), sg.m()));
            else r.add(sg);
        }
        if (fin < mots.length) r.add(new Segment(" …", false));
        return r;
    }

    private Map<String, List<Facette>> facettes(Collection<Long> ids) {
        Map<String, Map<String, Long>> c = new LinkedHashMap<>();
        for (String f : List.of("type", "annee", "axe", "langue")) c.put(f, new TreeMap<>());
        for (Long id : ids) {
            DocumentRecherche d = publies.get(id);
            if (d == null) continue;
            c.get("type").merge(d.getType().name(), 1L, Long::sum);
            if (d.getAnnee() != null) c.get("annee").merge(d.getAnnee().toString(), 1L, Long::sum);
            for (Long a : d.getAxeIds()) c.get("axe").merge(a.toString(), 1L, Long::sum);
            if (d.getLangue() != null) c.get("langue").merge(d.getLangue(), 1L, Long::sum);
        }
        Map<String, List<Facette>> r = new LinkedHashMap<>();
        c.forEach((k, m) -> r.put(k, m.entrySet().stream()
                .sorted(k.equals("annee") ? Map.Entry.<String, Long>comparingByKey().reversed() : Map.Entry.<String, Long>comparingByValue().reversed())
                .map(e -> new Facette(e.getKey(), e.getKey(), e.getValue())).toList()));
        return r;
    }

    /** Absence de résultat : mots proches du vocabulaire indexé, thèmes du lexique, mode sémantique. */
    private Suggestions suggestions(String q, String mode) {
        List<String> ref = new ArrayList<>();
        List<String> mots = Analyse.mots(q).stream().filter(w -> !Analyse.motVide(w)).toList();
        StringBuilder corrigee = new StringBuilder();
        boolean change = false;
        for (String w : mots) {
            String best = w; int bd = w.length() <= 4 ? 1 : 2;
            if (!vocabulaireTexte.contains(w)) {
                for (String v : vocabulaireTexte) {
                    if (Math.abs(v.length() - w.length()) > bd) continue;
                    int dd = Analyse.levenshtein(w, v);
                    if (dd <= bd && (best.equals(w) || dd < Analyse.levenshtein(w, best))) best = v;
                }
            }
            if (!best.equals(w)) change = true;
            corrigee.append(best).append(' ');
        }
        if (change) ref.add(corrigee.toString().trim());
        if (mots.size() > 2) ref.add(String.join(" ", mots.subList(0, 2)));
        List<String> themes = lexique.tous().stream().filter(c -> c.formes().stream().anyMatch(f -> {
            List<String> fm = Analyse.mots(f);
            return mots.stream().anyMatch(w -> w.length() > 3 && fm.stream().anyMatch(x -> x.startsWith(w.substring(0, Math.min(5, w.length())))));
        })).map(LexiqueService.Concept::canonique).limit(6).toList();
        return new Suggestions(ref, themes, !"semantique".equals(mode) && !"hybride".equals(mode));
    }

    // ── Autocomplétion, similaires, thématiques ──────────────────
    public List<String> autocompletion(String prefixe, Set<Visibilite> visibles) {
        String p = Analyse.plat(prefixe);
        if (p.length() < 2) return List.of();
        Map<String, Integer> c = new LinkedHashMap<>();
        for (LexiqueService.Concept k : lexique.tous())
            for (String f : k.formes()) if (Analyse.plat(f).startsWith(p) || Analyse.plat(f).contains(" " + p)) c.merge(f, 3, Integer::sum);
        for (DocumentRecherche d : publies.values()) {
            if (!visibles.contains(d.visibiliteEffective())) continue;
            for (String m : d.getMotsCles()) if (Analyse.plat(m).startsWith(p) || Analyse.plat(m).contains(" " + p)) c.merge(m, 2, Integer::sum);
            if (Analyse.plat(d.getTitre()).startsWith(p)) c.merge(d.getTitre(), 1, Integer::sum);
        }
        return c.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(e -> e.getKey().length()))
                .map(Map.Entry::getKey).filter(distinctPlat()).limit(8).toList();
    }

    private static java.util.function.Predicate<String> distinctPlat() {
        Set<String> vus = new HashSet<>();
        return s -> vus.add(Analyse.plat(s));
    }

    /** Cinq documents les plus proches par titre et résumé, hors lui-même, dans le respect de la visibilité (§26.6). */
    public List<DocumentRecherche> similaires(Long id, Set<Visibilite> visibles, int n) {
        Unite ref = unites.stream().filter(u -> u.docId() == id && u.passageId() == null).findFirst().orElse(null);
        if (ref == null) return List.of();
        return unites.stream().filter(u -> u.passageId() == null && u.docId() != id)
                .filter(u -> publies.containsKey(u.docId()) && visibles.contains(publies.get(u.docId()).visibiliteEffective()))
                .sorted(Comparator.comparingDouble((Unite u) -> -EspaceSemantique.cosinus(ref.vecteur(), u.vecteur())))
                .limit(n).map(u -> publies.get(u.docId())).toList();
    }

    /** Recherche « par document exemple » : texte ou résumé déposé → travaux proches. */
    public List<Map.Entry<DocumentRecherche, Double>> procheDe(String texte, Set<Visibilite> visibles, int n) {
        EspaceSemantique e = espace;
        if (e == null) return List.of();
        float[] v = e.projeter(sac(texte, Analyse.langue(texte)));
        Map<Long, Double> best = new HashMap<>();
        for (Unite u : unites) {
            DocumentRecherche d = publies.get(u.docId());
            if (d == null || !visibles.contains(d.visibiliteEffective())) continue;
            best.merge(u.docId(), EspaceSemantique.cosinus(v, u.vecteur()), Math::max);
        }
        return best.entrySet().stream().sorted(Map.Entry.<Long, Double>comparingByValue().reversed()).limit(n)
                .map(x -> Map.entry(publies.get(x.getKey()), arrondi(x.getValue()))).toList();
    }

    public Collection<DocumentRecherche> publiesVisibles(Set<Visibilite> visibles) {
        return publies.values().stream().filter(d -> visibles.contains(d.visibiliteEffective())).toList();
    }

    /** Statistiques de rareté provisoires (avant la première construction des index, corpus d'essai). */
    public void prechauffer(List<String> textes) {
        if (espace != null && espace.dimensions() > 0) return;
        List<Map<String, Double>> sacs = new ArrayList<>();
        for (String t : textes) sacs.add(sac(t, Analyse.langue(t)));
        espace = EspaceSemantique.construire(sacs, 20, 7L);
    }

    public Map<Long, Integer> conceptsDe(Long id) { return conceptsParDoc.getOrDefault(id, Map.of()); }

    // ── État des index ───────────────────────────────────────────
    public record Etat(int documentsIndexes, int entreesLexicales, int unitesSemantiques, int dimensions, int vocabulaire,
                       java.time.Instant derniereReconstruction, String version) {}

    public Etat etat() {
        try {
            IndexSearcher s = searchers.acquire();
            try {
                EspaceSemantique e = espace;
                return new Etat(publies.size(), s.getIndexReader().numDocs(), unites.size(), e == null ? 0 : e.dimensions(),
                        e == null ? 0 : e.tailleVocabulaire(), derniereReconstruction, VERSION_PIPELINE);
            } finally { searchers.release(s); }
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    /** Racines (FR + EN) d'un texte, pour l'extraction des mots-clés : idf calculé sur le corpus courant. */
    public double idf(String racine) { EspaceSemantique e = espace; return e == null ? 1.0 : Math.max(0.5, e.idf(racine)); }
    public int nbUnites() { return unites.size(); }

    static DocumentRecherche copie(DocumentRecherche d) {
        DocumentRecherche c = new DocumentRecherche();
        org.springframework.beans.BeanUtils.copyProperties(d, c);
        c.setMotsCles(new ArrayList<>(d.getMotsCles()));
        c.setAxeIds(new ArrayList<>(d.getAxeIds()));
        c.setChercheurIds(new ArrayList<>(d.getChercheurIds()));
        c.setMotsClesAuteur(new ArrayList<>(d.getMotsClesAuteur()));
        return c;
    }

    private static String nn(String s) { return s == null ? "" : s; }
}
