package com.projetweb.webapp.recherche;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PassageDocRepository extends JpaRepository<PassageDoc, Long> {
    List<PassageDoc> findByDocumentIdOrderByOrdre(Long documentId);
    @org.springframework.transaction.annotation.Transactional
    void deleteByDocumentId(Long documentId);
}
