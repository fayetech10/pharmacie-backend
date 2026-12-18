package com.csu.pharmacie.entity.cartes;


/**
 * Avancement d'une réclamation.
 */
public enum StatutReclamation {
    NON_AFFECTEE, EN_ATTENTE, EN_COURS, TRAITEE;

    public boolean estOuverte() {
        return this != TRAITEE;
    }
}
