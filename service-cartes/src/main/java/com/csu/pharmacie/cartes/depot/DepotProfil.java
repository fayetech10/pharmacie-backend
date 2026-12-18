package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.ProfilCarte;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DepotProfil extends JpaRepository<ProfilCarte, String> {

}
