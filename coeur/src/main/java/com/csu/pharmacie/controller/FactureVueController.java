package com.csu.pharmacie.controller;

import com.csu.pharmacie.service.FactureVueService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Lecture et enregistrement des factures déjà consultées par l'utilisateur connecté
 * (persistance serveur des badges de comptage).
 */
@RestController
@RequestMapping("/api/factures-vues")
@RequiredArgsConstructor
public class FactureVueController {

    private final FactureVueService factureVueService;

    @GetMapping
    public ResponseEntity<Map<String, List<String>>> getVues() {
        return ResponseEntity.ok(factureVueService.getVuesPourUtilisateurCourant());
    }

    @PostMapping
    public ResponseEntity<Void> marquerVues(@RequestBody Map<String, List<String>> vuesParStatut) {
        factureVueService.marquerVues(vuesParStatut);
        return ResponseEntity.noContent().build();
    }
}
