package com.csu.pharmacie.commun.export;

import com.csu.pharmacie.entity.FactureStructure;
import com.csu.pharmacie.entity.Regime;
import com.csu.pharmacie.utils.PdfFactureEnfants;
import com.itextpdf.text.pdf.PdfReader;
import com.itextpdf.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class LibellePrestationFactureTest {
    @Test
    void leLibelleIndiqueLesBeneficiairesEtLeRegime() throws Exception {
        FactureStructure facture = FactureStructure.builder().regime(Regime.CONTRIBUTIF).mois(9).annee(2026).build();
        String individuel = texte(PdfFactureEnfants.une(facture,
                PdfFactureEnfants.Structure.de("Centre", null, "Thiès")));
        assertTrue(individuel.contains("Prise en charge des bénéficiaires du régime CONTRIBUTIF/CLASSIQUE"), individuel);

        facture.setRegime(Regime.SESAME);
        String global = texte(PdfFactureEnfants.factureGlobale(List.of(facture), "District", "Thiès", 9, 2026));
        assertTrue(global.contains("Prise en charge des bénéficiaires du régime PLAN SÉSAME"), global);
    }

    private String texte(byte[] pdf) throws Exception {
        PdfReader lecteur = new PdfReader(pdf);
        try {
            StringBuilder texte = new StringBuilder();
            for (int i = 1; i <= lecteur.getNumberOfPages(); i++) {
                texte.append(PdfTextExtractor.getTextFromPage(lecteur, i)).append(' ');
            }
            return texte.toString().replaceAll("\\s+", " ");
        } finally {
            lecteur.close();
        }
    }
}
