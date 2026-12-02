package com.csu.pharmacie.service;

import com.csu.pharmacie.entity.FactureVue;
import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.exception.ResourceNotFoundException;
import com.csu.pharmacie.repository.FactureVueRepository;
import com.csu.pharmacie.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Persistance côté serveur des factures déjà consultées par utilisateur (badges du menu).
 */
@Service
@RequiredArgsConstructor
public class FactureVueService {

    private final FactureVueRepository factureVueRepository;
    private final UserRepository userRepository;

    private User getCurrentUser() {
        String identifiant = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(identifiant)
                .or(() -> userRepository.findByUsernameIgnoreCase(identifiant))
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur non trouvé"));
    }

    @Transactional(readOnly = true)
    public Map<String, List<String>> getVuesPourUtilisateurCourant() {
        User user = getCurrentUser();
        Map<String, List<String>> vues = new LinkedHashMap<>();
        for (FactureVue fv : factureVueRepository.findByUserId(user.getId())) {
            vues.computeIfAbsent(fv.getStatutCle(), k -> new ArrayList<>()).add(fv.getFactureId());
        }
        return vues;
    }

    public void marquerVues(Map<String, List<String>> vuesParStatut) {
        if (vuesParStatut == null || vuesParStatut.isEmpty()) return;
        User user = getCurrentUser();
        String userId = user.getId();

        Set<String> dejaVues = new HashSet<>();
        for (FactureVue fv : factureVueRepository.findByUserId(userId)) {
            dejaVues.add(cle(fv.getStatutCle(), fv.getFactureId()));
        }

        LocalDateTime maintenant = LocalDateTime.now();
        List<FactureVue> aEnregistrer = new ArrayList<>();

        for (Map.Entry<String, List<String>> entry : vuesParStatut.entrySet()) {
            String statutCle = entry.getKey() == null ? "" : entry.getKey().trim();
            if (statutCle.isEmpty() || entry.getValue() == null) continue;
            for (String factureIdBrut : entry.getValue()) {
                if (factureIdBrut == null) continue;
                String factureId = factureIdBrut.trim();
                if (factureId.isEmpty()) continue;
                if (dejaVues.add(cle(statutCle, factureId))) {
                    aEnregistrer.add(FactureVue.builder()
                            .userId(userId)
                            .statutCle(statutCle)
                            .factureId(factureId)
                            .vuLe(maintenant)
                            .build());
                }
            }
        }

        if (aEnregistrer.isEmpty()) return;
        try {
            factureVueRepository.saveAll(aEnregistrer);
        } catch (DataIntegrityViolationException e) {
            for (FactureVue fv : aEnregistrer) {
                try {
                    factureVueRepository.save(fv);
                } catch (DataIntegrityViolationException ignored) {
                    // Doublon inséré simultanément par un autre onglet.
                }
            }
        }
    }

    private static String cle(String statutCle, String factureId) {
        return statutCle + "\0" + factureId;
    }
}
