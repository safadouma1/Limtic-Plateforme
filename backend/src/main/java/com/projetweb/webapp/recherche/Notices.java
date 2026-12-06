package com.projetweb.webapp.recherche;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Notices de démonstration du jeu d'essai (résumés et mots-clés rédigés à partir des titres du rapport 2025,
 * à remplacer par les résumés des auteurs) : fichiers « titre|mots-clés|résumé » des ressources.
 */
public final class Notices {
    private Notices() {}

    public record Notice(String cle, List<String> motsCles, String resume) {}

    public static List<Notice> lire(String ressource) {
        List<Notice> r = new ArrayList<>();
        try (InputStream in = new ClassPathResource(ressource).getInputStream()) {
            String[] lignes = new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\r?\\n");
            for (int i = 1; i < lignes.length; i++) {
                String[] c = lignes[i].split("\\|", 3);
                if (c.length < 3) continue;
                r.add(new Notice(c[0].trim(), Arrays.stream(c[1].split(";")).map(String::trim).filter(s -> !s.isEmpty()).toList(), c[2].trim()));
            }
        } catch (IOException e) { throw new IllegalStateException("Ressource illisible : " + ressource, e); }
        return r;
    }

    /** Notice dont la clé est le début (normalisé) du titre donné. */
    public static Optional<Notice> pour(List<Notice> notices, String titre) {
        String t = Analyse.plat(titre);
        return notices.stream().filter(n -> t.startsWith(Analyse.plat(n.cle()))).findFirst();
    }
}
