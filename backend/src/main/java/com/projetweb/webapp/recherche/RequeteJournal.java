package com.projetweb.webapp.recherche;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Requête enregistrée sans identité ni adresse IP (§27.4), conservée 12 mois. */
@Entity @Table(name = "recherche_journal")
@Getter @Setter @NoArgsConstructor
public class RequeteJournal {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 300) private String requete;
    @Column(length = 15) private String mode;
    private int nbResultats;
    private long dureeMs;
    private int clics;
    private Instant date = Instant.now();
}
