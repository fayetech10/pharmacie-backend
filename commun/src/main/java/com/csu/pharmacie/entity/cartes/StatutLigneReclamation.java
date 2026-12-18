package com.csu.pharmacie.entity.cartes;


/**
 * Résultat du traitement pour une personne d'une réclamation.
 * {@link #CARTE_RECUE} : la carte signalée par le TSI a été trouvée et liée.
 */
public enum StatutLigneReclamation {
    A_TRAITER, RETROUVE_PRODUITE, NON_RETROUVE, CARTE_RECUE;

    public boolean estRetrouve() {
        return this == RETROUVE_PRODUITE || this == CARTE_RECUE;
    }
}
