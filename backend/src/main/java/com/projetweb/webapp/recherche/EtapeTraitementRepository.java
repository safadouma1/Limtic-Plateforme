package com.projetweb.webapp.recherche;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface EtapeTraitementRepository extends JpaRepository<EtapeTraitement, Long> {
    List<EtapeTraitement> findByDocumentIdOrderByIdDesc(Long documentId);
}
