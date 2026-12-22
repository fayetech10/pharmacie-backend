package com.csu.pharmacie.commun.export;

import com.csu.pharmacie.entity.Regime;
import com.csu.pharmacie.utils.ColonnesFactureStructure;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColonnesEtatNominatifTest {
    @Test
    void chaqueRegimeAfficheLesMontantsSansService() {
        for (Regime regime : Regime.values()) {
            List<String> entetes = ColonnesFactureStructure.pourRegime(regime).stream()
                    .map(ColonnesFactureStructure.Colonne::entete).toList();
            assertFalse(entetes.contains("Service"), regime.toString());
            int montant = entetes.indexOf("Montant Total");
            assertTrue(montant >= 0, regime.toString());
            assertEquals(montant + 1, entetes.indexOf("Part SEN-CSU"), regime.toString());
        }
    }
}
