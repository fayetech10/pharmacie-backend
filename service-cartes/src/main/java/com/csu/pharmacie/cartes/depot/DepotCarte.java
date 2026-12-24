package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Cartes produites, actives et archivées. */
public interface DepotCarte extends JpaRepository<CarteBeneficiaire, String> {

    List<CarteBeneficiaire> findByNumeroNormaliseIn(Collection<String> numeros);

    List<CarteBeneficiaire> findByCodeNormaliseIn(Collection<String> codes);

    List<CarteBeneficiaire> findByCodeNormalise(String code);

    List<CarteBeneficiaire> findByNinIn(Collection<String> nins);

    List<CarteBeneficiaire> findByNomCleIn(Collection<String> noms);

    /** Cartes d'une feuille dont l'agent n'avait pas encore de compte. */
    @Query("""
            select c from CarteBeneficiaire c
             where c.agentId is null and c.inconnu = false and c.groupeCle is null and c.archivee = false
               and (c.feuilleCle in :noms or (c.feuilleTelephone is not null and c.feuilleTelephone = :telephone))
            """)
    List<CarteBeneficiaire> sansAgentPour(Collection<String> noms, String telephone);

    /** Enrôlements de groupe dont la saisie n'avait pas été reconnue. */
    @Query("""
            select c from CarteBeneficiaire c
             where c.enroleParId is null and c.saisieRegionale = false and c.groupeCle is not null
               and (c.saisieCle in :noms or (c.saisieTelephone is not null and c.saisieTelephone = :telephone))
            """)
    List<CarteBeneficiaire> nonReconnuesPour(Collection<String> noms, String telephone);

    /** [agentId, statut, nombre], archives comprises. */
    @Query("""
            select c.agentId, c.statut, count(c) from CarteBeneficiaire c
             where c.agentId is not null group by c.agentId, c.statut
            """)
    List<Object[]> compterParAgent();

    @Query("select c.statut, count(c) from CarteBeneficiaire c group by c.statut")
    List<Object[]> compterParStatut();

    List<CarteBeneficiaire> findByAgentIdAndStatut(String agentId, com.csu.pharmacie.entity.cartes.StatutCarte statut);

    @Query("select c.statut, count(c) from CarteBeneficiaire c where c.agentId = :agentId group by c.statut")
    List<Object[]> compterPour(String agentId);

    @Query("""
            select c.agentId, count(c) from CarteBeneficiaire c
             where c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.REMISE_AGENT
               and c.agentId is not null and c.archivee = false and c.dateRemiseAgent < :avant
             group by c.agentId
            """)
    List<Object[]> dormantesParAgent(LocalDateTime avant);

    /** « Inconnu » que personne ne s'est attribuées. */
    @Query("""
            select count(c) from CarteBeneficiaire c
             where c.inconnu = true and c.agentId is null and c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.PRODUITE
            """)
    long inconnuesLibres();

    @Query("""
            select count(c) from CarteBeneficiaire c
             where c.inconnu = true and c.agentId is not null and c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.PRODUITE
            """)
    long inconnuesAttribuees();

    /** [feuille, téléphone, total, à remettre] des feuilles sans agent. */
    @Query("""
            select c.agentFeuille, max(c.feuilleTelephone), count(c),
                   sum(case when c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.PRODUITE then 1 else 0 end)
              from CarteBeneficiaire c
             where c.agentId is null and c.inconnu = false and c.groupeCle is null and c.archivee = false
             group by c.agentFeuille order by c.agentFeuille
            """)
    List<Object[]> feuillesSansAgent();

    /** [groupe, total, à remettre, remises] des enrôlements de groupe importés. */
    @Query("""
            select c.groupeEnrolement, count(c),
                   sum(case when c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.PRODUITE then 1 else 0 end),
                   sum(case when c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.REMISE_BENEFICIAIRE then 1 else 0 end)
              from CarteBeneficiaire c
             where c.groupeCle is not null and c.archivee = false
             group by c.groupeEnrolement order by c.groupeEnrolement
            """)
    List<Object[]> groupesImportes();

    List<CarteBeneficiaire> findByEnroleParIdAndGroupeCleIsNotNull(String enroleParId);

    /** Décharges : remises au bénéficiaire sur une période, archives comprises. */
    @Query("""
            select c from CarteBeneficiaire c
             where c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.REMISE_BENEFICIAIRE
               and c.dateRemiseBenef >= :du and c.dateRemiseBenef < :au
             order by c.dateRemiseBenef, c.nomComplet
            """)
    List<CarteBeneficiaire> remisesBeneficiaires(LocalDateTime du, LocalDateTime au);

    @Query("""
            select c from CarteBeneficiaire c
             where c.agentId is not null and c.dateRemiseAgent >= :du and c.dateRemiseAgent < :au
             order by c.dateRemiseAgent, c.nomComplet
            """)
    List<CarteBeneficiaire> remisesAgents(LocalDateTime du, LocalDateTime au);

    @Query("""
            select count(c) from CarteBeneficiaire c
             where c.archivee = false and c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.REMISE_BENEFICIAIRE
               and c.dateRemiseBenef < :avant
            """)
    long archivables(LocalDateTime avant);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CarteBeneficiaire c set c.archivee = true, c.dateArchivage = :maintenant
             where c.archivee = false and c.statut = com.csu.pharmacie.entity.cartes.StatutCarte.REMISE_BENEFICIAIRE
               and c.dateRemiseBenef < :avant
            """)
    int archiver(LocalDateTime avant, LocalDateTime maintenant);

    long countByArchivee(boolean archivee);

    // ── réception par lot ──

    /** [lotId, état, nombre] : nul pour les cartes antérieures à la réception. */
    @Query("select c.lotId, c.reception, count(c) from CarteBeneficiaire c where c.lotId in :lots group by c.lotId, c.reception")
    List<Object[]> receptionParLot(Collection<String> lots);

    long countByReception(com.csu.pharmacie.entity.cartes.EtatReception reception);

    List<CarteBeneficiaire> findByLotIdAndReception(String lotId, com.csu.pharmacie.entity.cartes.EtatReception reception);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CarteBeneficiaire c set c.reception = :nouvel, c.dateReception = :date, c.receptionPar = :par
             where c.lotId = :lotId and c.reception = :ancien and c.id in :ids
            """)
    int changerReception(String lotId, Collection<String> ids, com.csu.pharmacie.entity.cartes.EtatReception ancien,
                         com.csu.pharmacie.entity.cartes.EtatReception nouvel, LocalDateTime date, String par);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CarteBeneficiaire c set c.reception = com.csu.pharmacie.entity.cartes.EtatReception.RECUE,
                   c.dateReception = :date, c.receptionPar = :par
             where c.lotId = :lotId and c.reception = com.csu.pharmacie.entity.cartes.EtatReception.ATTENDUE
            """)
    int recevoirLeReste(String lotId, LocalDateTime date, String par);

    long countByPhotoIdIsNotNull();

    boolean existsByPhotoIdAndArchivee(String photoId, boolean archivee);

    List<CarteBeneficiaire> findByPhotoId(String photoId);

    @Query("select c from CarteBeneficiaire c where c.archivee = true and c.photoId is not null")
    List<CarteBeneficiaire> archiveesAvecPhoto(Pageable page);
}
