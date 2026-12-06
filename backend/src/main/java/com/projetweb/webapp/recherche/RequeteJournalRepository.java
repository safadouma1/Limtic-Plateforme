package com.projetweb.webapp.recherche;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RequeteJournalRepository extends JpaRepository<RequeteJournal, Long> {
    List<RequeteJournal> findByDateAfter(java.time.Instant date);
    @org.springframework.transaction.annotation.Transactional
    void deleteByDateBefore(java.time.Instant date);
}
