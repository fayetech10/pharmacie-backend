package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.JournalCarte;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DepotJournal extends JpaRepository<JournalCarte, String> {

    @Query("""
            select j from JournalCarte j
             where lower(concat(coalesce(j.utilisateurNom, ''), ' ', coalesce(j.action, ''), ' ', coalesce(j.cible, ''), ' ', coalesce(j.details, '')))
                   like concat('%', :recherche, '%')
             order by j.date desc
            """)
    Page<JournalCarte> rechercher(String recherche, Pageable page);
}
