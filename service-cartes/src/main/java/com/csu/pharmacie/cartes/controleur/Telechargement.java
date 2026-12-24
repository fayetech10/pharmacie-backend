package com.csu.pharmacie.cartes.controleur;

import org.springframework.http.ResponseEntity;

import java.time.LocalDate;

/** Fichiers produits par le service, nommés et datés. */
final class Telechargement {

    private Telechargement() {
    }

    static ResponseEntity<byte[]> excel(String nom, byte[] octets) {
        return fichier(nom + "-" + LocalDate.now() + ".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", octets);
    }

    static ResponseEntity<byte[]> zip(String nom, byte[] octets) {
        return fichier(nom + "-" + LocalDate.now() + ".zip", "application/zip", octets);
    }

    /** ZIP écrit au fil de l'eau dans la réponse (dossiers avec photos, potentiellement volumineux). */
    static void zip(com.csu.pharmacie.cartes.service.Telechargeable t, jakarta.servlet.http.HttpServletResponse reponse) throws java.io.IOException {
        reponse.setContentType("application/zip");
        reponse.setHeader("Content-Disposition", "attachment; filename=\"" + t.nom() + ".zip\"");
        reponse.setHeader("Cache-Control", "no-store");
        t.ecriture().accept(reponse.getOutputStream());
        reponse.flushBuffer();
    }

    private static ResponseEntity<byte[]> fichier(String nom, String type, byte[] octets) {
        return ResponseEntity.ok().header("Content-Type", type)
                .header("Content-Disposition", "attachment; filename=\"" + nom + "\"").body(octets);
    }
}
