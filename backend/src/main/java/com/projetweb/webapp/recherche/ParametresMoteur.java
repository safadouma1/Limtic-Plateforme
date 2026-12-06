package com.projetweb.webapp.recherche;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Paramètres du moteur réservés au super-administrateur (§27.3), modifiables sans redéploiement. Ligne unique (id = 1). */
@Entity @Table(name = "moteur_parametres")
@Getter @Setter @NoArgsConstructor
public class ParametresMoteur {
    @Id private Long id = 1L;
    // Pondérations des champs (recherche lexicale)
    private double poidsTitre = 3.0;
    private double poidsResume = 2.0;
    private double poidsMotsCles = 2.5;
    private double poidsAuteurs = 1.5;
    private double poidsTexte = 1.0;
    private double poidsBibliographie = 0.2;
    private double poidsLexique = 1.2;
    // Recherche sémantique
    private boolean semantiqueActive = true;
    private double seuilSemantique = 0.12;
    private int dimensions = 120;
    // Fusion
    @Column(length = 10) private String fusion = "RRF";   // RRF ou PONDEREE
    private int kRrf = 60;
    // Nom JSON explicite : la convention JavaBeans transformerait getKRrf() en « krrf »
    @com.fasterxml.jackson.annotation.JsonProperty("kRrf") public int getKRrf() { return kRrf; }
    @com.fasterxml.jackson.annotation.JsonProperty("kRrf") public void setKRrf(int k) { this.kRrf = k; }
    private double poidsLexical = 0.5;                       // pour la combinaison pondérée
    private double bonusRecence = 0.0;                       // 0 = désactivé
    // Découpage
    private int taillePassage = 250;
    private int chevauchement = 18;                          // en %
    // Ingestion
    private int tailleMaxMo = 100;
    private double seuilAxe = 0.08;
    private int seuilOcrCaracteresParPage = 200;
}
