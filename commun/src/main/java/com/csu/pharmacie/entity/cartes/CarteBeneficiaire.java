package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Carte de couverture sanitaire produite, de la production à la remise au bénéficiaire.
 *
 * Les cartes archivées restent dans cette table ({@link #archivee}) : elles continuent de
 * servir à la recherche, au contrôle des doublons et aux décharges.
 *
 * Les colonnes {@code *Cle} et {@code *Normalise} sont calculées par service-cartes pour
 * que les rapprochements se fassent sur un index et non sur du texte brut.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_production", indexes = {
        @Index(name = "uk_cartes_prod_numero", columnList = "numeroNormalise", unique = true),
        @Index(name = "idx_cartes_prod_code", columnList = "codeNormalise"),
        @Index(name = "idx_cartes_prod_agent", columnList = "agentId, statut"),
        @Index(name = "idx_cartes_prod_feuille", columnList = "feuilleCle"),
        @Index(name = "idx_cartes_prod_groupe", columnList = "groupeCle"),
        @Index(name = "idx_cartes_prod_enrole", columnList = "enroleParId"),
        @Index(name = "idx_cartes_prod_nin", columnList = "nin"),
        @Index(name = "idx_cartes_prod_nom", columnList = "nomCle"),
        @Index(name = "idx_cartes_prod_saisie", columnList = "saisieCle"),
        @Index(name = "idx_cartes_prod_statut", columnList = "archivee, statut"),
        @Index(name = "idx_cartes_prod_reception", columnList = "lotId, reception")
})
public class CarteBeneficiaire {

    @Id
    @UuidGenerator
    private String id;
    @Version
    private Long version;
    private String lotId;

    // ── identité du bénéficiaire ──
    private String numeroCarte;
    private String numeroNormalise;
    private String codeImmatriculation;
    private String codeNormalise;
    private String codeFamille;
    private String matriculeAdherent;
    private String prenom;
    private String nom;
    private String nomComplet;
    /** Mots du nom complet normalisés et triés : « Sam Oumou » = « OUMOU SAM ». */
    private String nomCle;
    private String sexe;
    private LocalDate dateNaissance;
    private String telephone;
    private String commune;
    private String qualite;
    private String adresse;
    private String nin;
    private LocalDate dateEnregistrement;
    /** Toutes les colonnes du fichier d'origine, y compris celles qui ne sont pas mappées. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, String> donnees;
    /** Texte normalisé interrogé par la recherche libre. */
    @Column(columnDefinition = "text")
    private String texteRecherche;

    // ── rattachement ──
    private LocalDateTime dateProduction;
    private String agentFeuille;
    private String feuilleCle;
    /** Téléphone le plus fréquent de la feuille, pour rattacher un agent créé plus tard. */
    private String feuilleTelephone;
    private boolean inconnu;
    private String agentId;
    private String agentNom;
    private String attribuePar;
    private LocalDateTime dateAttribution;
    /** Agent qui a saisi l'enrôlement, d'après les colonnes « Saisie par… ». */
    private String saisiePar;
    private String saisieCle;
    private String saisieTelephone;

    // ── enrôlement de groupe importé ──
    private String groupeEnrolement;
    private String groupeCle;
    private String enroleParId;
    private String enroleParNom;
    /** Saisie vide ou faite par le Service Régional : importation directe, sans agent. */
    private boolean saisieRegionale;

    // ── parcours ──
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StatutCarte statut;
    /** Nul : carte antérieure à la réception par lot, tenue pour reçue. */
    @Enumerated(EnumType.STRING)
    private EtatReception reception;
    private LocalDateTime dateReception;
    private String receptionPar;
    private LocalDateTime dateRemiseAgent;
    private String remisAgentPar;
    private LocalDateTime dateRemiseBenef;
    private String remisBenefPar;
    private String remisBenefParId;
    private boolean remiseDirecte;
    private String retirePar;
    private String retireParTelephone;
    private String retireParPiece;
    private String observation;
    private String photoId;
    private String reclamationLigneId;
    private boolean archivee;
    private LocalDateTime dateArchivage;
}
