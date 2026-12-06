package com.projetweb.webapp.recherche;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Passage de 200 à 300 mots (§25.6), avec ses pages de début et de fin. */
@Entity @Table(name = "document_passages", indexes = @Index(columnList = "documentId"))
@Getter @Setter @NoArgsConstructor
public class PassageDoc {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long documentId;
    private int ordre;
    private int pageDebut;
    private int pageFin;
    @Column(length = 300) private String section;
    @Lob @Column(columnDefinition = "CLOB") private String texte;
    /** Passage de la bibliographie : indexé à part, avec un poids réduit (§25.2). */
    private boolean bibliographie;
    @Column(length = 5) private String langue;
}
