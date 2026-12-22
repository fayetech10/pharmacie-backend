package com.csu.pharmacie.commun.facturation;

import com.csu.pharmacie.entity.FactureStructure;
import com.csu.pharmacie.entity.LigneFactureStructure;
import com.csu.pharmacie.entity.Regime;
import com.csu.pharmacie.entity.TypeStructure;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ForfaitZeroCinqAnsTest {

    private final ReglesFacturation regles = new ReglesFacturation(new ParametresFacturation());

    @Test
    void centreEtPosteAppliquentLeurTarifUneFoisParDossier() {
        for (TypeStructure type : List.of(TypeStructure.CS, TypeStructure.PS)) {
            for (boolean surLettre : List.of(false, true)) {
                LigneFactureStructure premiere = ligne("dossier-1", surLettre);
                LigneFactureStructure suite = ligne("dossier-1", surLettre);
                LigneFactureStructure autre = ligne("dossier-2", surLettre);
                FactureStructure facture = FactureStructure.builder().typeStructure(type)
                        .regime(Regime.ZERO_CINQ_ANS).lignes(List.of(premiere, suite, autre)).build();

                regles.appliquer(facture);

                double tarif = type == TypeStructure.CS ? 4500 : 1400;
                assertEquals(tarif, premiere.getMontant());
                assertEquals(0, suite.getMontant());
                assertEquals(tarif, autre.getMontant());
                assertEquals(2 * tarif, facture.getMontantTotal());
                assertEquals(2 * tarif, facture.getMontantTotalSencsu());
                assertEquals(0, facture.getMontantTotalBeneficiaire());
            }
        }
    }

    private LigneFactureStructure ligne(String dossier, boolean surLettre) {
        return LigneFactureStructure.builder().dossierId(dossier)
                .lettreGarantieNumero(surLettre ? "LG-1" : null)
                .patientDateNaissance(LocalDate.of(2023, 1, 1))
                .datePriseEnCharge(LocalDate.of(2026, 9, 1)).quantite(1).build();
    }
}
