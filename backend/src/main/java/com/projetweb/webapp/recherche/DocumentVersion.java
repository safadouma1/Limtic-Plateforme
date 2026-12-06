package com.projetweb.webapp.recherche;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Versions successives du fichier d'un document (§24.4) : seule la version courante est indexée. */
@Entity @Table(name = "document_versions", indexes = @Index(columnList = "documentId"))
@Getter @Setter @NoArgsConstructor
public class DocumentVersion {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long documentId;
    private int numero;
    @Column(length = 255) private String nomFichier;
    @Column(length = 64) private String sha256;
    private long taille;
    @com.fasterxml.jackson.annotation.JsonIgnore @Column(length = 500) private String chemin;
    @Column(length = 200) private String deposePar;
    private Instant date = Instant.now();
}
