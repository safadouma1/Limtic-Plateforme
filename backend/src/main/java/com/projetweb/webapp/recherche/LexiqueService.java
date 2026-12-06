package com.projetweb.webapp.recherche;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lexique thématique en mémoire (§25.5) : repère dans un texte les termes du laboratoire, quelle que soit
 * leur forme (française, anglaise, sigle), et les ramène à un identifiant de concept « c12 ».
 * Les variantes sont comparées sur leur forme plate (sans accents ni ponctuation), au pluriel près.
 */
@Service
public class LexiqueService {

    public record Concept(Long id, String canonique, Long axeId, List<String> formes) {}
    public record Occurrence(Concept concept, int debut, int fin) {}

    private record Forme(String[] mots, Concept concept) {}

    private final TermeLexiqueRepository repo;
    private final AtomicReference<Map<String, List<Forme>>> index = new AtomicReference<>(Map.of());
    private final AtomicReference<Map<Long, Concept>> concepts = new AtomicReference<>(Map.of());

    public LexiqueService(TermeLexiqueRepository repo) { this.repo = repo; }

    public synchronized void recharger() {
        Map<String, List<Forme>> idx = new HashMap<>();
        Map<Long, Concept> cs = new LinkedHashMap<>();
        for (TermeLexique t : repo.findAll()) {
            Concept c = new Concept(t.getId(), t.getCanonique(), t.getAxeId(), t.toutesFormes());
            cs.put(t.getId(), c);
            for (String f : c.formes()) {
                String[] mots = singuliers(Analyse.plat(f));
                if (mots.length == 0 || mots[0].isEmpty()) continue;
                idx.computeIfAbsent(mots[0], k -> new ArrayList<>()).add(new Forme(mots, c));
            }
        }
        // Les formes les plus longues d'abord : « apprentissage profond » avant « apprentissage »
        idx.values().forEach(l -> l.sort((a, b) -> b.mots.length - a.mots.length));
        index.set(idx);
        concepts.set(cs);
    }

    public Collection<Concept> tous() { return concepts.get().values(); }
    public Concept concept(Long id) { return concepts.get().get(id); }

    /** Concepts présents dans le texte, avec leur position en mots (sur la forme plate). */
    public List<Occurrence> occurrences(String texte) {
        List<Occurrence> r = new ArrayList<>();
        if (texte == null || texte.isBlank()) return r;
        String[] mots = singuliers(Analyse.plat(texte));
        Map<String, List<Forme>> idx = index.get();
        for (int i = 0; i < mots.length; i++) {
            List<Forme> candidates = idx.get(mots[i]);
            if (candidates == null) continue;
            for (Forme f : candidates) {
                if (i + f.mots.length > mots.length) continue;
                boolean ok = true;
                for (int j = 1; j < f.mots.length && ok; j++) ok = f.mots[j].equals(mots[i + j]);
                if (ok) { r.add(new Occurrence(f.concept, i, i + f.mots.length)); i += f.mots.length - 1; break; }
            }
        }
        return r;
    }

    /** Fréquence de chaque concept dans le texte. */
    public Map<Long, Integer> concepts(String texte) {
        Map<Long, Integer> m = new LinkedHashMap<>();
        for (Occurrence o : occurrences(texte)) m.merge(o.concept().id(), 1, Integer::sum);
        return m;
    }

    /** Jeton indexé pour un concept : identique en français et en anglais, c'est ce qui rend la recherche translingue. */
    public static String jeton(Long id) { return "c" + id; }

    /** Forme canonique d'un mot-clé s'il appartient au lexique, sinon le mot-clé lui-même. */
    public String normaliserMotCle(String motCle) {
        List<Occurrence> o = occurrences(motCle);
        if (o.size() == 1 && o.get(0).fin() - o.get(0).debut() == singuliers(Analyse.plat(motCle)).length)
            return o.get(0).concept().canonique();
        return motCle;
    }

    /** Singulier approximatif, commun au français et à l'anglais (images → image, réseaux → reseau). */
    static String[] singuliers(String plat) {
        if (plat.isEmpty()) return new String[0];
        String[] m = plat.split(" ");
        for (int i = 0; i < m.length; i++) m[i] = singulier(m[i]);
        return m;
    }

    static String singulier(String w) {
        if (w.length() <= 3) return w;
        if (w.endsWith("eaux")) return w.substring(0, w.length() - 1);
        if (w.endsWith("aux") && w.length() > 4) return w.substring(0, w.length() - 3) + "al";
        if (w.endsWith("ies") && w.length() > 4) return w.substring(0, w.length() - 3) + "y";
        if (w.endsWith("ss") || w.endsWith("us") || w.endsWith("is")) return w;
        if (w.endsWith("s") || w.endsWith("x")) return w.substring(0, w.length() - 1);
        return w;
    }
}
