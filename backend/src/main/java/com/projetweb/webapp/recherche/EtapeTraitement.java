package com.projetweb.webapp.recherche;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Journal du pipeline (§25.8) : document, étape, statut, durée, message. */
@Entity @Table(name = "document_journal_traitement", indexes = @Index(columnList = "documentId"))
@Getter @Setter @NoArgsConstructor
public class EtapeTraitement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long documentId;
    @Column(length = 40) private String etape;
    @Column(length = 10) private String statut;
    private long dureeMs;
    @Column(length = 1000) private String message;
    private int tentative;
    private Instant date = Instant.now();
}
