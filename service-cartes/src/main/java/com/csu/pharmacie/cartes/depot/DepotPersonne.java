package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.PersonneEnrolee;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DepotPersonne extends JpaRepository<PersonneEnrolee, String> {

    List<PersonneEnrolee> findByEnrolementIdOrderByOrdre(String enrolementId);

    List<PersonneEnrolee> findByEnrolementIdInOrderByOrdre(Collection<String> enrolementIds);

    List<PersonneEnrolee> findByProduiteFalse();

    List<PersonneEnrolee> findByNinIn(Collection<String> nins);

    List<PersonneEnrolee> findByCodeImmatriculation(String code);

    List<PersonneEnrolee> findByGroupeIdIsNotNullAndCarteIdIsNotNull();

    boolean existsByPhotoId(String photoId);

    /** [agentId, produite, nombre]. */
    @Query("select p.agentId, p.produite, count(p) from PersonneEnrolee p group by p.agentId, p.produite")
    List<Object[]> compterParAgent();
}
