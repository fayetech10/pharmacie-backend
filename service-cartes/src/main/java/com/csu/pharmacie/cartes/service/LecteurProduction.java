package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.regles.ColonnesProduction;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lecture des classeurs de production de la plateforme SEN-CSU (.xlsx et .xls). */
public final class LecteurProduction {

    private static final List<DateTimeFormatter> DATES = List.of(
            DateTimeFormatter.ofPattern("d/M/yyyy"), DateTimeFormatter.ofPattern("yyyy-M-d"), DateTimeFormatter.ofPattern("d-M-yyyy"));

    private LecteurProduction() {
    }

    /** Une ligne du fichier : colonnes reconnues, et toutes les colonnes d'origine. */
    public record Ligne(int numero, Map<ColonnesProduction, String> valeurs, Map<String, String> donnees) {

        public String texte(ColonnesProduction colonne) {
            return Normalisation.videVersNul(valeurs.get(colonne));
        }

        public LocalDate date(ColonnesProduction colonne) {
            return LecteurProduction.date(valeurs.get(colonne));
        }
    }

    /** {@code erreur} renseignée : la feuille est inexploitable et ne sera pas importée. */
    public record Feuille(String nom, List<Ligne> produites, int nonProduites, List<String> colonnes, String erreur) {
    }

    public static List<Feuille> lire(InputStream flux, int ligneEntetes) {
        try (Workbook classeur = WorkbookFactory.create(flux)) {
            List<Feuille> feuilles = new ArrayList<>();
            for (Sheet feuille : classeur) {
                feuilles.add(lire(feuille, Math.max(1, ligneEntetes) - 1));
            }
            return feuilles;
        } catch (IOException | RuntimeException e) {
            throw ExceptionMetier.invalide("Fichier illisible : choisissez un classeur Excel (.xlsx ou .xls) non protégé.");
        }
    }

    private static Feuille lire(Sheet feuille, int ligneEntetes) {
        String nom = feuille.getSheetName().trim();
        Row rangee = feuille.getRow(ligneEntetes);
        if (rangee == null) {
            return new Feuille(nom, List.of(), 0, List.of(), "Aucun en-tête sur la ligne " + (ligneEntetes + 1));
        }
        List<String> entetes = new ArrayList<>();
        for (int c = 0; c < rangee.getLastCellNum(); c++) {
            entetes.add(texte(rangee.getCell(c)));
        }
        Map<ColonnesProduction, Integer> positions = ColonnesProduction.reperer(entetes);
        if (!positions.containsKey(ColonnesProduction.STATUT)) {
            return new Feuille(nom, List.of(), 0, List.of(), "Colonne STATUT_CARTE introuvable");
        }
        if (!positions.containsKey(ColonnesProduction.CODE) && !positions.containsKey(ColonnesProduction.NUMERO)) {
            return new Feuille(nom, List.of(), 0, List.of(), "Ni code d'immatriculation ni n° de carte");
        }

        List<Ligne> produites = new ArrayList<>();
        int nonProduites = 0;
        for (int r = ligneEntetes + 1; r <= feuille.getLastRowNum(); r++) {
            Row ligne = feuille.getRow(r);
            if (ligne == null) {
                continue;
            }
            Map<String, String> donnees = new LinkedHashMap<>();
            for (int c = 0; c < entetes.size(); c++) {
                String valeur = texte(ligne.getCell(c));
                if (!entetes.get(c).isBlank() && !valeur.isBlank()) {
                    donnees.put(entetes.get(c), valeur);
                }
            }
            if (donnees.isEmpty()) {
                continue;
            }
            Map<ColonnesProduction, String> valeurs = new LinkedHashMap<>();
            positions.forEach((colonne, position) -> valeurs.put(colonne, texte(ligne.getCell(position))));
            if (Normalisation.texte(valeurs.get(ColonnesProduction.STATUT)).equals("PRODUITE")) {
                produites.add(new Ligne(r + 1, valeurs, donnees));
            } else {
                nonProduites++;
            }
        }
        return new Feuille(nom, produites, nonProduites, positions.keySet().stream().map(ColonnesProduction::libelle).toList(), null);
    }

    /** Valeur telle qu'affichée, sauf les grands nombres : un NIN ne doit pas devenir « 1,75E+12 ». */
    static String texte(Cell cellule) {
        if (cellule == null) {
            return "";
        }
        CellType type = cellule.getCellType() == CellType.FORMULA ? cellule.getCachedFormulaResultType() : cellule.getCellType();
        return switch (type) {
            case STRING -> cellule.getStringCellValue().trim();
            case BOOLEAN -> cellule.getBooleanCellValue() ? "OUI" : "NON";
            case NUMERIC -> DateUtil.isCellDateFormatted(cellule)
                    ? cellule.getLocalDateTimeCellValue().toLocalDate().format(Classeur.DATE)
                    : new BigDecimal(String.valueOf(cellule.getNumericCellValue())).stripTrailingZeros().toPlainString();
            default -> "";
        };
    }

    /** Nul si la date est absente ou illisible : une date douteuse ne doit pas bloquer la carte. */
    static LocalDate date(String brut) {
        if (brut == null || brut.isBlank()) {
            return null;
        }
        String jour = brut.trim().split("[ T]")[0];
        for (DateTimeFormatter format : DATES) {
            try {
                return LocalDate.parse(jour, format);
            } catch (DateTimeParseException ignore) {
                // format suivant
            }
        }
        return null;
    }
}
