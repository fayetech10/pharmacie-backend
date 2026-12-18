package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Une personne d'une réclamation.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_reclamation_lignes", indexes = {
        @Index(name = "idx_cartes_recl_dossier", columnList = "reclamationId"),
        @Index(name = "idx_cartes_recl_piece", columnList = "numeroPiece"),
        @Index(name = "idx_cartes_recl_statut", columnList = "statut")
})
public class LigneReclamation {

    @Id
    @UuidGenerator
    private String id;
    private String reclamationId;
    private int ordre;
    /** ADHERENT ou CHARGE. */
    private String role;
    private String lien;
    private String prenom;
    private String nom;
    private String nomCle;
    private String sexe;
    private LocalDate dateNaissance;
    private String lieuNaissance;
    /** CNI, EXTRAIT_DE_NAISSANCE, PASSEPORT ou AUTRE. */
    private String typePiece;
    private String numeroPiece;
    private String telephone;
    private String whatsapp;
    private String codeImmatriculation;
    private String motif;
    private String photoId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<String> photosPieces;

    // ── traitement ──
    /** L'adhérent d'un F2 a déjà sa carte : il sert de référence et ne se traite pas. */
    private boolean traitable;
    @Enumerated(EnumType.STRING)
    private StatutLigneReclamation statut;
    private String numeroCarte;
    private String codeProduit;
    private String carteId;
    private String commentaireTsi;
    private String traitePar;
    private LocalDateTime dateTraitement;
}
