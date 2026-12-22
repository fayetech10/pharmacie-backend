package com.csu.pharmacie.service;

import com.csu.pharmacie.entity.LettreGarantie;
import com.csu.pharmacie.entity.Regime;
import com.itextpdf.text.pdf.PdfReader;
import com.itextpdf.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExportLettreSesameTest {
    @Test
    void lePdfSesameUtiliseLaCniSansAfficherLeNumeroDeCarte() throws Exception {
        LettreGarantie lettre = LettreGarantie.builder().numero("G-001")
                .regime(Regime.SESAME).patientNom("Diop").patientPrenom("Awa")
                .patientNumeroAssure("ANCIEN-CODE-CARTE").cniNumeroOcr("1234567890").build();
        byte[] pdf = new ExportService(null, null, null).exportLettreGarantiePdf(lettre);
        PdfReader lecteur = new PdfReader(pdf);
        try {
            StringBuilder texte = new StringBuilder();
            for (int i = 1; i <= lecteur.getNumberOfPages(); i++) {
                texte.append(PdfTextExtractor.getTextFromPage(lecteur, i));
            }
            assertTrue(texte.toString().contains("1234567890"));
            assertFalse(texte.toString().contains("ANCIEN-CODE-CARTE"));
        } finally {
            lecteur.close();
        }
    }
}
