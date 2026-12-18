package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotLot;
import com.csu.pharmacie.cartes.dto.CarteResume;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.EtatReception;
import com.csu.pharmacie.entity.cartes.LotImport;
import com.csu.pharmacie.entity.cartes.StatutReceptionLot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Réception physique des cartes produites : la distribution compte chaque lot importé et
 * certifie l'avoir reçu en entier, ou désigne les cartes manquantes.
 *
 * <p>Tant que son lot n'est pas certifié, une carte ne peut être remise ni à un agent ni à
 * un bénéficiaire. Une carte déclarée manquante reste bloquée jusqu'à son arrivée.</p>
 */
@Service
@RequiredArgsConstructor
public class ServiceReception {

    private final DepotLot lots;
    private final DepotCarte cartes;
    private final ServiceNotifications notifications;
    private final ServiceJournal journal;

    public record Lot(LotImport lot, long attendues, long recues, long manquantes) {
    }

    /**
     * {@code nbComptees} : cartes réellement comptées. Si toutes sont là, {@code manquantes}
     * est vide ; sinon il désigne exactement les cartes absentes.
     */
    public record Certification(Integer nbComptees, List<String> manquantes, String observation, boolean certifie) {
    }

    @Transactional(readOnly = true)
    public List<Lot> lister() {
        List<LotImport> suivis = lots.findByStatutReceptionIsNotNullOrderByDateImportDesc();
        Map<String, long[]> parLot = new HashMap<>();
        ServiceRapprochement.parPaquets(suivis.stream().map(LotImport::getId).toList(), cartes::receptionParLot).forEach(l -> {
            long[] n = parLot.computeIfAbsent((String) l[0], k -> new long[3]);
            EtatReception etat = (EtatReception) l[1];
            n[etat == EtatReception.ATTENDUE ? 0 : etat == EtatReception.MANQUANTE ? 2 : 1] += (Long) l[2];
        });
        return suivis.stream().map(l -> {
            long[] n = parLot.getOrDefault(l.getId(), new long[3]);
            return new Lot(l, n[0], n[1], n[2]);
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<CarteResume> manquantes(String lotId) {
        return cartes.findByLotIdAndReception(lotId, EtatReception.MANQUANTE).stream()
                .sorted(Comparator.comparing(CarteBeneficiaire::getNomComplet)).map(CarteResume::de).toList();
    }

    @Transactional
    public Lot certifier(String lotId, Certification c) {
        LotImport lot = lots.verrouiller(lotId).orElseThrow(() -> ExceptionMetier.introuvable("Lot introuvable"));
        if (lot.getStatutReception() != StatutReceptionLot.A_RECEPTIONNER) {
            throw ExceptionMetier.conflit("La réception de ce lot a déjà été certifiée"
                    + (lot.getReceptionPar() == null ? "." : " par " + lot.getReceptionPar() + "."));
        }
        if (!c.certifie()) {
            throw ExceptionMetier.invalide("Cochez la case de certification.");
        }
        long attendues = cartes.findByLotIdAndReception(lotId, EtatReception.ATTENDUE).size();
        Set<String> manquantes = new LinkedHashSet<>(c.manquantes() == null ? List.of() : c.manquantes());
        if (c.nbComptees() == null || c.nbComptees() < 0 || c.nbComptees() > attendues) {
            throw ExceptionMetier.invalide("Nombre de cartes comptées invalide : le lot en contient " + attendues + ".");
        }
        // Le compte et la liste des manquantes doivent se recouper : c'est ce qui rend la certification fiable.
        if (c.nbComptees() + manquantes.size() != attendues) {
            throw ExceptionMetier.invalide("Vous avez compté " + c.nbComptees() + " carte(s) sur " + attendues
                    + " : cochez exactement les " + (attendues - c.nbComptees()) + " carte(s) manquante(s).");
        }
        Session moi = Session.courante();
        LocalDateTime maintenant = LocalDateTime.now();
        if (!manquantes.isEmpty()) {
            int marquees = 0;
            for (List<String> paquet : paquets(List.copyOf(manquantes))) {
                marquees += cartes.changerReception(lotId, paquet, EtatReception.ATTENDUE, EtatReception.MANQUANTE, null, null);
            }
            if (marquees != manquantes.size()) {
                throw ExceptionMetier.conflit("Certaines cartes cochées n'appartiennent pas à ce lot : actualisez puis recommencez.");
            }
        }
        cartes.recevoirLeReste(lotId, maintenant, moi.nom());

        lot.setStatutReception(manquantes.isEmpty() ? StatutReceptionLot.COMPLET : StatutReceptionLot.INCOMPLET);
        lot.setDateReception(maintenant);
        lot.setReceptionPar(moi.nom());
        lot.setReceptionParId(moi.id());
        lot.setNbComptees(c.nbComptees());
        lot.setNbManquantes(manquantes.size());
        lot.setObservationReception(Normalisation.videVersNul(c.observation()));
        lots.save(lot);

        if (manquantes.isEmpty()) {
            journal.tracer("Réception certifiée complète", lot.getNomFichier(), attendues + " carte(s)");
        } else {
            journal.tracer("Réception certifiée incomplète", lot.getNomFichier(),
                    c.nbComptees() + " reçue(s), " + manquantes.size() + " manquante(s)");
            notifications.envoyerAuxRoles("Lot « " + lot.getNomFichier() + " » : " + manquantes.size() + " carte(s) manquante(s) à la réception, signalées par "
                    + moi.nom() + ".", "/receptions", Role.ADMIN, Role.CARTES_SUPERVISEUR);
        }
        return lister().stream().filter(l -> l.lot().getId().equals(lotId)).findFirst().orElseThrow();
    }

    /** Cartes manquantes finalement arrivées. Le lot redevient complet quand il n'en manque plus. */
    @Transactional
    public Lot recevoirManquantes(String lotId, List<String> ids) {
        LotImport lot = lots.verrouiller(lotId).orElseThrow(() -> ExceptionMetier.introuvable("Lot introuvable"));
        if (ids == null || ids.isEmpty()) {
            throw ExceptionMetier.invalide("Cochez au moins une carte.");
        }
        Session moi = Session.courante();
        int recues = 0;
        for (List<String> paquet : paquets(List.copyOf(new LinkedHashSet<>(ids)))) {
            recues += cartes.changerReception(lotId, paquet, EtatReception.MANQUANTE, EtatReception.RECUE, LocalDateTime.now(), moi.nom());
        }
        if (recues != new LinkedHashSet<>(ids).size()) {
            throw ExceptionMetier.conflit("Certaines cartes ne sont plus manquantes : actualisez puis recommencez.");
        }
        int reste = cartes.findByLotIdAndReception(lotId, EtatReception.MANQUANTE).size();
        lot.setNbManquantes(reste);
        if (reste == 0) {
            lot.setStatutReception(StatutReceptionLot.COMPLET);
        }
        lots.save(lot);
        journal.tracer("Cartes manquantes reçues", lot.getNomFichier(), recues + " carte(s), " + reste + " encore manquante(s)");
        return lister().stream().filter(l -> l.lot().getId().equals(lotId)).findFirst().orElseThrow();
    }

    private static List<List<String>> paquets(List<String> ids) {
        List<List<String>> paquets = new java.util.ArrayList<>();
        for (int i = 0; i < ids.size(); i += 1000) {
            paquets.add(ids.subList(i, Math.min(ids.size(), i + 1000)));
        }
        return paquets;
    }
}
