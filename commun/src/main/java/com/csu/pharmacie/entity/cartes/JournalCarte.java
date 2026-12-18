package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;

/**
 * Journal d'activité : une ligne par écriture.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_journal", indexes = {
        @Index(name = "idx_cartes_journal_date", columnList = "date")
})
public class JournalCarte {

    @Id
    @UuidGenerator
    private String id;
    private LocalDateTime date;
    private String utilisateurId;
    private String utilisateurNom;
    private String action;
    private String cible;
    @Column(columnDefinition = "text")
    private String details;
}
