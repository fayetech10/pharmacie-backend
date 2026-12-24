package com.csu.pharmacie.entity.cartes;


/**
 * Avancement d'une réclamation.
 */
public enum StatutReclamation {
    NON_AFFECTEE, EN_ATTENTE, EN_COURS, TRAITEE,
    /** Informations non conformes : le TSI a rejeté la réclamation, avec un motif transmis à l'agent. */
    REJETEE;

    public boolean estOuverte() {
        return this != TRAITEE && this != REJETEE;
    }
}
