package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.FichierCarte;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DepotFichier extends JpaRepository<FichierCarte, String> {

    List<FichierCarte> findByCibleTypeAndCibleId(String cibleType, String cibleId);
}
