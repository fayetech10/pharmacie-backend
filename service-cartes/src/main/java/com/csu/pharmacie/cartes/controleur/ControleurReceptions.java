package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.dto.CarteResume;
import com.csu.pharmacie.cartes.service.ServiceReception;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.csu.pharmacie.entity.Role.ADMIN;
import static com.csu.pharmacie.entity.Role.CARTES_DISTRIBUTION;
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;

/** Réception des lots importés par la distribution. */
@RestController
@RequestMapping("/api/suivi-cartes/receptions")
@RequiredArgsConstructor
public class ControleurReceptions {

    private final ServiceReception receptions;

    @GetMapping
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION})
    public List<ServiceReception.Lot> lister() {
        return receptions.lister();
    }

    @GetMapping("/{lotId}/manquantes")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION})
    public List<CarteResume> manquantes(@PathVariable("lotId") String lotId) {
        return receptions.manquantes(lotId);
    }

    /** Réservée à la distribution : c'est elle qui a les cartes en main. */
    @PostMapping("/{lotId}/certification")
    @Acces(CARTES_DISTRIBUTION)
    public ServiceReception.Lot certifier(@PathVariable("lotId") String lotId, @RequestBody ServiceReception.Certification certification) {
        return receptions.certifier(lotId, certification);
    }

    @PostMapping("/{lotId}/arrivees")
    @Acces(CARTES_DISTRIBUTION)
    public ServiceReception.Lot recevoir(@PathVariable("lotId") String lotId, @RequestBody List<String> ids) {
        return receptions.recevoirManquantes(lotId, ids);
    }
}
