package com.projetweb.webapp.recherche;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * Évaluation de la qualité du moteur (chapitre 31) : jeu de requêtes avec jugements de pertinence gradués
 * (0 non pertinent, 1 pertinent, 2 très pertinent), métriques P@5, R@10, MRR et nDCG@10, par mode et par langue.
 */
@Component
public class Evaluation {

    public record Jugement(String requete, String categorie, String langue, Map<String, Integer> pertinents) {}
    public record ParRequete(String requete, String categorie, String langue, double p5, double r10, double rr, double ndcg10, List<String> top5) {}
    public record Mesures(String mode, int requetes, double p5, double r10, double mrr, double ndcg10, Map<String, Double> ndcgParLangue,
                          Map<String, Double> ndcgParCategorie, List<ParRequete> detail) {}
    public record Rapport(int corpus, List<Mesures> modes, Map<String, Double> seuils, String note) {}

    private final Moteur moteur;
    private final DocumentRechercheRepository documents;
    private final ObjectMapper json = new ObjectMapper();

    public Evaluation(Moteur moteur, DocumentRechercheRepository documents) { this.moteur = moteur; this.documents = documents; }

    public List<Jugement> jeu() {
        try (InputStream in = new ClassPathResource("recherche/evaluation.json").getInputStream()) {
            return json.readValue(in, new TypeReference<>() {});
        } catch (IOException e) { throw new IllegalStateException("Jeu d'évaluation illisible", e); }
    }

    public Rapport evaluer() {
        List<Jugement> jeu = jeu();
        Map<Long, String> titres = new HashMap<>();
        documents.findByStatut(DocumentRecherche.Statut.PUBLIE).forEach(d -> titres.put(d.getId(), Analyse.plat(d.getTitre())));
        Set<DocumentRecherche.Visibilite> toutes = EnumSet.allOf(DocumentRecherche.Visibilite.class);
        List<Mesures> modes = new ArrayList<>();
        for (String mode : List.of("lexicale", "semantique", "hybride")) {
            List<ParRequete> det = new ArrayList<>();
            for (Jugement j : jeu) {
                // Pertinence de chaque document publié : début du titre normalisé
                Map<Long, Integer> rel = new HashMap<>();
                j.pertinents().forEach((prefixe, niv) -> {
                    String p = Analyse.plat(prefixe);
                    titres.forEach((id, t) -> { if (t.startsWith(p)) rel.merge(id, niv, Math::max); });
                });
                if (rel.isEmpty()) continue;
                Moteur.Reponse r = moteur.rechercher(new Moteur.Requete(j.requete(), mode, null, null, null, null, null, null, 0, 10), toutes, true);
                List<Long> ids = r.resultats().stream().map(Moteur.Resultat::id).toList();
                long trouves5 = ids.stream().limit(5).filter(rel::containsKey).count();
                long trouves10 = ids.stream().limit(10).filter(rel::containsKey).count();
                double rr = 0;
                for (int i = 0; i < ids.size(); i++) if (rel.containsKey(ids.get(i))) { rr = 1.0 / (i + 1); break; }
                double dcg = 0;
                for (int i = 0; i < Math.min(10, ids.size()); i++) dcg += (Math.pow(2, rel.getOrDefault(ids.get(i), 0)) - 1) / log2(i + 2);
                List<Integer> ideal = rel.values().stream().sorted(Comparator.reverseOrder()).limit(10).toList();
                double idcg = 0;
                for (int i = 0; i < ideal.size(); i++) idcg += (Math.pow(2, ideal.get(i)) - 1) / log2(i + 2);
                det.add(new ParRequete(j.requete(), j.categorie(), j.langue(), trouves5 / 5.0, trouves10 / (double) Math.min(10, rel.size()), rr,
                        idcg == 0 ? 0 : dcg / idcg, r.resultats().stream().limit(5).map(Moteur.Resultat::titre).toList()));
            }
            Map<String, Double> parLangue = new TreeMap<>(), parCat = new TreeMap<>();
            det.stream().map(ParRequete::langue).distinct().forEach(l -> parLangue.put(l, arr(det.stream().filter(x -> l.equals(x.langue())).mapToDouble(ParRequete::ndcg10).average().orElse(0))));
            det.stream().map(ParRequete::categorie).distinct().forEach(c -> parCat.put(c, arr(det.stream().filter(x -> c.equals(x.categorie())).mapToDouble(ParRequete::ndcg10).average().orElse(0))));
            modes.add(new Mesures(mode, det.size(), arr(moy(det, ParRequete::p5)), arr(moy(det, ParRequete::r10)), arr(moy(det, ParRequete::rr)),
                    arr(moy(det, ParRequete::ndcg10)), parLangue, parCat, det));
        }
        return new Rapport(titres.size(), modes, Map.of("p5", 0.5, "mrr", 0.6, "ndcg10", 0.6),
                "Jugements de pertinence établis à partir des titres et résumés du corpus de démonstration ; à confirmer par deux annotateurs (§31.2). "
                + "Ces scores sont optimistes : le lexique thématique a été construit sur ce même corpus. Ils servent à détecter une régression, pas à mesurer la qualité sur de nouveaux documents.");
    }

    private static double log2(double x) { return Math.log(x) / Math.log(2); }
    private static double moy(List<ParRequete> l, java.util.function.ToDoubleFunction<ParRequete> f) { return l.stream().mapToDouble(f).average().orElse(0); }
    private static double arr(double x) { return Math.round(x * 1000) / 1000.0; }
}
