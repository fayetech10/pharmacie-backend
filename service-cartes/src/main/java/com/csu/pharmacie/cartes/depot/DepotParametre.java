package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.ParametreCarte;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface DepotParametre extends JpaRepository<ParametreCarte, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ParametreCarte p where p.cle = :cle")
    Optional<ParametreCarte> verrouiller(String cle);
}
