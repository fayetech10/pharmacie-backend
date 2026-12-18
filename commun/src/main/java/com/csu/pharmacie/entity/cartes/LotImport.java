package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Historique d'un fichier de production importé.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_lots")
public class LotImport {

    @Id
    @UuidGenerator
    private String id;
    private String nomFichier;
    /** AGENTS (une feuille par agent) ou GROUPES (une feuille par enrôlement de groupe). */
    private String mode;
    private LocalDateTime dateImport;
    private String importePar;
    private int nbCartes;
    private int nbDoublons;
    private int nbIgnorees;

    // ── réception physique par la distribution ──
    /** Nul pour un lot sans cartes nouvelles (groupe ajouté à des cartes déjà là). */
    @Enumerated(EnumType.STRING)
    private StatutReceptionLot statutReception;
    private LocalDateTime dateReception;
    private String receptionPar;
    private String receptionParId;
    /** Cartes comptées par la distribution à la certification. */
    private Integer nbComptees;
    private Integer nbManquantes;
    @Column(columnDefinition = "text")
    private String observationReception;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<String> feuilles;
}
