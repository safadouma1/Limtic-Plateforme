package com.projetweb.webapp.recherche;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DocumentRechercheRepository extends JpaRepository<DocumentRecherche, Long> {
    List<DocumentRecherche> findByStatut(DocumentRecherche.Statut statut);
    List<DocumentRecherche> findBySha256(String sha256);
}
