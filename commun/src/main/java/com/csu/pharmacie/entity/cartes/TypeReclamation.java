package com.csu.pharmacie.entity.cartes;


/**
 * Formulaires de réclamation repris de Kobo.
 */
public enum TypeReclamation {
    /** F1 : ni l'adhérent ni sa famille ne sont dans la production. */
    ADHERENT_NON_RETROUVE,
    /** F2 : l'adhérent a sa carte, des personnes à charge manquent. */
    ADHERENT_EXISTANT
}
