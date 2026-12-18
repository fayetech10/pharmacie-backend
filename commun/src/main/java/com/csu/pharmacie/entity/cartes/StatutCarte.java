package com.csu.pharmacie.entity.cartes;


/**
 * Cycle de vie d'une carte. La remise directe saute l'étape agent.
 */
public enum StatutCarte {
    PRODUITE, REMISE_AGENT, REMISE_BENEFICIAIRE
}
