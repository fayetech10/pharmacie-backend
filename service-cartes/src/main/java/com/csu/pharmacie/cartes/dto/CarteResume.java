package com.csu.pharmacie.cartes.dto;

import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.EtatReception;
import com.csu.pharmacie.entity.cartes.StatutCarte;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Carte telle qu'affichée dans une liste : sans les colonnes d'origine du fichier. */
public record CarteResume(String id, String numeroCarte, String codeImmatriculation, String nomComplet, String sexe,
                          LocalDate dateNaissance, String telephone, String commune, String qualite, String adresse,
                          LocalDate dateEnregistrement, StatutCarte statut, boolean inconnu, String agentId, String agentNom,
                          String agentFeuille, String groupeEnrolement, String enroleParNom, String saisiePar,
                          boolean saisieRegionale, LocalDateTime dateRemiseAgent, LocalDateTime dateRemiseBenef,
                          String remisBenefPar, boolean remiseDirecte, String retirePar, String photoId, boolean archivee,
                          EtatReception reception) {

    public static CarteResume de(CarteBeneficiaire c) {
        return new CarteResume(c.getId(), c.getNumeroCarte(), c.getCodeImmatriculation(), c.getNomComplet(), c.getSexe(),
                c.getDateNaissance(), c.getTelephone(), c.getCommune(), c.getQualite(), c.getAdresse(), c.getDateEnregistrement(),
                c.getStatut(), c.isInconnu(), c.getAgentId(), c.getAgentNom(), c.getAgentFeuille(), c.getGroupeEnrolement(),
                c.getEnroleParNom(), c.getSaisiePar(), c.isSaisieRegionale(), c.getDateRemiseAgent(), c.getDateRemiseBenef(),
                c.getRemisBenefPar(), c.isRemiseDirecte(), c.getRetirePar(), c.getPhotoId(), c.isArchivee(),
                c.getReception());
    }
}
