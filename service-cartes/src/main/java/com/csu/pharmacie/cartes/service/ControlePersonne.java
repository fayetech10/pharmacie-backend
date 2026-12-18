package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;

import java.time.LocalDate;
import java.util.Locale;

/** Contrôles communs aux personnes saisies dans une réclamation ou un enrôlement. */
final class ControlePersonne {

    private ControlePersonne() {
    }

    static String majuscules(String valeur, String libelle) {
        if (valeur == null || valeur.isBlank()) {
            throw ExceptionMetier.invalide(libelle + " est obligatoire.");
        }
        return valeur.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    static void identite(String nomComplet, String sexe, LocalDate naissance, String telephone, String photoId) {
        if (!"M".equals(sexe) && !"F".equals(sexe)) {
            throw ExceptionMetier.invalide(nomComplet + " : le sexe est obligatoire.");
        }
        if (naissance == null || naissance.isAfter(LocalDate.now()) || naissance.isBefore(LocalDate.now().minusYears(120))) {
            throw ExceptionMetier.invalide(nomComplet + " : date de naissance absente ou impossible.");
        }
        if (telephone != null && !telephone.isBlank() && !Normalisation.mobileValide(telephone)) {
            throw ExceptionMetier.invalide(nomComplet + " : téléphone invalide (9 chiffres commençant par 70, 75, 76, 77 ou 78).");
        }
        if (photoId == null || photoId.isBlank()) {
            throw ExceptionMetier.invalide(nomComplet + " : la photo est obligatoire.");
        }
    }

    /** Un numéro à 13 chiffres doit avoir la forme d'un NIN ; plus court, c'est un n° d'extrait. */
    static String piece(String nomComplet, String numero, boolean cni) {
        String code = Normalisation.code(numero);
        boolean treize = code != null && code.matches("\\d{13}");
        if ((cni || treize) && !Normalisation.ninValide(code)) {
            throw ExceptionMetier.invalide(nomComplet + " : NIN invalide (13 chiffres, au verso de la CNI).");
        }
        return code;
    }
}
