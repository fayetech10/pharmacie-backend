package com.csu.pharmacie.cartes.service;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Hyperlink;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Petits classeurs d'export : un titre de colonne par donnée, une ligne par enregistrement. */
final class Classeur {

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    static final DateTimeFormatter DATE_HEURE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final Workbook classeur = new XSSFWorkbook();
    private final Set<String> noms = new HashSet<>();
    private final CellStyle entete = classeur.createCellStyle();
    private final CellStyle lien = classeur.createCellStyle();

    Classeur() {
        Font gras = classeur.createFont();
        gras.setBold(true);
        gras.setColor(IndexedColors.WHITE.getIndex());
        entete.setFont(gras);
        entete.setFillForegroundColor(IndexedColors.DARK_GREEN.getIndex());
        entete.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        entete.setWrapText(true);
        Font souligne = classeur.createFont();
        souligne.setUnderline(Font.U_SINGLE);
        souligne.setColor(IndexedColors.BLUE.getIndex());
        lien.setFont(souligne);
    }

    /** Lien vers un fichier voisin du classeur (chemin relatif, ex. {@code photos/REC-2026-00001/recu.jpg}). */
    record Lien(String texte, String chemin) {
    }

    /** Image placée dans une cellule. */
    record Image(byte[] octets, boolean png) {
    }

    Classeur feuille(String nom, List<String> colonnes, List<? extends List<?>> lignes) {
        return feuille(nom, List.of(), colonnes, lignes);
    }

    /** {@code titres} : lignes libres placées au-dessus du tableau. */
    Classeur feuille(String nom, List<String> titres, List<String> colonnes, List<? extends List<?>> lignes) {
        Sheet feuille = classeur.createSheet(nomLibre(nom));
        int numero = 0;
        for (String titre : titres) {
            feuille.createRow(numero++).createCell(0).setCellValue(titre);
        }
        Row ligneEntete = feuille.createRow(numero);
        for (int c = 0; c < colonnes.size(); c++) {
            Cell cellule = ligneEntete.createCell(c);
            cellule.setCellValue(colonnes.get(c));
            cellule.setCellStyle(entete);
            feuille.setColumnWidth(c, Math.min(40, Math.max(14, colonnes.get(c).length() + 4)) * 256);
        }
        feuille.createFreezePane(0, numero + 1);
        if (!lignes.isEmpty()) {
            feuille.setAutoFilter(new CellRangeAddress(numero, numero + lignes.size(), 0, colonnes.size() - 1));
        }
        for (List<?> valeurs : lignes) {
            Row ligne = feuille.createRow(++numero);
            for (int c = 0; c < valeurs.size(); c++) {
                ecrire(feuille, ligne, c, valeurs.get(c));
            }
        }
        return this;
    }

    private void ecrire(Sheet feuille, Row ligne, int colonne, Object valeur) {
        if (valeur == null) {
            return;
        }
        if (valeur instanceof Image image) {
            ligne.setHeightInPoints(72);
            int index = classeur.addPicture(image.octets(), image.png() ? Workbook.PICTURE_TYPE_PNG : Workbook.PICTURE_TYPE_JPEG);
            CreationHelper aide = classeur.getCreationHelper();
            ClientAnchor ancre = aide.createClientAnchor();
            ancre.setCol1(colonne);
            ancre.setRow1(ligne.getRowNum());
            ancre.setCol2(colonne + 1);
            ancre.setRow2(ligne.getRowNum() + 1);
            feuille.createDrawingPatriarch().createPicture(ancre, index);
            return;
        }
        Cell cellule = ligne.createCell(colonne);
        if (valeur instanceof Lien l) {
            Hyperlink h = classeur.getCreationHelper().createHyperlink(HyperlinkType.FILE);
            h.setAddress(l.chemin());
            cellule.setCellValue(l.texte());
            cellule.setHyperlink(h);
            cellule.setCellStyle(lien);
            return;
        }
        if (valeur instanceof Number nombre) {
            cellule.setCellValue(nombre.doubleValue());
        } else if (valeur instanceof LocalDate date) {
            cellule.setCellValue(date.format(DATE));
        } else if (valeur instanceof LocalDateTime date) {
            cellule.setCellValue(date.format(DATE_HEURE));
        } else if (valeur instanceof Boolean b) {
            cellule.setCellValue(b ? "Oui" : "Non");
        } else {
            cellule.setCellValue(valeur.toString());
        }
    }

    /** Nom de feuille accepté par Excel (31 caractères) et unique dans le classeur. */
    private String nomLibre(String nom) {
        String base = WorkbookUtil.createSafeSheetName(nom == null || nom.isBlank() ? "Feuille" : nom);
        String candidat = base;
        for (int i = 2; !noms.add(candidat.toLowerCase()); i++) {
            String suffixe = " (" + i + ")";
            candidat = base.substring(0, Math.min(base.length(), 31 - suffixe.length())) + suffixe;
        }
        return candidat;
    }

    byte[] octets() {
        try (classeur; ByteArrayOutputStream sortie = new ByteArrayOutputStream()) {
            classeur.write(sortie);
            return sortie.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
