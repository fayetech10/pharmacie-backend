package com.csu.pharmacie.cartes.regles;

import java.util.Set;

/** Feuilles dont les cartes sont proposées à tous les agents, faute de savoir qui a enrôlé. */
public final class FeuillesInconnu {

    private static final Set<String> NOMS = Set.of("VIDE", Normalisation.cleNom("OUMAR ATHIE"), Normalisation.cleNom("CHEIKH FALL"));

    private FeuillesInconnu() {
    }

    public static boolean estInconnu(String nomFeuille) {
        return Normalisation.texte(nomFeuille).startsWith("INCONNU") || NOMS.contains(Normalisation.cleNom(nomFeuille));
    }
}
