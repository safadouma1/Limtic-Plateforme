package com.projetweb.webapp.recherche;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Lexique thématique (§25.5) : terme canonique du laboratoire et ses variantes françaises et anglaises
 * (« réseau de neurones convolutif », « CNN », « convolutional neural network »), rattaché à un axe.
 * Il normalise les mots-clés et étend les requêtes, y compris d'une langue à l'autre.
 */
@Entity @Table(name = "lexique_thematique")
@Getter @Setter @NoArgsConstructor
public class TermeLexique {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 200) private String canonique;
    /** Variantes séparées par « | ». */
    @Column(length = 2000) private String variantes;
    private Long axeId;

    public TermeLexique(String canonique, String variantes, Long axeId) {
        this.canonique = canonique; this.variantes = variantes; this.axeId = axeId;
    }

    public java.util.List<String> toutesFormes() {
        java.util.List<String> l = new java.util.ArrayList<>();
        l.add(canonique);
        if (variantes != null) for (String v : variantes.split("\\|")) if (!v.isBlank()) l.add(v.trim());
        return l;
    }
}
