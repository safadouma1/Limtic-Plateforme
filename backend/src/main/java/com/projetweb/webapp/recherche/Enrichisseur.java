package com.projetweb.webapp.recherche;

import com.projetweb.webapp.model.Domaine;
import com.projetweb.webapp.model.Publication;
import com.projetweb.webapp.repository.DomaineRepository;
import com.projetweb.webapp.repository.PublicationRepository;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Enrichissement automatique et local d'un document (§25.4, §25.5) :
 * résumé extractif (phrases les plus centrales), mots-clés (n-grammes pondérés TF-IDF puis normalisés par le lexique),
 * axes de recherche proposés avec un score de confiance (similarité cosinus document / profil de l'axe).
 */
@Component
public class Enrichisseur {

    private final LexiqueService lexique;
    private final Moteur moteur;
    private final DomaineRepository domaines;
    private final PublicationRepository publications;

    public Enrichisseur(LexiqueService lexique, Moteur moteur, DomaineRepository domaines, PublicationRepository publications) {
        this.lexique = lexique; this.moteur = moteur; this.domaines = domaines; this.publications = publications;
    }

    /** Résumé extractif : phrases les plus proches du centroïde TF-IDF du document, dans leur ordre d'origine. */
    public String resumeExtractif(String texte, String langue, int nbPhrases) {
        List<String> ph = Analyse.phrases(texte);
        if (ph.isEmpty()) return null;
        if (ph.size() > 400) ph = ph.subList(0, 400);
        String lg = langue == null ? Analyse.EN : langue;
        List<Map<String, Double>> vecs = new ArrayList<>();
        Map<String, Double> centre = new HashMap<>();
        for (String p : ph) {
            Map<String, Double> v = new HashMap<>();
            for (String r : Analyse.racines(p, lg)) v.merge(r, moteur.idf(r), Double::sum);
            vecs.add(v);
            v.forEach((k, x) -> centre.merge(k, x, Double::sum));
        }
        double nc = norme(centre);
        List<double[]> scores = new ArrayList<>();
        for (int i = 0; i < ph.size(); i++) {
            Map<String, Double> v = vecs.get(i);
            double nv = norme(v);
            if (nv == 0 || ph.get(i).length() > 450 || ph.get(i).matches(".*(http|www\\.|@|\\[\\d+]).*")) continue;
            double dot = 0; for (var e : v.entrySet()) dot += e.getValue() * centre.getOrDefault(e.getKey(), 0.0);
            double pos = 1.0 + 0.3 * Math.max(0, 1 - i / 15.0);   // le début d'un texte résume souvent le propos
            scores.add(new double[]{i, dot / (nv * nc) * pos});
        }
        List<Integer> choisies = scores.stream().sorted((a, b) -> Double.compare(b[1], a[1])).limit(nbPhrases)
                .map(x -> (int) x[0]).sorted().toList();
        String r = choisies.stream().map(ph::get).collect(Collectors.joining(" "));
        return r.isBlank() ? null : Analyse.tronquer(r, 1500);
    }

    private static double norme(Map<String, Double> v) { double s = 0; for (double x : v.values()) s += x * x; return Math.sqrt(s); }

    /**
     * Mots-clés : ceux de l'auteur d'abord, complétés par des n-grammes (1 à 3 mots, sans mot vide aux extrémités)
     * pondérés par leur fréquence (titre ×3, résumé ×2) et leur rareté dans le corpus, puis normalisés par le lexique.
     */
    public List<String> motsCles(List<String> auteur, String titre, String resume, String texte, String langue, int max) {
        Map<String, Double> score = new HashMap<>();
        Map<String, String> forme = new HashMap<>();
        compter(titre, 3.0, score, forme);
        compter(resume, 2.0, score, forme);
        compter(texte == null ? null : texte.length() > 60000 ? texte.substring(0, 60000) : texte, 1.0, score, forme);
        String lg = langue == null ? Analyse.EN : langue;
        Map<String, Double> final_ = new HashMap<>();
        for (var e : score.entrySet()) {
            String[] mots = e.getKey().split(" ");
            if (e.getValue() < 2.0) continue;
            double idf = 0; int n = 0;
            for (String m : mots) for (String r : Analyse.racines(m, lg)) { idf += moteur.idf(r); n++; }
            if (n == 0) continue;
            double s = e.getValue() * (idf / n) * (mots.length == 1 ? 1.0 : mots.length == 2 ? 1.6 : 1.3);
            final_.put(e.getKey(), s);
        }
        // Concepts du lexique présents : bonus, et forme canonique
        Map<Long, Integer> concepts = lexique.concepts(String.join(" . ", Objects.toString(titre, ""), Objects.toString(resume, "")));
        List<String> r = new ArrayList<>();
        Set<String> vus = new HashSet<>();
        for (String a : auteur) { String n = lexique.normaliserMotCle(a); if (vus.add(Analyse.plat(n))) r.add(n); }
        for (Long c : concepts.keySet()) {
            if (r.size() >= max) break;
            String canon = lexique.concept(c).canonique();
            if (vus.add(Analyse.plat(canon))) r.add(canon);
        }
        List<String> candidats = final_.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .map(Map.Entry::getKey).toList();
        for (String c : candidats) {
            if (r.size() >= max) break;
            String f = lexique.normaliserMotCle(forme.getOrDefault(c, c));
            String p = Analyse.plat(f);
            // Évite les doublons inclus (« learning » si « deep learning » est déjà retenu)
            if (vus.stream().anyMatch(v -> v.contains(p) || p.contains(v))) continue;
            vus.add(p);
            r.add(f);
        }
        return r;
    }

    private static void compter(String texte, double poids, Map<String, Double> score, Map<String, String> forme) {
        if (texte == null || texte.isBlank()) return;
        for (String phrase : texte.split("[.;:!?()\\[\\]\\n,]")) {
            String[] brut = phrase.trim().split("\\s+");
            List<String> plats = new ArrayList<>(), orig = new ArrayList<>();
            for (String b : brut) {
                String p = Analyse.plat(b);
                if (p.isEmpty() || p.contains(" ")) { plats.add(""); orig.add(""); continue; }
                plats.add(p); orig.add(b.replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$", ""));
            }
            for (int n = 1; n <= 3; n++)
                for (int i = 0; i + n <= plats.size(); i++) {
                    List<String> g = plats.subList(i, i + n);
                    if (g.contains("")) continue;
                    if (Analyse.motVide(g.get(0)) || Analyse.motVide(g.get(n - 1))) continue;
                    if (g.stream().anyMatch(x -> x.length() < 3 && !x.matches("[a-z]{2}") || x.matches("\\d+"))) continue;
                    if (n == 1 && g.get(0).length() < 4) continue;
                    String cle = String.join(" ", g);
                    score.merge(cle, poids, Double::sum);
                    forme.putIfAbsent(cle, String.join(" ", orig.subList(i, i + n)));
                }
        }
    }

    public record AxePropose(Long id, String nom, double score) {}

    /** Axes proposés : cosinus entre le document et le profil de chaque axe (description, lexique, publications classées). */
    public List<AxePropose> axes(String texteDocument, String langue) {
        Map<String, Double> doc = sac(texteDocument);
        List<AxePropose> r = new ArrayList<>();
        Map<Long, StringBuilder> profils = new LinkedHashMap<>();
        for (Domaine d : domaines.findAll()) profils.put(d.getId(), new StringBuilder(d.getNom() + ". " + Objects.toString(d.getDescription(), "") + ". "));
        for (LexiqueService.Concept c : lexique.tous())
            if (c.axeId() != null && profils.containsKey(c.axeId())) profils.get(c.axeId()).append(String.join(" ; ", c.formes())).append(". ");
        for (Publication p : publications.findAll())
            if (p.getDomaine() != null && profils.containsKey(p.getDomaine().getId()))
                profils.get(p.getDomaine().getId()).append(p.getTitre()).append(". ").append(String.join(", ", p.getMotsCles())).append(". ");
        for (Domaine d : domaines.findAll()) {
            Map<String, Double> axe = sac(profils.get(d.getId()).toString());
            double dot = 0; for (var e : doc.entrySet()) dot += e.getValue() * axe.getOrDefault(e.getKey(), 0.0);
            double n = norme(doc) * norme(axe);
            r.add(new AxePropose(d.getId(), d.getNom(), n == 0 ? 0 : Math.round(dot / n * 1000) / 1000.0));
        }
        r.sort(Comparator.comparingDouble(AxePropose::score).reversed());
        return r;
    }

    /** Sac de mots TF-IDF (racines FR + EN et concepts du lexique). */
    private Map<String, Double> sac(String texte) {
        Map<String, Double> m = new HashMap<>();
        for (String r : Analyse.racines(texte, Analyse.FR)) m.merge(r, 0.5, Double::sum);
        for (String r : Analyse.racines(texte, Analyse.EN)) m.merge(r, 0.5, Double::sum);
        lexique.concepts(texte).forEach((k, v) -> m.merge(LexiqueService.jeton(k), 3.0 * v, Double::sum));
        m.replaceAll((k, v) -> (1 + Math.log(Math.max(1, v))) * (k.startsWith("c") && k.substring(1).matches("\\d+") ? 2.0 : moteur.idf(k)));
        return m;
    }
}
